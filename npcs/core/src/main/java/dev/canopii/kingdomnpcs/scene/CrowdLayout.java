package dev.canopii.kingdomnpcs.scene;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Where the members of a crowd stand, relative to where the recording was made. */
public final class CrowdLayout {

    private CrowdLayout() {
    }

    /**
     * Places {@code count} members on a grid centred on (0, 0).
     *
     * @param spacing blocks between neighbours
     * @param rows    rows of the grid, or 0 for a square-ish grid
     * @param scatter random shift of each member, as a fraction of {@code spacing} (0 = a neat grid)
     * @return {dx, dz} per member, in order
     */
    public static List<double[]> grid(int count, double spacing, int rows, double scatter, Random random) {
        if (count < 1) {
            throw new IllegalArgumentException("A crowd needs at least 1 NPC");
        }
        if (!(spacing > 0) || spacing > 64) {
            throw new IllegalArgumentException("Spacing must be between 0 and 64 blocks");
        }
        if (!(scatter >= 0) || scatter > 1) {
            throw new IllegalArgumentException("Scatter must be between 0 and 1");
        }
        int r = rows > 0 ? Math.min(rows, count) : (int) Math.max(1, Math.round(Math.sqrt(count)));
        int columns = (int) Math.ceil(count / (double) r);
        List<double[]> spots = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int row = i / columns;
            int column = i % columns;
            double dx = (column - (columns - 1) / 2.0) * spacing;
            double dz = (row - (r - 1) / 2.0) * spacing;
            if (scatter > 0) {
                dx += (random.nextDouble() * 2 - 1) * scatter * spacing / 2;
                dz += (random.nextDouble() * 2 - 1) * scatter * spacing / 2;
            }
            spots.add(new double[]{round(dx), round(dz)});
        }
        return spots;
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }

    /** Name of a crowd member; fits the 32 character NPC name limit. */
    public static String memberName(String crowd, int index) {
        return crowd + "_" + index;
    }
}
