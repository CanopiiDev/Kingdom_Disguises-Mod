package dev.canopii.kingdomnpcs.recording.codec;

import dev.canopii.kingdomnpcs.recording.FrameTrack;
import dev.canopii.kingdomnpcs.recording.Recording;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

/**
 * Append-only crash-recovery journal ({@code .knj}) written while a recording is in progress.
 *
 * <p>The file starts with a header block; every flush appends a self-contained, checksummed chunk with
 * the frames and actions captured since the previous flush. After a crash, {@link #recover} reads
 * every intact chunk and stops at the first truncated or damaged one, so at most one flush interval
 * of motion is lost.</p>
 *
 * <p>Not thread-safe: all calls must come from the single storage thread.</p>
 */
public final class Journal implements Closeable {

    public static final int MAGIC = 0x4B4E504A; // KNPJ

    private final FileChannel channel;

    private Journal(FileChannel channel) {
        this.channel = channel;
    }

    /** Creates (truncating) a journal and writes its header. */
    public static Journal create(Path file, Recording header) throws IOException {
        Files.createDirectories(file.getParent());
        FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING);
        Journal journal = new Journal(channel);
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(raw);
        out.writeInt(MAGIC);
        out.writeShort(RecordingCodec.VERSION);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream bodyOut = new DataOutputStream(body);
        RecordingCodec.writeHeader(bodyOut, header);
        RecordingCodec.writeWorldsAndEquipment(bodyOut, header.worlds(), header.initialEquipment());
        bodyOut.flush();
        writeBlock(out, body.toByteArray());
        out.flush();
        journal.write(raw.toByteArray());
        return journal;
    }

    /** Appends a chunk and forces it to disk. */
    public void append(Chunk chunk) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream(256 + chunk.frames().size() * 12);
        DataOutputStream out = new DataOutputStream(body);
        VarInts.write(out, chunk.worlds().size());
        for (String world : chunk.worlds()) {
            out.writeUTF(world);
        }
        RecordingCodec.writeFrames(out, chunk.frames(), 0, chunk.frames().size());
        RecordingCodec.writeActions(out, chunk.actions(), 0, chunk.actions().size());
        out.flush();
        ByteArrayOutputStream raw = new ByteArrayOutputStream(body.size() + 16);
        DataOutputStream rawOut = new DataOutputStream(raw);
        writeBlock(rawOut, body.toByteArray());
        rawOut.flush();
        write(raw.toByteArray());
    }

    private void write(byte[] bytes) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
        channel.force(false);
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }

    /** Block: int compressedLength, int rawLength, int crc, deflated bytes. */
    private static void writeBlock(DataOutputStream out, byte[] body) throws IOException {
        byte[] wrapped = RecordingCodec.wrap(MAGIC, body);
        // wrap() = magic(4) version(2) rawLength(4) crc(4) compressedLength(4) data
        out.writeInt(wrapped.length);
        out.write(wrapped);
    }

    private static byte[] readBlock(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length <= 0 || length > 256 * 1024 * 1024) {
            throw new IOException("Corrupt journal block length");
        }
        byte[] wrapped = in.readNBytes(length);
        if (wrapped.length != length) {
            throw new EOFException("Truncated journal block");
        }
        return RecordingCodec.unwrap(MAGIC, wrapped);
    }

    /**
     * Rebuilds a recording from a journal. Damaged trailing data is ignored.
     *
     * @throws IOException if not even the header can be read
     */
    public static Recovered recover(Path file) throws IOException {
        byte[] all = Files.readAllBytes(file);
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(all));
        if (in.readInt() != MAGIC) {
            throw new IOException("Not a journal file");
        }
        in.readShort();
        byte[] headerBody = readBlock(in);
        DataInputStream header = new DataInputStream(new ByteArrayInputStream(headerBody));
        Recording recording = RecordingCodec.readHeader(header);
        RecordingCodec.readWorldsAndEquipment(header, recording.worlds(),
                (EnumMap<dev.canopii.kingdomnpcs.npc.NpcSlot, byte[]>) recording.initialEquipment());
        int chunks = 0;
        boolean damaged = false;
        while (in.available() > 0) {
            try {
                byte[] body = readBlock(in);
                DataInputStream chunk = new DataInputStream(new ByteArrayInputStream(body));
                int worldCount = VarInts.read(chunk);
                List<String> worlds = new ArrayList<>();
                for (int i = 0; i < worldCount; i++) {
                    worlds.add(chunk.readUTF());
                }
                FrameTrack frames = new FrameTrack();
                RecordingCodec.readFrames(chunk, frames);
                List<Recording.TimedAction> actions = new ArrayList<>();
                RecordingCodec.readActions(chunk, actions);
                recording.worlds().clear();
                recording.worlds().addAll(worlds);
                for (int i = 0; i < frames.size(); i++) {
                    if (recording.frames().size() == 0 || frames.tick(i) > recording.frames().lastTick()) {
                        recording.frames().addFrom(frames, i, frames.tick(i), 0);
                    }
                }
                recording.actions().addAll(actions);
                chunks++;
            } catch (IOException e) {
                damaged = true;
                break;
            }
        }
        recording.sortActions();
        return new Recovered(recording, chunks, damaged);
    }

    /** Data captured between two flushes. {@code worlds} is the full world table at flush time. */
    public record Chunk(List<String> worlds, FrameTrack frames, List<Recording.TimedAction> actions) {
    }

    public record Recovered(Recording recording, int chunks, boolean damagedTail) {
    }
}
