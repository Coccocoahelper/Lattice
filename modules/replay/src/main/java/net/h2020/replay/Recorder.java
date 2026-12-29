package net.h2020.replay;

import net.h2020.api.core.LegacyIds;
import net.h2020.api.core.Worlds;
import io.github.term4.polyp.api.event.explosion.ExplosionEvent;
import io.github.term4.polyp.api.event.projectile.ProjectileHitEvent;
import io.github.term4.polyp.api.event.projectile.ProjectileLaunchEvent;
import net.h2020.minestom.Games;
import net.h2020.minestom.LatticeContext;
import net.h2020.minestom.LatticeGame;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.EquipmentSlot;
import net.minestom.server.entity.ItemEntity;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.metadata.display.BlockDisplayMeta;
import net.minestom.server.event.entity.EntityDamageEvent;
import net.minestom.server.event.instance.InstanceBlockUpdateEvent;
import net.minestom.server.event.item.ItemDropEvent;
import net.minestom.server.event.item.PickupItemEvent;
import net.minestom.server.event.item.PlayerFinishItemUseEvent;
import net.minestom.server.event.player.PlayerBlockBreakEvent;
import net.minestom.server.event.player.PlayerBlockPlaceEvent;
import net.minestom.server.event.player.PlayerChatEvent;
import net.minestom.server.event.player.PlayerCommandEvent;
import net.minestom.server.event.player.PlayerHandAnimationEvent;
import net.minestom.server.event.player.PlayerStartDiggingEvent;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.potion.PotionEffect;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Records every game at 20 frames a second: where each player was, which way they looked, their health, whether they
 * were crouched and what they were holding. The JSONL format is the Bukkit module's, so existing recordings still
 * play and the viewer/training tools read both.
 *
 * <p>Port notes: actions are collected from Minestom events (block place/break, swing, hurt, consume, item drop and
 * pickup, start digging, chat) and Polyp's projectile events. Blocks that change without a player event (explosions,
 * the other half of a bed, pop-up towers) are taken from the instance itself.
 */
public final class Recorder {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    public static final int HZ_TICKS = 1;
    public static final long MAX_GAME_MS = 25L * 60L * 1000L;
    public static final int KEEP = 200;

    private static final Logger LOG = Logger.getLogger("Lattice");
    private static final Map<String, BufferedWriter> OPEN = new ConcurrentHashMap<String, BufferedWriter>();
    private static final Map<String, Long> START = new ConcurrentHashMap<String, Long>();
    private static final Map<String, Long> LAST = new ConcurrentHashMap<String, Long>();
    private static final Map<UUID, Integer> FLAGS = new ConcurrentHashMap<UUID, Integer>();
    /** Per recording: equipment is written when it changes, and a new file has to start with all of it. */
    private static final Map<String, Map<UUID, int[]>> LAST_EQ = new ConcurrentHashMap<String, Map<UUID, int[]>>();
    /** Block changes a player event already wrote, until the instance reports the same change. */
    private static final Map<Instance, Map<BlockVec, Block>> WRITTEN =
            Collections.synchronizedMap(new WeakHashMap<Instance, Map<BlockVec, Block>>());
    private static final Map<String, Integer> spoken = new ConcurrentHashMap<String, Integer>();
    private static final Map<String, Object> LOCKS = new ConcurrentHashMap<String, Object>();
    private static File dir;
    private static final String ARENA = "arena";
    private static Games games;
    private static long frames;

    private Recorder() {}

    public static void install(LatticeContext ctx, File dataFolder) {
        games = ctx.games();
        dir = new File(dataFolder, "replays/games");
        if (!dir.isDirectory()) dir.mkdirs();
        register(ctx);
    }

    /** Redirect recordings (selftest uses a scratch folder). */
    public static void setDir(File d) { dir = d; }

    private static void register(LatticeContext ctx) {
        ctx.events().addListener(PlayerBlockPlaceEvent.class, e -> {
            if (e.isCancelled() || e.getPlayer() == null) return;
            block(e.getPlayer(), e.getInstance(), e.getBlockPosition(), e.getBlock(), true);
        });
        ctx.events().addListener(PlayerBlockBreakEvent.class, e -> {
            if (e.isCancelled() || e.getPlayer() == null) return;
            block(e.getPlayer(), e.getInstance(), e.getBlockPosition(), e.getBlock(), false);
        });
        ctx.events().addListener(InstanceBlockUpdateEvent.class, e -> {
            if (e.getInstance() == null) return;
            Map<BlockVec, Block> written = WRITTEN.get(e.getInstance());
            BlockVec pos = e.getBlockPosition();
            if (written != null && e.getBlock().compare(written.getOrDefault(pos, Block.BARRIER))) {
                written.remove(pos);
                return;
            }
            block(keyForWorld(e.getInstance()), "", pos, e.getBlock(), !e.getBlock().air());
        });
        ctx.events().addListener(PlayerHandAnimationEvent.class, e -> flag(e.getPlayer(), 1));
        ctx.events().addListener(EntityDamageEvent.class, e -> {
            if (e.isCancelled()) return;
            if (e.getEntity() instanceof Player p) flag(p, 2);
        });
        ctx.events().addListener(PlayerFinishItemUseEvent.class, e -> flag(e.getPlayer(), 4));
        ctx.events().addListener(ProjectileLaunchEvent.class, e -> {
            if (!e.isCancelled() && e.shooter() instanceof Player p)
                launched(p, e.projectile().getEntityType(), e.spawnPos(), e.velocity());
        });
        ctx.events().addListener(ProjectileHitEvent.class, e -> {
            if (e.isCancelled() || !(e.shooter() instanceof Player p) || e.hitPoint() == null) return;
            event(p, "[\"ph\"," + n(e.hitPoint().x()) + "," + n(e.hitPoint().y()) + "," + n(e.hitPoint().z()) + "]");
        });
        ctx.events().addListener(ExplosionEvent.class, e -> {
            String key = e.isCancelled() ? null : keyForWorld(e.instance());
            if (key != null) write(key, "[\"x\"," + n(e.center().x()) + "," + n(e.center().y()) + "," + n(e.center().z()) + "]");
        });
        ctx.events().addListener(PickupItemEvent.class, e -> {
            if (e.isCancelled() || !(e.getLivingEntity() instanceof Player p)) return;
            Pos at = e.getItemEntity().getPosition();
            event(p, "[\"ir\"," + n(at.x()) + "," + n(at.y()) + "," + n(at.z()) + "]");
        });
        ctx.events().addListener(PlayerStartDiggingEvent.class, e -> {
            if (e.isCancelled() || e.getPlayer() == null) return;
            Player p = e.getPlayer();
            BlockVec pos = e.getBlockPosition();
            event(p, "[\"br\"," + pos.blockX() + "," + pos.blockY() + "," + pos.blockZ() + ",20]");
        });
        ctx.events().addListener(ItemDropEvent.class, e -> {
            if (e.isCancelled() || e.getPlayer() == null) return;
            Player p = e.getPlayer();
            int packed = LegacyIds.packed(e.getItemStack());
            int id = packed / 100, data = packed % 100;
            Pos at = p.getPosition().add(0, p.getEyeHeight() - 0.3, 0);
            event(p, "[\"i\"," + n(at.x()) + "," + n(at.y()) + "," + n(at.z()) + "," + id + "," + data + "]");
        });
        ctx.events().addListener(PlayerChatEvent.class, e -> {
            if (e.isCancelled()) return;
            chat(e.getPlayer().getInstance(), e.getPlayer().getUsername(), e.getRawMessage(), "chat");
        });
        ctx.events().addListener(PlayerCommandEvent.class, e -> {
            String m = e.getCommand();
            if (m == null) return;
            if (m.startsWith("/")) m = m.substring(1);
            int sp = m.indexOf(' ');
            if (sp < 0) return;
            String cmd = m.substring(0, sp).toLowerCase(Locale.ROOT);
            if (!cmd.equals("shout") && !cmd.equals("sh")) return;
            chat(e.getPlayer().getInstance(), e.getPlayer().getUsername(), m.substring(sp + 1), "shout");
        });
    }

    /** Velocity in blocks per tick, as the Bukkit recorder wrote it. */
    private static void launched(Player p, EntityType type, Pos at, Vec velocity) {
        event(p, "[\"p\"," + n(at.x()) + "," + n(at.y()) + "," + n(at.z()) + "," + n(velocity.x()) + "," + n(velocity.y())
                + "," + n(velocity.z()) + ",\"" + type.key().value().toUpperCase(Locale.ROOT) + "\"]");
    }

    public static File dir() { return dir; }
    public static long frames() { return frames; }

    public static void shutdown() {
        for (BufferedWriter w : OPEN.values()) { try { w.close(); } catch (Throwable ignored) { } }
        OPEN.clear();
    }

    /** Called every server tick by ReplayModule's scheduler. */
    public static void tick() {
        if (games == null || dir == null) return;
        long now = System.currentTimeMillis();
        for (Map.Entry<net.minestom.server.instance.InstanceContainer, Object> e : games.entries().entrySet()) {
            Instance inst = e.getKey();
            Object g = e.getValue();
            String id = ReplayGames.idOf(g, inst);
            Long start = START.get(id);
            if (start == null) {
                boolean practice = "PRACTICE".equals(ReplayGames.family(g));
                if (!ReplayGames.hasBot(inst) && !(practice && !inst.getPlayers().isEmpty())) continue;
                start = now;
                START.put(id, start);
                open(id, g, inst);
            }
            if (now - start > MAX_GAME_MS) { close(id); continue; }
            Long last = LAST.get(id);
            if (last != null && now - last < 45) continue;
            LAST.put(id, now);
            frame(g, inst, id, now - start);
        }
        Instance arena = Worlds.arenaInstance();
        if (arena != null && !arena.getPlayers().isEmpty()) {
            Long start = START.get(ARENA);
            if (start == null) { START.put(ARENA, now); openWorld(arena); start = now; }
            Long last = LAST.get(ARENA);
            if (last == null || now - last >= 45) { LAST.put(ARENA, now); frame(null, arena, ARENA, now - start); }
        } else if (OPEN.containsKey(ARENA)) {
            close(ARENA);
        }
        Set<String> live = new HashSet<String>();
        for (Object g : games.all()) live.add(ReplayGames.idOf(g, null));
        for (String id : new ArrayList<String>(OPEN.keySet())) {
            if (ARENA.equals(id)) continue;
            if (!live.contains(id)) close(id);
        }
    }

    private static void openWorld(Instance inst) {
        try {
            File f = new File(dir, ARENA + "-" + (System.currentTimeMillis() / 1000L) + ".jsonl");
            BufferedWriter w = new BufferedWriter(new FileWriter(f, false));
            w.write("{\"h\":1,\"g\":\"" + ARENA + "\",\"map\":\"" + esc(inst.getDimensionName())
                    + "\",\"type\":\"arena\",\"npcs\":[]}\n");
            OPEN.put(ARENA, w);
        } catch (Throwable ignored) { }
    }

    private static void open(String id, Object g, Instance inst) {
        try {
            LOG.info("[replay] recording " + id + " type=" + ReplayGames.typeId(g)
                    + " players=" + inst.getPlayers().size());
            File f = new File(dir, id + ".jsonl");
            BufferedWriter w = new BufferedWriter(new FileWriter(f, false));
            StringBuilder h = new StringBuilder("{\"h\":1,\"g\":\"" + id + "\",\"map\":\""
                    + esc(ReplayGames.mapName(g)) + "\",\"type\":\"" + esc(ReplayGames.typeId(g)) + "\",\"npcs\":[");
            boolean first = true;
            for (Entity e : inst.getEntities()) {
                if (e instanceof Player || e instanceof ItemEntity) continue;
                String type = e.getEntityType().key().value().toUpperCase(Locale.ROOT);
                if (type.equals("ARROW") || type.equals("SPECTRAL_ARROW") || type.equals("SNOWBALL")
                        || type.equals("EGG") || type.equals("ENDER_PEARL") || type.equals("FIREBALL")) continue;
                String name = e.getCustomName() == null ? "" : LEGACY.serialize(e.getCustomName());
                if (e.getEntityMeta() instanceof BlockDisplayMeta display) name = display.getBlockStateId().name();
                // a countdown would stand still for the whole replay
                if (type.equals("ARMOR_STAND") && (name.isEmpty() || name.contains("Spawns in"))) continue;
                if (!first) h.append(',');
                first = false;
                Pos l = e.getPosition();
                h.append("[\"").append(type).append("\",\"")
                        .append(Math.round(l.x() * 100.0) / 100.0).append("\",\"")
                        .append(Math.round(l.y() * 100.0) / 100.0).append("\",\"")
                        .append(Math.round(l.z() * 100.0) / 100.0).append("\",\"")
                        .append(Math.round(l.yaw())).append("\",\"")
                        .append(esc(name)).append("\"]");
            }
            h.append("]}");
            w.write(h.toString());
            w.write('\n');
            OPEN.put(id, w);
            prune();
        } catch (Throwable t) {
            LOG.warning("[replay] could not record " + id + ": " + t);
        }
    }

    private static void flag(Player p, int bit) {
        if (p == null) return;
        Integer v = FLAGS.get(p.getUuid());
        FLAGS.put(p.getUuid(), (v == null ? 0 : v) | bit);
    }

    public static void chat(Instance w, String speaker, String text, String kind) {
        if (w == null || text == null) return;
        String key = keyForWorld(w);
        if (key == null) return;
        BufferedWriter out = OPEN.get(key);
        Long start = START.get(key);
        if (out == null || start == null) return;
        if (spoken.getOrDefault(key, 0) > 4000) return;
        spoken.merge(key, 1, Integer::sum);
        Object lock = LOCKS.computeIfAbsent(key, k -> new Object());
        synchronized (lock) {
            try {
                out.write("{\"t\":" + (System.currentTimeMillis() - start) + ",\"c\":[\""
                        + esc(speaker) + "\",\"" + esc(text) + "\",\"" + esc(kind == null ? "chat" : kind) + "\"]}\n");
                out.flush();
            } catch (Throwable ignored) { }
        }
    }

    static String keyForWorld(Instance w) {
        if (w == null) return null;
        if (games != null) {
            for (Map.Entry<net.minestom.server.instance.InstanceContainer, Object> e : games.entries().entrySet()) {
                if (e.getKey() == w) return ReplayGames.idOf(e.getValue(), w);
            }
        }
        if (Worlds.isArena(w)) return ARENA;
        return null;
    }

    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c == '\n') b.append("\\n");
            else if (c == '\r') b.append("\\r");
            else if (c == '\t') b.append("\\t");
            else if (c < 0x20) b.append(' ');
            else b.append(c);
        }
        return b.toString();
    }

    public static void serverLine(Instance w, String text) {
        if (w == null || text == null || text.isEmpty()) return;
        chat(w, "", text, "server");
    }

    static void event(Player p, String body) {
        if (p == null) return;
        String key = keyFor(p);
        if (key != null) write(key, body);
    }

    private static void write(String key, String body) {
        BufferedWriter w = OPEN.get(key);
        Long start = START.get(key);
        if (w == null || start == null) return;
        Object lock = LOCKS.computeIfAbsent(key, k -> new Object());
        synchronized (lock) {
            try {
                w.write("{\"t\":" + (System.currentTimeMillis() - start) + ",\"e\":" + body + "}\n");
            } catch (Throwable ignored) { }
        }
    }

    private static String keyFor(Player p) {
        if (p == null || games == null) return null;
        Object g = games.gameAt(p.getInstance());
        if (g != null) return ReplayGames.idOf(g, p.getInstance());
        if (Worlds.isArena(p.getInstance())) return ARENA;
        return null;
    }

    private static void block(Player p, Instance inst, BlockVec pos, Block block, boolean place) {
        if (p == null || pos == null) return;
        String key = keyFor(p);
        if (key == null || !OPEN.containsKey(key)) return;
        WRITTEN.computeIfAbsent(inst, i -> new ConcurrentHashMap<BlockVec, Block>()).put(pos, place ? block : Block.AIR);
        block(key, p.getUsername(), pos, block, place);
    }

    private static void block(String key, String who, BlockVec pos, Block block, boolean place) {
        if (key == null) return;
        BufferedWriter w = OPEN.get(key);
        Long start = START.get(key);
        if (w == null || start == null) return;
        int[] idData = LegacyIds.blockPacked(block);
        int id = idData[0], data = idData[1];
        long t = System.currentTimeMillis() - start;
        Object lock = LOCKS.computeIfAbsent(key, k -> new Object());
        synchronized (lock) {
            try {
                w.write("{\"t\":" + t + ",\"b\":[" + pos.blockX() + "," + pos.blockY() + "," + pos.blockZ() + ","
                        + (place ? id : 0) + "," + data + "," + (place ? 0 : id) + ",\"" + esc(who) + "\"]}\n");
            } catch (Throwable ignored) { }
        }
    }

    private static void frame(Object g, Instance inst, String id, long t) {
        BufferedWriter w = OPEN.get(id);
        if (w == null) return;
        StringBuilder sb = new StringBuilder(512);
        sb.append("{\"t\":").append(t).append(",\"p\":[");
        boolean first = true;
        Map<UUID, int[]> lastEq = LAST_EQ.computeIfAbsent(id, k -> new HashMap<UUID, int[]>());
        for (Player p : inst.getPlayers()) {
            if (!lastEq.containsKey(p.getUuid())) skin(id, p);
            boolean gone = p.isDead() || g instanceof LatticeGame game && game.isGhost(p);
            String team = g == null ? "-" : ReplayGames.teamOf(g, p);
            Pos l = p.getPosition();
            ItemStack heldStack = p.getInventory().getItemStack(p.getHeldSlot());
            int[] eq = {
                    LegacyIds.packed(heldStack),
                    LegacyIds.packed(p.getEquipment(EquipmentSlot.HELMET)),
                    LegacyIds.packed(p.getEquipment(EquipmentSlot.CHESTPLATE)),
                    LegacyIds.packed(p.getEquipment(EquipmentSlot.LEGGINGS)),
                    LegacyIds.packed(p.getEquipment(EquipmentSlot.BOOTS))
            };
            int[] prevEq = lastEq.get(p.getUuid());
            int[] outEq = new int[5];
            for (int k = 0; k < 5; k++) outEq[k] = prevEq != null && prevEq[k] == eq[k] ? -1 : eq[k];
            lastEq.put(p.getUuid(), eq);
            Integer f = FLAGS.remove(p.getUuid());
            int flags = f == null ? 0 : f;
            if (p.hasEffect(PotionEffect.INVISIBILITY)) flags |= 8;
            if (!first) sb.append(',');
            first = false;
            sb.append("[\"").append(esc(p.getUsername())).append("\",\"").append(team).append("\",")
                    .append(round(l.x())).append(',').append(round(l.y())).append(',').append(round(l.z())).append(',')
                    .append(Math.round(l.yaw())).append(',').append(Math.round(l.pitch())).append(',')
                    .append(gone ? 0 : Math.max(1, Math.round(p.getHealth()))).append(',')
                    .append(p.isSneaking() ? 1 : 0).append(',').append(outEq[0]).append(',')
                    .append(outEq[1]).append(',').append(outEq[2]).append(',').append(outEq[3]).append(',')
                    .append(outEq[4]).append(',').append(flags).append(']');
        }
        sb.append("]}");
        Object lock = LOCKS.computeIfAbsent(id, k -> new Object());
        synchronized (lock) {
            try {
                w.write(sb.toString());
                w.write('\n');
                frames++;
            } catch (Throwable ignored) { }
        }
    }

    /** {"s":[name,texture,signature]}: once per player, ahead of the first frame that has them. */
    private static void skin(String id, Player p) {
        BufferedWriter w = OPEN.get(id);
        if (w == null || p.getSkin() == null || p.getSkin().textures() == null) return;
        String signature = p.getSkin().signature() == null ? "" : p.getSkin().signature();
        synchronized (LOCKS.computeIfAbsent(id, k -> new Object())) {
            try {
                w.write("{\"s\":[\"" + esc(p.getUsername()) + "\",\"" + esc(p.getSkin().textures()) + "\",\""
                        + esc(signature) + "\"]}\n");
            } catch (Throwable ignored) { }
        }
    }

    private static void close(String id) {
        Object lock = LOCKS.computeIfAbsent(id, k -> new Object());
        BufferedWriter w;
        synchronized (lock) {
            w = OPEN.remove(id);
            START.remove(id);
            LAST.remove(id);
            LAST_EQ.remove(id);
            if (w != null) {
                try {
                    w.write("{\"end\":1}\n");
                    w.close();
                } catch (Throwable ignored) { }
            }
        }
        if (w != null) prune();
    }

    private static void prune() {
        try {
            File[] files = dir.listFiles();
            if (files == null || files.length <= KEEP) return;
            List<File> list = new ArrayList<File>();
            for (File f : files) if (f.getName().endsWith(".jsonl")) list.add(f);
            list.sort(new Comparator<File>() {
                @Override public int compare(File a, File b) { return Long.compare(a.lastModified(), b.lastModified()); }
            });
            long total = 0;
            for (File f : list) total += f.length();
            long capBytes = 2L * 1024 * 1024 * 1024;
            int i = 0;
            while (i < list.size() - 1 && (list.size() - i > KEEP || total > capBytes)) {
                total -= list.get(i).length();
                list.get(i).delete();
                i++;
            }
        } catch (Throwable ignored) { }
    }

    private static String n(double v) { return String.valueOf(Math.round(v * 100.0) / 100.0); }
    private static String round(double v) { return String.valueOf(Math.round(v * 100.0) / 100.0); }
}
