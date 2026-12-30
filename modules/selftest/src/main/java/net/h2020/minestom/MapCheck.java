package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.collision.Shape;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Loads every map as a game does and walks it: {@code -Dlattice.mapcheck=<regex of family/name>}. SkyWars: each cage
 * hangs in open air over its own island, opens, and whoever falls out of it lands on ground and gets to the chests.
 * Bed Wars: everybody stands on ground, the beds are whole, forge, shop, upgrades and bed are open and within a walk of
 * the spawn, the shared generators too have ground, and no team has it farther than the others. Prints a line for every map that is wrong and a sum.
 */
final class MapCheck {

    private MapCheck() { }

    static boolean run(MapCatalog catalog) {
        String want = System.getProperty("lattice.mapcheck");
        if (want == null) return false;
        Map<String, int[]> sum = new TreeMap<>();
        for (MapInfo m : catalog.allIncludingDisabled()) {
            if (m.isLobby() || !(m.family() + "/" + m.name()).matches(want)) continue;
            int[] n = sum.computeIfAbsent(m.family(), k -> new int[3]);
            if (SlimeWorldBuilder.slimeFile(slime(), m.family(), m.name()) == null) { n[2]++; continue; }
            List<String> wrong = wrong(m);
            n[wrong.isEmpty() ? 0 : 1]++;
            if (!wrong.isEmpty()) System.out.println("[mapcheck] " + m.family() + "/" + m.name() + " | " + String.join("; ", wrong));
        }
        sum.forEach((f, n) -> System.out.println("[mapcheck] sum " + f + ": " + n[0] + " right, " + n[1] + " wrong, " + n[2] + " without a world"));
        return true;
    }

    private static Path slime() { return Path.of(System.getProperty("lattice.slime", "slime_worlds")); }

    static List<String> wrong(MapInfo m) {
        InstanceContainer world = MinecraftServer.getInstanceManager().createInstanceContainer();
        Arena arena = new Arena(m, world, slime());
        try {
            return switch (m.family()) {
                case "SKYWARS" -> skywars(m, arena);
                case "BEDWARS" -> bedwars(m, arena);
                case "DUELS" -> duels(m, arena);
                default -> List.of();
            };
        } catch (RuntimeException e) {
            return List.of("the check failed: " + e);
        } finally {
            MinecraftServer.getInstanceManager().unregisterInstance(world);
        }
    }

    // ------------------------------------------------------------------------------------------------------- SkyWars

    private static List<String> skywars(MapInfo m, Arena arena) {
        List<String> out = new ArrayList<>();
        SkywarsGame game = new SkywarsGame(arena, false, "teams_normal");
        List<Pos> spawns = game.spawns();
        InstanceContainer w = arena.instance();
        if (game.spawnsFromBounds() > 0) out.add(game.spawnsFromBounds() + " cage points are missing or out of the world");
        if (spawns.size() < 2) out.add(spawns.size() + " islands");
        for (int i = 0; i < spawns.size(); i++) limits(m, "island " + i, new double[]{spawns.get(i).x(), spawns.get(i).y(), spawns.get(i).z()}, out);
        for (int i = 0; i < spawns.size(); i++) {
            Pos p = game.cageAt(i), own = spawns.get(i);
            int x = p.blockX(), y = p.blockY(), z = p.blockZ();
            for (int j = 0; j < i; j++)
                if (Math.hypot(spawns.get(j).x() - p.x(), spawns.get(j).z() - p.z()) < 10) out.add("cages " + j + " and " + i + " are beside each other");
            Set<String> glass = new HashSet<>();
            for (int dx = -2; dx <= 2; dx++)
                for (int dz = -2; dz <= 2; dz++)
                    for (int up = -1; up <= 3; up++) if (block(w, own.blockX() + dx, y + up, own.blockZ() + dz).name().contains("glass")) glass.add("");
            if (!glass.isEmpty()) out.add("island " + i + " is still in the world's own cage");
            // both members of a team, each in a column of the 2x2 cage
            for (int member = 0; member < 2; member++) {
                String who = "island " + i + (member == 0 ? "" : " second player");
                int bx = x + member, bz = z + member, blocked = 0;
                for (int up = 0; up < 3; up++) if (!open(w, bx, y + up, bz)) blocked++;
                if (blocked > 0) { out.add(who + " starts inside a block"); continue; }
                int feet = y;
                while (feet > 0 && open(w, bx, feet - 1, bz)) feet--;
                if (feet == 0) { out.add(who + " falls into the void"); continue; }
                int drop = y - feet;
                if (drop < 3 || drop > 20) out.add(who + " starts " + drop + " blocks over the ground");
                Block floor = block(w, bx, feet - 1, bz);
                if (floor.name().contains("lava") || block(w, bx, feet, bz).name().contains("lava") || floor.name().contains("cactus"))
                    out.add(who + " lands in " + floor.name());
                Set<Long> walk = walk(w, bx, feet, bz, 30, 12);
                if (walk.size() < 20) out.add(who + " lands on " + walk.size() + " blocks of ground");
                int chests = 0;
                for (double[] c : m.pointsOf("island." + i + ".chests")) {
                    if (!block(w, (int) c[0], (int) c[1], (int) c[2]).name().contains("chest")) out.add("island " + i + " has no chest at its chest point");
                    else if (near(walk, c, 3)) chests++;
                }
                if (chests == 0) out.add(who + " reaches no chest");
            }
        }
        Set<String> all = new HashSet<>();
        for (Map.Entry<String, List<double[]>> e : m.allPoints().entrySet())
            if (e.getKey().endsWith("chests"))
                for (double[] c : e.getValue()) if (!all.add(c[0] + " " + c[1] + " " + c[2])) out.add("a chest belongs to two islands");
        game.shutdown();
        return out;
    }

    // ---------------------------------------------------------------------------------------------------------- Duels

    private static List<String> duels(MapInfo m, Arena arena) {
        List<String> out = new ArrayList<>();
        InstanceContainer w = arena.instance();
        double[] a = first(m, "duel.spawn.a"), b = first(m, "duel.spawn.b");
        if (a == null || b == null) return List.of("a spawn is missing");
        double apart = Math.hypot(a[0] - b[0], a[2] - b[2]);
        if (apart < 5) out.add("the players start " + Math.round(apart) + " blocks apart");
        int[] feet = new int[2];
        for (int i = 0; i < 2; i++) {
            double[] p = i == 0 ? a : b;
            String who = "spawn " + (i == 0 ? "a" : "b");
            int x = (int) Math.floor(p[0]), y = (int) Math.floor(p[1]), z = (int) Math.floor(p[2]);
            if (!open(w, x, y, z) || !open(w, x, y + 1, z)) { out.add(who + " is inside " + block(w, x, y, z).name()); continue; }
            feet[i] = y;
            while (feet[i] > 0 && open(w, x, feet[i] - 1, z)) feet[i]--;
            if (feet[i] == 0) { out.add(who + " is over the void"); continue; }
            if (y - feet[i] > 2) out.add(who + " is " + (y - feet[i]) + " blocks over the ground");
            int ground = walk(w, x, feet[i], z, 12, 3).size();
            if (ground < 12) out.add(who + " has " + ground + " blocks of ground");
        }
        if (out.isEmpty() && Math.abs(feet[0] - feet[1]) > 3) out.add("one starts " + Math.abs(feet[0] - feet[1]) + " blocks higher");
        return out;
    }

    // ------------------------------------------------------------------------------------------------------- Bed Wars

    private static final String[] AT_HOME = {"generator", "shop", "upgrades", "bed"};

    private static List<String> bedwars(MapInfo m, Arena arena) {
        List<String> out = new ArrayList<>();
        InstanceContainer w = arena.instance();
        Set<String> teams = new java.util.TreeSet<>();
        for (String key : m.allPoints().keySet()) if (key.startsWith("team.")) teams.add(key.split("\\.")[1]);
        if (teams.size() < 2) out.add(teams.size() + " teams");
        Map<String, Map<String, double[]>> far = new TreeMap<>();
        for (String team : teams) {
            double[] s = first(m, "team." + team + ".spawn");
            if (s == null) { out.add(team + " has no spawn"); continue; }
            limits(m, team, s, out);
            String at = place(w, s, 1, true);
            if (at != null) { out.add(team + " spawn " + at); continue; }
            int x = (int) Math.floor(s[0]), y = (int) Math.floor(s[1]), z = (int) Math.floor(s[2]);
            if (open(w, x, y - 1, z) && !stands(w, x, y, z)) y--;
            Set<Long> walk = walk(w, x, y, z, 45, 4);
            if (walk.size() < 60) out.add(team + " spawn has " + walk.size() + " blocks of ground");
            bed(m, w, team, out);
            for (String kind : AT_HOME) {
                double[] p = first(m, "team." + team + "." + kind);
                if (p == null) { out.add(team + " has no " + kind); continue; }
                if (!kind.equals("bed") && (at = place(w, p, kind.equals("generator") ? 2 : 1, !kind.equals("generator"))) != null) out.add(team + " " + kind + " " + at);
                if (!near(walk, p, kind.equals("generator") ? 1 : 3)) out.add(team + " " + kind + " is out of a walk's reach from the spawn");
                far.computeIfAbsent(kind, k -> new TreeMap<>()).put(team, new double[]{Math.hypot(p[0] - s[0], p[2] - s[2]), p[1] - s[1]});
            }
        }
        far.forEach((kind, by) -> {
            double[] d = by.values().stream().mapToDouble(v -> v[0]).sorted().toArray(), h = by.values().stream().mapToDouble(v -> v[1]).sorted().toArray();
            by.forEach((team, v) -> {
                if (Math.abs(v[0] - d[d.length / 2]) > 3 || Math.abs(v[1] - h[h.length / 2]) > 2)
                    out.add(team + " " + kind + " is " + Math.round(v[0]) + " blocks from the spawn and " + Math.round(v[1]) + " up, the others' " + Math.round(d[d.length / 2]) + " and " + Math.round(h[h.length / 2]));
            });
        });
        for (String kind : new String[]{"diamond", "emerald"}) {
            List<double[]> all = m.pointsOf("gen." + kind);
            if (all.isEmpty()) out.add("no " + kind + " generator");
            for (double[] p : all) {
                String at = place(w, p, 3, false);
                if (at != null) out.add(kind + " " + Math.round(p[0]) + " " + Math.round(p[1]) + " " + Math.round(p[2]) + " " + at);
            }
        }
        return out;
    }

    /** Where the limits of the map would keep players from building: over their base, and on the way to the middle. */
    private static void limits(MapInfo m, String team, double[] s, List<String> out) {
        int over = m.buildLimit() > 0 ? m.buildLimit() - (int) s[1] : 99;
        if (over < 8) out.add(team + " can build " + over + " blocks over the spawn");
        if (m.buildFloor() > s[1] - 3) out.add(team + " cannot build under y " + m.buildFloor() + ", the spawn is at " + (int) s[1]);
        double[] min = m.boundsMin(), max = m.boundsMax();
        if (min == null || max == null) return;
        // the middle is the middle of everybody, not always zero
        double mx = 0, mz = 0;
        int all = 0;
        for (Map.Entry<String, List<double[]>> e : m.allPoints().entrySet()) {
            if (!(e.getKey().endsWith(".spawn") || e.getKey().endsWith(".cage"))) continue;
            for (double[] p : e.getValue()) { mx += p[0]; mz += p[2]; all++; }
        }
        if (all > 0) { mx /= all; mz /= all; }
        int shut = 0, n = (int) Math.hypot(s[0] - mx, s[2] - mz);
        for (int i = 0; i < n; i++) {
            double x = mx + (s[0] - mx) * i / n, z = mz + (s[2] - mz) * i / n;
            if (min[0] > max[0] || min[2] > max[2] || x < min[0] || x > max[0] || z < min[2] || z > max[2] || s[1] - 1 < min[1]) shut++;
        }
        if (shut > 0) out.add(team + " cannot build on " + shut + " of " + n + " blocks between spawn and middle");
    }

    private static double[] first(MapInfo m, String key) {
        List<double[]> all = m.pointsOf(key);
        return all.isEmpty() ? null : all.get(0);
    }

    /** What is wrong with standing (or lying) here, or null. */
    private static String place(InstanceContainer w, double[] p, int drop, boolean head) {
        int x = (int) Math.floor(p[0]), y = (int) Math.floor(p[1] + 0.01), z = (int) Math.floor(p[2]);
        if (!open(w, x, y, z)) return "is inside " + block(w, x, y, z).name().substring(10);
        if (head && !open(w, x, y + 1, z) && !climb(w, x, y + 1, z)) return "has its head inside " + block(w, x, y + 1, z).name().substring(10);
        for (int down = 0; down <= drop; down++) {
            if (height(w, x, y - down, z) > 0) return null;
            if (block(w, x, y - down, z).name().contains("lava")) return "is over lava";
        }
        for (int down = drop + 1; down < 12; down++) if (height(w, x, y - down, z) > 0) return "hangs " + (down - 1) + " blocks over the ground";
        return "is over the void";
    }

    private static void bed(MapInfo m, InstanceContainer w, String team, List<String> out) {
        List<double[]> bed = m.pointsOf("team." + team + ".bed");
        if (bed.size() != 2) { out.add(team + " bed has " + bed.size() + " points"); return; }
        Block[] b = new Block[2];
        for (int i = 0; i < 2; i++) {
            b[i] = block(w, (int) Math.floor(bed.get(i)[0]), (int) Math.floor(bed.get(i)[1]), (int) Math.floor(bed.get(i)[2]));
            if (!b[i].name().endsWith("_bed")) { out.add(team + " bed is " + b[i].name().substring(10)); return; }
        }
        double apart = Math.abs(bed.get(0)[0] - bed.get(1)[0]) + Math.abs(bed.get(0)[1] - bed.get(1)[1]) + Math.abs(bed.get(0)[2] - bed.get(1)[2]);
        if (apart != 1 || b[0].getProperty("part").equals(b[1].getProperty("part"))) out.add(team + " bed is not two halves of one bed");
    }

    // ------------------------------------------------------------------------------------------------------- walking

    /** Can a body be in this block? A carpet or a bottom slab is stood on, not stood in. */
    static boolean open(InstanceContainer w, int x, int y, int z) { return height(w, x, y, z) <= 0.5; }

    private static Block block(InstanceContainer w, int x, int y, int z) {
        return y < 0 || y > 255 || !w.isChunkLoaded(x >> 4, z >> 4) ? Block.AIR : w.getBlock(x, y, z);
    }

    private static double height(InstanceContainer w, int x, int y, int z) {
        Shape s = block(w, x, y, z).registry().collisionShape();
        return s.relativeEnd().y() <= s.relativeStart().y() ? 0 : s.relativeEnd().y();
    }

    private static boolean climb(InstanceContainer w, int x, int y, int z) {
        String n = block(w, x, y, z).name();
        return n.endsWith("ladder") || n.endsWith("vine") || n.endsWith("water");
    }

    private static boolean stands(InstanceContainer w, int x, int y, int z) {
        return open(w, x, y, z) && open(w, x, y + 1, z) && (!open(w, x, y - 1, z) || height(w, x, y, z) > 0 || climb(w, x, y, z));
    }

    static long cell(int x, int y, int z) { return ((long) (x + 32768) << 32) | ((long) (z + 32768) << 9) | y; }

    /** Every place a player gets to on foot from here without placing or breaking anything, up to a distance and never
     * falling farther than that many blocks: the first seconds of a SkyWars round have no fall damage. */
    static Set<Long> walk(InstanceContainer w, int x, int y, int z, int far, int fall) {
        Set<Long> seen = new HashSet<>();
        ArrayDeque<int[]> next = new ArrayDeque<>();
        next.add(new int[]{x, y, z});
        seen.add(cell(x, y, z));
        while (!next.isEmpty()) {
            int[] c = next.poll();
            if (climb(w, c[0], c[1], c[2])) step(w, seen, next, c[0], c[1] + 1, c[2]);
            for (int side = 0; side < 4; side++) {
                int nx = c[0] + (side == 0 ? 1 : side == 1 ? -1 : 0), nz = c[2] + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (Math.abs(nx - x) > far || Math.abs(nz - z) > far) continue;
                if (open(w, c[0], c[1] + 2, c[2])) step(w, seen, next, nx, c[1] + 1, nz);
                for (int down = 0; down <= fall; down++) {
                    if (!open(w, nx, c[1] - down, nz) || !open(w, nx, c[1] - down + 1, nz)) break;
                    if (step(w, seen, next, nx, c[1] - down, nz)) break;
                }
            }
        }
        return seen;
    }

    private static boolean step(InstanceContainer w, Set<Long> seen, ArrayDeque<int[]> next, int x, int y, int z) {
        if (y < 1 || y > 254 || !stands(w, x, y, z)) return false;
        if (seen.add(cell(x, y, z))) next.add(new int[]{x, y, z});
        return true;
    }

    /** Is a point within arm's reach of somewhere in this walk? */
    static boolean near(Set<Long> walk, double[] p, int reach) {
        int x = (int) Math.floor(p[0]), y = (int) Math.floor(p[1]), z = (int) Math.floor(p[2]);
        for (int dx = -reach; dx <= reach; dx++)
            for (int dz = -reach; dz <= reach; dz++)
                for (int dy = -Math.max(2, reach); dy <= 2; dy++)
                    if (y + dy > 0 && walk.contains(cell(x + dx, y + dy, z + dz))) return true;
        return false;
    }
}
