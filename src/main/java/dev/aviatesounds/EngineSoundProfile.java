package dev.aviatesounds;

import com.cappe.aviate.content.AircraftEngineFamily;

enum EngineSoundProfile {
    V6("v6", 40, true, false),
    V12("v12", 36, true, true),
    V18("v18", 30, true, true),
    RADIAL_5("radial_l5", 22, false, false),
    RADIAL_9("radial_l9", 45, false, false),
    RADIAL_2X7("radial_l2x7", 60, false, false),
    RADIAL_2X9("radial_l2x9", 49, false, false);

    private static final float[] STANDARD_BANDS = {0.14f, 0.41f, 0.69f, 1f};
    private static final float[] RADIAL_2X9_BANDS = {0.14f, 0.3243f, 0.4779f, 0.785f, 1f};

    final String id;
    final int loopDelayTicks;
    final boolean muffledLoops;
    final boolean muffledShots;

    EngineSoundProfile(String id, int loopDelayTicks, boolean muffledLoops, boolean muffledShots) {
        this.id = id;
        this.loopDelayTicks = loopDelayTicks;
        this.muffledLoops = muffledLoops;
        this.muffledShots = muffledShots;
    }

    float[] bandSpeeds() {
        return this == RADIAL_2X9 ? RADIAL_2X9_BANDS : STANDARD_BANDS;
    }

    String loopName(int band) {
        return id + "_0" + (band + 1);
    }

    static EngineSoundProfile select(AircraftEngineFamily family, int cylinders, int rows) {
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
        return null;
    }
}
