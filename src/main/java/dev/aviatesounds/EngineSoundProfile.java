package dev.aviatesounds;

import com.cappe.aviate.content.AircraftEngineFamily;

enum EngineSoundProfile {
    I4("i4", "i4", 12, false, false),
    I6("i6", "i6", 19, false, false),
    I8("i8", "i8", 12, false, false),
    V6("v6", "v6", 40, true, false),
    V12("v12", "v12", 36, true, true),
    V18("v18", "v18", 30, true, true),
    RADIAL_5("radial_l5", "radial_large_5", 22, false, false),
    RADIAL_9("radial_l9", "radial_large_9-2x5", 45, false, false),
    RADIAL_2X7("radial_l2x7", "radial_large_2x7", 60, false, false),
    RADIAL_2X9("radial_l2x9", "radial_large_2x9", 49, false, false),
    RADIAL_4X5_AND_4X7(RADIAL_2X9, RADIAL_9),
    RADIAL_4X9(RADIAL_2X9, RADIAL_2X7);

    private static final float[] STANDARD_BANDS = {0.14f, 0.41f, 0.69f, 1f};
    private static final float[] RADIAL_2X9_BANDS = {0.14f, 0.3243f, 0.4779f, 0.785f, 1f};

    final String id;
    final String folder;
    final int loopDelayTicks;
    final boolean muffledLoops;
    final boolean muffledShots;
    final EngineSoundProfile base;
    final EngineSoundProfile overlay;

    EngineSoundProfile(String id, String folder, int loopDelayTicks, boolean muffledLoops, boolean muffledShots) {
        this(id, folder, loopDelayTicks, muffledLoops, muffledShots, null, null);
    }

    EngineSoundProfile(EngineSoundProfile base, EngineSoundProfile overlay) {
        this(base.id, base.folder, base.loopDelayTicks, base.muffledLoops, base.muffledShots, base, overlay);
    }

    EngineSoundProfile(String id, String folder, int loopDelayTicks, boolean muffledLoops, boolean muffledShots,
                       EngineSoundProfile base, EngineSoundProfile overlay) {
        this.id = id;
        this.folder = folder;
        this.loopDelayTicks = loopDelayTicks;
        this.muffledLoops = muffledLoops;
        this.muffledShots = muffledShots;
        this.base = base;
        this.overlay = overlay;
    }

    float[] bandSpeeds() {
        return this == RADIAL_2X9 ? RADIAL_2X9_BANDS : STANDARD_BANDS;
    }

    String loopName(int band) {
        return id + "_0" + (band + 1);
    }

    static EngineSoundProfile select(AircraftEngineFamily family, int cylinders, int rows) {
        if (family == AircraftEngineFamily.INLINE) {
            return switch (cylinders) {
                case 4 -> I4;
                case 6 -> I6;
                case 8 -> I8;
                default -> null;
            };
        }
        if (family == AircraftEngineFamily.V_BANK) {
            return switch (cylinders) {
                case 6 -> V6;
                case 12 -> V12;
                case 18 -> V18;
                default -> null;
            };
        }
        if (family != AircraftEngineFamily.LARGE_RADIAL) {
            return null;
        }
        if (rows == 1) {
            return switch (cylinders) {
                case 5, 7 -> RADIAL_5;
                case 9 -> RADIAL_9;
                default -> null;
            };
        }
        if (rows == 2) {
            return switch (cylinders) {
                case 10 -> RADIAL_9;
                case 14 -> RADIAL_2X7;
                case 18 -> RADIAL_2X9;
                default -> null;
            };
        }
        if (rows == 4) {
            return switch (cylinders) {
                case 20, 28 -> RADIAL_4X5_AND_4X7;
                case 36 -> RADIAL_4X9;
                default -> null;
            };
        }
        return null;
    }
}
