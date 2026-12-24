package dev.canopii.kingdomnpcs.rollback;

/**
 * The box around everything a scene changed in one world. Natural follow-up changes (fire spread,
 * falling blocks, dropped items) inside the box plus a margin belong to the scene too.
 */
public final class JournalArea {

    private int minX;
    private int minY;
    private int minZ;
    private int maxX;
    private int maxY;
    private int maxZ;
    private boolean empty = true;

    /** Grows the box so it contains the given point and everything within {@code radius} of it. */
    public void include(int x, int y, int z, int radius) {
        int r = Math.max(0, radius);
        if (empty) {
            minX = x - r;
            minY = y - r;
            minZ = z - r;
            maxX = x + r;
            maxY = y + r;
            maxZ = z + r;
            empty = false;
            return;
        }
        minX = Math.min(minX, x - r);
        minY = Math.min(minY, y - r);
        minZ = Math.min(minZ, z - r);
        maxX = Math.max(maxX, x + r);
        maxY = Math.max(maxY, y + r);
        maxZ = Math.max(maxZ, z + r);
    }

    /** True if the point is inside the box grown by {@code margin} on every side. */
    public boolean contains(double x, double y, double z, int margin) {
        return !empty && x >= minX - margin && x < maxX + 1 + margin && y >= minY - margin && y < maxY + 1 + margin
                && z >= minZ - margin && z < maxZ + 1 + margin;
    }

    public boolean empty() {
        return empty;
    }

    @Override
    public String toString() {
        return empty ? "empty" : minX + " " + minY + " " + minZ + " to " + maxX + " " + maxY + " " + maxZ;
    }
}
