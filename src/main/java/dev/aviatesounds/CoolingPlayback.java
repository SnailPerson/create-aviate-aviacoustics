package dev.aviatesounds;

import com.cappe.aviate.client.ExhaustHeat;
import com.cappe.aviate.content.AircraftEngineBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

public final class CoolingPlayback {
    static final ResourceLocation RECORDING = ResourceLocation.fromNamespaceAndPath(EngineRecordings.SOUND_LIBRARY,
            "sounds/engine_general/engine_cooling_positional.ogg");
    private static final SoundEvent SOUND = SoundEvent.createVariableRangeEvent(
            ResourceLocation.fromNamespaceAndPath(EngineSoundsAddon.ID, "engine.cooling"));
    private static final double MAX_RANGE = 40;
    private static final int SETTLE_TICKS = 12;
    private static final float MAX_GAIN = 0.16f;
    private static final Map<AircraftEngineBlockEntity, CoolingSound> PLAYING = new WeakHashMap<>();
    private static final double[] HEARD = new double[3];
    private static final ThreadLocal<Boolean> LOADING_LOCAL_SYNTH = new ThreadLocal<>();

    private CoolingPlayback() {}

    public static void tick(AircraftEngineBlockEntity engine) {
        if (!hasRecording()) {
            return;
        }

        var client = Minecraft.getInstance();
        var sounds = client.getSoundManager();
        var sound = PLAYING.get(engine);
        if (sound != null && !sound.isStopped() && sounds.isActive(sound)) {
            return;
        }
        PLAYING.remove(engine);
        if (!isCooling(engine) || client.options.getSoundSourceVolume(SoundSource.BLOCKS) <= 0f) {
            return;
        }

        engine.copyHeardPosition(HEARD);
        var camera = client.gameRenderer.getMainCamera().getPosition();
        if (camera.distanceToSqr(HEARD[0], HEARD[1], HEARD[2]) < MAX_RANGE * MAX_RANGE) {
            var next = new CoolingSound(engine);
            PLAYING.put(engine, next);
            sounds.play(next);
        }
    }

    private static boolean isCooling(AircraftEngineBlockEntity engine) {
        return !engine.isStarting() && !engine.soundShouldRun() && ExhaustHeat.of(engine) > ExhaustHeat.COLD;
    }

    static float heatFraction(float exhaustHeat) {
        return Math.clamp((exhaustHeat - ExhaustHeat.COLD) / (1.4f - ExhaustHeat.COLD), 0f, 1f);
    }

    static float gain(float heat) {
        return MAX_GAIN * heat;
    }

    static float playbackPitch(float heat) {
        return 0.8f + 0.25f * heat;
    }

    public static <T> T loadLocalSynth(Supplier<T> load) {
        boolean alreadyLoading = isLoadingLocalSynth();
        LOADING_LOCAL_SYNTH.set(true);
        try {
            return load.get();
        } finally {
            if (!alreadyLoading) {
                LOADING_LOCAL_SYNTH.remove();
            }
        }
    }

    public static boolean isLoadingLocalSynth() {
        return Boolean.TRUE.equals(LOADING_LOCAL_SYNTH.get());
    }

    public static boolean hasRecording() {
        return EngineRecordings.hasCoolingLoop();
    }

    private static final class CoolingSound extends AbstractTickableSoundInstance {
        private final WeakReference<AircraftEngineBlockEntity> engine;
        private final double[] heard = new double[3];
        private int coolingTicks;

        CoolingSound(AircraftEngineBlockEntity engine) {
            super(SOUND, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
            this.engine = new WeakReference<>(engine);
            looping = true;
            attenuation = Attenuation.NONE;
            volume = 0f;
            pitch = playbackPitch(heatFraction(ExhaustHeat.of(engine)));
            updatePosition(engine);
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            var block = engine.get();
            if (block == null || block.isRemoved() || block.getLevel() == null
                    || block.getLevel() != Minecraft.getInstance().level || !hasRecording()) {
                stop();
                return;
            }

            updatePosition(block);
            double distance = distance();
            boolean cooling = isCooling(block);
            coolingTicks = cooling ? Math.min(coolingTicks + 1, SETTLE_TICKS) : 0;
            float heat = heatFraction(ExhaustHeat.of(block));
            float falloff = (float) Math.clamp((MAX_RANGE - distance) / (MAX_RANGE - 3), 0.0, 1.0);
            float target = coolingTicks == SETTLE_TICKS ? gain(heat) * falloff : 0f;
            volume += (target - volume) * 0.2f;
            pitch += (playbackPitch(heat) - pitch) * 0.1f;
            if ((!cooling || distance >= MAX_RANGE + 4) && volume < 0.001f) {
                stop();
            }
        }

        private void updatePosition(AircraftEngineBlockEntity block) {
            block.copyHeardPosition(heard);
            x = heard[0];
            y = heard[1];
            z = heard[2];
        }

        private double distance() {
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            return Math.sqrt(camera.distanceToSqr(x, y, z));
        }
    }
}
