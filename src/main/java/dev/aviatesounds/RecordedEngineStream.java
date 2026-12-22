package dev.aviatesounds;

import net.minecraft.client.sounds.AudioStream;

import javax.sound.sampled.AudioFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Supplier;

final class RecordedEngineStream implements AudioStream {
    record Controls(float speed, boolean active, boolean muffled, int startup, int shutdown, double cutoff) {}

    private static final AudioFormat FORMAT = new AudioFormat(EngineRecordings.RATE, 16, 1, true, false);
    // four chunks give the sound thread room to survive a short freeze
    private static final int CHUNK_FRAMES = EngineRecordings.RATE / 10;
    private static final float SPEED_FOLLOW = smoothing(0.13);
    private static final float MIX_FOLLOW = smoothing(0.09);
    private static final float RELEASE = smoothing(0.20);
    private static final float SHOT_FOLLOW = smoothing(0.025);
    private static final float OUTPUT_GAIN = 0.85f * 2.5f;
    private static final float RADIAL_OVERLAY_GAIN = 0.35f;
    private static final float PEAK_KNEE = 0.70f;
    private static final float PEAK_LIMIT = 0.94f;

    private final EngineRecordings.Samples samples;
    private final Supplier<Controls> controls;
    private final ByteBuffer output = ByteBuffer.allocateDirect(CHUNK_FRAMES * Short.BYTES)
            .order(ByteOrder.LITTLE_ENDIAN);
    private final LoopLayer base;
    private final LoopLayer overlay;
    private int seenStartup;
    private int seenShutdown;
    private int startupFrame = -1;
    private int shutdownFrame = -1;
    private int loopDelay;
    private float[] startupClip;
    private float[] shutdownClip;
    private boolean startingClip;
    private float startupGain;
    private float shutdownGain;
    private float rpm;
    private float muffler;
    private float loopGain;
    private float filter;
    private float filterTarget;
    private float low1;
    private float low2;

    RecordedEngineStream(EngineRecordings.Samples samples, Supplier<Controls> controls) {
        this.samples = samples;
        this.controls = controls;
        base = new LoopLayer(samples);
        overlay = samples.overlay() == null ? null : new LoopLayer(samples.overlay());
        Controls initial = controls.get();
        rpm = initial.speed();
        muffler = initial.muffled() ? 1f : 0f;
        filter = smoothingAtCutoff(initial.cutoff());
    }

    @Override
    public AudioFormat getFormat() {
        return FORMAT;
    }

    @Override
    public ByteBuffer read(int bytes) {
        Controls state = controls.get();
        if (state.startup() != seenStartup) {
            startupClip = samples.start(state.muffled());
            startupFrame = 0;
            loopDelay = samples.profile().loopDelayTicks * EngineRecordings.RATE / 20;
            startupGain = 0f;
            startingClip = true;
            seenStartup = state.startup();
        }
        if (state.shutdown() != seenShutdown) {
            shutdownClip = samples.stop(state.muffled());
            shutdownFrame = shutdownClip.length == 0 ? -1 : 0;
            loopDelay = 0;
            shutdownGain = 0f;
            startingClip = false;
            seenShutdown = state.shutdown();
        }

        filterTarget = smoothingAtCutoff(state.cutoff());
        int frames = Math.min(CHUNK_FRAMES, bytes / Short.BYTES);
        output.clear();
        for (int i = 0; i < frames; i++) {
            float sample = limitPeak(nextSample(state) * OUTPUT_GAIN);
            short pcm = (short) Math.round(sample * Short.MAX_VALUE);
            output.putShort(pcm);
        }
        return output.flip();
    }

    private float nextSample(Controls state) {
        rpm += (state.speed() - rpm) * SPEED_FOLLOW;
        muffler += ((state.muffled() ? 1f : 0f) - muffler) * MIX_FOLLOW;
        filter += (filterTarget - filter) * SPEED_FOLLOW;

        float targetGain = state.active() && loopDelay == 0 ? 1f : 0f;
        if (loopDelay > 0) {
            loopDelay--;
        }
        loopGain += (targetGain - loopGain) * (targetGain < loopGain ? RELEASE : MIX_FOLLOW);

        float mix = base.nextSample(rpm, muffler);
        if (overlay != null) {
            mix += overlay.nextSample(rpm, muffler) * RADIAL_OVERLAY_GAIN;
        }

        mix *= loopGain * (0.8f + 0.2f * rpm);
        if (startupFrame >= 0) {
            startupGain += ((startingClip ? 1f : 0f) - startupGain) * SHOT_FOLLOW;
            mix += startupClip[startupFrame++] * 0.9f * startupGain;
            if (startupFrame == startupClip.length) {
                startupFrame = -1;
            }
        }
        if (shutdownFrame >= 0) {
            shutdownGain += ((state.active() ? 0f : 1f) - shutdownGain) * SHOT_FOLLOW;
            mix += shutdownClip[shutdownFrame++] * 0.9f * shutdownGain;
            if (shutdownFrame == shutdownClip.length) {
                shutdownFrame = -1;
            }
        }

        low1 += filter * (mix - low1);
        low2 += filter * (low1 - low2);
        return low2;
    }

    private static float limitPeak(float sample) {
        float excess = Math.abs(sample) - PEAK_KNEE;
        if (excess <= 0f) {
            return sample;
        }
        // keep the loud bits from clipping when loops and shots pile up
        float headroom = PEAK_LIMIT - PEAK_KNEE;
        return Math.copySign(PEAK_KNEE + excess * headroom / (excess + headroom), sample);
    }

    // each layer follows rpm with its own bands and loop lengths
    private static final class LoopLayer {
        private final EngineRecordings.Samples samples;
        private final float[] bandSpeeds;
        private final float[][] phase;
        private final float[] gains;

        LoopLayer(EngineRecordings.Samples samples) {
            this.samples = samples;
            bandSpeeds = samples.profile().bandSpeeds();
            phase = new float[samples.profile().muffledLoops ? 2 : 1][bandSpeeds.length];
            gains = new float[bandSpeeds.length];
        }

        float nextSample(float rpm, float muffler) {
            updateBandGains(rpm);
            float mix = 0f;
            for (int band = 0; band < bandSpeeds.length; band++) {
                float pitch = Math.clamp((0.3f + 0.7f * rpm) / (0.3f + 0.7f * bandSpeeds[band]), 0.7f, 1.45f);
                float open = loopSample(samples.open()[band], 0, band, pitch);
                float damped = samples.profile().muffledLoops
                        ? loopSample(samples.muffled()[band], 1, band, pitch) : open;
                mix += gains[band] * (open + (damped - open) * muffler);
            }
            return mix;
        }

        private void updateBandGains(float rpm) {
            java.util.Arrays.fill(gains, 0f);
            int band = 0;
            while (band < bandSpeeds.length - 2 && rpm > bandSpeeds[band + 1]) {
                band++;
            }
            float blend = Math.clamp((rpm - bandSpeeds[band]) / (bandSpeeds[band + 1] - bandSpeeds[band]), 0f, 1f);
            blend = blend * blend * (3f - 2f * blend);
            gains[band] = (float) Math.sqrt(1f - blend);
            gains[band + 1] = (float) Math.sqrt(blend);
        }

        private float loopSample(float[] clip, int bank, int band, float pitch) {
            float position = phase[bank][band];
            int i = (int) position;
            int next = i + 1 == clip.length ? 0 : i + 1;
            float sample = clip[i] + (clip[next] - clip[i]) * (position - i);
            position += pitch;
            phase[bank][band] = position >= clip.length ? position - clip.length : position;
            return sample;
        }
    }

    private static float smoothing(double seconds) {
        return (float) -Math.expm1(-1.0 / (EngineRecordings.RATE * seconds));
    }

    private static float smoothingAtCutoff(double hz) {
        return (float) -Math.expm1(-2.0 * Math.PI * hz / EngineRecordings.RATE);
    }

    @Override
    public void close() {
    }
}
