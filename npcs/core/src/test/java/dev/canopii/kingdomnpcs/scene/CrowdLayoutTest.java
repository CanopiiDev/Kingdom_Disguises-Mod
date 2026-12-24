package dev.canopii.kingdomnpcs.scene;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrowdLayoutTest {

    @Test
    void neatGridIsCentredAndHasNoDuplicates() {
        List<double[]> spots = CrowdLayout.grid(9, 2, 0, 0, new Random(1));
        assertEquals(9, spots.size());
        double sumX = 0;
        double sumZ = 0;
        Set<String> seen = new HashSet<>();
        for (double[] spot : spots) {
            sumX += spot[0];
            sumZ += spot[1];
            assertTrue(seen.add(spot[0] + "," + spot[1]), "two members on one spot");
            assertTrue(Math.abs(spot[0]) <= 2 && Math.abs(spot[1]) <= 2);
        }
        assertEquals(0, sumX, 1e-9);
        assertEquals(0, sumZ, 1e-9);
    }

    @Test
    void rowsAreRespected() {
        List<double[]> spots = CrowdLayout.grid(10, 1, 2, 0, new Random(1));
        Set<Double> rows = new HashSet<>();
        spots.forEach(s -> rows.add(s[1]));
        assertEquals(2, rows.size());
    }

    @Test
    void scatterStaysCloseToTheGrid() {
        List<double[]> neat = CrowdLayout.grid(50, 2, 0, 0, new Random(7));
        List<double[]> loose = CrowdLayout.grid(50, 2, 0, 1, new Random(7));
        for (int i = 0; i < neat.size(); i++) {
            assertTrue(Math.abs(neat.get(i)[0] - loose.get(i)[0]) <= 1.0 + 1e-9);
            assertTrue(Math.abs(neat.get(i)[1] - loose.get(i)[1]) <= 1.0 + 1e-9);
        }
    }

    @Test
    void rejectsNonsense() {
        assertThrows(IllegalArgumentException.class, () -> CrowdLayout.grid(0, 1, 0, 0, new Random()));
        assertThrows(IllegalArgumentException.class, () -> CrowdLayout.grid(5, 0, 0, 0, new Random()));
        assertThrows(IllegalArgumentException.class, () -> CrowdLayout.grid(5, 1, 0, 2, new Random()));
    }

    @Test
    void memberNamesFitTheLimit() {
        String name = CrowdLayout.memberName("a".repeat(26), 500);
        assertTrue(name.length() <= 32);
        assertTrue(dev.canopii.kingdomnpcs.npc.Npc.validName(name));
    }
}
