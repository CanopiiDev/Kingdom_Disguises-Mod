package dev.canopii.kdisguises.mob;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the ModelEngine model id from a MythicMobs mob's {@code Skills:} lines, e.g.
 * {@code - model{mid=wendigo;n=true} @self ~onSpawn}.
 */
public final class MobSkills {

    private static final Pattern MODEL_SKILL = Pattern.compile("^\\s*-?\\s*model\\s*\\{([^}]*)}",
            Pattern.CASE_INSENSITIVE);
    private static final List<String> ID_KEYS = List.of("mid", "m", "model", "modelid", "id");

    private MobSkills() {
    }

    /** The model id of the first {@code model{...}} skill that names one. */
    public static Optional<String> modelId(List<String> skillLines) {
        if (skillLines == null) {
            return Optional.empty();
        }
        for (String line : skillLines) {
            if (line == null) {
                continue;
            }
            Matcher matcher = MODEL_SKILL.matcher(line);
            if (!matcher.find()) {
                continue;
            }
            Optional<String> id = idFrom(matcher.group(1));
            if (id.isPresent()) {
                return id;
            }
        }
        return Optional.empty();
    }

    private static Optional<String> idFrom(String arguments) {
        for (String part : arguments.split("[;,]")) {
            int eq = part.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = part.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            String value = part.substring(eq + 1).trim();
            if (value.length() >= 2 && (value.startsWith("\"") && value.endsWith("\"")
                    || value.startsWith("'") && value.endsWith("'"))) {
                value = value.substring(1, value.length() - 1).trim();
            }
            if (ID_KEYS.contains(key) && !value.isEmpty()) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
