package net.h2020.minestom;

import net.h2020.minestom.ai.brain.BaseBrain;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import net.minestom.server.timer.TaskSchedule;
import org.yaml.snakeyaml.Yaml;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Idle bots standing around in each lobby (config {@code core.lobby-bots}, default 15 like the Bukkit server).
 * They spawn staggered after boot, a void guard puts any that fall out back on the hub spawn, and churn from
 * finished games is trimmed back to twice the configured count.
 */
public final class LobbyBots {

    public static final int DEFAULT_TARGET = 15;
    private static final Random RND = new Random();
    private static volatile int target = DEFAULT_TARGET;
    private static boolean scheduled;

    private LobbyBots() { }

    public static int target() { return target; }

    /** Start the staggered fill task. Skipped in selftest runs so the headless checks stay deterministic. */
    public static synchronized void install() {
        target = readTarget();
        if (scheduled) return;
        scheduled = true;
        if (System.getProperty("lattice.selftest") != null) return;
        MinecraftServer.getSchedulerManager().buildTask(LobbyBots::tick)
                .delay(TaskSchedule.tick(40))
                .repeat(TaskSchedule.tick(5)).schedule();
    }

    /** The configured per-lobby count from config.yml's core.lobby-bots (or bots.lobby-bots), default 15. */
    public static int readTarget() {
        Path file = Path.of(System.getProperty("lattice.config", "run/plugins/Lattice/config.yml"));
        try {
            if (!Files.isRegularFile(file)) return DEFAULT_TARGET;
            Object root = new Yaml().load(Files.readString(file, StandardCharsets.UTF_8));
            if (!(root instanceof Map<?, ?> m)) return DEFAULT_TARGET;
            Object v = null;
            if (m.get("core") instanceof Map<?, ?> core) v = core.get("lobby-bots");
            if (v == null && m.get("bots") instanceof Map<?, ?> bots) v = bots.get("lobby-bots");
            if (v instanceof Number n) return Math.max(0, n.intValue());
            return DEFAULT_TARGET;
        } catch (Throwable t) {
            return DEFAULT_TARGET;
        }
    }

    private static void tick() {
        int t = target;
        if (t <= 0) return;
        List<String> families = new ArrayList<>();
        families.add(Lobby.MAIN);
        for (String f : Lobby.GAME_FAMILIES) families.add(f);
        for (String family : families) {
            InstanceContainer inst = Lobby.instanceFor(family);
            Pos spawn = Lobby.spawnFor(family);
            if (inst == null || spawn == null) continue;
            guard(inst, spawn);
            int count = countIn(inst);
            int cap = Math.max(10, t * 2);
            if (count < t) {
                Bot b = BotRegistry.spawn(inst, randomSpot(inst, spawn));
                if (b != null && count + 1 == t)
                    System.out.println("[bots] lobby " + family.toLowerCase(Locale.ROOT) + ": " + t + " bots");
            } else if (count > cap) {
                List<Bot> idle = new ArrayList<>();
                for (Bot b : BotRegistry.all()) if (b.entity().getInstance() == inst) idle.add(b);
                for (int i = 0; i < Math.min(3, idle.size() - cap); i++)
                    BotRegistry.remove(idle.get(RND.nextInt(idle.size())));
            }
        }
    }

    /** Keep lobby bots from falling out of the hub forever (the core void guard only watches real players). */
    private static void guard(Instance inst, Pos spawn) {
        double floor = Math.max(1, spawn.y() - 25);
        for (Bot b : BotRegistry.all()) {
            if (b.isRemoved() || b.entity().getInstance() != inst) continue;
            Pos at = b.entity().getPosition();
            if (at.y() > floor) continue;
            if (b.brain() instanceof BaseBrain bb) bb.onTeleported();
            b.entity().teleport(spawn);
            b.entity().setVelocity(net.minestom.server.coordinate.Vec.ZERO);
        }
    }

    /** Number of registered bots currently standing in this instance. */
    public static int countIn(Instance inst) {
        int n = 0;
        for (Bot b : BotRegistry.all()) if (!b.isRemoved() && b.entity().getInstance() == inst) n++;
        return n;
    }

    /**
     * Spawn or remove idle bots in a lobby so it holds exactly {@code n}. Returns the change. Used by the
     * scheduled fill and by the selftest.
     */
    public static int setCount(InstanceContainer inst, String family, int n) {
        if (inst == null) return 0;
        Pos spawn = Lobby.spawnFor(family);
        if (spawn == null) return 0;
        int want = Math.max(0, n);
        List<Bot> current = new ArrayList<>();
        for (Bot b : BotRegistry.all()) if (!b.isRemoved() && b.entity().getInstance() == inst) current.add(b);
        int diff = want - current.size();
        if (diff > 0) {
            for (int i = 0; i < diff; i++) BotRegistry.spawn(inst, randomSpot(inst, spawn));
        } else if (diff < 0) {
            for (int i = 0; i < -diff && i < current.size(); i++)
                BotRegistry.remove(current.get(current.size() - 1 - i));
        }
        return diff;
    }

    /** A walkable spot within ~8 blocks of the lobby spawn, falling back to the spawn itself. */
    private static Pos randomSpot(Instance inst, Pos spawn) {
        int sy = (int) Math.floor(spawn.y());
        for (int attempt = 0; attempt < 20; attempt++) {
            double x = spawn.x() + RND.nextDouble() * 16 - 8;
            double z = spawn.z() + RND.nextDouble() * 16 - 8;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            for (int y = sy + 3; y >= sy - 8 && y > 1; y--) {
                Block below = inst.getBlock(bx, y - 1, bz);
                Block at = inst.getBlock(bx, y, bz);
                Block up = inst.getBlock(bx, y + 1, bz);
                if (below != null && below.solid() && !below.liquid()
                        && at != null && at.air() && up != null && up.air()) {
                    return new Pos(bx + 0.5, y, bz + 0.5, RND.nextFloat() * 360f - 180f, 0f);
                }
            }
        }
        return spawn;
    }
}
