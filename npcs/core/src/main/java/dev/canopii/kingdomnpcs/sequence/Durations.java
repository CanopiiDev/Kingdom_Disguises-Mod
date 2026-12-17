package dev.canopii.kingdomnpcs.sequence;

import java.util.Locale;

/** Parses times: {@code 40} or {@code 40t} (ticks), {@code 2s}, {@code 1.5s}, {@code 3m}. */
public final class Durations {

    private Durations() {
    }

    public static int parseTicks(String text) {
        String s = text.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) {
            throw new IllegalArgumentException("Empty time");
        }
        double factor = 1;
        if (s.endsWith("ms")) {
            factor = 0.02;
            s = s.substring(0, s.length() - 2);
        } else if (s.endsWith("t")) {
            s = s.substring(0, s.length() - 1);
        } else if (s.endsWith("s")) {
            factor = 20;
            s = s.substring(0, s.length() - 1);
        } else if (s.endsWith("m")) {
            factor = 1200;
            s = s.substring(0, s.length() - 1);
        }
        double value;
        try {
            value = Double.parseDouble(s);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + text + "' is not a time (examples: 40, 2s, 1.5s, 3m)");
        }
        if (value < 0 || Double.isNaN(value) || Double.isInfinite(value)) {
            throw new IllegalArgumentException("Time must not be negative");
        }
        double ticks = Math.round(value * factor);
        if (ticks > Integer.MAX_VALUE / 2.0) {
            throw new IllegalArgumentException("Time is too long");
        }
        return (int) ticks;
    }

    public static String format(int ticks) {
        if (ticks < 20) {
            return ticks + "t";
        }
        double seconds = ticks / 20.0;
        if (seconds < 60) {
            return (ticks % 20 == 0 ? String.valueOf(ticks / 20) : String.format(Locale.ROOT, "%.2f", seconds)) + "s";
        }
        int s = ticks / 20;
        return (s / 60) + "m" + String.format(Locale.ROOT, "%02d", s % 60) + "s";
    }
}
