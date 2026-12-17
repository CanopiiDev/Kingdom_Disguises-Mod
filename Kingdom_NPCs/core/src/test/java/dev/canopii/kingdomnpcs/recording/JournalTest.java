package dev.canopii.kingdomnpcs.recording;

import dev.canopii.kingdomnpcs.TestRecordings;
import dev.canopii.kingdomnpcs.recording.codec.Journal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JournalTest {

    private static Journal.Chunk chunk(Recording full, int fromTick, int toTick) {
        FrameTrack frames = new FrameTrack();
        for (int i = 0; i < full.frames().size(); i++) {
            int t = full.frames().tick(i);
            if (t >= fromTick && t < toTick) {
                frames.addFrom(full.frames(), i, t, 0);
            }
        }
        List<Recording.TimedAction> actions = new ArrayList<>();
        for (Recording.TimedAction a : full.actions()) {
            if (a.tick() >= fromTick && a.tick() < toTick) {
                actions.add(a);
            }
        }
        return new Journal.Chunk(full.worlds(), frames, actions);
    }

    @Test
    void recoversWrittenChunksWithoutClose(@TempDir Path dir) throws IOException {
        Recording full = TestRecordings.full();
        Path file = dir.resolve("rec.journal");
        Journal journal = Journal.create(file, new Recording(full.name()).withMetaOf(full));
        journal.append(chunk(full, 0, 40));
        journal.append(chunk(full, 40, 80));
        // No close(): simulates a crash.

        Journal.Recovered recovered = Journal.recover(file);
        assertEquals(2, recovered.chunks());
        assertFalse(recovered.damagedTail());
        Recording rec = recovered.recording();
        assertEquals(80, rec.frames().size());
        assertEquals(79, rec.frames().lastTick());
        assertEquals(full.actions().stream().filter(a -> a.tick() < 80).count(), rec.actions().size());
        assertEquals("Alice", rec.authorName());
        journal.close();
    }

    @Test
    void ignoresATornLastChunk(@TempDir Path dir) throws IOException {
        Recording full = TestRecordings.full();
        Path file = dir.resolve("rec.journal");
        try (Journal journal = Journal.create(file, new Recording(full.name()).withMetaOf(full))) {
            journal.append(chunk(full, 0, 40));
            journal.append(chunk(full, 40, 80));
        }
        byte[] bytes = Files.readAllBytes(file);
        Files.write(file, java.util.Arrays.copyOf(bytes, bytes.length - 7)); // power cut mid-write

        Journal.Recovered recovered = Journal.recover(file);
        assertEquals(1, recovered.chunks());
        assertTrue(recovered.damagedTail());
        assertEquals(40, recovered.recording().frames().size());
    }
}
