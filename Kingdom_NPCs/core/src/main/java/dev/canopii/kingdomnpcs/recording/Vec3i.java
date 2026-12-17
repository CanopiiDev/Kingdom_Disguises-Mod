package dev.canopii.kingdomnpcs.recording;

/** Integer block position. */
public record Vec3i(int x, int y, int z) {

    public Vec3i offset(int dx, int dy, int dz) {
        return new Vec3i(x + dx, y + dy, z + dz);
    }

    @Override
    public String toString() {
        return x + " " + y + " " + z;
    }
}
