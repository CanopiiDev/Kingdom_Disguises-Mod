package dev.canopii.kdisguises.model;

import java.util.Locale;
import java.util.Optional;

/**
 * The two arm models a Minecraft skin can use.
 */
public enum SkinModel {
    /** Steve-style, 4px wide arms. */
    CLASSIC("classic"),
    /** Alex-style, 3px wide arms. */
    SLIM("slim");

    private final String id;

    SkinModel(String id) {
        this.id = id;
    }

    /** Identifier used in commands, storage and the MineSkin API ("classic" / "slim"). */
    public String id() {
        return id;
    }

    public String displayName() {
        return this == CLASSIC ? "Steve (Classic)" : "Alex (Slim)";
    }

    /**
     * Parses user input. Accepts classic/steve/wide/default and slim/alex.
     */
    public static Optional<SkinModel> parse(String input) {
        if (input == null) {
            return Optional.empty();
        }
        return switch (input.trim().toLowerCase(Locale.ROOT)) {
            case "classic", "steve", "wide", "default" -> Optional.of(CLASSIC);
            case "slim", "alex" -> Optional.of(SLIM);
            default -> Optional.empty();
        };
    }
}
