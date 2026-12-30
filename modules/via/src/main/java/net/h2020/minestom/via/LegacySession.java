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
    private InputStream cin;
    private OutputStream cout;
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
    /** The section the world starts with, -4 for a world from -64. */
    int bottomSection = 0;
    private String world;
    /** Teams the client has, with their members. */
    final java.util.Map<String, java.util.Set<String>> teams = new java.util.HashMap<>();
    /** The scoreboard objectives the client has; it throws when one is made twice or one it lacks is removed. */
    final java.util.Set<String> objectives = new java.util.HashSet<>();
    private final java.util.Map<Integer, List<Integer>> riders = new java.util.HashMap<>();
    /** The text a completion was asked for. */
    volatile String completing = "";
    private final java.util.ArrayDeque<Teleport> teleports = new java.util.ArrayDeque<>();
    byte difficulty = 0;
    byte gameMode = 0;
    long lastKeepAliveId;
    double playerX, playerY, playerZ;
    float playerYaw, playerPitch;
    boolean onGround;
    int heldSlot = 0;
    int openWindowId = 0;
    int openWindowType = 0;
    /** What the enchanting table shows, before the level of each offer is known. */
    final int[] enchants = new int[6];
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
                modern.connect(backendHost, backendPort, 8000, client.getRemoteSocketAddress());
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
                byte[] payload = Wire.readFrame(cin, () -> clientCompression,
                        clientState == ClientState.PLAY ? Wire.CLIENT_MAX : Wire.LOGIN_MAX);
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
                if (awaitingEncryption) {
                    if (id == 0x01) handleEncryptionResponse(r);
                    return;
                }
                if (id == 0x00) {
                    String name = r.readString();
                    if (name.length() > 16) name = name.substring(0, 16);
                    if (!name.matches("[A-Za-z0-9_]{1,16}")) {
                        loginDisconnectText("Invalid username");
                        return;
                    }
                    username = name;
                    if (LegacyAuth.requiresOnline(settings)) {
                        // Online-mode: hold the backend login until the 1.8 encryption handshake and Mojang
                        // session check succeed; the authenticated UUID is what reaches Minestom's offline login.
                        authChallenge = new LegacyAuth.Challenge();
                        awaitingEncryption = true;
                        Wire.Writer w = new Wire.Writer();
                        w.writeString(authChallenge.serverId);
                        w.writeVarInt(authChallenge.publicKey.length);
                        w.writeBytes(authChallenge.publicKey);
                        w.writeVarInt(authChallenge.verifyToken.length);
                        w.writeBytes(authChallenge.verifyToken);
                        sendLegacy(0x01, w.toByteArray());
                    } else {
                        uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
                        modern.writeClient(ConnectionState.LOGIN, new ClientLoginStartPacket(name, uuid));
                    }
                } else if (id == 0x01) {
                    // Unexpected encryption response when no challenge was issued (offline auth).
                    loginDisconnectText("Unexpected encryption response");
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
    private LegacyAuth.Challenge authChallenge;
    private boolean awaitingEncryption;

    /** Handle 1.8 Encryption Response (0x01): RSA secret/token, then Mojang hasJoined, then encrypt the stream. */
    private void handleEncryptionResponse(Wire.Reader r) throws IOException {
        if (authChallenge == null) {
            loginDisconnectText("Unexpected encryption response");
            return;
        }
        try {
            byte[] encSecret = r.readBytes(r.readVarInt());
            byte[] encToken = r.readBytes(r.readVarInt());
            authChallenge.complete(encSecret, encToken);
            LegacyAuth.SessionProfile profile =
                    LegacyAuth.verifySession(username, authChallenge.serverHash);
            username = profile.name();
            uuid = profile.uuid();
            enableClientEncryption(authChallenge.decrypt, authChallenge.encrypt);
            awaitingEncryption = false;
            authChallenge = null;
            modern.writeClient(ConnectionState.LOGIN, new ClientLoginStartPacket(username, uuid));
        } catch (LegacyAuth.AuthException e) {
            logDebug("online auth failed for " + username + ": " + e.getMessage());
            loginDisconnectText(e.getMessage());
        } catch (Throwable t) {
            logDebug("encryption handshake failed: " + t);
            loginDisconnectText("Encryption failed");
        }
    }

    /**
     * Switch the legacy client connection to AES/CFB8. Must flush the old plaintext OutputStream first; the
     * BufferedInputStream has not read past the encryption response frame because the client waits for the reply.
     */
    private void enableClientEncryption(javax.crypto.Cipher decrypt, javax.crypto.Cipher encrypt) throws IOException {
        synchronized (clientWriteLock) {
            cout.flush();
        }
        // Any bytes already buffered belong to the next encrypted frame, so wrap the raw socket streams: the legacy
        // client only sends its encryption response and then waits, leaving the buffered stream at a frame boundary.
        cin = new BufferedInputStream(new javax.crypto.CipherInputStream(client.getInputStream(), decrypt), 8192);
        cout = new BufferedOutputStream(new javax.crypto.CipherOutputStream(client.getOutputStream(), encrypt), 16384);
    }

    private void loginDisconnectText(String message) throws IOException {
        sendLoginDisconnect(LegacyComponents.json(Component.text(message == null ? "Disconnected" : message)));
        close();
    }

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
            // Minestom's own online mode uses a modern X25519 exchange; this layer instead authenticates 1.8
            // clients at the legacy edge and expects the backend listener to stay offline (the Lattice setup).
            encryptionPublicKey = request.publicKey();
            System.out.println("[lattice] via: backend asked for modern online-mode encryption; run the Minestom "
                    + "backend offline and enable auth-method ONLINE on the via layer instead");
            loginDisconnectText("Backend server requires online-mode; configure the via layer for online auth");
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

    void removeFromTab(List<UUID> ids) throws IOException {
        Wire.Writer w = new Wire.Writer();
        w.writeVarInt(4);
        w.writeVarInt(ids.size());
        for (UUID id : ids) w.writeUuid(id);
        sendLegacy(0x38, w.toByteArray());
    }

    /** The client loads a skin on the first tick it has the player, so the entry only has to outlive that. */
    void removeFromTabLater(List<UUID> ids) {
        Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(2500L);
                if (!closed) removeFromTab(ids);
            } catch (IOException | InterruptedException ignored) { }
        });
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

    /** A chat line keeps what can be clicked or hovered; everywhere else 1.8 wants the plain old codes. */
    void sendChatLine(Component component, int position) throws IOException {
        Wire.Writer w = new Wire.Writer();
        w.writeString(LegacyComponents.chat(component));
        w.writeByte(position);
        sendLegacy(0x02, w.toByteArray());
    }

    /**
     * The client answers a teleport with its new place. Until then its moves are still from the old one, and the
     * backend ignores them as long as the teleport is not confirmed.
     */
    void markTeleport(int id, Point to, int flags) {
        synchronized (teleports) { teleports.add(new Teleport(id, to, (flags & 7) != 0)); }
    }

    private record Teleport(int id, Point to, boolean relative) { }

    boolean answersTeleport(double x, double y, double z) {
        synchronized (teleports) {
            Teleport next = teleports.peek();
            return next != null && (next.relative()
                    || Math.abs(next.to().x() - x) < 1e-3 && Math.abs(next.to().y() - y) < 1e-3 && Math.abs(next.to().z() - z) < 1e-3);
        }
    }

    boolean sneaking;
    private int input;

    void sendInput() throws IOException {
        modern.writeClient(ConnectionState.PLAY, new net.minestom.server.network.packet.client.play.ClientInputPacket(
                (input & 1) != 0, (input & 2) != 0, (input & 4) != 0, (input & 8) != 0, (input & 16) != 0, sneaking, false));
    }

    /** Keys while riding; sneaking is how a rider gets off. */
    void steer(float side, float ahead, boolean jump, boolean off) throws IOException {
        int now = (ahead > 0 ? 1 : 0) | (ahead < 0 ? 2 : 0) | (side > 0 ? 4 : 0) | (side < 0 ? 8 : 0) | (jump ? 16 : 0);
        if (now == input && off == sneaking) return;
        input = now;
        sneaking = off;
        sendInput();
    }

    void confirmTeleport(double x, double y, double z, float yaw, float pitch) throws IOException {
        Teleport next;
        synchronized (teleports) { next = teleports.poll(); }
        if (next == null) return;
        modern.writeClient(ConnectionState.PLAY, new net.minestom.server.network.packet.client.play.ClientTeleportConfirmPacket(
                next.id(), new Pos(x, y, z, yaw, pitch)));
    }

    boolean awaitsTeleport() {
        synchronized (teleports) { return !teleports.isEmpty(); }
    }

    /** 1.8 ties one entity to another at a time, and unties it by tying it to nothing. */
    void setPassengers(int vehicle, List<Integer> now) throws IOException {
        List<Integer> before = riders.getOrDefault(vehicle, List.of());
        for (int id : before) if (!now.contains(id)) attach(id, -1);
        for (int id : now) if (!before.contains(id)) attach(id, vehicle);
        if (now.isEmpty()) riders.remove(vehicle);
        else riders.put(vehicle, List.copyOf(now));
    }

    private void attach(int rider, int vehicle) throws IOException {
        Wire.Writer w = new Wire.Writer();
        w.writeInt(rider);
        w.writeInt(vehicle);
        w.writeByte(0);
        sendLegacy(0x1B, w.toByteArray());
    }

    /** 1.8 replaces the whole last word, slash included; today only the part from {@code start} is sent. */
    String completed(int start, String match) {
        String text = completing;
        int word = text.lastIndexOf(' ') + 1;
        return start > word && start <= text.length() ? text.substring(word, start) + match : match;
    }

    private void logDebug(String message) {
        if (Boolean.getBoolean("lattice.via.debug")) {
            System.out.println("[lattice] via: " + message);
        }
    }

    /** @return whether this is another world than before */
    boolean setDimensionFromSpawnInfo(net.minestom.server.network.packet.server.play.data.PlayerSpawnInfo info) {
        String before = world;
        world = info.world();
        var types = registries().dimensionType();
        var key = types.getKey(info.dimensionType());
        String type = key == null ? "" : key.key().value();
        dimension = type.equals("the_nether") ? -1 : type.equals("the_end") ? 1 : 0;
        var shape = key == null ? null : types.get(key);
        bottomSection = shape == null ? 0 : shape.minY() >> 4;
        try {
            gameMode = (byte) info.gameMode().ordinal();
        } catch (Throwable ignored) {
        }
        return !java.util.Objects.equals(before, world);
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
