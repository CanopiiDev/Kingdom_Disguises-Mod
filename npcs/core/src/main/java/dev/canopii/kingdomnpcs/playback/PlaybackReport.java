package dev.canopii.kingdomnpcs.playback;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * What a playback actually did with each recorded action. Visual substitutes are never silent:
 * every action that could not be reproduced for real is counted and, for the first few, described.
 */
public final class PlaybackReport {

    public enum Outcome {
        /** Reproduced in the real world. */
        REAL("real"),
        /** Shown to viewers only (world mode VISUAL, or the action has no world effect to reproduce). */
        VISUAL("visual only"),
        /** Animation or state of the NPC itself (swing, equipment, pose). */
        NPC("npc"),
        /** The target (block, item, entity, container) was not there. */
        MISSING_TARGET("missing target"),
        /** The world no longer matched the recording, so the change was not applied. */
        CONFLICT("conflict"),
        /** The chunk was not loaded; the block change is applied when it loads. */
        DEFERRED("deferred"),
        /** Not executed (world mode NONE, unknown type, error). */
        SKIPPED("skipped");

        private final String label;

        Outcome(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private static final int MAX_NOTES = 40;

    private final String recording;
    private final EnumMap<Outcome, Integer> counts = new EnumMap<>(Outcome.class);
    private final List<String> notes = new ArrayList<>();
    private int droppedNotes;

    public PlaybackReport(String recording) {
        this.recording = recording;
    }

    public void count(Outcome outcome) {
        counts.merge(outcome, 1, Integer::sum);
    }

    public void note(Outcome outcome, int tick, String text) {
        count(outcome);
        if (notes.size() < MAX_NOTES) {
            notes.add("t" + tick + " " + outcome.label() + ": " + text);
        } else {
            droppedNotes++;
        }
    }

    public String recording() {
        return recording;
    }

    public int get(Outcome outcome) {
        return counts.getOrDefault(outcome, 0);
    }

    public Map<Outcome, Integer> counts() {
        return Collections.unmodifiableMap(counts);
    }

    public List<String> notes() {
        List<String> all = new ArrayList<>(notes);
        if (droppedNotes > 0) {
            all.add("... " + droppedNotes + " more");
        }
        return all;
    }

    public String summary() {
        if (counts.isEmpty()) {
            return "no actions";
        }
        StringBuilder builder = new StringBuilder();
        counts.forEach((outcome, n) -> {
            if (!builder.isEmpty()) {
                builder.append(", ");
            }
            builder.append(n).append(' ').append(outcome.label());
        });
        return builder.toString();
    }
}
