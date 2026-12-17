package dev.canopii.kdisguises.util;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Validation and normalisation of user supplied names.
 */
public final class Names {

    /** Minecraft profile names: 3-16 characters of letters, digits and underscores. */
    private static final Pattern PROFILE_NAME = Pattern.compile("^[A-Za-z0-9_]{3,16}$");
    /** Identifiers for presets, skins and groups. */
    private static final Pattern IDENTIFIER = Pattern.compile("^[A-Za-z0-9_\\-]{1,32}$");

    private Names() {
    }

    public static boolean isValidProfileName(String name) {
        return name != null && PROFILE_NAME.matcher(name).matches();
    }

    public static boolean isValidIdentifier(String name) {
        return name != null && IDENTIFIER.matcher(name).matches();
    }

    /** Normalised storage key for an identifier. */
    public static String normalize(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }
}
