package net.h2020.minestom.via;

import net.minestom.server.MinecraftServer;
import net.minestom.server.network.ConnectionState;
import net.minestom.server.network.NetworkBuffer;
import net.minestom.server.network.packet.PacketVanilla;
import net.minestom.server.network.packet.PacketWriting;
import net.minestom.server.network.packet.client.ClientPacket;
import net.minestom.server.network.packet.server.ServerPacket;
import net.minestom.server.registry.Registries;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Minimal client connection to the Lattice backend speaking the modern protocol (779).
 *
 * <p>Modern packets are decoded and encoded with Minestom's own packet registries and serializers;
 * translation to/from protocol 47 lives in the legacy/play translators.
 */
final class ModernConnection implements AutoCloseable {

    private final Socket socket = new Socket();
    private InputStream in;
    private OutputStream out;
    private Registries registries;
    private volatile int compressionThreshold = -1;
    private volatile int readCompressionThreshold = -1;
    private volatile boolean closed;
    private int origin;

    void connect(String host, int port, int timeoutMs, java.net.SocketAddress client) throws IOException {
        socket.bind(null);
        origin = socket.getLocalPort();
        net.h2020.minestom.Origins.put(origin, client);
        socket.connect(new InetSocketAddress(host, port), timeoutMs);
        socket.setTcpNoDelay(true);
        in = socket.getInputStream();
        out = socket.getOutputStream();
        registries = MinecraftServer.getRegistries();
        if (registries == null) registries = Registries.vanilla();
    }

    Registries registries() {
        return registries;
    }

    void setCompressionThreshold(int threshold) {
        this.compressionThreshold = threshold;
    }

    void setReadCompressionThreshold(int threshold) {
        this.readCompressionThreshold = threshold;
    }

    int compressionThreshold() {
        return compressionThreshold;
    }

    byte[] readFrame() throws IOException {
        return Wire.readFrame(in, () -> readCompressionThreshold, Wire.SERVER_MAX);
    }

    /** Parses a serverbound-facing packet payload (server -> proxy) into a Minestom server packet. */
    ServerPacket parseServer(ConnectionState state, byte[] payload) {
        Wire.Reader r = new Wire.Reader(payload);
        int id = r.readVarInt();
        int offset = r.position();
        NetworkBuffer buffer = NetworkBuffer.wrap(payload, offset, payload.length, registries);
        return PacketVanilla.SERVER_PACKET_PARSER.parse(state, id, buffer);
    }

    void writeClient(ConnectionState state, ClientPacket packet) throws IOException {
        // Minestom 26.4.1 applies compression framing only outside the LOGIN state.
        int threshold = state != ConnectionState.LOGIN && compressionThreshold > 0 ? compressionThreshold : -1;
        byte[] framed = NetworkBuffer.makeArray(buffer ->
                PacketWriting.writeFramedPacket(buffer, state, packet, threshold), registries);
        if (Boolean.getBoolean("lattice.via.debug")) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(framed.length, 48); i++) sb.append(String.format("%02x ", framed[i] & 0xFF));
            System.out.println("[lattice] via: -> " + state + " " + packet.getClass().getSimpleName()
                    + " bytes=" + framed.length + " [" + sb + "]");
        }
        synchronized (this) {
            out.write(framed);
            out.flush();
        }
    }

    void writeRawFrame(byte[] payload) throws IOException {
        synchronized (this) {
            Wire.writeRawFrame(out, payload);
            out.flush();
        }
    }

    void flush() throws IOException {
        synchronized (this) {
            out.flush();
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        net.h2020.minestom.Origins.remove(origin);
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    boolean isClosed() {
        return closed || socket.isClosed();
    }
}
