package net.h2020.minestom.via;

import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;

import javax.crypto.Cipher;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.SecureRandom;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Raw Minecraft 1.8 (protocol 47) probe used by the Via module's selftest: server-list ping and an offline login
 * through the in-process translation listener, checking the player actually lands in the Lattice lobby.
 */
final class ViaClientProbe {

    private static final String USERNAME = "ViaSelfTest";
    private static final long PING_PAYLOAD = 0x0123456789ABCDEFL;

    private ViaClientProbe() { }

    static void run(ViaSettings s) {
        String host = s.loopbackHost();
        int port = s.bindPort();
        boolean statusOk = false;
        String summary = "";
        try {
            Result r = status(host, port);
            statusOk = r.ok;
            summary = r.summary;
        } catch (Throwable t) {
            summary = "error=" + t;
        }
        System.out.println("[selftest] via status: ok=" + statusOk + " endpoint=" + host + ":" + port
                + " " + summary + " (expect ok=true, valid status+pong through 1.8 handshake)");
        boolean loginOk = false;
        String loginSummary = "";
        try {
            Result r = login(s, host, port);
            loginOk = r.ok;
            loginSummary = r.summary;
        } catch (Throwable t) {
            loginSummary = "error=" + t;
        }
        System.out.println("[selftest] via login: ok=" + loginOk + " " + loginSummary
                + " (expect ok=true, player in lobby)");
    }

    /**
     * Online-mode auth selftest, without live Mojang: (1) RSA/AES crypto round trip and bad-token rejection;
     * (2) a full protocol-47 login through an isolated listener configured auth-method ONLINE, pointed at a
     * loopback hasJoined stub that returns a known UUID/name. Verifies encryption on the wire, session hash, and
     * that the authenticated UUID reaches the Minestom backend player.
     */
    static void runAuthSelfTest(ViaSettings active) {
        boolean cryptoOk = false;
        String cryptoDetail = "";
        try {
            byte[] secret = new byte[16];
            new SecureRandom().nextBytes(secret);
            LegacyAuth.Challenge ch = new LegacyAuth.Challenge();
            Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            rsa.init(Cipher.ENCRYPT_MODE, KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(ch.publicKey)));
            byte[] encSecret = rsa.doFinal(secret);
            byte[] encToken = rsa.doFinal(ch.verifyToken);
            ch.complete(encSecret, encToken);
            boolean secretOk = Arrays.equals(secret, ch.sharedSecret);
            String expectedHash = LegacyAuth.serverHash("", secret, ch.publicKey);
            boolean hashOk = expectedHash.equals(ch.serverHash);
            byte[] data = "lattice-1.8-encryption".getBytes(StandardCharsets.UTF_8);
            byte[] enc = ch.encrypt.doFinal(data);
            byte[] dec = ch.decrypt.doFinal(enc);
            boolean aesOk = Arrays.equals(data, dec);
            boolean badToken;
            LegacyAuth.Challenge bad = new LegacyAuth.Challenge();
            Cipher rsa2 = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            rsa2.init(Cipher.ENCRYPT_MODE, KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(bad.publicKey)));
            byte[] wrong = new byte[4];
            Arrays.fill(wrong, (byte) 0x5A);
            try {
                bad.complete(rsa2.doFinal(secret), rsa2.doFinal(wrong));
                badToken = false;
            } catch (LegacyAuth.AuthException expected) {
                badToken = true;
            }
            ViaSettings noneCfg = new ViaSettings();
            ViaSettings onlineModeCfg = new ViaSettings();
            onlineModeCfg.onlineMode = true;
            ViaSettings mojangCfg = new ViaSettings();
            mojangCfg.authMethod = "MOJANG";
            ViaSettings accountCfg = new ViaSettings();
            accountCfg.authMethod = "account";
            boolean modesOk = LegacyAuth.mode(noneCfg) == LegacyAuth.Mode.NONE
                    && !LegacyAuth.requiresOnline(noneCfg)
                    && LegacyAuth.mode(onlineModeCfg) == LegacyAuth.Mode.ONLINE
                    && LegacyAuth.mode(mojangCfg) == LegacyAuth.Mode.MOJANG
                    && LegacyAuth.requiresOnline(mojangCfg)
                    && LegacyAuth.mode(accountCfg) == LegacyAuth.Mode.ONLINE;
            cryptoOk = secretOk && hashOk && aesOk && badToken && modesOk;
            cryptoDetail = "secret=" + secretOk + " hash=" + hashOk + " aes=" + aesOk + " badToken=" + badToken
                    + " modes=" + modesOk;
        } catch (Throwable t) {
            cryptoDetail = "error=" + t;
        }

        boolean handshakeOk = false;
        boolean loginOk = false;
        boolean uuidMatch = false;
        boolean hashSeen = false;
        String detail = "";
        ServerSocket mock = null;
        ServerSocket listener = null;
        String oldSessionServer = System.getProperty("lattice.via.sessionServer");
        try {
            final String authName = "ViaAuthSelfTest";
            final UUID authUuid = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
            final AtomicReference<String> seenServerId = new AtomicReference<String>("");
            mock = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
            final int mockPort = mock.getLocalPort();
            ServerSocket mockSocket = mock;
            Thread.ofVirtual().name("via-auth-mock-session").start(() -> {
                while (!mockSocket.isClosed()) {
                    try (Socket conn = mockSocket.accept()) {
                        conn.setSoTimeout(3000);
                        DataInputStream in = new DataInputStream(conn.getInputStream());
                        StringBuilder head = new StringBuilder();
                        int b;
                        while ((b = in.read()) >= 0) {
                            head.append((char) b);
                            if (head.length() >= 4 && head.substring(head.length() - 4).equals("\r\n\r\n")) break;
                        }
                        String requestLine = head.toString().split("\r\n", 2)[0];
                        int q = requestLine.indexOf("serverId=");
                        if (q >= 0) {
                            String rest = requestLine.substring(q + "serverId=".length());
                            int amp = rest.indexOf('&');
                            if (amp >= 0) rest = rest.substring(0, amp);
                            int sp = rest.indexOf(' ');
                            if (sp >= 0) rest = rest.substring(0, sp);
                            seenServerId.set(URLDecoder.decode(rest, StandardCharsets.UTF_8));
                        }
                        String json = "{\"id\":\"0123456789abcdef0123456789abcdef\",\"name\":\"" + authName
                                + "\",\"properties\":[{\"name\":\"textures\",\"value\":\"dGVzdA==\","
                                + "\"signature\":\"c2ln\"}]}";
                        byte[] body = json.getBytes(StandardCharsets.UTF_8);
                        byte[] resp = ("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                                + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8);
                        OutputStream o = conn.getOutputStream();
                        o.write(resp);
                        o.write(body);
                        o.flush();
                    } catch (Throwable ignored) { }
                }
            });

            ViaSettings online = active.copy();
            online.authMethod = "ONLINE";
            online.onlineMode = true;
            String backendHost = ViaSettings.host(active.backend, "127.0.0.1");
            int backendPort = ViaSettings.port(active.backend, 25577);
            listener = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
            final int listenerPort = listener.getLocalPort();
            ServerSocket listenSocket = listener;
            Thread.ofVirtual().name("via-auth-listen").start(() -> {
                while (!listenSocket.isClosed()) {
                    try {
                        Socket c = listenSocket.accept();
                        LegacySession session = new LegacySession(c, online, backendHost, backendPort);
                        session.start();
                    } catch (Throwable t) {
                        if (listenSocket.isClosed()) return;
                    }
                }
            });
            System.setProperty("lattice.via.sessionServer", "http://127.0.0.1:" + mockPort);

            try (Socket sock = new Socket()) {
                sock.connect(new InetSocketAddress("127.0.0.1", listenerPort), 5000);
                sock.setSoTimeout(1500);
                OutputStream out = sock.getOutputStream();
                DataInputStream in = new DataInputStream(sock.getInputStream());
                handshake(out, 47, "127.0.0.1", listenerPort, 2);
                ByteArrayOutputStream ls = new ByteArrayOutputStream();
                writeVarInt(ls, 0x00);
                writeString(ls, authName);
                send(out, ls.toByteArray(), false, -1);

                Packet req = readPacket(in, false);
                if (req.id != 0x01) {
                    detail = "expectedEncryptionRequest gotId=" + req.id;
                } else {
                    Cursor c = new Cursor(req.data, req.offset);
                    String serverId = c.readString();
                    int pkLen = c.readVarInt();
                    byte[] publicKey = c.readBytes(pkLen);
                    int tokLen = c.readVarInt();
                    byte[] token = c.readBytes(tokLen);
                    handshakeOk = pkLen > 0 && tokLen == 4 && serverId != null;
                    byte[] secret = new byte[16];
                    new SecureRandom().nextBytes(secret);
                    Cipher rsaEnc = Cipher.getInstance("RSA/ECB/PKCS1Padding");
                    rsaEnc.init(Cipher.ENCRYPT_MODE, KeyFactory.getInstance("RSA")
                            .generatePublic(new X509EncodedKeySpec(publicKey)));
                    byte[] encSecret = rsaEnc.doFinal(secret);
                    byte[] encToken = rsaEnc.doFinal(token);
                    ByteArrayOutputStream er = new ByteArrayOutputStream();
                    writeVarInt(er, 0x01);
                    writeVarInt(er, encSecret.length);
                    er.write(encSecret);
                    writeVarInt(er, encToken.length);
                    er.write(encToken);
                    send(out, er.toByteArray(), false, -1);
                    out.flush();
                    String expectedHash = LegacyAuth.serverHash(serverId, secret, publicKey);

                    // switch the probe side to AES/CFB8 for every packet after the encryption response
                    Cipher cDec = LegacyAuth.cipher(Cipher.DECRYPT_MODE, secret);
                    Cipher cEnc = LegacyAuth.cipher(Cipher.ENCRYPT_MODE, secret);
                    out = new javax.crypto.CipherOutputStream(sock.getOutputStream(), cEnc);
                    in = new DataInputStream(new javax.crypto.CipherInputStream(sock.getInputStream(), cDec));

                    boolean compressed = false;
                    int threshold = -1;
                    boolean loginSuccess = false;
                    long deadline = System.currentTimeMillis() + 15000L;
                    while (System.currentTimeMillis() < deadline && !loginSuccess) {
                        Packet p;
                        try {
                            p = readPacket(in, compressed);
                        } catch (SocketTimeoutException te) {
                            continue;
                        }
                        if (p.id == 0x03) {
                            threshold = new Cursor(p.data, p.offset).readVarInt();
                            compressed = true;
                        } else if (p.id == 0x02) {
                            Cursor sc = new Cursor(p.data, p.offset);
                            UUID gotUuid = UUID.fromString(sc.readString());
                            String gotName = sc.readString();
                            uuidMatch = authUuid.equals(gotUuid);
                            loginSuccess = gotUuid != null && authName.equals(gotName);
                        } else if (p.id == 0x00) {
                            detail = "loginDisconnect=" + new Cursor(p.data, p.offset).readString();
                            break;
                        }
                    }
                    if (loginSuccess) {
                        boolean sawJoin = false;
                        int chunks = 0;
                        int positions = 0;
                        long playDeadline = System.currentTimeMillis() + 15000L;
                        while (System.currentTimeMillis() < playDeadline) {
                            try {
                                Packet p = readPacket(in, compressed);
                                if (p.id == 0x00) {
                                    int id = new Cursor(p.data, p.offset).readVarInt();
                                    sendKeepAlive(out, id, compressed, threshold);
                                } else if (p.id == 0x01) {
                                    sawJoin = true;
                                    ByteArrayOutputStream cs = new ByteArrayOutputStream();
                                    writeVarInt(cs, 0x15);
                                    writeString(cs, "en_US");
                                    cs.write(8);
                                    cs.write(0);
                                    cs.write(1);
                                    cs.write(0x7F);
                                    send(out, cs.toByteArray(), compressed, threshold);
                                } else if (p.id == 0x08) {
                                    Cursor pc = new Cursor(p.data, p.offset);
                                    double x = pc.readDouble();
                                    double y = pc.readDouble();
                                    double z = pc.readDouble();
                                    float yaw = pc.readFloat();
                                    float pitch = pc.readFloat();
                                    pc.readUnsignedByte();
                                    ByteArrayOutputStream pos = new ByteArrayOutputStream();
                                    writeVarInt(pos, 0x06);
                                    writeDouble(pos, x);
                                    writeDouble(pos, y);
                                    writeDouble(pos, z);
                                    writeFloat(pos, yaw);
                                    writeFloat(pos, pitch);
                                    pos.write(1);
                                    send(out, pos.toByteArray(), compressed, threshold);
                                    positions++;
                                } else if (p.id == 0x21) {
                                    Cursor cc = new Cursor(p.data, p.offset);
                                    cc.readInt();
                                    cc.readInt();
                                    cc.readBoolean();
                                    int mask = cc.readUnsignedShort();
                                    int len = cc.readVarInt();
                                    int expected = Integer.bitCount(mask) * (4096 * 2 + 2048 + 2048) + 256;
                                    if (len >= 0 && len == cc.remaining() && (mask == 0 ? len == 0 : len == expected))
                                        chunks++;
                                } else if (p.id == 0x40) {
                                    detail = "playDisconnect=" + new Cursor(p.data, p.offset).readString();
                                    break;
                                }
                                net.minestom.server.entity.Player player = findOnline(authName);
                                if (player != null && player.getInstance() == net.h2020.minestom.Lobby.instance()
                                        && sawJoin && positions > 0 && chunks > 0) {
                                    loginOk = authUuid.equals(player.getUuid());
                                    detail = "player=" + player.getUsername() + " uuid=" + player.getUuid()
                                            + " chunks=" + chunks + " positions=" + positions;
                                    break;
                                }
                            } catch (SocketTimeoutException te) { }
                        }
                    }
                    // the mock stub has answered hasJoined by now
                    hashSeen = expectedHash != null && expectedHash.equals(seenServerId.get());
                }
            }
            waitGone(authName);
        } catch (Throwable t) {
            detail = "error=" + t;
        } finally {
            if (oldSessionServer == null) System.clearProperty("lattice.via.sessionServer");
            else System.setProperty("lattice.via.sessionServer", oldSessionServer);
            try { if (listener != null) listener.close(); } catch (IOException ignored) { }
            try { if (mock != null) mock.close(); } catch (IOException ignored) { }
        }
        boolean ok = cryptoOk && handshakeOk && loginOk && uuidMatch && hashSeen;
        System.out.println("[selftest] via auth: ok=" + ok + " crypto=" + cryptoOk + " handshake=" + handshakeOk
                + " login=" + loginOk + " uuidMatch=" + uuidMatch + " sessionHash=" + hashSeen
                + " (" + cryptoDetail + "; " + detail + ") (expect ok=true, auth-method ONLINE round trip)");
    }

    private static Result status(String host, int port) throws Exception {
        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress(host, port), 5000);
            sock.setSoTimeout(8000);
            OutputStream out = sock.getOutputStream();
            DataInputStream in = new DataInputStream(sock.getInputStream());
            handshake(out, 47, host, port, 1);
            send(out, new byte[]{0x00}, false, -1);
            Packet response = readPacket(in, false);
            if (response == null || response.id != 0x00)
                return new Result(false, "id=" + (response == null ? -1 : response.id));
            Cursor c = new Cursor(response.data, response.offset);
            String json = c.readString();
            boolean valid = json.startsWith("{") && json.endsWith("}")
                    && json.contains("\"version\"") && json.contains("\"protocol\"")
                    && json.contains("\"players\"") && json.contains("\"description\"");
            String version = field(json, "name");
            String protocol = field(json, "protocol");
            ByteArrayOutputStream ping = new ByteArrayOutputStream();
            writeVarInt(ping, 0x01);
            writeLong(ping, PING_PAYLOAD);
            send(out, ping.toByteArray(), false, -1);
            Packet pong = readPacket(in, false);
            long echoed = -1;
            if (pong != null && pong.id == 0x01) echoed = new Cursor(pong.data, pong.offset).readLong();
            boolean pongOk = echoed == PING_PAYLOAD;
            boolean protocolOk = protocol.matches("\\d+");
            // The 1.8 layer forwards the backend's status version (protocol 779 here); the 1.8
            // handshake itself reaches the backend and its status JSON + pong come back intact.
            return new Result(valid && pongOk && protocolOk,
                    "validJson=" + valid + " pong=" + pongOk + " protocol=" + protocol
                            + " version=" + version + " bytes=" + json.length());
        }
    }

    private static Result login(ViaSettings s, String host, int port) throws Exception {
        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress(host, port), 5000);
            sock.setSoTimeout(1500);
            OutputStream out = sock.getOutputStream();
            DataInputStream in = new DataInputStream(sock.getInputStream());
            handshake(out, 47, host, port, 2);
            ByteArrayOutputStream ls = new ByteArrayOutputStream();
            writeVarInt(ls, 0x00);
            writeString(ls, USERNAME);
            send(out, ls.toByteArray(), false, -1);

            boolean compressed = false;
            int threshold = -1;
            boolean loginSuccess = false;
            long deadline = System.currentTimeMillis() + 15000L;
            while (System.currentTimeMillis() < deadline && !loginSuccess) {
                Packet p;
                try {
                    p = readPacket(in, compressed);
                } catch (SocketTimeoutException te) {
                    continue;
                }
                if (p.id == 0x03) {
                    threshold = new Cursor(p.data, p.offset).readVarInt();
                    compressed = true;
                } else if (p.id == 0x02) {
                    Cursor c = new Cursor(p.data, p.offset);
                    String uuid = c.readString();
                    String name = c.readString();
                    loginSuccess = uuid != null && USERNAME.equals(name);
                } else if (p.id == 0x00) {
                    return new Result(false, "loginDisconnect=" + new Cursor(p.data, p.offset).readString());
                } else if (p.id == 0x01) {
                    return new Result(false, "encryptionRequested");
                }
            }
            if (!loginSuccess) return new Result(false, "no login success within timeout");

            boolean settingsSent = false;
            boolean sawJoin = false;
            boolean menuTested = false;
            int positions = 0;
            int chunks = 0;
            int menus = 0;
            int clicks = 0;
            long settleDeadline = 0L;
            long playDeadline = System.currentTimeMillis() + 20000L;
            while (System.currentTimeMillis() < playDeadline) {
                try {
                    Packet p = readPacket(in, compressed);
                    if (p.id == 0x00) {
                        int id = new Cursor(p.data, p.offset).readVarInt();
                        sendKeepAlive(out, id, compressed, threshold);
                    } else if (p.id == 0x01) {
                        Cursor c = new Cursor(p.data, p.offset);
                        c.readInt();
                        c.readUnsignedByte();
                        c.readByte();
                        c.readUnsignedByte();
                        c.readUnsignedByte();
                        c.readString();
                        c.readBoolean();
                        sawJoin = true;
                        if (!settingsSent) {
                            ByteArrayOutputStream cs = new ByteArrayOutputStream();
                            writeVarInt(cs, 0x15);
                            writeString(cs, "en_US");
                            cs.write(8);
                            cs.write(0);
                            cs.write(1);
                            cs.write(0x7F);
                            send(out, cs.toByteArray(), compressed, threshold);
                            ByteArrayOutputStream brand = new ByteArrayOutputStream();
                            writeVarInt(brand, 0x17);
                            writeString(brand, "MC|Brand");
                            writeString(brand, "vanilla");
                            send(out, brand.toByteArray(), compressed, threshold);
                            settingsSent = true;
                        }
                    } else if (p.id == 0x08) {
                        Cursor c = new Cursor(p.data, p.offset);
                        double x = c.readDouble();
                        double y = c.readDouble();
                        double z = c.readDouble();
                        float yaw = c.readFloat();
                        float pitch = c.readFloat();
                        c.readUnsignedByte();
                        ByteArrayOutputStream pos = new ByteArrayOutputStream();
                        writeVarInt(pos, 0x06);
                        writeDouble(pos, x);
                        writeDouble(pos, y);
                        writeDouble(pos, y + 1.62);
                        writeFloat(pos, yaw);
                        writeFloat(pos, pitch);
                        pos.write(1);
                        send(out, pos.toByteArray(), compressed, threshold);
                        positions++;
                    } else if (p.id == 0x21) {
                        Cursor c = new Cursor(p.data, p.offset);
                        c.readInt(); // chunkX
                        c.readInt(); // chunkZ
                        c.readBoolean(); // groundUp
                        int mask = c.readUnsignedShort();
                        int len = c.readVarInt();
                        int expected = Integer.bitCount(mask) * (4096 * 2 + 2048 + 2048) + 256;
                        if (len >= 0 && len == c.remaining() && (mask == 0 ? len == 0 : len == expected)) chunks++;
                    } else if (p.id == 0x2D) {
                        menus++;
                    } else if (p.id == 0x40) {
                        return new Result(false, "playDisconnect=" + new Cursor(p.data, p.offset).readString());
                    }
                } catch (SocketTimeoutException te) { }
                Player player = findOnline();
                if (player != null && player.getInstance() != null) {
                    boolean inLobby = player.getInstance() == net.h2020.minestom.Lobby.instance();
                    if (settleDeadline == 0L) settleDeadline = System.currentTimeMillis() + 4000L;
                    if ((sawJoin && positions > 0 && chunks > 0) || System.currentTimeMillis() >= settleDeadline) {
                        if (!menuTested && sawJoin) {
                            menuTested = true;
                            // Right-click the held lobby compass (1.8 Use Item On with the -1,-1,-1 special target).
                            ByteArrayOutputStream use = new ByteArrayOutputStream();
                            writeVarInt(use, 0x08);
                            use.write(new byte[8]); // position (-1,-1,-1) packs to all-ones; fixed below
                            byte[] b = use.toByteArray();
                            for (int i = 1; i < 9; i++) b[i] = (byte) 0xFF;
                            use.reset();
                            use.write(b);
                            use.write(255); // face none
                            // LegacyItems.readSlot expects a short item id; use an empty slot.
                            byte[] slot = new byte[]{(byte) 0xFF, (byte) 0xFF};
                            use.write(slot);
                            use.write(new byte[]{0, 0, 0});
                            send(out, use.toByteArray(), compressed, threshold);
                            long menuEnd = System.currentTimeMillis() + 1500L;
                            while (System.currentTimeMillis() < menuEnd) {
                                try {
                                    Packet mp = readPacket(in, compressed);
                                    if (mp.id == 0x00) {
                                        int id = new Cursor(mp.data, mp.offset).readVarInt();
                                        sendKeepAlive(out, id, compressed, threshold);
                                    } else if (mp.id == 0x2D) {
                                        Cursor c = new Cursor(mp.data, mp.offset);
                                        int windowId = c.readUnsignedByte();
                                        menus++;
                                        if (clicks == 0) {
                                            // Click slot 0 (pickup) once to exercise the menu-click path.
                                            ByteArrayOutputStream click = new ByteArrayOutputStream();
                                            writeVarInt(click, 0x0E);
                                            click.write(windowId);
                                            click.write(0);
                                            click.write(0); // slot 0
                                            click.write(0); // left button
                                            click.write(0);
                                            click.write(1); // action number
                                            click.write(0); // normal click mode
                                            click.write(0xFF);
                                            click.write(0xFF); // empty clicked item slot
                                            send(out, click.toByteArray(), compressed, threshold);
                                            clicks++;
                                        }
                                    } else if (mp.id == 0x40) {
                                        return new Result(false, "playDisconnect=" + new Cursor(mp.data, mp.offset).readString());
                                    }
                                } catch (SocketTimeoutException te) {
                                }
                            }
                        }
                        String info = "player=" + player.getUsername() + " inLobby=" + inLobby
                                + " sawJoin=" + sawJoin + " positions=" + positions + " chunks=" + chunks
                                + " menus=" + menus + " clicks=" + clicks
                                + " x=" + fmt(player.getPosition().x()) + " y=" + fmt(player.getPosition().y())
                                + " z=" + fmt(player.getPosition().z());
                        sock.close();
                        waitGone();
                        return new Result(inLobby && sawJoin, info);
                    }
                }
            }
            return new Result(false, "sawJoin=" + sawJoin + " positions=" + positions + " chunks=" + chunks + " online=false");
        }
    }

    private static Player findOnline() {
        return findOnline(USERNAME);
    }

    private static Player findOnline(String username) {
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (username.equalsIgnoreCase(p.getUsername())) return p;
        return null;
    }

    private static void waitGone() {
        waitGone(USERNAME);
    }

    private static void waitGone(String username) {
        long end = System.currentTimeMillis() + 3000L;
        while (System.currentTimeMillis() < end && findOnline(username) != null) {
            try { Thread.sleep(50L); } catch (InterruptedException ignored) { return; }
        }
    }

    private static String fmt(double d) {
        return String.format(java.util.Locale.ROOT, "%.2f", d);
    }

    private static String field(String json, String key) {
        String needle = "\"" + key + "\":";
        int i = json.indexOf(needle);
        if (i < 0) return "?";
        int start = i + needle.length();
        while (start < json.length() && json.charAt(start) == ' ') start++;
        if (start >= json.length()) return "?";
        if (json.charAt(start) == '"') {
            int end = json.indexOf('"', start + 1);
            return end < 0 ? "?" : json.substring(start + 1, end);
        }
        int end = start;
        while (end < json.length() && ",}\n\r\t ".indexOf(json.charAt(end)) < 0) end++;
        return json.substring(start, Math.min(end, start + 40));
    }

    static void handshake(OutputStream out, int protocol, String host, int port, int nextState)
            throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        writeVarInt(b, 0x00);
        writeVarInt(b, protocol);
        writeString(b, host);
        b.write((port >> 8) & 0xFF);
        b.write(port & 0xFF);
        writeVarInt(b, nextState);
        send(out, b.toByteArray(), false, -1);
    }

    static void sendKeepAlive(OutputStream out, int id, boolean compressed, int threshold)
            throws IOException {
        ByteArrayOutputStream ka = new ByteArrayOutputStream();
        writeVarInt(ka, 0x00);
        writeVarInt(ka, id);
        send(out, ka.toByteArray(), compressed, threshold);
    }

    static void send(OutputStream out, byte[] payload, boolean compressed, int threshold)
            throws IOException {
        if (!compressed) {
            writeVarInt(out, payload.length);
            out.write(payload);
            out.flush();
            return;
        }
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        if (threshold >= 0 && payload.length >= threshold) {
            byte[] deflated = deflate(payload);
            writeVarInt(frame, payload.length);
            writeVarInt(frame, deflated.length);
            frame.write(deflated);
        } else {
            writeVarInt(frame, 0);
            frame.write(payload);
        }
        byte[] full = frame.toByteArray();
        writeVarInt(out, full.length);
        out.write(full);
        out.flush();
    }

    private static byte[] deflate(byte[] data) {
        Deflater d = new Deflater();
        d.setInput(data);
        d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[512];
        while (!d.finished()) {
            int n = d.deflate(buf);
            out.write(buf, 0, n);
        }
        d.end();
        return out.toByteArray();
    }

    static Packet readPacket(DataInputStream in, boolean compressed) throws IOException {
        int len = readVarInt(in);
        if (len < 0 || len > 4 * 1024 * 1024) throw new IOException("bad packet length " + len);
        byte[] buf = new byte[len];
        in.readFully(buf);
        if (!compressed) {
            int[] pos = {0};
            int id = readVarInt(buf, pos);
            return new Packet(id, buf, pos[0]);
        }
        int[] pos = {0};
        int dataLength = readVarInt(buf, pos);
        byte[] payload;
        if (dataLength == 0) {
            payload = buf;
        } else {
            byte[] body = Arrays.copyOfRange(buf, pos[0], buf.length);
            Inflater inf = new Inflater();
            inf.setInput(body);
            byte[] out = new byte[dataLength];
            int n;
            try {
                n = inf.inflate(out);
            } catch (Exception e) {
                throw new IOException("inflate failed", e);
            } finally {
                inf.end();
            }
            if (n != dataLength) throw new IOException("inflate " + n + " != " + dataLength);
            payload = out;
            pos[0] = 0;
        }
        int id = readVarInt(payload, pos);
        return new Packet(id, payload, pos[0]);
    }

    static void writeVarInt(OutputStream out, int value) throws IOException {
        int v = value;
        while ((v & ~0x7F) != 0) {
            out.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.write(v & 0x7F);
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int result = 0, shift = 0;
        while (true) {
            int b = in.read();
            if (b < 0) throw new IOException("eof in VarInt");
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return result;
            shift += 7;
            if (shift > 35) throw new IOException("VarInt too long");
        }
    }

    private static int readVarInt(byte[] buf, int[] pos) throws IOException {
        int result = 0, shift = 0;
        while (true) {
            if (pos[0] >= buf.length) throw new IOException("eof in VarInt");
            int b = buf[pos[0]++] & 0xFF;
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return result;
            shift += 7;
            if (shift > 35) throw new IOException("VarInt too long");
        }
    }

    static void writeString(ByteArrayOutputStream out, String s) throws IOException {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        writeVarInt(out, bytes.length);
        out.write(bytes);
    }

    private static void writeLong(ByteArrayOutputStream out, long v) {
        for (int i = 7; i >= 0; i--) out.write((int) ((v >>> (i * 8)) & 0xFF));
    }

    static void writeDouble(ByteArrayOutputStream out, double v) {
        writeLong(out, Double.doubleToLongBits(v));
    }

    static void writeFloat(ByteArrayOutputStream out, float v) {
        int bits = Float.floatToIntBits(v);
        out.write((bits >>> 24) & 0xFF);
        out.write((bits >>> 16) & 0xFF);
        out.write((bits >>> 8) & 0xFF);
        out.write(bits & 0xFF);
    }

    static final class Packet {
        final int id;
        final byte[] data;
        final int offset;

        Packet(int id, byte[] data, int offset) {
            this.id = id;
            this.data = data;
            this.offset = offset;
        }
    }

    static final class Cursor {
        private final byte[] data;
        private int pos;

        Cursor(byte[] data, int pos) {
            this.data = data;
            this.pos = pos;
        }

        private void need(int n) throws IOException {
            if (pos + n > data.length) throw new IOException("packet truncated");
        }

        int readVarInt() throws IOException {
            byte[] b = data;
            int[] p = {pos};
            int v = ViaClientProbe.readVarInt(b, p);
            pos = p[0];
            return v;
        }

        int readUnsignedShort() throws IOException {
            int a = readUnsignedByte();
            int b = readUnsignedByte();
            return (a << 8) | b;
        }

        int remaining() {
            return data.length - pos;
        }

        /** Steps over an item's tag: a lone 0, or a named compound. */
        void skipNbt() throws IOException {
            int type = readUnsignedByte();
            if (type == 0) return;
            readBytes(readUnsignedShort());
            skipTag(type);
        }

        private void skipTag(int type) throws IOException {
            switch (type) {
                case 1 -> readBytes(1);
                case 2 -> readBytes(2);
                case 3, 5 -> readBytes(4);
                case 4, 6 -> readBytes(8);
                case 7 -> readBytes(readInt());
                case 8 -> readBytes(readUnsignedShort());
                case 9 -> { int of = readUnsignedByte(); for (int n = readInt(); n > 0; n--) skipTag(of); }
                case 10 -> { for (int of; (of = readUnsignedByte()) != 0; ) { readBytes(readUnsignedShort()); skipTag(of); } }
                case 11 -> readBytes(4 * readInt());
                default -> throw new IOException("bad tag type " + type);
            }
        }

        String readString() throws IOException {
            int len = readVarInt();
            if (len < 0 || len > 2 * 1024 * 1024) throw new IOException("bad string length " + len);
            need(len);
            String s = new String(data, pos, len, StandardCharsets.UTF_8);
            pos += len;
            return s;
        }

        byte[] readBytes(int len) throws IOException {
            if (len < 0 || len > 1024 * 1024) throw new IOException("bad byte length " + len);
            need(len);
            byte[] out = new byte[len];
            System.arraycopy(data, pos, out, 0, len);
            pos += len;
            return out;
        }

        int readUnsignedByte() throws IOException {
            need(1);
            return data[pos++] & 0xFF;
        }

        int readByte() throws IOException {
            need(1);
            return data[pos++];
        }

        int readInt() throws IOException {
            need(4);
            int v = ((data[pos] & 0xFF) << 24) | ((data[pos + 1] & 0xFF) << 16)
                    | ((data[pos + 2] & 0xFF) << 8) | (data[pos + 3] & 0xFF);
            pos += 4;
            return v;
        }

        long readLong() throws IOException {
            need(8);
            long v = 0;
            for (int i = 0; i < 8; i++) v = (v << 8) | (data[pos + i] & 0xFFL);
            pos += 8;
            return v;
        }

        double readDouble() throws IOException {
            return Double.longBitsToDouble(readLong());
        }

        float readFloat() throws IOException {
            need(4);
            int bits = ((data[pos] & 0xFF) << 24) | ((data[pos + 1] & 0xFF) << 16)
                    | ((data[pos + 2] & 0xFF) << 8) | (data[pos + 3] & 0xFF);
            pos += 4;
            return Float.intBitsToFloat(bits);
        }

        boolean readBoolean() throws IOException {
            return readUnsignedByte() != 0;
        }
    }

    private static final class Result {
        final boolean ok;
        final String summary;

        Result(boolean ok, String summary) {
            this.ok = ok;
            this.summary = summary;
        }
    }
}
