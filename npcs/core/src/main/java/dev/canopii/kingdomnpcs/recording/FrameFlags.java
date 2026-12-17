package dev.canopii.kingdomnpcs.recording;

/** Bit flags stored per recorded frame. */
public final class FrameFlags {
    public static final short ON_GROUND = 1;
    /** Sneak key held (vanilla shared flag bit 1). */
    public static final short SNEAKING = 1 << 1;
    public static final short SPRINTING = 1 << 2;
    public static final short SWIMMING = 1 << 3;
    public static final short GLIDING = 1 << 4;
    public static final short ON_FIRE = 1 << 5;
    public static final short INVISIBLE = 1 << 6;
    /** Riding a vehicle: the NPC is rendered seated at the recorded position. */
    public static final short RIDING = 1 << 7;
    /**
     * Discontinuity (teleport, world change, resumed recording, edit cut): playback jumps to this frame
     * instead of interpolating from the previous one.
     */
    public static final short CUT = 1 << 8;

    /** Hand state: no hand raised. */
    public static final byte HAND_NONE = 0;
    public static final byte HAND_MAIN = 1;
    public static final byte HAND_OFF = 2;
    /** Riptide spin attack (vanilla living-entity flag bit 2). */
    public static final byte HAND_RIPTIDE = 4;

    private FrameFlags() {
    }

    public static boolean has(int flags, int flag) {
        return (flags & flag) != 0;
    }
}
