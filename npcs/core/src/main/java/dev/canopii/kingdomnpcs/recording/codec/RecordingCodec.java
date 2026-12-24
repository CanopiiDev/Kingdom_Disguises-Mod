package dev.canopii.kingdomnpcs.recording.codec;

import dev.canopii.kingdomnpcs.npc.NpcSlot;
import dev.canopii.kingdomnpcs.recording.Action;
import dev.canopii.kingdomnpcs.recording.FrameTrack;
import dev.canopii.kingdomnpcs.recording.Recording;
import dev.canopii.kingdomnpcs.recording.Vec3i;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Binary recording format ({@code .knr}).
 *
 * <pre>
 * int    magic 'KNPR'
 * short  format version
 * int    uncompressed body length
 * int    CRC32 of the uncompressed body
 * int    compressed length, followed by the DEFLATE-compressed body:
 *          header (name, author, created, version, sample interval, notes, skin)
 *          worlds, initial equipment
 *          frames  (delta-encoded, positions in 1/32768 block, angles in 1/100 degree)
 *          actions (tick deltas + typed payloads)
 * </pre>
 *
 * Positions and angles are quantised at capture time ({@link Quant}), so a save/load round trip is
 * lossless.
 */
public final class RecordingCodec {

    public static final int MAGIC = 0x4B4E5052; // KNPR
    public static final short VERSION = 1;
    /** Refuse absurd sizes from corrupt files. */
    private static final int MAX_BODY = 512 * 1024 * 1024;

    private static final int M_POS = 1;
    private static final int M_ROT = 2;
    private static final int M_BODY = 4;
    private static final int M_FLAGS = 8;
    private static final int M_POSE = 16;
    private static final int M_HAND = 32;
    private static final int M_WORLD = 64;

    private RecordingCodec() {
    }

    // ------------------------------------------------------------------ whole files

    public static byte[] encode(Recording recording) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream(1024 + recording.frames().size() * 12);
        DataOutputStream out = new DataOutputStream(raw);
        writeHeader(out, recording);
        writeWorldsAndEquipment(out, recording.worlds(), recording.initialEquipment());
        writeFrames(out, recording.frames(), 0, recording.frames().size());
        writeActions(out, recording.actions(), 0, recording.actions().size());
        out.flush();
        return wrap(MAGIC, raw.toByteArray());
    }

    public static Recording decode(byte[] file) throws IOException {
        byte[] body = unwrap(MAGIC, file);
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
        Recording recording = readHeader(in);
        readWorldsAndEquipment(in, recording.worlds(), recording.initialEquipment());
        readFrames(in, recording.frames());
        readActions(in, recording.actions());
        return recording;
    }

    /** Compresses a body and prefixes magic, version, length and checksum. */
    static byte[] wrap(int magic, byte[] body) throws IOException {
        CRC32 crc = new CRC32();
        crc.update(body);
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        deflater.setInput(body);
        deflater.finish();
        ByteArrayOutputStream compressed = new ByteArrayOutputStream(Math.max(64, body.length / 3));
        byte[] buffer = new byte[16384];
        while (!deflater.finished()) {
            int n = deflater.deflate(buffer);
            compressed.write(buffer, 0, n);
        }
        deflater.end();
        ByteArrayOutputStream file = new ByteArrayOutputStream(compressed.size() + 18);
        DataOutputStream out = new DataOutputStream(file);
        out.writeInt(magic);
        out.writeShort(VERSION);
        out.writeInt(body.length);
        out.writeInt((int) crc.getValue());
        out.writeInt(compressed.size());
        compressed.writeTo(out);
        out.flush();
        return file.toByteArray();
    }

    static byte[] unwrap(int magic, byte[] file) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(file));
        if (in.readInt() != magic) {
            throw new IOException("Not a Kingdom NPCs file (bad magic)");
        }
        short version = in.readShort();
        if (version > VERSION || version < 1) {
            throw new IOException("Unsupported recording format version " + version);
        }
        int length = in.readInt();
        int expectedCrc = in.readInt();
        int compressedLength = in.readInt();
        if (length < 0 || length > MAX_BODY || compressedLength < 0 || compressedLength > file.length) {
            throw new IOException("Corrupt recording header");
        }
        byte[] compressed = in.readNBytes(compressedLength);
        if (compressed.length != compressedLength) {
            throw new EOFException("Truncated recording");
        }
        return inflate(compressed, length, expectedCrc);
    }

    static byte[] inflate(byte[] compressed, int length, int expectedCrc) throws IOException {
        Inflater inflater = new Inflater();
        inflater.setInput(compressed);
        byte[] body = new byte[length];
        try {
            int done = 0;
            while (done < length) {
                int n = inflater.inflate(body, done, length - done);
                if (n == 0 && (inflater.finished() || inflater.needsInput())) {
                    break;
                }
                done += n;
            }
            if (done != length) {
                throw new IOException("Corrupt recording body (length mismatch)");
            }
        } catch (DataFormatException e) {
            throw new IOException("Corrupt recording body", e);
        } finally {
            inflater.end();
        }
        CRC32 crc = new CRC32();
        crc.update(body);
        if ((int) crc.getValue() != expectedCrc) {
            throw new IOException("Recording checksum mismatch (file is damaged)");
        }
        return body;
    }

    // ------------------------------------------------------------------ header

    static void writeHeader(DataOutputStream out, Recording r) throws IOException {
        out.writeUTF(r.name());
        writeUuid(out, r.authorId());
        writeOptString(out, r.authorName());
        out.writeLong(r.createdAt());
        writeOptString(out, r.minecraftVersion());
        VarInts.write(out, r.sampleInterval());
        out.writeUTF(r.notes());
        writeOptString(out, r.skinValue());
        writeOptString(out, r.skinSignature());
    }

    static Recording readHeader(DataInputStream in) throws IOException {
        Recording r = new Recording(in.readUTF());
        UUID author = readUuid(in);
        String authorName = readOptString(in);
        r.author(author, authorName);
        r.createdAt(in.readLong());
        r.minecraftVersion(readOptString(in));
        r.sampleInterval(VarInts.read(in));
        r.notes(in.readUTF());
        String skin = readOptString(in);
        String signature = readOptString(in);
        r.skin(skin, signature);
        return r;
    }

    static void writeWorldsAndEquipment(DataOutputStream out, List<String> worlds, Map<NpcSlot, byte[]> equipment)
            throws IOException {
        VarInts.write(out, worlds.size());
        for (String world : worlds) {
            out.writeUTF(world);
        }
        VarInts.write(out, equipment.size());
        for (Map.Entry<NpcSlot, byte[]> entry : equipment.entrySet()) {
            out.writeByte(entry.getKey().ordinal());
            writeBytes(out, entry.getValue());
        }
    }

    static void readWorldsAndEquipment(DataInputStream in, List<String> worlds, EnumMap<NpcSlot, byte[]> equipment)
            throws IOException {
        int count = VarInts.read(in);
        worlds.clear();
        for (int i = 0; i < count; i++) {
            worlds.add(in.readUTF());
        }
        int slots = VarInts.read(in);
        for (int i = 0; i < slots; i++) {
            equipment.put(NpcSlot.byId(in.readUnsignedByte()), readBytes(in));
        }
    }

    // ------------------------------------------------------------------ frames

    /** Writes frames [from, to); the first frame of the block is encoded against a zero state. */
    public static void writeFrames(DataOutputStream out, FrameTrack f, int from, int to) throws IOException {
        VarInts.write(out, to - from);
        int prevTick = 0;
        long px = 0;
        long py = 0;
        long pz = 0;
        int pYaw = 0;
        int pPitch = 0;
        int pBody = 0;
        int pFlags = 0;
        int pPose = 0;
        int pHand = 0;
        int pWorld = 0;
        for (int i = from; i < to; i++) {
            boolean first = i == from;
            long qx = Quant.pos(f.x(i));
            long qy = Quant.pos(f.y(i));
            long qz = Quant.pos(f.z(i));
            int qYaw = Quant.angle(f.yaw(i));
            int qPitch = Quant.angle(f.pitch(i));
            int qBody = Quant.angle(f.bodyYaw(i));
            int mask = 0;
            if (first || qx != px || qy != py || qz != pz) {
                mask |= M_POS;
            }
            if (first || qYaw != pYaw || qPitch != pPitch) {
                mask |= M_ROT;
            }
            if (first || qBody != pBody) {
                mask |= M_BODY;
            }
            if (first || f.flags(i) != pFlags) {
                mask |= M_FLAGS;
            }
            if (first || f.pose(i) != pPose) {
                mask |= M_POSE;
            }
            if (first || f.hand(i) != pHand) {
                mask |= M_HAND;
            }
            if (first || f.world(i) != pWorld) {
                mask |= M_WORLD;
            }
            VarInts.write(out, first ? f.tick(i) : f.tick(i) - prevTick);
            out.writeByte(mask);
            if ((mask & M_POS) != 0) {
                VarInts.writeSignedLong(out, qx - px);
                VarInts.writeSignedLong(out, qy - py);
                VarInts.writeSignedLong(out, qz - pz);
            }
            if ((mask & M_ROT) != 0) {
                VarInts.writeSigned(out, qYaw - pYaw);
                VarInts.writeSigned(out, qPitch - pPitch);
            }
            if ((mask & M_BODY) != 0) {
                VarInts.writeSigned(out, qBody - pBody);
            }
            if ((mask & M_FLAGS) != 0) {
                VarInts.write(out, f.flags(i) & 0xFFFF);
            }
            if ((mask & M_POSE) != 0) {
                out.writeByte(f.pose(i));
            }
            if ((mask & M_HAND) != 0) {
                out.writeByte(f.hand(i));
            }
            if ((mask & M_WORLD) != 0) {
                out.writeByte(f.world(i));
            }
            prevTick = f.tick(i);
            px = qx;
            py = qy;
            pz = qz;
            pYaw = qYaw;
            pPitch = qPitch;
            pBody = qBody;
            pFlags = f.flags(i);
            pPose = f.pose(i);
            pHand = f.hand(i);
            pWorld = f.world(i);
        }
    }

    public static void readFrames(DataInputStream in, FrameTrack f) throws IOException {
        int count = VarInts.read(in);
        int tick = 0;
        long qx = 0;
        long qy = 0;
        long qz = 0;
        int qYaw = 0;
        int qPitch = 0;
        int qBody = 0;
        int flags = 0;
        int pose = 0;
        int hand = 0;
        int world = 0;
        for (int i = 0; i < count; i++) {
            int delta = VarInts.read(in);
            tick = i == 0 ? delta : tick + delta;
            int mask = in.readUnsignedByte();
            if ((mask & M_POS) != 0) {
                qx += VarInts.readSignedLong(in);
                qy += VarInts.readSignedLong(in);
                qz += VarInts.readSignedLong(in);
            }
            if ((mask & M_ROT) != 0) {
                qYaw += VarInts.readSigned(in);
                qPitch += VarInts.readSigned(in);
            }
            if ((mask & M_BODY) != 0) {
                qBody += VarInts.readSigned(in);
            }
            if ((mask & M_FLAGS) != 0) {
                flags = VarInts.read(in);
            }
            if ((mask & M_POSE) != 0) {
                pose = in.readByte();
            }
            if ((mask & M_HAND) != 0) {
                hand = in.readByte();
            }
            if ((mask & M_WORLD) != 0) {
                world = in.readByte();
            }
            if (f.size() > 0 && tick <= f.lastTick()) {
                // Journal chunks never overlap, but tolerate a duplicated frame after a crash.
                continue;
            }
            f.add(tick, Quant.pos(qx), Quant.pos(qy), Quant.pos(qz), Quant.angle(qYaw), Quant.angle(qPitch),
                    Quant.angle(qBody), flags, pose, hand, world);
        }
    }

    // ------------------------------------------------------------------ actions

    public static void writeActions(DataOutputStream out, List<Recording.TimedAction> actions, int from, int to)
            throws IOException {
        VarInts.write(out, to - from);
        int prev = 0;
        for (int i = from; i < to; i++) {
            Recording.TimedAction timed = actions.get(i);
            VarInts.write(out, i == from ? timed.tick() : timed.tick() - prev);
            prev = timed.tick();
            writeAction(out, timed.action());
        }
    }

    public static void readActions(DataInputStream in, List<Recording.TimedAction> into) throws IOException {
        int count = VarInts.read(in);
        int tick = 0;
        for (int i = 0; i < count; i++) {
            int delta = VarInts.read(in);
            tick = i == 0 ? delta : tick + delta;
            into.add(new Recording.TimedAction(tick, readAction(in)));
        }
    }

    static void writeAction(DataOutputStream out, Action action) throws IOException {
        out.writeByte(action.typeId());
        switch (action) {
            case Action.Swing a -> out.writeBoolean(a.offHand());
            case Action.Equip a -> {
                out.writeByte(a.slot().ordinal());
                writeBytes(out, a.item());
            }
            case Action.BlockPlace a -> {
                writePos(out, a.pos());
                out.writeUTF(a.data());
                out.writeUTF(a.previous());
                out.writeBoolean(a.offHand());
            }
            case Action.BlockBreak a -> {
                writePos(out, a.pos());
                out.writeUTF(a.previous());
                writeBytes(out, a.tool());
            }
            case Action.BlockProgress a -> {
                writePos(out, a.pos());
                out.writeByte(a.stage());
            }
            case Action.BlockChange a -> {
                writePos(out, a.pos());
                out.writeUTF(a.from());
                out.writeUTF(a.to());
            }
            case Action.Interact a -> {
                writePos(out, a.pos());
                out.writeUTF(a.block());
                out.writeBoolean(a.offHand());
            }
            case Action.ContainerOpen a -> writePos(out, a.pos());
            case Action.ContainerClose a -> writePos(out, a.pos());
            case Action.ContainerSlot a -> {
                writePos(out, a.pos());
                VarInts.write(out, a.slot());
                writeBytes(out, a.before());
                writeBytes(out, a.after());
            }
            case Action.ItemDrop a -> {
                writeUuid(out, a.dropId());
                writeBytes(out, a.item());
                out.writeDouble(a.x());
                out.writeDouble(a.y());
                out.writeDouble(a.z());
                out.writeDouble(a.vx());
                out.writeDouble(a.vy());
                out.writeDouble(a.vz());
                VarInts.write(out, a.pickupDelay());
            }
            case Action.ItemPickup a -> {
                writeUuid(out, a.dropId());
                writeBytes(out, a.item());
                VarInts.write(out, a.amount());
            }
            case Action.Projectile a -> {
                out.writeUTF(a.entityType());
                writeBytes(out, a.item());
                out.writeDouble(a.x());
                out.writeDouble(a.y());
                out.writeDouble(a.z());
                out.writeDouble(a.vx());
                out.writeDouble(a.vy());
                out.writeDouble(a.vz());
                out.writeBoolean(a.critical());
            }
            case Action.Attack a -> {
                writeUuid(out, a.target());
                out.writeUTF(a.entityType());
                out.writeDouble(a.damage());
                out.writeBoolean(a.critical());
            }
            case Action.Damage a -> {
                out.writeUTF(a.cause());
                out.writeDouble(a.amount());
            }
            case Action.Death a -> {
            }
            case Action.BedEnter a -> writePos(out, a.pos());
            case Action.BedLeave a -> {
            }
            case Action.Consume a -> writeBytes(out, a.item());
            case Action.Sound a -> {
                out.writeUTF(a.key());
                out.writeFloat(a.volume());
                out.writeFloat(a.pitch());
                out.writeBoolean(a.at() != null);
                if (a.at() != null) {
                    writePos(out, a.at());
                }
            }
            case Action.Marker a -> out.writeUTF(a.label());
            case Action.TntPrime a -> {
                out.writeDouble(a.x());
                out.writeDouble(a.y());
                out.writeDouble(a.z());
                out.writeDouble(a.vx());
                out.writeDouble(a.vy());
                out.writeDouble(a.vz());
                VarInts.write(out, a.fuse());
                out.writeFloat(a.power());
            }
        }
    }

    static Action readAction(DataInputStream in) throws IOException {
        int type = in.readUnsignedByte();
        return switch (type) {
            case 1 -> new Action.Swing(in.readBoolean());
            case 2 -> new Action.Equip(NpcSlot.byId(in.readUnsignedByte()), readBytes(in));
            case 3 -> new Action.BlockPlace(readPos(in), in.readUTF(), in.readUTF(), in.readBoolean());
            case 4 -> new Action.BlockBreak(readPos(in), in.readUTF(), readBytes(in));
            case 5 -> new Action.BlockProgress(readPos(in), in.readByte());
            case 6 -> new Action.BlockChange(readPos(in), in.readUTF(), in.readUTF());
            case 7 -> new Action.Interact(readPos(in), in.readUTF(), in.readBoolean());
            case 8 -> new Action.ContainerOpen(readPos(in));
            case 9 -> new Action.ContainerClose(readPos(in));
            case 10 -> new Action.ContainerSlot(readPos(in), VarInts.read(in), readBytes(in), readBytes(in));
            case 11 -> new Action.ItemDrop(readUuid(in), readBytes(in), in.readDouble(), in.readDouble(),
                    in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble(), VarInts.read(in));
            case 12 -> new Action.ItemPickup(readUuid(in), readBytes(in), VarInts.read(in));
            case 13 -> new Action.Projectile(in.readUTF(), readBytes(in), in.readDouble(), in.readDouble(),
                    in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble(), in.readBoolean());
            case 14 -> new Action.Attack(readUuid(in), in.readUTF(), in.readDouble(), in.readBoolean());
            case 15 -> new Action.Damage(in.readUTF(), in.readDouble());
            case 16 -> new Action.Death();
            case 17 -> new Action.BedEnter(readPos(in));
            case 18 -> new Action.BedLeave();
            case 19 -> new Action.Consume(readBytes(in));
            case 20 -> {
                String key = in.readUTF();
                float volume = in.readFloat();
                float pitch = in.readFloat();
                Vec3i at = in.readBoolean() ? readPos(in) : null;
                yield new Action.Sound(key, volume, pitch, at);
            }
            case 21 -> new Action.Marker(in.readUTF());
            case 22 -> new Action.TntPrime(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble(),
                    in.readDouble(), in.readDouble(), VarInts.read(in), in.readFloat());
            default -> throw new IOException("Unknown action type " + type);
        };
    }

    // ------------------------------------------------------------------ primitives

    static void writePos(DataOutputStream out, Vec3i pos) throws IOException {
        VarInts.writeSigned(out, pos.x());
        VarInts.writeSigned(out, pos.y());
        VarInts.writeSigned(out, pos.z());
    }

    static Vec3i readPos(DataInputStream in) throws IOException {
        return new Vec3i(VarInts.readSigned(in), VarInts.readSigned(in), VarInts.readSigned(in));
    }

    static void writeBytes(DataOutputStream out, byte[] bytes) throws IOException {
        byte[] value = bytes == null ? new byte[0] : bytes;
        VarInts.write(out, value.length);
        out.write(value);
    }

    static byte[] readBytes(DataInputStream in) throws IOException {
        int length = VarInts.read(in);
        if (length < 0 || length > 16 * 1024 * 1024) {
            throw new IOException("Corrupt byte array length " + length);
        }
        return in.readNBytes(length);
    }

    static void writeUuid(DataOutputStream out, UUID uuid) throws IOException {
        out.writeBoolean(uuid != null);
        if (uuid != null) {
            out.writeLong(uuid.getMostSignificantBits());
            out.writeLong(uuid.getLeastSignificantBits());
        }
    }

    static UUID readUuid(DataInputStream in) throws IOException {
        return in.readBoolean() ? new UUID(in.readLong(), in.readLong()) : null;
    }

    static void writeOptString(DataOutputStream out, String value) throws IOException {
        out.writeBoolean(value != null);
        if (value != null) {
            byte[] utf = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            VarInts.write(out, utf.length);
            out.write(utf);
        }
    }

    static String readOptString(DataInputStream in) throws IOException {
        if (!in.readBoolean()) {
            return null;
        }
        int length = VarInts.read(in);
        if (length < 0 || length > 1024 * 1024) {
            throw new IOException("Corrupt string length " + length);
        }
        return new String(in.readNBytes(length), java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Convenience for tests and the journal. */
    static List<Recording.TimedAction> newActionList() {
        return new ArrayList<>();
    }
}
