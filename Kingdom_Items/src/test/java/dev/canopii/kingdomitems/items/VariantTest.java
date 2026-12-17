package dev.canopii.kingdomitems.items;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VariantTest {

    @Test
    void parsesWholeNumbers() {
        Variant v = Variant.parse("diamond_sword:12");
        assertEquals("diamond_sword", v.base());
        assertEquals(12f, v.floatValue());
        assertNull(v.stringValue());
        assertEquals("diamond_sword:12", v.toString());
    }

    @Test
    void parsesFractionsAndNamespaces() {
        Variant v = Variant.parse("minecraft:Iron_Sword:1.5");
        assertEquals("iron_sword", v.base());
        assertEquals("iron_sword:1.5", v.toString());
    }

    @Test
    void parsesStrings() {
        Variant v = Variant.parse("paper:s=crown");
        assertEquals("crown", v.stringValue());
        assertNull(v.floatValue());
        assertEquals("paper:s=crown", v.toString());
    }

    @Test
    void rejectsBadInput() {
        assertThrows(IllegalArgumentException.class, () -> Variant.parse("diamond_sword"));
        assertThrows(IllegalArgumentException.class, () -> Variant.parse("diamond_sword:"));
        assertThrows(IllegalArgumentException.class, () -> Variant.parse("diamond_sword:abc"));
    }

    @Test
    void roundTrips() {
        for (String s : new String[] {"bow:3", "stick:s=wand", "golden_apple:0.25"}) {
            assertEquals(s, Variant.parse(s).toString());
        }
    }
}
