package dev.canopii.kingdomnpcs.editor;

import dev.canopii.kingdomnpcs.recording.Recording;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.function.UnaryOperator;

/** One player's open recording in the editor, with undo and redo. */
public final class EditorSession {

    private static final int MAX_HISTORY = 30;

    private final UUID owner;
    private final String sourceName;
    private Recording working;
    private final Deque<Entry> undo = new ArrayDeque<>();
    private final Deque<Entry> redo = new ArrayDeque<>();
    private boolean dirty;

    private record Entry(Recording recording, String description) {
    }

    public EditorSession(UUID owner, Recording recording) {
        this.owner = owner;
        this.sourceName = recording.name();
        this.working = recording;
    }

    public UUID owner() {
        return owner;
    }

    public String sourceName() {
        return sourceName;
    }

    public Recording working() {
        return working;
    }

    public boolean dirty() {
        return dirty;
    }

    public void markSaved() {
        dirty = false;
    }

    /** Applies an edit; the previous version goes on the undo stack. */
    public void apply(String description, UnaryOperator<Recording> edit) {
        Recording next = edit.apply(working);
        if (next == null || next == working) {
            throw new IllegalStateException("Edit produced no new recording");
        }
        undo.push(new Entry(working, description));
        while (undo.size() > MAX_HISTORY) {
            undo.removeLast();
        }
        redo.clear();
        working = next;
        dirty = true;
    }

    /** @return the description of the undone edit, or null if there is nothing to undo */
    public String undo() {
        Entry entry = undo.poll();
        if (entry == null) {
            return null;
        }
        redo.push(new Entry(working, entry.description()));
        working = entry.recording();
        dirty = true;
        return entry.description();
    }

    public String redo() {
        Entry entry = redo.poll();
        if (entry == null) {
            return null;
        }
        undo.push(new Entry(working, entry.description()));
        working = entry.recording();
        dirty = true;
        return entry.description();
    }

    public int undoCount() {
        return undo.size();
    }

    public int redoCount() {
        return redo.size();
    }
}
