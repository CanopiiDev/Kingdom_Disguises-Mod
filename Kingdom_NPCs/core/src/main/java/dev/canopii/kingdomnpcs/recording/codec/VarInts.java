package dev.canopii.kingdomnpcs.recording.codec;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/** LEB128 variable-length integers with zig-zag encoding for signed values. */
public final class VarInts {

    private VarInts() {
    }

    public static void write(DataOutput out, int value) throws IOException {
        while ((value & ~0x7F) != 0) {
            out.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.writeByte(value);
    }

    public static int read(DataInput in) throws IOException {
        int result = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int b = in.readUnsignedByte();
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return result;
            }
        }
        throw new IOException("VarInt too long");
    }

    public static void writeLong(DataOutput out, long value) throws IOException {
        while ((value & ~0x7FL) != 0) {
            out.writeByte((int) (value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.writeByte((int) value);
    }

    public static long readLong(DataInput in) throws IOException {
        long result = 0;
        for (int shift = 0; shift < 70; shift += 7) {
            int b = in.readUnsignedByte();
            result |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return result;
            }
        }
        throw new IOException("VarLong too long");
    }

    public static void writeSigned(DataOutput out, int value) throws IOException {
        write(out, (value << 1) ^ (value >> 31));
    }

    public static int readSigned(DataInput in) throws IOException {
        int raw = read(in);
        return (raw >>> 1) ^ -(raw & 1);
    }

    public static void writeSignedLong(DataOutput out, long value) throws IOException {
        writeLong(out, (value << 1) ^ (value >> 63));
    }

    public static long readSignedLong(DataInput in) throws IOException {
        long raw = readLong(in);
        return (raw >>> 1) ^ -(raw & 1);
    }
}
