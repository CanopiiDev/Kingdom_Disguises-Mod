package dev.canopii.kingdomnpcs.rollback;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JournalAreaTest {

    @Test
    void emptyAreaCoversNothing() {
        assertFalse(new JournalArea().contains(0, 0, 0, 100));
    }

    @Test
    void growsWithChangesAndMargin() {
        JournalArea area = new JournalArea();
        area.include(10, 64, 10, 0);
        assertTrue(area.contains(10.5, 64.5, 10.5, 0));
        assertFalse(area.contains(11.5, 64.5, 10.5, 0));
        assertTrue(area.contains(11.5, 64.5, 10.5, 1));
        area.include(-5, 60, 20, 0);
        assertTrue(area.contains(0, 62, 15, 0));
        assertFalse(area.contains(-6.5, 62, 15, 0));
        assertTrue(area.contains(-6.5, 62, 15, 2));
    }

    @Test
    void radiusIncludesAround() {
        JournalArea area = new JournalArea();
        area.include(0, 64, 0, 5);
        assertTrue(area.contains(-5, 59, 5.9, 0));
        assertFalse(area.contains(-5.1, 64, 0, 0));
    }
}
