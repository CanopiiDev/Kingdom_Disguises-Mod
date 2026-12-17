package dev.canopii.kingdomnpcs.playback;

import java.util.Locale;

/** How a playback treats recorded actions that change the world. */
public enum WorldMode {
    /** Change the real world: place and break blocks, open containers, spawn items and projectiles. */
    REAL,
    /** Show changes only to the NPC's viewers (fake block changes); the world itself is not changed. */
    VISUAL,
    /** Only replay the NPC's own motion and animations. */
    NONE;

    public static WorldMode parse(String text) {
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "real", "world" -> REAL;
            case "visual", "fake", "preview" -> VISUAL;
            case "none", "off", "motion" -> NONE;
            default -> throw new IllegalArgumentException("Unknown world mode '" + text + "' (real, visual, none)");
        };
    }
}
