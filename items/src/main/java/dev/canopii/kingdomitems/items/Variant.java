package dev.canopii.kingdomitems.items;

import java.util.Locale;
import java.util.Objects;

/**
 * One way to obtain a custom look: a vanilla base item plus the custom model data value the
 * resource pack dispatches on. Written in config as {@code diamond_sword:12} (float) or
 * {@code diamond_sword:s=name} (string).
 *
 * @param base        item key without namespace, for example {@code diamond_sword}
 * @param floatValue  custom model data float, or {@code null} when a string is used
 * @param stringValue custom model data string, or {@code null} when a float is used
 */
public record Variant(String base, Float floatValue, String stringValue) {

    public Variant {
        Objects.requireNonNull(base, "base");
        base = stripNamespace(base.toLowerCase(Locale.ROOT));
        if ((floatValue == null) == (stringValue == null)) {
            throw new IllegalArgumentException("a variant needs exactly one of a float or a string value");
        }
    }

    public static Variant ofFloat(String base, float value) {
        return new Variant(base, value, null);
    }

    public static Variant ofString(String base, String value) {
        return new Variant(base, null, value);
    }

    /** Parses {@code base:1}, {@code base:1.5} or {@code base:s=value}. */
    public static Variant parse(String text) {
        String s = text.trim();
        int colon = s.lastIndexOf(':');
        // Allow an optional namespace: minecraft:diamond_sword:3
        if (colon <= 0 || colon == s.length() - 1) {
            throw new IllegalArgumentException("expected <item>:<value>, got '" + text + "'");
        }
        String base = s.substring(0, colon);
        String value = s.substring(colon + 1);
        if (value.startsWith("s=")) {
            return ofString(base, value.substring(2));
        }
        try {
            return ofFloat(base, Float.parseFloat(value));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + value + "' is not a number in '" + text + "'");
        }
    }

    private static String stripNamespace(String key) {
        return key.startsWith("minecraft:") ? key.substring("minecraft:".length()) : key;
    }

    /** The value shown to players and written to config. */
    public String valueText() {
        if (stringValue != null) {
            return "s=" + stringValue;
        }
        float f = floatValue;
        return f == Math.rint(f) && !Float.isInfinite(f) ? Integer.toString((int) f) : Float.toString(f);
    }

    @Override
    public String toString() {
        return base + ":" + valueText();
    }
}
