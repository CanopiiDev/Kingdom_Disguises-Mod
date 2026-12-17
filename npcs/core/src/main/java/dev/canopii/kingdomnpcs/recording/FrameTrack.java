package dev.canopii.kingdomnpcs.recording;

import java.util.Arrays;

/**
 * Per-tick motion samples stored as parallel primitive arrays (about 45 bytes per frame in memory),
 * so long recordings stay compact. Frames are ordered by strictly increasing tick.
 */
public final class FrameTrack {

    private int size;
    private int[] tick;
    private double[] x;
    private double[] y;
    private double[] z;
    private float[] yaw;
    private float[] pitch;
    private float[] bodyYaw;
    private short[] flags;
    private byte[] pose;
    private byte[] hand;
    private byte[] world;

    public FrameTrack() {
        this(64);
    }

    public FrameTrack(int capacity) {
        capacity = Math.max(4, capacity);
        tick = new int[capacity];
        x = new double[capacity];
        y = new double[capacity];
        z = new double[capacity];
        yaw = new float[capacity];
        pitch = new float[capacity];
        bodyYaw = new float[capacity];
        flags = new short[capacity];
        pose = new byte[capacity];
        hand = new byte[capacity];
        world = new byte[capacity];
    }

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    public void add(int t, double px, double py, double pz, float pYaw, float pPitch, float pBody, int pFlags,
                    int pPose, int pHand, int pWorld) {
        if (size > 0 && t <= tick[size - 1]) {
            throw new IllegalArgumentException("Frame tick " + t + " is not after " + tick[size - 1]);
        }
        ensure(size + 1);
        tick[size] = t;
        x[size] = px;
        y[size] = py;
        z[size] = pz;
        yaw[size] = pYaw;
        pitch[size] = pPitch;
        bodyYaw[size] = pBody;
        flags[size] = (short) pFlags;
        pose[size] = (byte) pPose;
        hand[size] = (byte) pHand;
        world[size] = (byte) pWorld;
        size++;
    }

    /** Appends frame {@code i} of {@code other} with a new tick and extra flags. */
    public void addFrom(FrameTrack other, int i, int newTick, int extraFlags) {
        add(newTick, other.x[i], other.y[i], other.z[i], other.yaw[i], other.pitch[i], other.bodyYaw[i],
                other.flags[i] | extraFlags, other.pose[i], other.hand[i], other.world[i]);
    }

    /** Appends frame {@code i} of {@code other} translated by the given offset. */
    public void addTranslated(FrameTrack other, int i, int newTick, double dx, double dy, double dz, float dYaw,
                              int extraFlags) {
        add(newTick, other.x[i] + dx, other.y[i] + dy, other.z[i] + dz, other.yaw[i] + dYaw, other.pitch[i],
                other.bodyYaw[i] + dYaw, other.flags[i] | extraFlags, other.pose[i], other.hand[i], other.world[i]);
    }

    private void ensure(int capacity) {
        if (capacity <= tick.length) {
            return;
        }
        int next = Math.max(capacity, tick.length + (tick.length >> 1));
        tick = Arrays.copyOf(tick, next);
        x = Arrays.copyOf(x, next);
        y = Arrays.copyOf(y, next);
        z = Arrays.copyOf(z, next);
        yaw = Arrays.copyOf(yaw, next);
        pitch = Arrays.copyOf(pitch, next);
        bodyYaw = Arrays.copyOf(bodyYaw, next);
        flags = Arrays.copyOf(flags, next);
        pose = Arrays.copyOf(pose, next);
        hand = Arrays.copyOf(hand, next);
        world = Arrays.copyOf(world, next);
    }

    public void setFlags(int i, int value) {
        flags[i] = (short) value;
    }

    public int tick(int i) {
        return tick[i];
    }

    public double x(int i) {
        return x[i];
    }

    public double y(int i) {
        return y[i];
    }

    public double z(int i) {
        return z[i];
    }

    public float yaw(int i) {
        return yaw[i];
    }

    public float pitch(int i) {
        return pitch[i];
    }

    public float bodyYaw(int i) {
        return bodyYaw[i];
    }

    public int flags(int i) {
        return flags[i];
    }

    public int pose(int i) {
        return pose[i];
    }

    public int hand(int i) {
        return hand[i];
    }

    public int world(int i) {
        return world[i];
    }

    public int firstTick() {
        return size == 0 ? 0 : tick[0];
    }

    public int lastTick() {
        return size == 0 ? 0 : tick[size - 1];
    }

    /** Index of the last frame with tick &lt;= t, or -1 if t is before the first frame. */
    public int indexAtOrBefore(double t) {
        int lo = 0;
        int hi = size - 1;
        int found = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (tick[mid] <= t) {
                found = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return found;
    }

    public FrameTrack copy() {
        FrameTrack copy = new FrameTrack(Math.max(size, 4));
        for (int i = 0; i < size; i++) {
            copy.addFrom(this, i, tick[i], 0);
        }
        return copy;
    }

    /** True if frame i and j are identical apart from their tick. */
    public boolean sameState(int i, int j) {
        return x[i] == x[j] && y[i] == y[j] && z[i] == z[j] && yaw[i] == yaw[j] && pitch[i] == pitch[j]
                && bodyYaw[i] == bodyYaw[j] && flags[i] == flags[j] && pose[i] == pose[j] && hand[i] == hand[j]
                && world[i] == world[j];
    }
}
