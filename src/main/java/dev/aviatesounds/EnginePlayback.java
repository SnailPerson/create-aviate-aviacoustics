package dev.aviatesounds;

import art.hatchette.hatchesynth.mc.EngineSounds;
import com.cappe.aviate.content.AircraftEngineBlockEntity;
import com.cappe.aviate.content.AircraftEngineFamily;
import net.minecraft.client.Minecraft;

import java.util.Map;
import java.util.WeakHashMap;

public final class EnginePlayback {
    static final double MAX_RANGE = 112;
    private static final Map<AircraftEngineBlockEntity, RecordedEngineSound> playing = new WeakHashMap<>();
    private static final double[] heard = new double[3];

    private EnginePlayback() {}

    public static boolean tick(AircraftEngineBlockEntity engine) {
        var samples = engine.family() == AircraftEngineFamily.V_BANK
                ? EngineRecordings.forCylinders(engine.totalCylinders()) : null;
        if (samples == null) {
            var retired = playing.remove(engine);
            if (retired != null) {
                retired.retire();
            }
            return false;
        }

        EngineSounds.remove(engine);
        long now = engine.getLevel().getGameTime();
        var sound = playing.get(engine);
        if (sound != null && sound.isLive(now, samples)) {
            return true;
        }

        if (sound != null) {
            playing.remove(engine);
            sound.retire();
        }
        if (!engine.soundShouldRun() && !engine.isStarting()) {
            return true;
        }

        var client = Minecraft.getInstance();
        engine.copyHeardPosition(heard);
        var camera = client.gameRenderer.getMainCamera().getPosition();
        if (camera.distanceToSqr(heard[0], heard[1], heard[2]) < MAX_RANGE * MAX_RANGE) {
            var next = new RecordedEngineSound(engine, samples, now);
            playing.put(engine, next);
            client.getSoundManager().play(next);
        }
        return true;
    }

}
