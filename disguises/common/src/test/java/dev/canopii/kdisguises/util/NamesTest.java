package dev.canopii.kdisguises.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NamesTest {

    @Test
    void profileNames() {
        assertTrue(Names.isValidProfileName("Notch"));
        assertTrue(Names.isValidProfileName("a_b"));
        assertTrue(Names.isValidProfileName("abcdefghijklmnop"));
        assertFalse(Names.isValidProfileName("ab"));
        assertFalse(Names.isValidProfileName("abcdefghijklmnopq"));
        assertFalse(Names.isValidProfileName("bad name"));
        assertFalse(Names.isValidProfileName("§cRed"));
        assertFalse(Names.isValidProfileName(null));
    }

    @Test
    void identifiers() {
        assertTrue(Names.isValidIdentifier("knight-2"));
        assertFalse(Names.isValidIdentifier("has space"));
        assertFalse(Names.isValidIdentifier("../etc"));
        assertEquals("knight", Names.normalize(" Knight "));
    }
}
