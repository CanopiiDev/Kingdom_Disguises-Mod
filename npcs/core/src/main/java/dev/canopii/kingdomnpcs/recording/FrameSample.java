package dev.canopii.kingdomnpcs.recording;

/**
 * A (possibly interpolated) motion state at a fractional tick. Continuous values (position and
 * angles) are interpolated between the surrounding samples; discrete values (flags, pose, hand,
 * world) come from the sample at or before the requested time, so state changes keep their exact
 * recorded tick.
 */
public final class FrameSample {

    public double x;
    public double y;
    public double z;
    public float yaw;
    public float pitch;
    public float bodyYaw;
    public int flags;
    public int pose;
    public int hand;
    public int world;
    /** Index of the frame at or before the sampled time. */
    public int index = -1;

    /**
     * Samples the track at time {@code t}. Before the first frame the first frame is held; after the
     * last frame the last frame is held. Interpolation never crosses a {@link FrameFlags#CUT} frame
     * or a world change.
     *
     * @return false if the track is empty
     */
    public boolean sample(FrameTrack f, double t) {
        int n = f.size();
        if (n == 0) {
            return false;
        }
        int i = f.indexAtOrBefore(t);
        if (i < 0) {
            i = 0;
        }
        copy(f, i);
        index = i;
        if (i + 1 >= n || t <= f.tick(i)) {
            return true;
        }
        int j = i + 1;
        if (FrameFlags.has(f.flags(j), FrameFlags.CUT) || f.world(j) != f.world(i)) {
            return true;
        }
        double alpha = (t - f.tick(i)) / (double) (f.tick(j) - f.tick(i));
        if (alpha <= 0) {
            return true;
        }
        x = lerp(f.x(i), f.x(j), alpha);
        y = lerp(f.y(i), f.y(j), alpha);
        z = lerp(f.z(i), f.z(j), alpha);
        yaw = lerpAngle(f.yaw(i), f.yaw(j), alpha);
        pitch = (float) lerp(f.pitch(i), f.pitch(j), alpha);
        bodyYaw = lerpAngle(f.bodyYaw(i), f.bodyYaw(j), alpha);
        return true;
    }

    private void copy(FrameTrack f, int i) {
        x = f.x(i);
        y = f.y(i);
        z = f.z(i);
        yaw = f.yaw(i);
        pitch = f.pitch(i);
        bodyYaw = f.bodyYaw(i);
        flags = f.flags(i);
        pose = f.pose(i);
        hand = f.hand(i);
        world = f.world(i);
    }

    static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    /** Interpolates along the shortest arc. */
    public static float lerpAngle(float a, float b, double t) {
        float delta = wrapDegrees(b - a);
        return (float) (a + delta * t);
    }

    public static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360.0f;
        if (wrapped >= 180.0f) {
            wrapped -= 360.0f;
        }
        if (wrapped < -180.0f) {
            wrapped += 360.0f;
        }
        return wrapped;
    }
}
