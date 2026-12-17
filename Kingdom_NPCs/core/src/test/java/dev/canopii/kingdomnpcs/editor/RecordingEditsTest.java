package dev.canopii.kingdomnpcs.editor;

import dev.canopii.kingdomnpcs.TestRecordings;
import dev.canopii.kingdomnpcs.npc.NpcSlot;
import dev.canopii.kingdomnpcs.recording.Action;
import dev.canopii.kingdomnpcs.recording.FrameFlags;
import dev.canopii.kingdomnpcs.recording.FrameSample;
import dev.canopii.kingdomnpcs.recording.Recording;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RecordingEditsTest {

    private static double xAt(Recording rec, double tick) {
        FrameSample s = new FrameSample();
        s.sample(rec.frames(), tick);
        return s.x;
    }

    private static Recording withMarkers() {
        Recording rec = TestRecordings.walk("w", 100);
        rec.addAction(10, new Action.Marker("a"));
        rec.addAction(50, new Action.Marker("b"));
        rec.addAction(90, new Action.Marker("c"));
        rec.sortActions();
        return rec;
    }

    @Test
    void editsNeverChangeTheInput() {
        Recording rec = withMarkers();
        int frames = rec.frames().size();
        RecordingEdits.trim(rec, 20, 60, "t");
        RecordingEdits.cut(rec, 20, 60, "c");
        RecordingEdits.speed(rec, 2, 0, 100, "s");
        assertEquals(frames, rec.frames().size());
        assertEquals(3, rec.actions().size());
        assertEquals(100, rec.durationTicks());
    }

    @Test
    void trimKeepsARangeAndRebasesIt() {
        Recording t = RecordingEdits.trim(withMarkers(), 20, 60, "t");
        assertEquals(40, t.durationTicks());
        assertEquals(xAt(withMarkers(), 20), xAt(t, 0), 1e-9);
        assertEquals(1, t.actions().size());
        assertEquals(30, t.actions().get(0).tick());
        assertThrows(IllegalArgumentException.class, () -> RecordingEdits.trim(withMarkers(), 60, 20, "x"));
    }

    @Test
    void trimStartingMidStreamCarriesEquipment() {
        Recording rec = withMarkers();
        rec.addAction(5, new Action.Equip(NpcSlot.HEAD, new byte[]{42}));
        rec.sortActions();
        Recording t = RecordingEdits.trim(rec, 20, 60, "t");
        assertArrayEquals(new byte[]{42}, t.initialEquipment().get(NpcSlot.HEAD));
    }

    @Test
    void cutRemovesASectionAndMarksTheJump() {
        Recording c = RecordingEdits.cut(withMarkers(), 30, 70, "c");
        assertEquals(60, c.durationTicks());
        assertEquals(2, c.actions().size());
        assertEquals(50, c.actions().get(1).tick(), "the marker at 90 moves to 50");
        int i = c.frames().indexAtOrBefore(30);
        assertEquals(30, c.frames().tick(i));
        assertTrue(FrameFlags.has(c.frames().flags(i), FrameFlags.CUT));
        assertEquals(xAt(withMarkers(), 70), xAt(c, 30), 1e-9);
    }

    @Test
    void pauseHoldsThePose() {
        Recording p = RecordingEdits.insertPause(withMarkers(), 40, 20, "p");
        assertEquals(120, p.durationTicks());
        assertEquals(xAt(withMarkers(), 40), xAt(p, 50), 1e-9);
        assertEquals(xAt(withMarkers(), 40), xAt(p, 60), 1e-9);
        assertEquals(xAt(withMarkers(), 50), xAt(p, 70), 1e-9);
        assertEquals(70, p.actions().get(1).tick());
    }

    @Test
    void speedScalesTimeAndKeepsActionsInSync() {
        Recording s = RecordingEdits.speed(withMarkers(), 2, 0, 100, "s");
        assertEquals(50, s.durationTicks());
        assertEquals(25, s.actions().get(1).tick());
        assertEquals(xAt(withMarkers(), 50), xAt(s, 25), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> RecordingEdits.speed(withMarkers(), 0, 0, 100, "x"));
    }

    @Test
    void speedOfAPartMovesTheRest() {
        Recording s = RecordingEdits.speed(withMarkers(), 0.5, 0, 20, "s");
        assertEquals(120, s.durationTicks());
        assertEquals(20, s.actions().get(0).tick(), "marker at 10 is inside the slowed part");
        assertEquals(70, s.actions().get(1).tick());
    }

    @Test
    void shiftMovesOnlyMatchingActions() {
        Recording s = RecordingEdits.shiftActions(withMarkers(), 40, 60, 5, a -> a instanceof Action.Marker m && m.label().equals("b"), "s");
        assertEquals(55, s.actions().get(1).tick());
        assertEquals(10, s.actions().get(0).tick());
    }

    @Test
    void splitAndAppendRoundTrip() {
        Recording[] parts = RecordingEdits.split(withMarkers(), 40, "a", "b");
        assertEquals(40, parts[0].durationTicks());
        assertEquals(60, parts[1].durationTicks());
        Recording joined = RecordingEdits.append(parts[0], parts[1], 1, "j");
        assertEquals(101, joined.durationTicks());
        assertEquals(3, joined.actions().size());
        assertEquals(xAt(withMarkers(), 70), xAt(joined, 71), 1e-9);
    }

    @Test
    void replaceSwapsASection() {
        Recording insert = TestRecordings.walk("i", 10);
        Recording r = RecordingEdits.replace(withMarkers(), 20, 80, insert, "r");
        // 20 ticks, a 1 tick gap, 10 ticks of insert, a 1 tick gap, 20 ticks.
        assertEquals(52, r.durationTicks());
        assertEquals(2, r.actions().stream().filter(a -> a.action() instanceof Action.Marker).count());
        Recording atStart = RecordingEdits.replace(withMarkers(), 0, 50, insert, "r2");
        assertEquals(10 + 1 + 50, atStart.durationTicks());
    }

    @Test
    void undoRedo() {
        EditorSession session = new EditorSession(java.util.UUID.randomUUID(), withMarkers());
        session.apply("trim", r -> RecordingEdits.trim(r, 0, 50, "w"));
        assertEquals(50, session.working().durationTicks());
        assertTrue(session.dirty());
        assertEquals("trim", session.undo());
        assertEquals(100, session.working().durationTicks());
        assertEquals("trim", session.redo());
        assertEquals(50, session.working().durationTicks());
        assertNull(session.redo());
    }
}
