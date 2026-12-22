package dev.aviatesounds;

import com.cappe.aviate.content.AircraftEngineBlockEntity;
import com.cappe.aviate.content.AircraftEngineFamily;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.io.IOException;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;

final class EngineRecordings extends SimplePreparableReloadListener<EngineRecordings.Assets> {
    static final int RATE = 44100;
    static final String SOUND_LIBRARY = "snassets_engines";
    private static final float OPEN_LOOP_RMS = 0.26f;
    private static final float MUFFLED_LOOP_RMS = 0.21f;
    private static volatile Assets loaded = new Assets(Map.of(), false);

    record Assets(Map<EngineSoundProfile, Samples> engines, boolean coolingLoop) {}

    record Samples(EngineSoundProfile profile, float[][] open, float[][] muffled, float[] start, float[] stop,
                   float[] muffledStart, float[] muffledStop, Samples overlay) {
        float[] start(boolean withMuffler) {
            return withMuffler ? muffledStart : start;
        }

        float[] stop(boolean withMuffler) {
            return withMuffler ? muffledStop : stop;
        }

        Samples withOverlay(Samples layer) {
            return new Samples(profile, open, muffled, start, stop, muffledStart, muffledStop, layer);
        }
    }

    static Samples forEngine(AircraftEngineBlockEntity engine) {
        var family = engine.family();
        var profile = EngineSoundProfile.select(family, engine.totalCylinders(),
                family == AircraftEngineFamily.LARGE_RADIAL ? engine.rows() : 1);
        return profile == null ? null : loaded.engines().get(profile);
    }

    static boolean hasCoolingLoop() {
        return loaded.coolingLoop();
    }

    @Override
    protected Assets prepare(ResourceManager resources, ProfilerFiller profiler) {
        Map<EngineSoundProfile, Samples> recordings = new EnumMap<>(EngineSoundProfile.class);
        for (var profile : EngineSoundProfile.values()) {
            if (profile.base != null) {
                continue;
            }
            try {
                recordings.put(profile, load(resources, profile));
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().warn("couldnt load the {} recordings using aviate sounds", profile.id, e);
            }
        }
        for (var profile : EngineSoundProfile.values()) {
            if (profile.base != null) {
                var base = recordings.get(profile.base);
                var overlay = recordings.get(profile.overlay);
                if (base != null && overlay != null) {
                    recordings.put(profile, base.withOverlay(overlay));
                }
            }
        }
        return new Assets(Map.copyOf(recordings), resources.getResource(CoolingPlayback.RECORDING).isPresent());
    }

    private static Samples load(ResourceManager resources, EngineSoundProfile profile) throws IOException {
        float[][] open = new float[profile.bandSpeeds().length][];
        float[][] muffled = profile.muffledLoops ? new float[open.length][] : open;
        for (int band = 0; band < open.length; band++) {
            String name = profile.loopName(band);
            open[band] = prepareLoop(decode(resources, profile, name), OPEN_LOOP_RMS, 1f);
            if (profile.muffledLoops) {
                muffled[band] = prepareLoop(decode(resources, profile, name + "_muffler"), MUFFLED_LOOP_RMS, 4f);
            }
        }
        float[] start = decode(resources, profile, profile.id + "_start");
        var stopPath = recordingPath(profile, profile.id + "_stop");
        float[] stop = profile == EngineSoundProfile.I6 && resources.getResource(stopPath).isEmpty()
                ? new float[0] : decode(resources, stopPath);
        float[] muffledStart = profile.muffledShots ? decode(resources, profile, profile.id + "_start_muffler") : start;
        float[] muffledStop = profile.muffledShots ? decode(resources, profile, profile.id + "_stop_muffler") : stop;
        return new Samples(profile, open, muffled, start, stop, muffledStart, muffledStop, null);
    }

    private static float[] prepareLoop(float[] frames, float targetRms, float maxGain) {
        // blend the end into the start so the library loops dont click at the seam
        int overlap = Math.min(RATE / 40, frames.length / 4);
        int length = frames.length - overlap;
        for (int i = 0; i < overlap; i++) {
            float blend = (float) i / overlap;
            blend *= blend * (3f - 2f * blend);
            frames[i] = frames[length + i] + (frames[i] - frames[length + i]) * blend;
        }

        double energy = 0;
        float peak = 0;
        for (int i = 0; i < length; i++) {
            float sample = frames[i];
            energy += sample * sample;
            peak = Math.max(peak, Math.abs(sample));
        }
        if (peak > 0) {
            float rms = (float) Math.sqrt(energy / length);
            float gain = Math.min(maxGain, Math.min(targetRms / rms, 0.98f / peak));
            for (int i = 0; i < length; i++) {
                frames[i] *= gain;
            }
        }
        return Arrays.copyOf(frames, length);
    }

    @Override
    protected void apply(Assets recordings, ResourceManager resources, ProfilerFiller profiler) {
        loaded = recordings;
    }

    private static float[] decode(ResourceManager resources, EngineSoundProfile profile, String name) throws IOException {
        return decode(resources, recordingPath(profile, name));
    }

    private static ResourceLocation recordingPath(EngineSoundProfile profile, String name) {
        return ResourceLocation.fromNamespaceAndPath(SOUND_LIBRARY,
                "sounds/engines/generic_engines/" + profile.folder + "/" + name + ".ogg");
    }

    private static float[] decode(ResourceManager resources, ResourceLocation path) throws IOException {
        try (var input = resources.open(path); var ogg = new JOrbisAudioStream(input)) {
            var format = ogg.getFormat();
            int channels = format.getChannels();
            int sampleRate = (int) format.getSampleRate();
            if ((channels != 1 && channels != 2) || sampleRate <= 0) {
                throw new IOException("expected a mono or stereo recording at " + path);
            }
            var samples = new FloatArrayList();
            while (ogg.readChunk(samples::add)) {
                if (samples.size() > (long) sampleRate * channels * 30) {
                    throw new IOException("engine clip longer than 30 seconds " + path);
                }
            }
            int frames = samples.size() / channels;
            if (frames < 2 || samples.size() % channels != 0) {
                throw new IOException("empty clip " + path);
            }
            if (channels == 1 && sampleRate == RATE) {
                return samples.toFloatArray();
            }
            float[] mono = new float[frames];
            for (int frame = 0; frame < frames; frame++) {
                int sample = frame * channels;
                mono[frame] = channels == 1 ? samples.getFloat(sample)
                        : (samples.getFloat(sample) + samples.getFloat(sample + 1)) * 0.5f;
            }
            return sampleRate == RATE ? mono : resample(mono, sampleRate);
        }
    }

    private static float[] resample(float[] frames, int sampleRate) {
        double step = (double) sampleRate / RATE;
        float[] result = new float[Math.max(2, (int) Math.round(frames.length / step))];
        for (int frame = 0; frame < result.length; frame++) {
            double position = Math.min(frame * step, frames.length - 1);
            int before = (int) position;
            int after = Math.min(before + 1, frames.length - 1);
            result[frame] = frames[before] + (frames[after] - frames[before]) * (float) (position - before);
        }
        return result;
    }
}
