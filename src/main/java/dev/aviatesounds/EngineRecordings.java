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
import java.util.EnumMap;
import java.util.Map;

final class EngineRecordings extends SimplePreparableReloadListener<EngineRecordings.Assets> {
    static final int RATE = 44100;
    private static volatile Assets loaded = new Assets(Map.of(), false);

    record Assets(Map<EngineSoundProfile, Samples> engines, boolean coolingLoop) {}

    record Samples(EngineSoundProfile profile, float[][] open, float[][] muffled, float[] start, float[] stop,
                   float[] muffledStart, float[] muffledStop) {
        float[] start(boolean withMuffler) {
            return withMuffler ? muffledStart : start;
        }

        float[] stop(boolean withMuffler) {
            return withMuffler ? muffledStop : stop;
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
            try {
                recordings.put(profile, load(resources, profile));
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().warn("couldnt load the {} recordings using aviate sounds", profile.id, e);
            }
        }
        return new Assets(Map.copyOf(recordings), resources.getResource(CoolingPlayback.RECORDING).isPresent());
    }

    private static Samples load(ResourceManager resources, EngineSoundProfile profile) throws IOException {
        float[][] open = new float[profile.bandSpeeds().length][];
        float[][] muffled = profile.muffledLoops ? new float[open.length][] : open;
        for (int band = 0; band < open.length; band++) {
            String name = profile.loopName(band);
            open[band] = decode(resources, profile, name);
            if (profile.muffledLoops) {
                muffled[band] = decode(resources, profile, name + "_muffler");
            }
        }
        float[] start = decode(resources, profile, profile.id + "_start");
        float[] stop = decode(resources, profile, profile.id + "_stop");
        float[] muffledStart = profile.muffledShots ? decode(resources, profile, profile.id + "_start_muffler") : start;
        float[] muffledStop = profile.muffledShots ? decode(resources, profile, profile.id + "_stop_muffler") : stop;
        return new Samples(profile, open, muffled, start, stop, muffledStart, muffledStop);
    }

    @Override
    protected void apply(Assets recordings, ResourceManager resources, ProfilerFiller profiler) {
        loaded = recordings;
    }

    private static float[] decode(ResourceManager resources, EngineSoundProfile profile, String name) throws IOException {
        var path = ResourceLocation.fromNamespaceAndPath(EngineSoundsAddon.ID,
                "sounds/" + profile.id + "/" + name + ".ogg");
        try (var input = resources.open(path); var ogg = new JOrbisAudioStream(input)) {
            var format = ogg.getFormat();
            if (format.getChannels() != 1 || format.getSampleRate() != RATE) {
                throw new IOException("expected a mono 44100 hz recording at " + path);
            }
            var frames = new FloatArrayList();
            while (ogg.readChunk(frames::add)) {
                if (frames.size() > RATE * 30) {
                    throw new IOException("engine clip longer than 30 seconds " + path);
                }
            }
            if (frames.size() < 2) {
                throw new IOException("empty clip " + path);
            }
            return frames.toFloatArray();
        }
    }
}
