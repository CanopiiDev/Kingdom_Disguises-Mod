package dev.canopii.kingdomnpcs.sequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Conditions for {@code if}: {@code flag <name>}, {@code near <range>}, {@code chance <percent>},
 * {@code day}, {@code night}, {@code busy <npc>}, {@code idle <npc>}, {@code player}, each optionally
 * preceded by {@code not}, combined with {@code and} / {@code or} from left to right.
 */
public final class Conditions {

    /** What conditions can ask about. */
    public interface Env {
        boolean flag(String name);

        boolean playerWithin(double range);

        boolean isDay();

        /** True if the NPC is running a driver or a sequence. */
        boolean busy(String npc);

        boolean hasPlayer();
    }

    private Conditions() {
    }

    public static void validate(int line, List<String> words) {
        evaluate(line, words, null);
    }

    public static boolean evaluate(int line, List<String> words, Env env) {
        List<List<String>> parts = new ArrayList<>();
        List<String> ops = new ArrayList<>();
        List<String> current = new ArrayList<>();
        for (String w : words) {
            String lower = w.toLowerCase(Locale.ROOT);
            if (lower.equals("and") || lower.equals("or")) {
                if (current.isEmpty()) {
                    throw new SequenceException(line, "'" + lower + "' without a condition before it");
                }
                parts.add(current);
                ops.add(lower);
                current = new ArrayList<>();
            } else {
                current.add(w);
            }
        }
        if (current.isEmpty()) {
            throw new SequenceException(line, "condition is incomplete");
        }
        parts.add(current);
        boolean result = single(line, parts.get(0), env);
        for (int i = 1; i < parts.size(); i++) {
            boolean next = single(line, parts.get(i), env);
            result = ops.get(i - 1).equals("and") ? result && next : result || next;
        }
        return result;
    }

    private static boolean single(int line, List<String> words, Env env) {
        boolean negate = false;
        int i = 0;
        while (i < words.size() && words.get(i).equalsIgnoreCase("not")) {
            negate = !negate;
            i++;
        }
        if (i >= words.size()) {
            throw new SequenceException(line, "'not' needs a condition");
        }
        String kind = words.get(i).toLowerCase(Locale.ROOT);
        List<String> args = words.subList(i + 1, words.size());
        boolean value = switch (kind) {
            case "flag" -> {
                need(line, kind, args, 1);
                yield env != null && env.flag(args.get(0).toLowerCase(Locale.ROOT));
            }
            case "near" -> {
                need(line, kind, args, 1);
                double range = number(line, args.get(0));
                yield env != null && env.playerWithin(range);
            }
            case "chance" -> {
                need(line, kind, args, 1);
                double percent = number(line, args.get(0).replace("%", ""));
                yield env != null && ThreadLocalRandom.current().nextDouble(100) < percent;
            }
            case "day" -> {
                need(line, kind, args, 0);
                yield env != null && env.isDay();
            }
            case "night" -> {
                need(line, kind, args, 0);
                yield env != null && !env.isDay();
            }
            case "busy", "idle" -> {
                need(line, kind, args, 1);
                boolean busy = env != null && env.busy(args.get(0).toLowerCase(Locale.ROOT));
                yield kind.equals("busy") == busy;
            }
            case "player" -> {
                need(line, kind, args, 0);
                yield env != null && env.hasPlayer();
            }
            default -> throw new SequenceException(line, "unknown condition '" + kind
                    + "' (flag, near, chance, day, night, busy, idle, player)");
        };
        return negate != value;
    }

    private static void need(int line, String kind, List<String> args, int count) {
        if (args.size() != count) {
            throw new SequenceException(line, "condition '" + kind + "' takes " + count + " argument" + (count == 1 ? "" : "s"));
        }
    }

    private static double number(int line, String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new SequenceException(line, "'" + text + "' is not a number");
        }
    }
}
