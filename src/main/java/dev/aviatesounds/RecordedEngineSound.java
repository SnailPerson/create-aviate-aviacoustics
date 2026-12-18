package dev.aviatesounds;

import com.cappe.aviate.content.AircraftEngineBlockEntity;
import com.cappe.aviate.content.AircraftEngineFamily;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;

import java.lang.ref.WeakReference;
import java.util.concurrent.CompletableFuture;

final class RecordedEngineSound extends AbstractTickableSoundInstance {
    // Aviate air path cutoff points for the audible range of this sound
    private static final double[] FILTER_DISTANCES = {7.5, 25.64, 91.46, 309.28};
    private static final double[] FILTER_CUTOFFS = {16000, 8000, 4000, 2000};

    private final WeakReference<AircraftEngineBlockEntity> engine;
    private final EngineRecordings.Samples samples;
    private final double[] heard = new double[3];
    private long lastTick;
    private int idleTicks;
    private boolean wasStarting;
    private boolean wasActive;
    private int startup;
    private int shutdown;
    private double distance;
    private volatile RecordedEngineStream.Controls controls;

    RecordedEngineSound(AircraftEngineBlockEntity engine, EngineRecordings.Samples samples, long now) {
        super(SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(EngineSoundsAddon.ID,
                "v" + samples.cylinders() + ".run")), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
        this.engine = new WeakReference<>(engine);
        this.samples = samples;
        this.lastTick = now;
        wasStarting = engine.isStarting() && engine.clientStartupElapsedTicks() > 12;
        update(engine);
    }

    @Override
    public void tick() {
        var block = engine.get();
        var client = Minecraft.getInstance();
        if (block == null || block.isRemoved() || block.getLevel() == null
                || block.getLevel() != client.level || block.family() != AircraftEngineFamily.V_BANK
                || block.totalCylinders() != samples.cylinders()) {
            stop();
            return;
        }

        lastTick = block.getLevel().getGameTime();
        update(block);
        idleTicks = wasActive ? 0 : idleTicks + 1;
        int longestStop = Math.max(samples.stop().length, samples.muffledStop().length);
        if (idleTicks >= Math.ceil(longestStop * 20.0 / EngineRecordings.RATE) + 10
                || distance > EnginePlayback.MAX_RANGE + 12) {
            stop();
        }
    }

    private void update(AircraftEngineBlockEntity block) {
        block.copyHeardPosition(heard);
        x = heard[0];
        y = heard[1];
        z = heard[2];
        distance = Math.sqrt(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(x, y, z));

        boolean starting = block.isStarting();
        boolean running = block.soundShouldRun();
        boolean active = starting || running;
        if (starting && !wasStarting) {
            startup++;
        }
        if (!active && wasActive) {
            shutdown++;
        }
        wasStarting = starting;
        wasActive = active;

        float rpm = block.readingRpm();
        if (rpm < 0.01f) {
            rpm = Math.abs(block.getGeneratedSpeed());
        }
        float speed = Mth.clamp(rpm / Math.max(1f, block.nominalSpeed()), 0f, 1f);
        controls = new RecordedEngineStream.Controls(speed, active, block.hasMuffler(), startup, shutdown, cutoff(distance));
    }

    private static double cutoff(double distance) {
        if (distance <= FILTER_DISTANCES[0]) {
            return 18000;
        }
        for (int i = 1; i < FILTER_DISTANCES.length; i++) {
            double near = FILTER_DISTANCES[i - 1];
            double far = FILTER_DISTANCES[i];
            if (distance <= far) {
                double fraction = Math.log(distance / near) / Math.log(far / near);
                return FILTER_CUTOFFS[i - 1] * Math.pow(FILTER_CUTOFFS[i] / FILTER_CUTOFFS[i - 1], fraction);
            }
        }
        return FILTER_CUTOFFS[FILTER_CUTOFFS.length - 1];
    }

    boolean isLive(long now, EngineRecordings.Samples recordings) {
        return samples == recordings && !isStopped() && now - lastTick < 20;
    }

    void retire() {
        stop();
    }

    @Override
    public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound sound, boolean looping) {
        return CompletableFuture.completedFuture(new RecordedEngineStream(samples, () -> controls));
    }
}
