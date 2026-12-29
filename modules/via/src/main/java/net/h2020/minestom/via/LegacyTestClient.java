package net.h2020.minestom.via;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A headless 1.8 client for tests: logs in through the translation listener and keeps the part of the world a 1.8
 * client would draw, by the rules that client uses. A player spawn whose profile is not in the tab list is counted in
 * {@link #unknownSpawns}: the real client cannot draw it.
 */
public final class LegacyTestClient implements AutoCloseable {

    /** One player as the client sees it. */
    public static final class Seen {
        public final int id;
        public final String name;
        public final boolean skin;
        public volatile double x, y, z;
        public volatile int yaw, pitch, headYaw;
        public volatile int flags;
        public volatile String label = "";
        public volatile boolean labelShown, invisible;
        /** Item ids by 1.8 slot: held, boots, leggings, chestplate, helmet. */
        public final int[] worn = new int[5];
        public volatile int moves, swings, hurts, equips, sneaks;

        Seen(int id, String name, boolean skin) { this.id = id; this.name = name; this.skin = skin; }
    }

    /** Totals per player name, which outlive a despawn. */
    public static final class Totals {
        public int spawns, despawns, moves, swings, hurts, equips, sneaks;
        public boolean skin;
    }

    public final Map<Integer, Seen> players = new ConcurrentHashMap<>();
    public final Map<String, Totals> totals = new ConcurrentHashMap<>();
    public final Map<Integer, String> mobLabels = new ConcurrentHashMap<>();
    public final Map<UUID, String[]> tab = new ConcurrentHashMap<>();
    /** Name tag text by player name, from the scoreboard teams: prefix, suffix. */
    public final Map<String, String[]> tags = new ConcurrentHashMap<>();
    public final Map<String, Integer> sounds = new ConcurrentHashMap<>();
    /** {@code malformed}: fields the real client would drop the connection over. */
    public volatile int unknownSpawns, blockChanges, objects, cracks, particles, malformed;
    public volatile double x, y, z;
    public volatile String closedBy;

    private final Socket sock = new Socket();
    private final OutputStream out;
    private final DataInputStream in;
    private boolean compressed;
    private int threshold = -1;
    private volatile boolean closed;

    public LegacyTestClient(String username) throws IOException {
        ViaSettings s = ViaRuntime.activeSettings();
        if (s == null) throw new IOException("the 1.8 listener is not running");
        String host = s.loopbackHost();
        int port = s.bindPort();
        sock.connect(new InetSocketAddress(host, port), 5000);
        sock.setSoTimeout(1500);
        out = sock.getOutputStream();
        in = new DataInputStream(sock.getInputStream());
        ViaClientProbe.handshake(out, 47, host, port, 2);
        ByteArrayOutputStream login = new ByteArrayOutputStream();
        ViaClientProbe.writeVarInt(login, 0x00);
        ViaClientProbe.writeString(login, username);
        ViaClientProbe.send(out, login.toByteArray(), false, -1);
        while (true) {
            ViaClientProbe.Packet p = ViaClientProbe.readPacket(in, compressed);
            if (p.id == 0x03) {
                threshold = new ViaClientProbe.Cursor(p.data, p.offset).readVarInt();
                compressed = true;
            } else if (p.id == 0x02) {
                break;
            } else {
                throw new IOException("login refused, packet " + p.id);
            }
        }
        Thread.ofVirtual().name("legacy-test-client").start(this::readLoop);
    }

    private void readLoop() {
        try {
            while (!closed) {
                try {
                    handle(ViaClientProbe.readPacket(in, compressed));
                } catch (SocketTimeoutException ignored) { }
            }
        } catch (Throwable t) {
            if (!closed) closedBy = t.toString();
        }
    }

    private void handle(ViaClientProbe.Packet p) throws IOException {
        ViaClientProbe.Cursor c = new ViaClientProbe.Cursor(p.data, p.offset);
        switch (p.id) {
            case 0x00 -> ViaClientProbe.sendKeepAlive(out, c.readVarInt(), compressed, threshold);
            case 0x01 -> {
                ByteArrayOutputStream cs = new ByteArrayOutputStream();
                ViaClientProbe.writeVarInt(cs, 0x15);
                ViaClientProbe.writeString(cs, "en_US");
                cs.write(new byte[]{8, 0, 1, 0x7F});
                ViaClientProbe.send(out, cs.toByteArray(), compressed, threshold);
            }
            case 0x04 -> {
                Seen e = players.get(c.readVarInt());
                int slot = c.readUnsignedShort();
                int item = (short) c.readUnsignedShort();
                if (item >= 0) {
                    c.readByte();
                    c.readUnsignedShort();
                    int tag = c.readUnsignedByte();
                    if (tag != 0 && tag != 10 || tag == 0 && c.remaining() != 0) malformed++;
                }
                if (e == null || slot > 4) return;
                e.worn[slot] = Math.max(0, item);
                e.equips++;
                totals.get(e.name).equips++;
            }
            case 0x08 -> {
                x = c.readDouble(); y = c.readDouble(); z = c.readDouble();
                float yaw = c.readFloat(), pitch = c.readFloat();
                ByteArrayOutputStream pos = new ByteArrayOutputStream();
                ViaClientProbe.writeVarInt(pos, 0x06);
                ViaClientProbe.writeDouble(pos, x);
                ViaClientProbe.writeDouble(pos, y);
                ViaClientProbe.writeDouble(pos, z);
                ViaClientProbe.writeFloat(pos, yaw);
                ViaClientProbe.writeFloat(pos, pitch);
                pos.write(0);
                ViaClientProbe.send(out, pos.toByteArray(), compressed, threshold);
            }
            case 0x0B -> {
                Seen e = players.get(c.readVarInt());
                int kind = c.readUnsignedByte();
                if (e == null) return;
                if (kind == 0) { e.swings++; totals.get(e.name).swings++; }
                if (kind == 1) { e.hurts++; totals.get(e.name).hurts++; }
            }
            case 0x0C -> {
                int id = c.readVarInt();
                UUID uuid = new UUID(c.readLong(), c.readLong());
                String[] profile = tab.get(uuid);
                if (profile == null) { unknownSpawns++; return; }
                Seen e = new Seen(id, profile[0], profile[1] != null);
                at(e, c.readInt() / 32.0, c.readInt() / 32.0, c.readInt() / 32.0);
                e.yaw = c.readByte(); e.pitch = c.readByte();
                int held = c.readUnsignedShort();
                e.worn[0] = held;
                players.put(id, e);
                Totals t = totals.computeIfAbsent(e.name, k -> new Totals());
                t.spawns++;
                t.skin |= e.skin;
                meta(e, c);
            }
            case 0x0E -> objects++;
            case 0x13 -> {
                for (int n = c.readVarInt(); n > 0; n--) {
                    int id = c.readVarInt();
                    Seen e = players.remove(id);
                    mobLabels.remove(id);
                    if (e != null) totals.get(e.name).despawns++;
                }
            }
            case 0x15, 0x17 -> {
                Seen e = players.get(c.readVarInt());
                if (e == null) return;
                at(e, e.x + c.readByte() / 32.0, e.y + c.readByte() / 32.0, e.z + c.readByte() / 32.0);
                if (p.id == 0x17) { e.yaw = c.readByte(); e.pitch = c.readByte(); }
                moved(e);
            }
            case 0x16 -> {
                Seen e = players.get(c.readVarInt());
                if (e != null) { e.yaw = c.readByte(); e.pitch = c.readByte(); }
            }
            case 0x18 -> {
                Seen e = players.get(c.readVarInt());
                if (e == null) return;
                at(e, c.readInt() / 32.0, c.readInt() / 32.0, c.readInt() / 32.0);
                e.yaw = c.readByte(); e.pitch = c.readByte();
                moved(e);
            }
            case 0x19 -> {
                Seen e = players.get(c.readVarInt());
                if (e != null) e.headYaw = c.readByte();
            }
            case 0x1C -> {
                int id = c.readVarInt();
                Seen e = players.get(id);
                if (e != null) meta(e, c);
                else {
                    Seen other = new Seen(id, "", false);
                    meta(other, c);
                    if (other.labelShown) mobLabels.put(id, other.label);
                }
            }
            case 0x1D, 0x1E -> {
                Seen e = players.get(c.readVarInt());
                if (e != null && c.readByte() == 14) e.invisible = p.id == 0x1D;
            }
            case 0x22, 0x23 -> blockChanges++;
            case 0x25 -> cracks++;
            case 0x29 -> sounds.merge(c.readString(), 1, Integer::sum);
            case 0x2A -> particles++;
            case 0x38 -> tabList(c);
            case 0x3E -> team(c);
            case 0x40 -> closedBy = "kicked: " + c.readString();
            default -> { }
        }
    }

    private static void at(Seen e, double x, double y, double z) { e.x = x; e.y = y; e.z = z; }

    private void moved(Seen e) { e.moves++; totals.get(e.name).moves++; }

    private void meta(Seen e, ViaClientProbe.Cursor c) throws IOException {
        while (true) {
            int head = c.readUnsignedByte();
            if (head == 0x7F) return;
            int type = head >> 5, index = head & 0x1F;
            switch (type) {
                case 0 -> {
                    int v = c.readByte();
                    if (index == 0) {
                        if ((v & 2) != 0 && (e.flags & 2) == 0) {
                            e.sneaks++;
                            Totals t = totals.get(e.name);
                            if (t != null) t.sneaks++;
                        }
                        e.flags = v;
                        e.invisible = (v & 0x20) != 0;
                    } else if (index == 3) e.labelShown = v != 0;
                }
                case 1 -> c.readUnsignedShort();
                case 2 -> c.readInt();
                case 3 -> c.readFloat();
                case 4 -> {
                    String s = c.readString();
                    if (index == 2) e.label = s;
                }
                default -> { return; }   // an item: nothing after it is of interest here
            }
        }
    }

    private void team(ViaClientProbe.Cursor c) throws IOException {
        String team = c.readString();
        int action = c.readByte();
        if (action != 0 && action != 2) return;
        String shown = c.readString(), prefix = c.readString(), suffix = c.readString();
        if (team.length() > 16 || shown.length() > 32 || prefix.length() > 16 || suffix.length() > 16) malformed++;
        c.readByte();
        c.readString();
        c.readByte();
        if (action == 2) {
            for (String[] tag : tags.values()) if (tag[2].equals(team)) { tag[0] = prefix; tag[1] = suffix; }
            return;
        }
        for (int n = c.readVarInt(); n > 0; n--) tags.put(c.readString(), new String[]{prefix, suffix, team});
    }

    private void tabList(ViaClientProbe.Cursor c) throws IOException {
        int action = c.readVarInt();
        for (int n = c.readVarInt(); n > 0; n--) {
            UUID id = new UUID(c.readLong(), c.readLong());
            if (action == 0) {
                String name = c.readString(), texture = null;
                for (int props = c.readVarInt(); props > 0; props--) {
                    String key = c.readString(), value = c.readString();
                    if (c.readBoolean()) c.readString();
                    if (key.equals("textures")) texture = value;
                }
                c.readVarInt();
                c.readVarInt();
                if (c.readBoolean()) c.readString();
                tab.put(id, new String[]{name, texture});
            } else if (action == 4) {
                tab.remove(id);
            } else {
                return;
            }
        }
    }

    @Override public void close() {
        closed = true;
        try { sock.close(); } catch (IOException ignored) { }
    }
}
