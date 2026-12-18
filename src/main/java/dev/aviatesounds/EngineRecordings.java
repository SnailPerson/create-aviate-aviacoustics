package dev.aviatesounds;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

final class EngineRecordings extends SimplePreparableReloadListener<Map<Integer, EngineRecordings.Samples>> {
    static final int RATE = 44100;
    static final int BAND_COUNT = 4;
    private static volatile Map<Integer, Samples> loaded = Map.of();

    record Samples(int cylinders, float[][] open, float[][] muffled, float[] start, float[] stop,
                   float[] muffledStart, float[] muffledStop) {
        float[] start(boolean withMuffler) {
            return withMuffler ? muffledStart : start;
        }

        float[] stop(boolean withMuffler) {
            return withMuffler ? muffledStop : stop;
        }

        int loopDelayTicks() {
            return switch (cylinders) {
                case 6 -> 40;
                case 18 -> 30;
                default -> 36;
            };
        }
    }

    static Samples forCylinders(int cylinders) {
        return loaded.get(cylinders);
    }

    @Override
    protected Map<Integer, Samples> prepare(ResourceManager resources, ProfilerFiller profiler) {
        Map<Integer, Samples> recordings = new HashMap<>();
        for (int cylinders : new int[]{6, 12, 18}) {
            try {
                recordings.put(cylinders, load(resources, cylinders));
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().warn("couldnt load the v{} recordings using aviate sounds", cylinders, e);
            }
        }
        return Map.copyOf(recordings);
    }

    private static Samples load(ResourceManager resources, int cylinders) throws IOException {
        String engine = "v" + cylinders;
        float[][] open = new float[BAND_COUNT][];
        float[][] muffled = new float[BAND_COUNT][];
        for (int band = 0; band < BAND_COUNT; band++) {
            String name = "0" + (band + 1);
            open[band] = decode(resources, engine, name);
            muffled[band] = decode(resources, engine, name + "_muffler");
        }
        float[] start = decode(resources, engine, "start");
        float[] stop = decode(resources, engine, "stop");
        float[] muffledStart = cylinders == 6 ? start : decode(resources, engine, "start_muffler");
        float[] muffledStop = cylinders == 6 ? stop : decode(resources, engine, "stop_muffler");
        return new Samples(cylinders, open, muffled, start, stop, muffledStart, muffledStop);
    }

    @Override
    protected void apply(Map<Integer, Samples> recordings, ResourceManager resources, ProfilerFiller profiler) {
        loaded = recordings;
    }

    private static float[] decode(ResourceManager resources, String engine, String name) throws IOException {
        var path = ResourceLocation.fromNamespaceAndPath(EngineSoundsAddon.ID,
                "sounds/" + engine + "/" + engine + "_" + name + ".ogg");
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
