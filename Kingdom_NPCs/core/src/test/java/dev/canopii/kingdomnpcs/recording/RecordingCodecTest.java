package dev.canopii.kingdomnpcs.recording;

import dev.canopii.kingdomnpcs.TestRecordings;
import dev.canopii.kingdomnpcs.npc.NpcSlot;
import dev.canopii.kingdomnpcs.recording.codec.RecordingCodec;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class RecordingCodecTest {

    @Test
    void roundTripKeepsEverything() throws IOException {
        Recording rec = TestRecordings.full();
        Recording back = RecordingCodec.decode(RecordingCodec.encode(rec));

        assertEquals(rec.name(), back.name());
        assertEquals(rec.worlds(), back.worlds());
        assertEquals(rec.authorId(), back.authorId());
        assertEquals("Alice", back.authorName());
        assertEquals("1.21.4", back.minecraftVersion());
        assertEquals("notes", back.notes());
        assertEquals("value", back.skinValue());
        assertEquals("signature", back.skinSignature());
        assertArrayEquals(new byte[]{1, 2, 3}, back.initialEquipment().get(NpcSlot.MAIN_HAND));
        assertEquals(rec.durationTicks(), back.durationTicks());

        FrameTrack a = rec.frames();
        FrameTrack b = back.frames();
        assertEquals(a.size(), b.size());
        for (int i = 0; i < a.size(); i++) {
            assertEquals(a.tick(i), b.tick(i));
            assertEquals(a.x(i), b.x(i), 1 / 32768.0, "x at " + i);
            assertEquals(a.y(i), b.y(i), 1 / 32768.0);
            assertEquals(a.z(i), b.z(i), 1 / 32768.0);
            assertEquals(a.yaw(i), b.yaw(i), 0.01f);
            assertEquals(a.pitch(i), b.pitch(i), 0.01f);
            assertEquals(a.flags(i), b.flags(i));
        }
        assertTrue(FrameFlags.has(b.flags(50), FrameFlags.CUT));

        assertEquals(rec.actions().size(), back.actions().size());
        for (int i = 0; i < rec.actions().size(); i++) {
            Recording.TimedAction x = rec.actions().get(i);
            Recording.TimedAction y = back.actions().get(i);
            assertEquals(x.tick(), y.tick());
            assertTrue(TestRecordings.sameAction(x.action(), y.action()), "action " + x.action() + " vs " + y.action());
        }
    }

    @Test
    void storageIsCompact() throws IOException {
        // A minute at full precision (one frame per tick) of steady walking.
        Recording rec = TestRecordings.walk("minute", 1200);
        int size = RecordingCodec.encode(rec).length;
        assertTrue(size < 1200 * 6, "1200 frames took " + size + " bytes");
    }

    @Test
    void corruptFilesAreRejected() throws IOException {
        byte[] file = RecordingCodec.encode(TestRecordings.walk("x", 40));
        byte[] damaged = Arrays.copyOf(file, file.length);
        damaged[damaged.length - 3] ^= 0x55;
        assertThrows(IOException.class, () -> RecordingCodec.decode(damaged));
        assertThrows(IOException.class, () -> RecordingCodec.decode(Arrays.copyOf(file, file.length / 2)));
        assertThrows(IOException.class, () -> RecordingCodec.decode(new byte[]{1, 2, 3, 4, 5, 6}));
    }
}
