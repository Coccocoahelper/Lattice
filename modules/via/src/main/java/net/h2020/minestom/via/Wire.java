package net.h2020.minestom.via;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** Small byte reader/writer and length-prefixed framing shared by the 1.8 and modern sides. */
final class Wire {

    private Wire() { }

    static final class Reader {
        private final byte[] data;
        private int pos;
        private final int end;

        Reader(byte[] data) {
            this(data, 0, data.length);
        }

        Reader(byte[] data, int pos, int len) {
            this.data = data;
            this.pos = pos;
            this.end = pos + len;
        }

        int position() {
            return pos;
        }

        int remaining() {
            return end - pos;
        }

        boolean hasRemaining() {
            return pos < end;
        }

        int readUnsignedByte() {
            if (pos >= end) throw new IndexOutOfBoundsException("eof");
            return data[pos++] & 0xFF;
        }

        byte readByte() {
            return (byte) readUnsignedByte();
        }

        /** The next byte, left in place; 0 at the end. */
        byte peek() {
            return pos < end ? data[pos] : 0;
        }

        /** An uncompressed NBT compound, which carries no length of its own. */
        net.kyori.adventure.nbt.CompoundBinaryTag readTag() {
            var in = new java.io.ByteArrayInputStream(data, pos, end - pos);
            try {
                return net.kyori.adventure.nbt.BinaryTagIO.reader().read((java.io.DataInput) new java.io.DataInputStream(in));
            } catch (IOException e) {
                return null;
            } finally {
                pos = end - in.available();
            }
        }

        boolean readBoolean() {
            return readUnsignedByte() != 0;
        }

        short readShort() {
            int a = readUnsignedByte();
            int b = readUnsignedByte();
            return (short) ((a << 8) | b);
        }

        int readUnsignedShort() {
            return readShort() & 0xFFFF;
        }

        int readInt() {
            int v = 0;
            for (int i = 0; i < 4; i++) v = (v << 8) | readUnsignedByte();
            return v;
        }

        long readLong() {
            long v = 0;
            for (int i = 0; i < 8; i++) v = (v << 8) | readUnsignedByte();
            return v;
        }

        float readFloat() {
            return Float.intBitsToFloat(readInt());
        }

        double readDouble() {
            return Double.longBitsToDouble(readLong());
        }

        int readVarInt() {
            int result = 0;
            int shift = 0;
            while (true) {
                int b = readUnsignedByte();
                result |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) return result;
                shift += 7;
                if (shift > 35) throw new IllegalArgumentException("VarInt too long");
            }
        }

        long readVarLong() {
            long result = 0;
            int shift = 0;
            while (true) {
                int b = readUnsignedByte();
                result |= (long) (b & 0x7F) << shift;
                if ((b & 0x80) == 0) return result;
                shift += 7;
                if (shift > 70) throw new IllegalArgumentException("VarLong too long");
            }
        }

        String readString() {
            int len = readVarInt();
            if (len < 0 || len > 4 * 1024 * 1024) throw new IllegalArgumentException("bad string length " + len);
            if (pos + len > end) throw new IndexOutOfBoundsException("eof in string");
            String s = new String(data, pos, len, StandardCharsets.UTF_8);
            pos += len;
            return s;
        }

        byte[] readBytes(int n) {
            if (n < 0 || pos + n > end) throw new IndexOutOfBoundsException("eof in bytes");
            byte[] out = new byte[n];
            System.arraycopy(data, pos, out, 0, n);
            pos += n;
            return out;
        }

        byte[] readRemaining() {
            return readBytes(remaining());
        }

        int readUnsignedShortLE() {
            int a = readUnsignedByte();
            int b = readUnsignedByte();
            return a | (b << 8);
        }

        long readPosition() {
            return readLong();
        }

        java.util.UUID readUuid() {
            return new java.util.UUID(readLong(), readLong());
        }
    }

    static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        int size() {
            return out.size();
        }

        byte[] toByteArray() {
            return out.toByteArray();
        }

        Writer writeByte(int v) {
            out.write(v & 0xFF);
            return this;
        }

        Writer writeBoolean(boolean v) {
            out.write(v ? 1 : 0);
            return this;
        }

        Writer writeShort(int v) {
            out.write((v >> 8) & 0xFF);
            out.write(v & 0xFF);
            return this;
        }

        Writer writeInt(int v) {
            out.write((v >> 24) & 0xFF);
            out.write((v >> 16) & 0xFF);
            out.write((v >> 8) & 0xFF);
            out.write(v & 0xFF);
            return this;
        }

        Writer writeLong(long v) {
            for (int i = 7; i >= 0; i--) out.write((int) ((v >>> (i * 8)) & 0xFF));
            return this;
        }

        Writer writeFloat(float v) {
            return writeInt(Float.floatToIntBits(v));
        }

        Writer writeDouble(double v) {
            return writeLong(Double.doubleToLongBits(v));
        }

        Writer writeVarInt(int value) {
            int v = value;
            while ((v & ~0x7F) != 0) {
                out.write((v & 0x7F) | 0x80);
                v >>>= 7;
            }
            out.write(v & 0x7F);
            return this;
        }

        Writer writeVarLong(long value) {
            long v = value;
            while ((v & ~0x7FL) != 0) {
                out.write((int) ((v & 0x7F) | 0x80));
                v >>>= 7;
            }
            out.write((int) (v & 0x7F));
            return this;
        }

        Writer writeString(String s) {
            byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
            writeVarInt(bytes.length);
            out.write(bytes, 0, bytes.length);
            return this;
        }

        Writer writeBytes(byte[] bytes) {
            out.write(bytes, 0, bytes.length);
            return this;
        }

        Writer writeUuid(java.util.UUID uuid) {
            writeLong(uuid.getMostSignificantBits());
            writeLong(uuid.getLeastSignificantBits());
            return this;
        }

        /** Protocol 1.8 fixed-point position: three big-endian ints in 1/32 block units. */
        Writer writeFixedPosition(double x, double y, double z) {
            writeInt((int) Math.floor(x * 32.0));
            writeInt((int) Math.floor(y * 32.0));
            writeInt((int) Math.floor(z * 32.0));
            return this;
        }

        Writer writePosition(int x, int y, int z) {
            writeLong(packPosition(x, y, z));
            return this;
        }

        /** An uncompressed tag with an empty root name, as 1.8 has it everywhere. */
        Writer writeTag(net.kyori.adventure.nbt.CompoundBinaryTag tag) throws IOException {
            net.kyori.adventure.nbt.BinaryTagIO.writer().write(tag, (java.io.OutputStream) out);
            return this;
        }

        Writer writePosition(long packed) {
            writeLong(packed);
            return this;
        }
    }

    static int unpackX(long val) {
        return (int) (val >> 38);
    }

    static int unpackY(long val) {
        return (int) (val << 26 >> 52);
    }

    static int unpackZ(long val) {
        return (int) (val << 38 >> 38);
    }

    /** A block position as 1.8 packs it: x, y, z from the top. Today's order is x, z, y. */
    static long packPosition(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (y & 0xFFF) << 26) | (long) (z & 0x3FFFFFF);
    }

    static int readVarInt(InputStream in) throws IOException {
        int result = 0;
        int shift = 0;
        while (true) {
            int b = in.read();
            if (b < 0) throw new EOFException("eof in VarInt");
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return result;
            shift += 7;
            if (shift > 35) throw new IOException("VarInt too long");
        }
    }

    static void writeVarInt(OutputStream out, int value) throws IOException {
        int v = value;
        while ((v & ~0x7F) != 0) {
            out.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.write(v & 0x7F);
    }

    static byte[] readFrame(InputStream in, int compressionThreshold) throws IOException {
        return readFrame(in, () -> compressionThreshold, SERVER_MAX);
    }

    /** The most one packet may hold, packed or unpacked: what the server sends, a client in a game, one that logs in. */
    static final int SERVER_MAX = 8 * 1024 * 1024, CLIENT_MAX = 2 * 1024 * 1024, LOGIN_MAX = 32 * 1024;

    static byte[] readFrame(InputStream in, java.util.function.IntSupplier threshold, int max) throws IOException {
        int length = readVarInt(in);
        if (length < 0 || length > max) throw new IOException("bad frame length " + length);
        byte[] frame = in.readNBytes(length);
        if (frame.length != length) throw new EOFException("eof in frame");
        int compressionThreshold = threshold.getAsInt();
        if (compressionThreshold < 0) return frame;
        Reader r = new Reader(frame);
        int dataLength = r.readVarInt();
        if (dataLength == 0) {
            return r.readRemaining();
        }
        if (dataLength < 0 || dataLength > max) throw new IOException("bad unpacked length " + dataLength);
        byte[] compressed = r.readRemaining();
        Inflater inflater = new Inflater();
        inflater.setInput(compressed);
        byte[] out = new byte[dataLength];
        try {
            int n = inflater.inflate(out);
            if (n != dataLength) throw new IOException("inflate " + n + " != " + dataLength);
        } catch (DataFormatException e) {
            throw new IOException("inflate failed", e);
        } finally {
            inflater.end();
        }
        return out;
    }

    static void writeFrame(OutputStream out, byte[] payload, int compressionThreshold) throws IOException {
        if (compressionThreshold < 0) {
            writeRawFrame(out, payload);
            return;
        }
        Writer frame = new Writer();
        if (payload.length >= compressionThreshold) {
            byte[] compressed = deflate(payload);
            frame.writeVarInt(payload.length);
            frame.writeBytes(compressed);
        } else {
            frame.writeVarInt(0);
            frame.writeBytes(payload);
        }
        byte[] bytes = frame.toByteArray();
        writeVarInt(out, bytes.length);
        out.write(bytes);
    }

    static void writeRawFrame(OutputStream out, byte[] payload) throws IOException {
        writeVarInt(out, payload.length);
        out.write(payload);
    }

    private static byte[] deflate(byte[] data) {
        Deflater deflater = new Deflater();
        deflater.setInput(data);
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(32, data.length / 4));
        byte[] buf = new byte[512];
        while (!deflater.finished()) {
            int n = deflater.deflate(buf);
            out.write(buf, 0, n);
        }
        deflater.end();
        return out.toByteArray();
    }
}
