package dev.aviatesounds;

import art.hatchette.hatchesynth.mc.EngineSounds;
import com.cappe.aviate.content.AircraftEngineBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;

import java.util.Map;
import java.util.WeakHashMap;

public final class EnginePlayback {
    static final double MAX_RANGE = 144;
    private static final Map<AircraftEngineBlockEntity, RecordedEngineSound> playing = new WeakHashMap<>();
    private static final double[] heard = new double[3];

    private EnginePlayback() {}

    public static boolean tick(AircraftEngineBlockEntity engine) {
        var samples = EngineRecordings.forEngine(engine);
        if (samples == null) {
            var retired = playing.remove(engine);
            if (retired != null) {
                retired.retire();
            }
            return false;
        }

        EngineSounds.remove(engine);
        var client = Minecraft.getInstance();
        var soundManager = client.getSoundManager();
        long now = engine.getLevel().getGameTime();
        var sound = playing.get(engine);
        if (sound != null && sound.isLive(now, samples, soundManager)) {
            return true;
        }

        if (sound != null) {
            playing.remove(engine);
            sound.retire();
        }
        if ((!engine.soundShouldRun() && !engine.isStarting())
                || client.options.getSoundSourceVolume(SoundSource.BLOCKS) <= 0f) {
            return true;
        }

        engine.copyHeardPosition(heard);
        var camera = client.gameRenderer.getMainCamera().getPosition();
        if (camera.distanceToSqr(heard[0], heard[1], heard[2]) < MAX_RANGE * MAX_RANGE) {
            boolean resuming = sound != null && sound.hasStream(samples);
            var next = new RecordedEngineSound(engine, samples, now, resuming);
            playing.put(engine, next);
            soundManager.play(next);
        }
        return true;
    }

}
