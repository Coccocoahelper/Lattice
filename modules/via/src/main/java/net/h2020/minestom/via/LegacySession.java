package net.h2020.minestom.via;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Point;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.network.ConnectionState;
import net.minestom.server.network.packet.client.ClientPacket;
import net.minestom.server.network.packet.client.common.ClientKeepAlivePacket;
import net.minestom.server.network.packet.client.common.ClientPongPacket;
import net.minestom.server.network.packet.client.configuration.ClientFinishConfigurationPacket;
import net.minestom.server.network.packet.client.configuration.ClientSelectKnownPacksPacket;
import net.minestom.server.network.packet.client.handshake.ClientHandshakePacket;
import net.minestom.server.network.packet.client.login.ClientLoginAcknowledgedPacket;
import net.minestom.server.network.packet.client.login.ClientLoginPluginResponsePacket;
import net.minestom.server.network.packet.client.login.ClientLoginStartPacket;
import net.minestom.server.network.packet.client.login.ClientOptionsAppliedPacket;
import net.minestom.server.network.packet.server.ServerPacket;
import net.minestom.server.network.packet.server.common.DisconnectPacket;
import net.minestom.server.network.packet.server.common.KeepAlivePacket;
import net.minestom.server.network.packet.server.common.PingPacket;
import net.minestom.server.network.packet.server.common.PluginMessagePacket;
import net.minestom.server.network.packet.server.configuration.FinishConfigurationPacket;
import net.minestom.server.network.packet.server.configuration.SelectKnownPacksPacket;
import net.minestom.server.network.packet.server.login.ApplyOptionsPacket;
import net.minestom.server.network.packet.server.login.EncryptionRequestPacket;
import net.minestom.server.network.packet.server.login.LoginDisconnectPacket;
import net.minestom.server.network.packet.server.login.LoginPluginRequestPacket;
import net.minestom.server.network.packet.server.login.LoginSuccessPacket;
import net.minestom.server.network.packet.server.login.SetCompressionPacket;
import net.minestom.server.network.packet.server.play.JoinGamePacket;
import net.minestom.server.network.packet.server.play.ServerDifficultyPacket;
import net.minestom.server.registry.Registries;
import net.minestom.server.world.Difficulty;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * One 1.8 (protocol 47) client session bridged to the modern Lattice backend (protocol 779).
 *
 * <p>The wire formats and translation rules are an independent 1.8-only implementation adapted from
 * ViaVersion/ViaRewind (GPL-3.0, RK_01/RaphiMC and contributors).
 */
final class LegacySession {

    enum ClientState { HANDSHAKE, STATUS, LOGIN, PLAY }

    private final Socket client;
    private final ViaSettings settings;
    private final String backendHost;
    private final int backendPort;
    private final InputStream cin;
    private final OutputStream cout;
    private final ModernConnection modern = new ModernConnection();
    private final Object clientWriteLock = new Object();

    private volatile boolean closed;
    private volatile ClientState clientState = ClientState.HANDSHAKE;
    private volatile ConnectionState modernState = ConnectionState.HANDSHAKE;
    private volatile int clientCompression = -1;
    private volatile boolean loginSuccessSent;
    private volatile String username = "";
    private volatile UUID uuid;

    // Play state.
    int playerEntityId = -1;
    int dimension = 0;
    byte difficulty = 0;
    byte gameMode = 0;
    long lastKeepAliveId;
    int teleportId = -1;
    double teleportX, teleportY, teleportZ;
    float teleportYaw, teleportPitch;
    double playerX, playerY, playerZ;
    float playerYaw, playerPitch;
    boolean onGround;
    int heldSlot = 0;
    int openWindowId = 0;
    int openWindowType = 0;
    int openWindowSlots = 0;
    int stateId = 0;
    int sequence = 0;
    private final LegacyEntityTracker entities = new LegacyEntityTracker();
    private final java.util.Map<UUID, LegacyBossBar> bossBars = new java.util.HashMap<>();
    private int nextBossBarEntity = 2147000000;
    private final java.util.Map<UUID, Object> waiting = new java.util.HashMap<>();

    LegacySession(Socket client, ViaSettings settings, String backendHost, int backendPort) throws IOException {
        this.client = client;
        this.settings = settings;
        this.backendHost = backendHost;
        this.backendPort = backendPort;
        this.cin = new BufferedInputStream(client.getInputStream(), 8192);
        this.cout = new BufferedOutputStream(client.getOutputStream(), 16384);
    }

    ViaSettings settings() {
        return settings;
    }

    ModernConnection modern() {
        return modern;
    }

    Registries registries() {
        return modern.registries();
    }

    boolean hasSkyLight() {
        return dimension == 0;
    }

    boolean isClosed() {
        return closed;
    }

    LegacyEntityTracker entities() {
        return entities;
    }

    int nextSequence() {
        int s = sequence++;
        if (sequence > 1000000) sequence = 0;
        return s;
    }

    void start() {
        Thread.ofVirtual().name("lattice-via-session").start(() -> {
            try {
                modern.connect(backendHost, backendPort, 8000);
            } catch (Throwable t) {
                logDebug("backend connect failed: " + t);
                close();
                return;
            }
            Thread.ofVirtual().name("lattice-via-play-backend").start(this::loopBackend);
            loopClient();
        });
    }

    private void loopClient() {
        try {
            while (!closed) {
                byte[] payload = Wire.readFrame(cin, () -> clientCompression);
                if (Boolean.getBoolean("lattice.via.debug")) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < Math.min(payload.length, 20); i++) sb.append(String.format("%02x ", payload[i] & 0xFF));
                    System.out.println("[lattice] via: raw C2S payload len=" + payload.length + " [" + sb + "]");
                }
                handleClientPacket(payload);
            }
        } catch (EOFException ignored) {
        } catch (Throwable t) {
            if (!closed) {
                logDebug("client loop ended: " + t);
                if (Boolean.getBoolean("lattice.via.debug")) t.printStackTrace();
            }
        } finally {
            close();
        }
    }

    private void loopBackend() {
        try {
            while (!closed) {
                byte[] payload = modern.readFrame();
                handleBackendPacket(payload);
            }
        } catch (EOFException ignored) {
        } catch (Throwable t) {
            if (!closed) {
                logDebug("backend loop ended: " + t);
                if (Boolean.getBoolean("lattice.via.debug")) t.printStackTrace();
            }
        } finally {
            close();
        }
    }

    private void handleClientPacket(byte[] payload) throws Exception {
        Wire.Reader r = new Wire.Reader(payload);
        int id = r.readVarInt();
        switch (clientState) {
            case HANDSHAKE -> {
                if (id != 0x00) return;
                int protocol = r.readVarInt();
                String address = r.readString();
                int port = r.readUnsignedShort();
                int next = r.readVarInt();
                if (protocol != 47) {
                    // Only the 1.8 protocol is supported by this layer.
                    if (next == 1) {
                        clientState = ClientState.STATUS;
                    } else {
                        sendLoginDisconnect("Only Minecraft 1.8 (protocol 47) is supported by this server.");
                        close();
                    }
                    return;
                }
                ClientHandshakePacket.Intent intent = next == 1
                        ? ClientHandshakePacket.Intent.STATUS
                        : ClientHandshakePacket.Intent.LOGIN;
                clientState = next == 1 ? ClientState.STATUS : ClientState.LOGIN;
                modernState = next == 1 ? ConnectionState.STATUS : ConnectionState.LOGIN;
                modern.writeClient(ConnectionState.HANDSHAKE,
                        new ClientHandshakePacket(779, address, port, intent));
            }
            case STATUS -> modern.writeRawFrame(payload);
            case LOGIN -> {
                if (id == 0x00) {
                    String name = r.readString();
                    if (name.length() > 16) name = name.substring(0, 16);
                    username = name;
                    uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
                    modern.writeClient(ConnectionState.LOGIN, new ClientLoginStartPacket(name, uuid));
                } else if (id == 0x01) {
                    // Encryption response (only used when the backend asks for online-mode encryption).
                    if (encryptionPublicKey != null) {
                        byte[] encSecret = r.readBytes(r.readVarInt());
                        byte[] encNonce = r.readBytes(r.readVarInt());
                        // Backend encryption request handling is not enabled for offline Lattice servers.
                        sendLoginDisconnect("Online-mode encryption is not supported by this 1.8 layer.");
                        close();
                    }
                }
            }
            case PLAY -> {
                if (Boolean.getBoolean("lattice.via.debug")) {
                    System.out.println("[lattice] via: C2S legacy 0x" + Integer.toHexString(id) + " len=" + r.remaining());
                }
                LegacyPlayC2S.handle(this, id, r);
            }
        }
    }

    private byte[] encryptionPublicKey;
    private int pendingReadCompression = -1;

    private void handleBackendPacket(byte[] payload) throws Exception {
        switch (modernState) {
            case STATUS -> sendLegacyPayload(payload);
            case LOGIN -> handleLoginPacket(payload);
            case CONFIGURATION -> handleConfigurationPacket(payload);
            case PLAY -> handlePlayPacket(payload);
            default -> { }
        }
    }

    private void handleLoginPacket(byte[] payload) throws Exception {
        ServerPacket packet = modern.parseServer(ConnectionState.LOGIN, payload);
        if (packet instanceof SetCompressionPacket sc) {
            // Minestom compresses packets written in LOGIN state? No: it sends LoginSuccess uncompressed and
            // enables compression for the client->server direction and for CONFIGURATION/PLAY packets.
            modern.setCompressionThreshold(sc.threshold());
            pendingReadCompression = sc.threshold();
        } else if (packet instanceof LoginSuccessPacket success) {
            username = success.gameProfile().name();
            uuid = success.gameProfile().uuid();
            modern.writeClient(ConnectionState.LOGIN, new ClientLoginAcknowledgedPacket());
            if (pendingReadCompression >= 0) {
                modern.setReadCompressionThreshold(pendingReadCompression);
                pendingReadCompression = -1;
            }
            modernState = ConnectionState.CONFIGURATION;
        } else if (packet instanceof LoginPluginRequestPacket request) {
            modern.writeClient(ConnectionState.LOGIN, new ClientLoginPluginResponsePacket(request.messageId(), null));
        } else if (packet instanceof ApplyOptionsPacket) {
            modern.writeClient(ConnectionState.LOGIN, new ClientOptionsAppliedPacket());
        } else if (packet instanceof LoginDisconnectPacket disconnect) {
            sendLoginDisconnect(LegacyComponents.json(disconnect.kickMessage()));
            close();
        } else if (packet instanceof EncryptionRequestPacket request) {
            encryptionPublicKey = request.publicKey();
            sendLoginDisconnect("Online-mode encryption is not supported by this 1.8 layer.");
            close();
        }
    }

    private void handleConfigurationPacket(byte[] payload) throws Exception {
        ServerPacket packet = modern.parseServer(ConnectionState.CONFIGURATION, payload);
        if (packet instanceof SelectKnownPacksPacket) {
            modern.writeClient(ConnectionState.CONFIGURATION, new ClientSelectKnownPacksPacket(List.of()));
        } else if (packet instanceof FinishConfigurationPacket) {
            modern.writeClient(ConnectionState.CONFIGURATION, new ClientFinishConfigurationPacket());
            modernState = ConnectionState.PLAY;
        } else if (packet instanceof KeepAlivePacket keepAlive) {
            modern.writeClient(ConnectionState.CONFIGURATION, new ClientKeepAlivePacket(keepAlive.id()));
        } else if (packet instanceof PingPacket ping) {
            modern.writeClient(ConnectionState.CONFIGURATION, new ClientPongPacket(ping.id()));
        } else if (packet instanceof DisconnectPacket disconnect) {
            sendLoginDisconnect(LegacyComponents.json(disconnect.message()));
            close();
        } else if (packet instanceof PluginMessagePacket || packet instanceof net.minestom.server.network.packet.server.configuration.RegistryDataPacket
                || packet instanceof net.minestom.server.network.packet.server.common.TagsPacket
                || packet instanceof net.minestom.server.network.packet.server.configuration.UpdateEnabledFeaturesPacket) {
            // Consumed internally by the proxy; the 1.8 client has no configuration phase.
        }
    }

    private void handlePlayPacket(byte[] payload) throws Exception {
        ServerPacket packet = modern.parseServer(ConnectionState.PLAY, payload);
        if (Boolean.getBoolean("lattice.via.debug")) {
            System.out.println("[lattice] via: <- modern " + packet.getClass().getSimpleName());
        }
        if (packet instanceof JoinGamePacket join) {
            ensurePlayStarted();
            LegacyPlayS2C.handle(this, packet);
        } else if (packet instanceof DisconnectPacket disconnect) {
            ensurePlayStarted();
            sendLegacy(0x40, new Wire.Writer().writeString(LegacyComponents.json(disconnect.message())).toByteArray());
            close();
        } else {
            ensurePlayStarted();
            LegacyPlayS2C.handle(this, packet);
        }
    }

    private void ensurePlayStarted() throws IOException {
        if (loginSuccessSent) return;
        loginSuccessSent = true;
        int threshold = settings.compressionThreshold;
        if (threshold >= 0) {
            Wire.Writer sc = new Wire.Writer();
            sc.writeVarInt(0x03);
            sc.writeVarInt(threshold);
            synchronized (clientWriteLock) {
                Wire.writeRawFrame(cout, sc.toByteArray());
                cout.flush();
            }
            clientCompression = threshold;
        }
        Wire.Writer ls = new Wire.Writer();
        ls.writeVarInt(0x02);
        ls.writeString(uuid.toString());
        ls.writeString(username);
        synchronized (clientWriteLock) {
            Wire.writeFrame(cout, ls.toByteArray(), clientCompression);
            cout.flush();
        }
        clientState = ClientState.PLAY;
    }

    void sendLegacy(int packetId, byte[] body) throws IOException {
        if (Boolean.getBoolean("lattice.via.debug")) {
            System.out.println("[lattice] via: <- legacy 0x" + Integer.toHexString(packetId) + " len=" + body.length);
        }
        Wire.Writer w = new Wire.Writer();
        w.writeVarInt(packetId);
        w.writeBytes(body);
        sendLegacyPayload(w.toByteArray());
    }

    void sendLegacyPayload(byte[] payload) throws IOException {
        synchronized (clientWriteLock) {
            Wire.writeFrame(cout, payload, clientCompression);
            cout.flush();
        }
    }
    void flushLegacy() throws IOException {
        synchronized (clientWriteLock) {
            cout.flush();
        }
    }

    void sendLoginDisconnect(String json) throws IOException {
        Wire.Writer w = new Wire.Writer();
        w.writeVarInt(0x00);
        w.writeString(json);
        sendLegacyPayload(w.toByteArray());
    }

    void sendChat(Component component, int position) throws IOException {
        Wire.Writer w = new Wire.Writer();
        w.writeString(LegacyComponents.json(component));
        w.writeByte(position);
        sendLegacy(0x02, w.toByteArray());
    }

    void markTeleport(int id, Point position, float yaw, float pitch) {
        this.teleportId = id;
        this.teleportX = position.x();
        this.teleportY = position.y();
        this.teleportZ = position.z();
        this.teleportYaw = yaw;
        this.teleportPitch = pitch;
        this.playerX = position.x();
        this.playerY = position.y();
        this.playerZ = position.z();
        this.playerYaw = yaw;
        this.playerPitch = pitch;
    }

    void sendTeleportConfirm() throws IOException {
        if (teleportId < 0) return;
        Pos pos = new Pos(teleportX, teleportY, teleportZ, teleportYaw, teleportPitch);
        modern.writeClient(ConnectionState.PLAY, new net.minestom.server.network.packet.client.play.ClientTeleportConfirmPacket(teleportId, pos));
        teleportId = -1;
    }

    void sendTeleportConfirmIfPending() throws IOException {
        sendTeleportConfirm();
    }

    private void logDebug(String message) {
        if (Boolean.getBoolean("lattice.via.debug")) {
            System.out.println("[lattice] via: " + message);
        }
    }

    void setDimensionFromSpawnInfo(net.minestom.server.network.packet.server.play.data.PlayerSpawnInfo info) {
        String world = info.world();
        if (world != null && (world.contains("nether") || world.contains("the_nether"))) dimension = -1;
        else if (world != null && world.contains("end")) dimension = 1;
        else dimension = 0;
        try {
            gameMode = (byte) info.gameMode().ordinal();
        } catch (Throwable ignored) {
        }
    }

    void setDifficulty(Difficulty d) {
        difficulty = d == null ? 0 : d.getId();
    }

    LegacyBossBar bossBar(UUID id, boolean create) {
        LegacyBossBar bar = bossBars.get(id);
        if (bar == null && create) {
            bar = new LegacyBossBar(this, nextBossBarEntity--);
            bossBars.put(id, bar);
        }
        return bar;
    }

    void removeBossBar(UUID id) {
        LegacyBossBar bar = bossBars.remove(id);
        if (bar != null) bar.remove();
    }

    LegacyBossBar[] bossBars() {
        return bossBars.values().toArray(new LegacyBossBar[0]);
    }

    void close() {
        if (closed) return;
        closed = true;
        modern.close();
        try {
            client.close();
        } catch (IOException ignored) {
        }
    }
}
