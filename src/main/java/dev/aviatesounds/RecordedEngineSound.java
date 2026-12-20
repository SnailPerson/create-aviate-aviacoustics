package dev.aviatesounds;

import com.cappe.aviate.content.AircraftEngineBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;

import java.lang.ref.WeakReference;
import java.util.concurrent.CompletableFuture;

final class RecordedEngineSound extends AbstractTickableSoundInstance {
    private static final double FULL_VOLUME_RANGE = 6;
    private static final int RUN_GRACE_TICKS = 4;
    private static final int CHANNEL_RETRY_TICKS = 5;
    // farther away cuts more of the high end like aviate does
    private static final double[] FILTER_DISTANCES = {7.5, 25.64, 91.46, 309.28};
    private static final double[] FILTER_CUTOFFS = {16000, 8000, 4000, 2000};

    private final WeakReference<AircraftEngineBlockEntity> engine;
    private final EngineRecordings.Samples samples;
    private final double[] heard = new double[3];
    private final long createdTick;
    private long lastTick;
    private int idleTicks;
    private boolean wasStarting;
    private boolean wasActive;
    private int startup;
    private int shutdown;
    private double distance;
    private volatile boolean streamOpened;
    private volatile RecordedEngineStream.Controls controls;

    RecordedEngineSound(AircraftEngineBlockEntity engine, EngineRecordings.Samples samples, long now, boolean resuming) {
        super(SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(EngineSoundsAddon.ID,
                samples.profile().id + ".run")), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
        this.engine = new WeakReference<>(engine);
        this.samples = samples;
        this.createdTick = now;
        this.lastTick = now;
        attenuation = SoundInstance.Attenuation.NONE;
        wasStarting = engine.isStarting() && (resuming || engine.clientStartupElapsedTicks() > 12);
        update(engine);
        volume = distanceGain(distance);
    }

    @Override
    public void tick() {
        var block = engine.get();
        var client = Minecraft.getInstance();
        if (block == null || block.isRemoved() || block.getLevel() == null
                || block.getLevel() != client.level || EngineRecordings.forEngine(block) != samples) {
            stop();
            return;
        }

        lastTick = block.getLevel().getGameTime();
        update(block);
        volume += (distanceGain(distance) - volume) * 0.5f;
        int longestStop = Math.max(samples.stop().length, samples.muffledStop().length);
        if (idleTicks >= Math.ceil(longestStop * 20.0 / EngineRecordings.RATE) + RUN_GRACE_TICKS + 10
                || (distance > EnginePlayback.MAX_RANGE + 12 && volume < 0.01f)) {
            stop();
        }
    }

    private void update(AircraftEngineBlockEntity block) {
        block.copyHeardPosition(heard);
        x = heard[0];
        y = heard[1];
        z = heard[2];
        distance = Math.sqrt(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(x, y, z));

        float rpm = block.readingRpm();
        if (rpm < 0.01f) {
            rpm = Math.abs(block.getGeneratedSpeed());
        }
        float speed = Mth.clamp(rpm / Math.max(1f, block.nominalSpeed()), 0f, 1f);
        updateControls(block.isStarting(), block.soundShouldRun(), speed, block.hasMuffler(), cutoff(distance));
    }

    private void updateControls(boolean starting, boolean running, float speed, boolean muffled, double cutoff) {
        idleTicks = starting || running ? 0 : idleTicks + 1;
        // keep the loop going if the engine state flickers for a few ticks
        boolean coasting = idleTicks > 0 && idleTicks <= RUN_GRACE_TICKS && wasActive;
        boolean active = starting || running || coasting;
        if (starting && !wasStarting && !wasActive) {
            startup++;
        }
        if (!active && wasActive) {
            shutdown++;
        }
        wasStarting = starting;
        wasActive = active;
        controls = new RecordedEngineStream.Controls(coasting ? controls.speed() : speed, active, muffled,
                startup, shutdown, cutoff);
    }

    static float distanceGain(double distance) {
        return (float) Math.clamp((EnginePlayback.MAX_RANGE - distance)
                / (EnginePlayback.MAX_RANGE - FULL_VOLUME_RANGE), 0.0, 1.0);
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

    boolean isLive(long now, EngineRecordings.Samples recordings, SoundManager manager) {
        return samples == recordings && !isStopped()
                && (manager.isActive(this) ? now - lastTick < 20 : now - createdTick < CHANNEL_RETRY_TICKS);
    }

    boolean hasStream(EngineRecordings.Samples recordings) {
        return samples == recordings && streamOpened;
    }

    void retire() {
        stop();
    }

    @Override
    public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound sound, boolean looping) {
        streamOpened = true;
        return CompletableFuture.completedFuture(new RecordedEngineStream(samples, () -> controls));
    }
}
