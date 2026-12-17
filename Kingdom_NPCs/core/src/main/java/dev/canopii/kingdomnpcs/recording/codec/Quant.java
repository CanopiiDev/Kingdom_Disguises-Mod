package dev.canopii.kingdomnpcs.recording.codec;

/**
 * Fixed-point quantisation applied at capture time: positions in 1/32768 block (8x finer than the
 * vanilla network protocol) and angles in 1/100 degree. Because frames are quantised when captured,
 * saving and loading a recording is lossless.
 */
public final class Quant {

    public static final double POS_SCALE = 32768.0;
    public static final double ANGLE_SCALE = 100.0;

    private Quant() {
    }

    public static long pos(double value) {
        return Math.round(value * POS_SCALE);
    }

    public static double pos(long quantised) {
        return quantised / POS_SCALE;
    }

    public static double roundPos(double value) {
        return pos(pos(value));
    }

    public static int angle(float value) {
        return (int) Math.round(value * ANGLE_SCALE);
    }

    public static float angle(int quantised) {
        return (float) (quantised / ANGLE_SCALE);
    }

    public static float roundAngle(float value) {
        return angle(angle(value));
    }
}
