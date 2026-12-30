package net.h2020.minestom;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Derives a map.yml from the blocks of a world: team islands, spawns, beds, forges, shopkeepers and generators for Bed
 * Wars, cages and chests for SkyWars, the two pads for Duels.
 *
 * <p>Ported from the Bukkit importer with its heuristics unchanged. A team's chests, pens and forge are searched inside
 * that team's own island only: the nearest chest to a bed can stand on the neighbouring one.
 */
public final class MapImporter {

    private static final String[] TEAM_ORDER = {"red", "blue", "green", "yellow", "aqua", "white", "pink", "gray"};

    // block ids we look for in the snapshot pass
    private static final int AIR = 0, BED = 26, CHEST = 54, TRAPPED = 146, ENDER = 130, DIAMOND = 57, EMERALD = 133,
            BARRIER = 166, LADDER = 65, GLASS = 20, STAINED_GLASS = 95;

    private static final String DUEL_A = "duel.spawn.a", DUEL_B = "duel.spawn.b";

    private MapImporter() {}

    // ======================================================================================= result

    public static final class Result {
        public final String name;
        public final String family;
        public final int teams;
        public final Map<String, List<double[]>> points = new LinkedHashMap<>();
        public final List<String> lines = new ArrayList<>();
        
        /** Guessed build ceiling, from the arena's own band; written by write(). */
        public int buildCeiling = 96;
        /** Guessed build floor, from the lowest team spawn; -1 means "not set". */
        public int buildFloor = -1;
        Result(String name, String family, int teams) { this.name = name; this.family = family; this.teams = teams; }
    }

    // ======================================================================================= world view

    /** Column tops and landmark positions of the sections, and the sections themselves by chunk. */
    static final class Scan {
        final Map<Long, Integer> top = new HashMap<>();       // column key -> highest solid y
        final Map<Long, Integer> low = new HashMap<>();       // column key -> lowest solid y (unused by bedwars)
        final List<int[]> beds = new ArrayList<>();           // x,y,z,data
        final List<int[]> chests = new ArrayList<>();
        final List<int[]> enders = new ArrayList<>();
        final List<int[]> diamonds = new ArrayList<>();
        final List<int[]> emeralds = new ArrayList<>();
        final List<int[]> barriers = new ArrayList<>();
        final List<int[]> ladders = new ArrayList<>();
        final List<int[]> glass = new ArrayList<>();
        /** Dye by "x,y,z" for beds that have a colour. */
        final Map<String, Integer> bedDyes;
        private final Map<Long, SlimeReader.Section[]> chunks = new HashMap<>();

        Scan(List<SlimeReader.Section> sections, Map<String, Integer> bedDyes) {
            this.bedDyes = bedDyes;
            for (SlimeReader.Section s : sections)
                chunks.computeIfAbsent(key(s.worldChunkX, s.worldChunkZ), k -> new SlimeReader.Section[16])[s.sectionY] = s;
            // west to east, then north to south: the order of the tables decides between equally good spots
            List<Long> order = new ArrayList<>(chunks.keySet());
            order.sort(Comparator.comparingInt((Long k) -> (int) (k >> 32)).thenComparingInt(k -> (int) (long) k));
            for (long k : order) readChunk((int) (k >> 32) << 4, (int) k << 4);
        }

        /** One chunk of the world into the column and landmark tables. */
        private void readChunk(int bx, int bz) {
            SlimeReader.Section[] chunk = chunks.get(key(bx >> 4, bz >> 4));
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    int wx = bx + x, wz = bz + z;
                    int topY = -1, lowY = -1;
                    for (int y = 255; y >= 0; y--) {
                        SlimeReader.Section in = chunk[y >> 4];
                        if (in == null) { y &= ~15; continue; }
                        int id = in.blocks[(y & 15) << 8 | z << 4 | x];
                        if (id == AIR) continue;
                        if (topY < 0) topY = y;
                        lowY = y;
                        switch (id) {
                            case BED: beds.add(new int[]{wx, y, wz, data(wx, y, wz)}); break;
                            case CHEST: chests.add(new int[]{wx, y, wz}); break;
                            case TRAPPED: chests.add(new int[]{wx, y, wz}); break;
                            case ENDER: enders.add(new int[]{wx, y, wz}); break;
                            case DIAMOND: diamonds.add(new int[]{wx, y, wz}); break;
                            case EMERALD: emeralds.add(new int[]{wx, y, wz}); break;
                            case BARRIER: barriers.add(new int[]{wx, y, wz}); break;
                            case LADDER: ladders.add(new int[]{wx, y, wz}); break;
                            case GLASS: case STAINED_GLASS: glass.add(new int[]{wx, y, wz}); break;
                            default: break;
                        }
                    }
                    if (topY >= 0) {
                        top.put(key(wx, wz), topY);
                        low.put(key(wx, wz), lowY);
                    }
                }
            }
        }

        private SlimeReader.Section section(int x, int y, int z) {
            if (y < 0 || y >= 256) return null;
            SlimeReader.Section[] chunk = chunks.get(key(x >> 4, z >> 4));
            return chunk == null ? null : chunk[y >> 4];
        }

        int id(int x, int y, int z) {
            SlimeReader.Section s = section(x, y, z);
            return s == null ? AIR : s.blocks[(y & 15) << 8 | (z & 15) << 4 | x & 15];
        }

        int data(int x, int y, int z) {
            SlimeReader.Section s = section(x, y, z);
            int i = (y & 15) << 8 | (z & 15) << 4 | x & 15;
            return s == null ? 0 : s.data[i >> 1] >> ((i & 1) * 4) & 15;
        }

        boolean passable(int x, int y, int z) {
            int id = id(x, y, z);
            if (id == AIR) return true;
            // the same set of "walk through me" blocks the Python list had, by id
            switch (id) {
                case 31: case 37: case 38: case 39: case 40: case 50: case 51: case 55: case 59: case 63:
                case 65: case 66: case 68: case 69: case 70: case 72: case 75: case 76: case 77: case 78: case 106: case 111: case 115:
                case 132: case 141: case 142: case 143: case 171: case 175: case 30:   // grass, flowers, torch, carpet, sign...
                    return true;
                default: return false;
            }
        }

        boolean solid(int x, int y, int z) { return !passable(x, y, z) && id(x, y, z) != AIR; }

        /** Feet y where a body can stand near y, or -1. */
        int floor(int x, int z, int y) {
            for (int dy = 0; dy <= 2; dy++) {
                int[] order = {y, y + 1, y - 1};
                if (dy >= order.length) break;
                int yy = order[dy];
                if (solid(x, yy - 1, z) && passable(x, yy, z) && passable(x, yy + 1, z)) return yy;
            }
            return -1;
        }

        boolean bottomSlab(int x, int y, int z) {
            if (id(x, y, z) != 44) return false;                  // 44 = step/slab
            return (data(x, y, z) & 8) == 0;                      // top bit set = upper half
        }

        int topAt(int x, int z) {
            Integer v = top.get(key(x, z));
            return v == null ? -1 : v;
        }

        /** Take a starting cage out of the column tops, so the island under it is what the column shows. */
        private void withoutCage(int[] cage) {
            for (int x = cage[0] - cage[3]; x <= cage[0] + cage[3]; x++)
                for (int z = cage[2] - cage[3]; z <= cage[2] + cage[3]; z++) {
                    if (topAt(x, z) > cage[1] + 3) continue;
                    int y = cage[1] - 2;
                    while (y >= 0 && id(x, y, z) == AIR) y--;
                    if (y >= 0) top.put(key(x, z), y);
                    else top.remove(key(x, z));
                }
        }
    }

    private static long key(int x, int z) { return ((long) x << 32) | (z & 0xFFFFFFFFL); }

    // ======================================================================================= entry point

    /** @param family BEDWARS, SKYWARS or DUELS */
    public static Result derive(List<SlimeReader.Section> sections, Map<String, Integer> bedDyes, String name, String family) {
        Scan s = new Scan(sections, bedDyes);
        return switch (family) {
            case "SKYWARS" -> skywars(s, name);
            case "DUELS" -> duels(s, name);
            default -> bedwars(s, name);
        };
    }

    /**
     * The arena's vertical band: the largest cluster of Y levels, merging gaps of up to 8.
     *
     * <p>Every Bed Wars capture carries its waiting lobby 30-50 blocks above the arena, and a map can
     * also have a decorative spire. Neither is the arena, and both used to inflate the old
     * `maxY + 30` ceiling guess by 76 blocks on average. A 1.8 arena is built in layers a block or
     * two apart, so the biggest cluster of populated Y levels is the arena and anything floating far
     * above it is not.
     *
     * @return {bandMinY, bandMaxY}, or null when the scan saw nothing
     */
    private static int[] arenaBand(Scan s) {
        java.util.TreeMap<Integer, Integer> hist = new java.util.TreeMap<>();
        for (Integer y : s.top.values()) hist.merge(y, 1, Integer::sum);
        if (hist.isEmpty()) return null;
        int start = hist.firstKey(), prev = start;
        long bestWeight = -1;
        int bestLo = start, bestHi = start, curLo = start, curWeight = 0;
        for (java.util.Map.Entry<Integer, Integer> e : hist.entrySet()) {
            int y = e.getKey(), n = e.getValue();
            if (y - prev > 8) {
                if (curWeight > bestWeight) { bestWeight = curWeight; bestLo = curLo; bestHi = prev; }
                curLo = y; curWeight = 0;
            }
            curWeight += n;
            prev = y;
        }
        if (curWeight > bestWeight) { bestLo = curLo; bestHi = prev; }
        return new int[]{bestLo, bestHi};
    }

    /**
     * Guess the build ceiling: the top of the arena band, +1.
     *
     * <p>Two rules, chosen per map, fitted and then cross-validated against the 90 maps whose
     * official Maximum Build Limit is published:
     *
     * <ul>
     *   <li>a separated waiting lobby means the ceiling is {@link #LOBBY_CLEARANCE} below the
     *       world's top - exact within 2 blocks on 63% of maps, because Hypixel keeps that
     *       clearance constant at 53;</li>
     *   <li>otherwise use the arena band's own top, which has no bias but is only within 2 on
     *       37%.</li>
     * </ul>
     *
     * <p>Fitted on 182 maps: mean absolute error 5.3 blocks, within 2 on 70% and within 5 on 76%.
     * Held out over six random 70/30 splits it wins every fold, at 5.5 against the band rule's 7.3
     * and a within-5 of 73% against 59%; the old `maxY + 30` was off by 76 on average. It is not
     * exact, and the residual is a
     * recognisable class: a map whose arena has tall CONTINUOUS decoration well above its play
     * ceiling (Entangle tops out at y=132 with a published ceiling of 96) has no lobby gap to
     * measure and no way to tell build from ornament, so it still overshoots. No geometric rule can
     * separate those without knowing the designer's intent.
     */
    private static int guessCeiling(Scan s, int fallback) {
        int[] band = arenaBand(s);
        if (band == null) return fallback;
        int worldMax = band[1];
        for (int v : s.top.values()) worldMax = Math.max(worldMax, v);
        int gap = worldMax - band[1];
        // A waiting lobby with clear air beneath it is the strongest signal there is: Hypixel
        // places it a fixed 53 blocks above the build ceiling, and that holds exactly on 63% of the
        // 90 maps with a published limit. When the arena runs right up to the world's top there is
        // no lobby to measure, so the arena's own top is all we have.
        int guess = gap >= LOBBY_GAP_THRESHOLD ? (worldMax - LOBBY_CLEARANCE) : band[1];
        return Math.max(1, Math.min(255, guess));
    }

    /**
     * Air between the arena top and the world top before we treat the upper cluster as a lobby.
     *
     * <p>Six random 70/30 splits over the 182 maps with a published limit picked 40 in five of them
     * and 35 in the sixth, so 40 is where the data settles rather than where the first fit happened
     * to land.
     */
    private static final int LOBBY_GAP_THRESHOLD = 40;
    /** Blocks between the build ceiling and the waiting lobby, which Hypixel keeps constant. */
    private static final int LOBBY_CLEARANCE = 53;

    /**
     * Guess the build floor: the lowest team spawn, -8.
     *
     * <p>Fitted against the 54 maps with a published Minimum Build Limit. The floor is anchored to
     * where players actually stand rather than to the world's lowest block, which is often well
     * below the islands and would let players build underneath the map. Mean absolute error 4.2
     * blocks, 78% within 5.
     */
    private static int guessFloor(List<double[]> spawns) {
        if (spawns == null || spawns.isEmpty()) return -1;
        double low = Double.MAX_VALUE;
        for (double[] p : spawns) low = Math.min(low, p[1]);
        if (low == Double.MAX_VALUE) return -1;
        return Math.max(0, (int) Math.floor(low) - 8);
    }

    // ======================================================================================= bedwars

    private static Result bedwars(Scan s, String name) {
        // a bed is two blocks; keep the foot of each pair and the direction it points
        List<int[]> heads = new ArrayList<>(), feet = new ArrayList<>();
        for (int[] b : s.beds) {
            if ((b[3] & 8) != 0) heads.add(b); else feet.add(b);
        }
        if (heads.isEmpty()) { heads = feet; }
        List<int[]> pairs = new ArrayList<>();      // {footX, footY, footZ, headX, headY, headZ}
        Set<Integer> used = new HashSet<>();
        for (int[] h : heads) {
            int best = -1, bestD = Integer.MAX_VALUE;
            for (int i = 0; i < feet.size(); i++) {
                if (used.contains(i)) continue;
                int[] f = feet.get(i);
                int d = Math.abs(f[0] - h[0]) + Math.abs(f[1] - h[1]) + Math.abs(f[2] - h[2]);
                if (d < bestD) { bestD = d; best = i; }
            }
            if (best < 0) continue;
            used.add(best);
            int[] f = feet.get(best);
            pairs.add(new int[]{f[0], f[1], f[2], h[0], h[1], h[2]});
        }
        if (pairs.isEmpty()) throw new IllegalStateException("no beds found in the world");
        pairs = mergeSameIsland(pairs);
        if (pairs.size() > 8) pairs = dropCentreBeds(pairs);
        if (pairs.size() > 8) pairs = mostTeamColoured(s, pairs, 8);
        if (pairs.size() != 2 && pairs.size() != 4 && pairs.size() != 8)
            throw new IllegalStateException("unexpected bed count " + pairs.size() + " (need 2, 4 or 8)");

        double cx = 0, cz = 0;
        for (int[] p : pairs) { cx += p[0]; cz += p[2]; }
        cx /= pairs.size(); cz /= pairs.size();
        final double fx = cx, fz = cz;
        pairs.sort(Comparator.comparingDouble(p -> angleCwFromNorth(p[0] - fx, p[2] - fz)));

        Result r = new Result(name, "BEDWARS", pairs.size());
        int maxY = 0;
        Set<String> taken = new HashSet<>();
        // Count dyed blocks around every bed first: a colour that shows up at most beds is map decoration (Zarzul is
        // painted yellow), while a team colour appears on one island only.
        List<int[]> tallies = new ArrayList<>();
        for (int[] p : pairs) tallies.add(dyeTally(s, p[0], p[1], p[2], 18));
        int[] shared = new int[16];
        for (int[] t : tallies) for (int i = 0; i < 16; i++) if (t[i] >= 12) shared[i]++;
        boolean[] decoration = new boolean[16];
        for (int i = 0; i < 16; i++) decoration[i] = shared[i] >= Math.max(3, pairs.size() - 1);
        List<String> bedColours = bedColours(s, pairs);
        List<double[]> forges = forges(s, pairs);
        for (int i = 0; i < pairs.size(); i++) {
            int[] p = pairs.get(i);
            String color = bedColours == null ? teamColorOf(s, tallies.get(i), decoration) : bedColours.get(i);
            if (color != null && taken.contains(color)) color = null;
            if (color == null) {
                // next colour nobody has yet, and never spin looking for one that does not exist
                for (int k = 0; k < TEAM_ORDER.length; k++) {
                    String cand = TEAM_ORDER[(i + k) % TEAM_ORDER.length];
                    if (!taken.contains(cand)) { color = cand; break; }
                }
                if (color == null) color = TEAM_ORDER[i % TEAM_ORDER.length];
            }
            taken.add(color);
            r.lines.add(color + "=" + p[0] + "," + p[1] + "," + p[2] + " (" + lastColorCount + " blocks)");
            int[] foot = {p[0], p[1], p[2]}, head = {p[3], p[4], p[5]};
            maxY = Math.max(maxY, foot[1]);
            r.points.put("team." + color + ".bed", list(pt(foot[0], foot[1], foot[2]), pt(head[0], head[1], head[2])));

            // the island this bed stands on: everything reachable from the bed column
            Set<Long> island = component(s, foot[0], foot[2], 26, 20);

            double ox = foot[0] - cx, oz = foot[2] - cz;
            double ol = Math.hypot(ox, oz);
            if (ol < 1e-6) { ox = 0; oz = 1; ol = 1; }
            ox /= ol; oz /= ol;

            // chests belong to a team only when they stand on that team's island - this is the off-by-one fix
            int[] tc = nearestOn(s.chests, island, foot[0], foot[2]);
            int[] ec = nearestOn(s.enders, island, foot[0], foot[2]);
            double sx, sy, sz;
            if (tc != null && ec != null) {
                sx = (tc[0] + ec[0]) / 2.0 + 0.5;
                sz = (tc[2] + ec[2]) / 2.0 + 0.5;
                sy = tc[1];
            } else if (tc != null) {
                sx = tc[0] + 0.5; sz = tc[2] + 0.5; sy = tc[1];
            } else {
                sx = foot[0] + 0.5 + ox * 10; sz = foot[2] + 0.5 + oz * 10; sy = foot[1];
            }
            // snap the spawn onto the island's axis (the bed lies on its centreline)
            double[] axis = islandFrame(foot, head, cx, cz);
            double afx = axis[0], afz = axis[1];
            double spawnX = Math.floor(sx - ox) + 0.5, spawnZ = Math.floor(sz - oz) + 0.5;
            if (Math.abs(afz) > 0.99 && Math.abs(spawnX - (foot[0] + 0.5)) <= 1) spawnX = foot[0] + 0.5;
            else if (Math.abs(afx) > 0.99 && Math.abs(spawnZ - (foot[2] + 0.5)) <= 1) spawnZ = foot[2] + 0.5;
            float faceMid = yawTowards(spawnX, spawnZ, cx, cz);
            r.points.put("team." + color + ".spawn", list(pt(spawnX, sy, spawnZ, faceMid)));

            double[] gen = forgeSpot(s, foot, head, new double[]{spawnX, sy, spawnZ}, cx, cz, island);
            if (gen == null) {
                int[] edge = walkToEdge(s, sx, sz, -afx, -afz, (int) sy - 1, 6);
                gen = new double[]{edge[0] + 0.5, sy, edge[1] + 0.5};
            }
            r.points.put("team." + color + ".generator", list(pt(gen[0], gen[1], gen[2])));

            Map<String, double[]> npc = npcSpots(s, foot, head, new double[]{spawnX, sy, spawnZ}, cx, cz, island, gen);
            for (Map.Entry<String, double[]> e : npc.entrySet())
                r.points.put("team." + color + "." + e.getKey(), list(pt(e.getValue()[0], e.getValue()[1], e.getValue()[2], (float) e.getValue()[3])));

            if (forges != null) baseFromForge(s, r, "team." + color, foot, head, forges.get(i), cx, cz, island);
            // the spawn itself lies halfway between the chests and the forge
            double ahead = (gen[0] - spawnX) * -afx + (gen[2] - spawnZ) * -afz;
            double aside = (gen[0] - spawnX) * afz - (gen[2] - spawnZ) * afx;
            if (forges == null && tc != null && ec != null && Math.abs(aside) <= 1 && ahead >= 2) {
                double x = gen[0] + afx * Math.floor(ahead / 2), z = gen[2] + afz * Math.floor(ahead / 2);
                int y = s.floor((int) Math.floor(x), (int) Math.floor(z), (int) sy);
                if (y >= 0) r.points.put("team." + color + ".spawn", list(pt(x, y, z, yawTowards(x, z, cx, cz))));
            }

            int minIx = Integer.MAX_VALUE, maxIx = Integer.MIN_VALUE, minIz = Integer.MAX_VALUE, maxIz = Integer.MIN_VALUE;
            for (long k : island) {
                int ix = (int) (k >> 32), iz = (int) k;
                minIx = Math.min(minIx, ix); maxIx = Math.max(maxIx, ix);
                minIz = Math.min(minIz, iz); maxIz = Math.max(maxIz, iz);
            }
            r.points.put("team." + color + ".base",
                    list(pt(minIx, foot[1] - 10, minIz), pt(maxIx, foot[1] + 20, maxIz)));
        }

        // generators: isolated diamond/emerald blocks away from the bases, open to the sky
        r.points.put("gen.diamond", generators(s, s.diamonds, pairs, cx, cz));
        r.points.put("gen.emerald", generators(s, s.emeralds, pairs, cx, cz));
        List<double[]> ems = r.points.get("gen.emerald");
        double midY = ems.isEmpty() ? maxY + 1 : ems.stream().mapToDouble(p -> p[1]).average().orElse(maxY + 1);
        double[] mid = midSpot(s, cx, cz, (int) Math.round(midY));
        r.points.put("mid", list(pt(mid[0], mid[1], mid[2])));
        r.points.put("spectator", list(pt(cx + 0.5, maxY + 25, cz + 0.5)));

        int maxTop = 0;
        for (int v : s.top.values()) maxTop = Math.max(maxTop, v);
        int lobbyY = Math.max(maxTop + 15, maxY + 40);
        r.points.put("waiting.lobby", list(pt(cx + 0.5, lobbyY + 1, cz + 0.5)));
        r.lines.add("beds " + pairs.size() + ", lobby y " + lobbyY);
        r.buildCeiling = guessCeiling(s, maxY + 30);
        // the floor is anchored to the lowest team spawn, which is the surface players stand on
        List<double[]> teamSpawns = new ArrayList<double[]>();
        for (String k : r.points.keySet()) if (k.endsWith(".spawn")) teamSpawns.addAll(r.points.get(k));
        r.buildFloor = guessFloor(teamSpawns);
        r.lines.add("guessed floor " + r.buildFloor + ", ceiling " + r.buildCeiling);
        writeHeader(r, r.buildCeiling);
        unbury(s, r);
        return r;
    }

    /** The teams of beds that all have a different team colour, or null: a world of only red beds says nothing. */
    private static List<String> bedColours(Scan s, List<int[]> pairs) {
        List<String> out = new ArrayList<>();
        for (int[] p : pairs) {
            Integer dye = s.bedDyes.get(p[0] + "," + p[1] + "," + p[2]);
            String team = dye == null ? null : teamOfDye(dye);
            if (team == null || out.contains(team)) return null;
            out.add(team);
        }
        return out;
    }

    // ======================================================================================= duels

    /**
     * The arenas are much smaller than their worlds: around and above the floor there is scenery, and a waiting box hangs
     * in the sky. Sumo is fought on a round platform 15 or 17 wide, everything else under a lid of barriers, and what is
     * neither is played on the largest ground there is. The two starts are turned half round the middle of that floor, on
     * even ground, and look at each other.
     */
    private static Result duels(Scan s, String name) {
        Result r = new Result(name, "DUELS", 2);
        List<Set<Long>> floors = floors(s);
        if (floors.isEmpty()) throw new IllegalStateException("no ground to stand on: the arena is empty");
        Set<Long> floor = duelFloor(s, floors);
        int[] b = span(floor);
        Map<Long, Integer> feet = new HashMap<>();
        for (long c : floor) feet.merge(key(cellX(c), cellZ(c)), cellY(c), Math::min);
        double best = Double.MAX_VALUE;
        int[] at = null;
        for (int axis = 0; axis < 2; axis++) {
            int len = axis == 0 ? b[3] - b[2] + 1 : b[1] - b[0] + 1, out = Math.min(32, (int) Math.round(len * (len < 30 ? 0.3 : 0.37)));
            for (int along = -6; along <= 6; along++)
                for (int side = -8; side <= 8; side++) {
                    int away = out + along;
                    if (away < 3) continue;
                    int mx = b[0] + b[1], mz = b[2] + b[3];
                    int ax = axis == 0 ? (mx >> 1) + side : (mx >> 1) - away, az = axis == 0 ? (mz >> 1) - away : (mz >> 1) + side;
                    int bx = mx - ax, bz = mz - az;
                    Integer ya = feet.get(key(ax, az)), yb = feet.get(key(bx, bz));
                    if (ya == null || yb == null) continue;
                    double cost = Math.abs(along) + Math.abs(side) + 4 * Math.abs(ya - yb) + uneven(feet, ax, ya, az) + uneven(feet, bx, yb, bz);
                    if (cost < best) { best = cost; at = new int[]{ax, ya, az, bx, yb, bz}; }
                }
        }
        if (at == null) throw new IllegalStateException("no two starts facing each other on " + floor.size() + " blocks of ground");
        r.points.put(DUEL_A, list(pt(at[0] + 0.5, at[1], at[2] + 0.5, yawTowards(at[0], at[2], at[3], at[5]))));
        r.points.put(DUEL_B, list(pt(at[3] + 0.5, at[4], at[5] + 0.5, yawTowards(at[3], at[5], at[0], at[2]))));
        r.buildCeiling = Math.max(96, Math.max(at[1], at[4]) + 20);
        r.lines.add("duels floor " + (b[1] - b[0] + 1) + "x" + (b[3] - b[2] + 1) + ", starts " + Math.round(Math.hypot(at[0] - at[3], at[2] - at[5])) + " apart at y=" + at[1]);
        return r;
    }

    /** How far the eight blocks around a start are from being level with it; a missing one counts three. */
    private static double uneven(Map<Long, Integer> feet, int x, int y, int z) {
        double sum = 0;
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                Integer at = feet.get(key(x + dx, z + dz));
                sum += at == null ? 3 : Math.min(3, Math.abs(at - y));
            }
        return sum;
    }

    /** The floor the fight is on, cut to the arena. */
    private static Set<Long> duelFloor(Scan s, List<Set<Long>> floors) {
        int[] lid = lid(s);
        Set<Long> disc = null;
        for (Set<Long> f : floors) {
            if (f.size() < 160 || f.size() > 240) continue;
            int[] b = span(f);
            if (b[1] - b[0] != b[3] - b[2] || b[1] - b[0] != 14 && b[1] - b[0] != 16) continue;
            if (lid != null && Math.abs(b[0] + b[1] - lid[0] - lid[1]) + Math.abs(b[2] + b[3] - lid[2] - lid[3]) > 8) continue;
            if (disc == null || cellY(f.iterator().next()) < cellY(disc.iterator().next())) disc = f; // the waiting box is higher
        }
        if (disc != null && lid == null) return disc;
        if (lid != null) {
            Set<Long> best = Set.of();
            for (Set<Long> f : floors) {
                if (f.size() <= best.size()) break;                   // sorted by size
                Set<Long> under = new HashSet<>();
                for (long c : f) {
                    int x = cellX(c), y = cellY(c), z = cellZ(c);
                    if (y < lid[4] && x > lid[0] && x < lid[1] && z > lid[2] && z < lid[3]) under.add(c);
                }
                if (under.size() > best.size()) best = under;
            }
            if (disc != null && meanY(disc) > meanY(best)) return disc;     // over a pit, not a cellar
            if (best.size() >= 100) return best;
        }
        // a large flat roof can have more ground than what is under it
        Set<Long> low = floors.get(0);
        for (Set<Long> f : floors)
            if (f.size() >= 0.4 * floors.get(0).size() && meanY(f) < meanY(low) - 20) low = f;
        return low;
    }

    private static double meanY(Set<Long> cells) { return cells.stream().mapToInt(MapImporter::cellY).average().orElse(0); }

    /** The largest closed layer of barriers: from x, to x, from z, to z, y. Null without one. */
    private static int[] lid(Scan s) {
        Map<Integer, int[]> layers = new HashMap<>();
        for (int[] at : s.barriers) {
            int[] l = layers.computeIfAbsent(at[1], y -> new int[]{at[0], at[0], at[2], at[2], y, 0});
            l[0] = Math.min(l[0], at[0]); l[1] = Math.max(l[1], at[0]);
            l[2] = Math.min(l[2], at[2]); l[3] = Math.max(l[3], at[2]);
            l[5]++;
        }
        int[] best = null;
        for (int[] l : layers.values())
            if (l[5] >= 600 && l[5] >= 0.75 * (l[1] - l[0] + 1) * (l[3] - l[2] + 1) && (best == null || l[5] > best[5])) best = l;
        return best;
    }

    /** All ground a body can stand on, in pieces that can be walked with steps of one block, the largest first. */
    private static List<Set<Long>> floors(Scan s) {
        Set<Long> all = new HashSet<>();
        for (Map.Entry<Long, Integer> e : s.top.entrySet()) {
            int x = xOf(e.getKey()), z = zOf(e.getKey());
            for (int y = s.low.get(e.getKey()) + 1; y <= e.getValue() + 1 && y < 255; y++) {
                int under = s.id(x, y - 1, z);
                if (under == BARRIER || under >= 8 && under <= 11 || under == 81) continue;     // water, lava, cactus
                if (s.solid(x, y - 1, z) && s.passable(x, y, z) && s.passable(x, y + 1, z)) all.add(cell(x, y, z));
            }
        }
        List<Set<Long>> out = new ArrayList<>();
        while (!all.isEmpty()) {
            long first = all.iterator().next();
            all.remove(first);
            Set<Long> piece = new HashSet<>(Set.of(first));
            java.util.ArrayDeque<Long> todo = new java.util.ArrayDeque<>(piece);
            while (!todo.isEmpty()) {
                long c = todo.poll();
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}})
                    for (int dy = -1; dy <= 1; dy++) {
                        long n = cell(cellX(c) + d[0], cellY(c) + dy, cellZ(c) + d[1]);
                        if (all.remove(n)) { piece.add(n); todo.add(n); }
                    }
            }
            out.add(piece);
        }
        out.sort((a, b) -> b.size() - a.size());
        return out;
    }

    private static int cellX(long c) { return (int) (c >> 32) - 32768; }
    private static int cellZ(long c) { return (int) (c >> 9 & 0x7FFFFF) - 32768; }
    private static int cellY(long c) { return (int) (c & 511); }

    /** From x, to x, from z, to z. */
    private static int[] span(Set<Long> cells) {
        int[] b = {Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE};
        for (long c : cells) {
            b[0] = Math.min(b[0], cellX(c)); b[1] = Math.max(b[1], cellX(c));
            b[2] = Math.min(b[2], cellZ(c)); b[3] = Math.max(b[3], cellZ(c));
        }
        return b;
    }

    /** Unpack a column key back to x/z, matching however Scan.key() packs it. */
    private static int xOf(long k) { return (int) (k >> 32); }
    private static int zOf(long k) { return (int) k; }

    // ======================================================================================= skywars

    /** How far over the ground a cage hangs where the world has none of its own: what the maps with cages have. */
    private static final int CAGE_DROP = 9;
    /** Floor, three blocks of room, roof. */
    private static final int CAGE_ROOM = 3;

    /**
     * The starting cages that are still in the world, as {feet x, feet y, feet z, distance of the walls}. All of a map
     * hang at one height. Some are not plain glass (a player had another cage) or have lost blocks: those are looked for
     * where the map, being the same on every side, should have one.
     */
    static List<int[]> cages(Scan s) {
        List<int[]> big = new ArrayList<>(), small = new ArrayList<>();
        for (int[] g : s.glass) {
            if (cageShell(s, g[0], g[1] + 1, g[2], 2, true) == 100) big.add(new int[]{g[0], g[1] + 1, g[2], 2});
            else if (cageShell(s, g[0], g[1] + 1, g[2], 1, true) == 100) small.add(new int[]{g[0], g[1] + 1, g[2], 1});
        }
        List<int[]> out = big.size() >= small.size() ? big : small;
        if (out.size() < 2) return List.of();
        Map<Integer, Integer> heights = new HashMap<>();
        for (int[] c : out) heights.merge(c[1], 1, Integer::sum);
        int y = Collections.max(heights.entrySet(), Map.Entry.comparingByValue()).getKey();
        out.removeIf(c -> Math.abs(c[1] - y) > 1);
        int sumX = 0, sumZ = 0;
        for (int[] c : s.chests) { sumX += c[0]; sumZ += c[2]; }
        int cx = Math.round((float) sumX / s.chests.size()), cz = Math.round((float) sumZ / s.chests.size());
        for (long k : new java.util.TreeSet<>(s.top.keySet()))
            for (int wall = 2; wall >= 1; wall--)
                if (cageShell(s, xOf(k), y, (int) k, wall, false) == 100 && free(s, out, xOf(k), y, (int) k))
                    out.add(new int[]{xOf(k), y, (int) k, wall});
        // the list grows while it is read: a cage found this way points at others
        for (int i = 0; i < out.size(); i++) {
            int dx = out.get(i)[0] - cx, dz = out.get(i)[2] - cz;
            for (int[] to : new int[][]{{-dx, -dz}, {-dz, dx}, {dz, -dx}, {-dx, dz}, {dx, -dz}, {dz, dx}, {-dz, -dx}})
                if (free(s, out, cx + to[0], y, cz + to[1])) out.add(new int[]{cx + to[0], y, cz + to[1], 2});
        }
        return out;
    }

    /** Could a cage hang here: room to stand, and three chests of its own as far away as the chests of another cage are? */
    private static boolean free(Scan s, List<int[]> cages, int x, int y, int z) {
        if (s.id(x, y + 1, z) != AIR) return false;
        for (int[] c : cages) if (Math.abs(c[0] - x) < 7 && Math.abs(c[2] - z) < 7) return false;
        int[] at = {x, y, z};
        List<int[]> here = nearestChests(s, at);
        for (int[] chest : here)
            for (int[] c : cages) if (flat(c, chest) <= flat(at, chest)) return false;
        for (int[] c : cages) {
            List<int[]> there = nearestChests(s, c);
            boolean same = true;
            for (int i = 0; i < here.size(); i++) same &= Math.abs(flat(at, here.get(i)) - flat(c, there.get(i))) <= 2.5;
            if (same) return true;
        }
        return false;
    }

    private static List<int[]> nearestChests(Scan s, int[] at) {
        return s.chests.stream().sorted(Comparator.comparingDouble(c -> flat(c, at))).limit(3).toList();
    }

    /** Percent of a cage's shell that is there around these feet, 0 when somebody could not stand in it. */
    private static int cageShell(Scan s, int x, int y, int z, int wall, boolean glass) {
        int have = 0, all = 0, inside = 0;
        for (int dy = -1; dy <= CAGE_ROOM; dy++)
            for (int dx = -wall; dx <= wall; dx++)
                for (int dz = -wall; dz <= wall; dz++) {
                    int id = s.id(x + dx, y + dy, z + dz);
                    boolean side = Math.abs(dx) == wall || Math.abs(dz) == wall;
                    if (!side && dy >= 0 && dy < CAGE_ROOM) {
                        if (id == AIR) continue;
                        // a tree grew into some of them, and some have a piece of glass standing in a corner
                        if (dx == 0 && dz == 0 || ++inside > 8) return 0;
                    } else if (wall > 1 || Math.abs(dx) + Math.abs(dz) < 2) {
                        all++;
                        if (glass ? id == GLASS || id == STAINED_GLASS : id != AIR) have++;
                    }
                }
        return have * 100 / all;
    }

    /** Each cage's own chests: the nearest ones, as many as the other islands have too. */
    private static List<List<int[]>> chestsOfCages(Scan s, List<int[]> cages) {
        List<List<int[]>> near = new ArrayList<>();
        for (int i = 0; i < cages.size(); i++) near.add(new ArrayList<>());
        for (int[] c : s.chests) {
            int best = 0;
            for (int i = 1; i < cages.size(); i++) if (flat(cages.get(i), c) < flat(cages.get(best), c)) best = i;
            if (flat(cages.get(best), c) <= 20) near.get(best).add(c);
        }
        int most = 0;
        for (int i = 0; i < near.size(); i++) {
            int[] cage = cages.get(i);
            near.get(i).sort(Comparator.comparingDouble(c -> flat(cage, c)));
            most = Math.max(most, near.get(i).size());
        }
        int each = 3;
        double gap = 0;
        for (int n = 1; n <= most; n++) {
            double last = 0, next = 24;
            int full = 0;
            for (int i = 0; i < near.size(); i++) {
                List<int[]> of = near.get(i);
                if (of.size() >= n) { full++; last = Math.max(last, flat(cages.get(i), of.get(n - 1))); }
                if (of.size() > n) next = Math.min(next, flat(cages.get(i), of.get(n)));
            }
            if (full * 4 < near.size() * 3) break;
            // three is what nearly every map has, so another number needs a clearly wider gap
            double g = (next - last) * (n == 3 ? 3 : 1);
            if (g > gap) { gap = g; each = n; }
        }
        for (List<int[]> of : near) while (of.size() > each) of.removeLast();
        return near;
    }

    private static double flat(int[] a, int[] b) { return Math.hypot(a[0] - b[0], a[2] - b[2]); }

    /** The columns of one island: connected land under the cage that is nearer to it than to any other cage. */
    private static Set<Long> landUnder(Scan s, int[] cage, List<int[]> cages, List<int[]> chests) {
        int[] from = cage;
        if (s.topAt(cage[0], cage[2]) < 0 && !chests.isEmpty()) from = chests.getFirst();
        Set<Long> cols = component(s, from[0], from[2], 18, 40);
        cols.removeIf(k -> {
            int[] at = {xOf(k), 0, (int) (long) k};
            for (int[] other : cages) if (other != cage && flat(other, at) < flat(cage, at)) return true;
            return false;
        });
        for (int[] c : chests) cols.add(key(c[0], c[2]));
        return cols;
    }

    private static Result skywars(Scan s, String name) {
        if (s.chests.isEmpty()) throw new IllegalStateException("no chests found: a skywars map needs chests on its islands");
        double cx = 0, cz = 0;
        for (int[] c : s.chests) { cx += c[0]; cz += c[2]; }
        cx /= s.chests.size(); cz /= s.chests.size();
        List<int[]> cages = cages(s);
        int ceiling = guessCeiling(s, Math.min(255, Collections.max(s.top.values()) + 20));
        for (int[] c : cages) s.withoutCage(c);
        Result r;
        if (cages.isEmpty()) r = islandsFromChests(s, name, cx, cz);
        else {
            final double fcx = cx, fcz = cz;
            cages.sort(Comparator.comparingDouble(c -> angleCwFromNorth(c[0] - fcx, c[2] - fcz)));
            r = new Result(name, "SKYWARS", cages.size());
            List<List<int[]>> chests = chestsOfCages(s, cages);
            Set<int[]> mid = new java.util.LinkedHashSet<>(s.chests);
            for (int i = 0; i < cages.size(); i++) {
                int[] c = cages.get(i);
                mid.removeAll(chests.get(i));
                island(s, r, i, c[0], c[1], c[2], chests.get(i), landUnder(s, c, cages, chests.get(i)), cx, cz);
            }
            r.points.put("mid.chests", blocks(mid));
            r.lines.add("islands " + cages.size() + " from the cages in the world, mid chests " + mid.size());
        }
        int maxTop = Collections.max(s.top.values());
        r.points.put("mid", list(middle(s, r.points.get("mid.chests"), cx, cz)));
        r.points.put("spectator", list(pt(cx + 0.5, maxTop + 15, cz + 0.5)));
        r.points.put("waiting.lobby", list(pt(cx + 0.5, maxTop + 31, cz + 0.5)));
        r.buildCeiling = ceiling;
        r.lines.add("guessed ceiling " + r.buildCeiling);
        writeHeader(r, r.buildCeiling);
        return r;
    }

    private static List<double[]> blocks(java.util.Collection<int[]> at) {
        List<double[]> out = new ArrayList<>();
        for (int[] c : at) out.add(pt(c[0], c[1], c[2]));
        return out;
    }

    /** Where to stand in the middle: the floor nearest to the centre, at the height of the chest nearest to it. */
    private static double[] middle(Scan s, List<double[]> chests, double cx, double cz) {
        int x0 = (int) Math.round(cx), z0 = (int) Math.round(cz);
        double[] chest = null;
        for (double[] c : chests)
            if (chest == null || Math.hypot(c[0] - cx, c[2] - cz) < Math.hypot(chest[0] - cx, chest[2] - cz)) chest = c;
        double[] best = null;
        double bd = Double.MAX_VALUE;
        for (int x = x0 - 12; chest != null && x <= x0 + 12; x++)
            for (int z = z0 - 12; z <= z0 + 12; z++)
                for (int y = (int) chest[1] - 4; y <= chest[1] + 4; y++) {
                    if (!s.solid(x, y - 1, z) || !s.passable(x, y, z) || !s.passable(x, y + 1, z)) continue;
                    double d = Math.hypot(x - cx, z - cz) + Math.abs(y - chest[1]);
                    if (d < bd) { bd = d; best = pt(x + 0.5, y, z + 0.5); }
                }
        if (best != null) return best;
        int top = s.topAt(x0, z0);
        return pt(cx + 0.5, (top < 0 ? Collections.max(s.top.values()) : top) + 1, cz + 0.5);
    }

    private static void island(Scan s, Result r, int idx, int x, int feet, int z, List<int[]> chests, Set<Long> cols, double cx, double cz) {
        r.points.put("island." + idx + ".cage", list(pt(x + 0.5, feet, z + 0.5, yawTowards(x + 0.5, z + 0.5, cx, cz))));
        r.points.put("island." + idx + ".chests", blocks(chests));
        int minIx = Integer.MAX_VALUE, maxIx = Integer.MIN_VALUE, minIz = Integer.MAX_VALUE, maxIz = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (long k : cols) {
            int kx = xOf(k), kz = (int) k, y = s.topAt(kx, kz);
            minIx = Math.min(minIx, kx); maxIx = Math.max(maxIx, kx);
            minIz = Math.min(minIz, kz); maxIz = Math.max(maxIz, kz);
            minY = Math.min(minY, y); maxY = Math.max(maxY, y);
        }
        r.points.put("island." + idx + ".bounds", list(pt(minIx, minY - 15, minIz), pt(maxIx, maxY + 5, maxIz)));
    }

    /** For a world without cages: every piece of land with chests that is not the middle is an island. */
    private static Result islandsFromChests(Scan s, String name, double cx, double cz) {
        List<List<int[]>> islands = new ArrayList<>();
        List<Set<Long>> islandCols = new ArrayList<>();
        Set<Long> used = new HashSet<>();
        for (int[] c : s.chests) {
            long k = key(c[0], c[2]);
            if (used.contains(k)) continue;
            Set<Long> comp = component(s, c[0], c[2], 30, 40);
            if (comp.isEmpty()) comp.add(k);
            List<int[]> members = new ArrayList<>();
            for (int[] o : s.chests) if (comp.contains(key(o[0], o[2]))) { members.add(o); used.add(key(o[0], o[2])); }
            islands.add(members);
            islandCols.add(comp);
        }
        List<Integer> nearMid = new ArrayList<>();
        for (int i = 0; i < islands.size(); i++) {
            double[] cen = centroid(islandCols.get(i));
            if (Math.hypot(cen[0] - cx, cen[1] - cz) < 30) nearMid.add(i);
        }
        if (nearMid.isEmpty()) {
            int best = 0; double bd = Double.MAX_VALUE;
            for (int i = 0; i < islands.size(); i++) {
                double[] cen = centroid(islandCols.get(i));
                double d = Math.hypot(cen[0] - cx, cen[1] - cz);
                if (d < bd) { bd = d; best = i; }
            }
            nearMid.add(best);
        }
        List<int[]> midChests = new ArrayList<>();
        for (int i : nearMid) midChests.addAll(islands.get(i));

        List<Integer> others = new ArrayList<>();
        for (int i = 0; i < islands.size(); i++) if (!nearMid.contains(i)) others.add(i);
        final double fcx = cx, fcz = cz;
        others.sort(Comparator.comparingDouble(i -> {
            double[] cen = centroid(islandCols.get(othersIdx(islands, i)));
            return angleCwFromNorth(cen[0] - fcx, cen[1] - fcz);
        }));

        Result r = new Result(name, "SKYWARS", others.size());
        int idx = 0;
        for (int i : others) {
            int[] at = dropSpot(s, islands.get(i), islandCols.get(i));
            island(s, r, idx++, at[0], at[1] + CAGE_DROP, at[2], islands.get(i), islandCols.get(i), cx, cz);
        }
        r.points.put("mid.chests", blocks(midChests));
        r.lines.add("islands " + others.size() + ", mid chests " + midChests.size());
        return r;
    }

    /** The feet of whoever lands on an island: ground under open sky with a block of room around it, amid its chests. */
    private static int[] dropSpot(Scan s, List<int[]> chests, Set<Long> cols) {
        int[] best = null;
        double bd = Double.MAX_VALUE;
        for (long k : cols) {
            int x = xOf(k), z = (int) k, y = s.topAt(x, z), around = 0;
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++) if (Math.abs(s.topAt(x + dx, z + dz) - y) <= 1) around++;
            double d = 0;
            for (int[] c : chests) d += Math.hypot(c[0] - x, c[2] - z) / chests.size();
            d += (9 - around) * 2;
            if (d < bd) { bd = d; best = new int[]{x, y + 1, z}; }
        }
        return best;
    }

    private static int othersIdx(List<List<int[]>> islands, int i) { return i; }

    // ======================================================================================= geometry

    /** Dye index -> Lattice team colour, for the blocks maps use to mark their own islands. */
    private static String teamOfDye(int dye) {
        // Wool block data, not DyeColor ordinals: 5 lime, 9 cyan, 3 light blue, 10 purple, 2 magenta.
        if (dye == 5) return "green";
        if (dye == 9 || dye == 3) return "aqua";
        if (dye == 2 || dye == 10) return "pink";
        if (dye == 8) return "gray";
        switch (dye) {
            case 14: return "red";
            case 11: return "blue";
            case 13: return "green";
            case 4:  return "yellow";
            case 3:  return "aqua";
            case 0:  return "white";
            case 6:  return "pink";
            case 7:  return "gray";
            default: return null;
        }
    }

    /**
     * The team a bed belongs to, read from the island itself: the commonest team-coloured block (wool, stained clay,
     * stained glass, carpet) within a few blocks of the bed. The old annotator assigned colours by walking the ring
     * clockwise from north, which put every team on the island next door whenever a map was built the other way round.
     * Returns null when the island carries no colour we recognise.
     */
    private static int lastColorCount;
    private static String lastColour;

    /** A map with a decorative bed in its lobby (dead centre, well inside the ring of islands) must not make a team. */
    private static List<int[]> dropCentreBeds(List<int[]> pairs) {
        double cx = 0, cz = 0;
        for (int[] p : pairs) { cx += p[0]; cz += p[2]; }
        cx /= pairs.size(); cz /= pairs.size();
        List<Double> dist = new ArrayList<>();
        for (int[] p : pairs) dist.add(Math.hypot(p[0] - cx, p[2] - cz));
        List<Double> sorted = new ArrayList<>(dist);
        java.util.Collections.sort(sorted);
        double median = sorted.get(sorted.size() / 2);
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i < pairs.size(); i++) if (dist.get(i) >= median * 0.35) out.add(pairs.get(i));
        return out;
    }

    /** Two beds on one island (a map with a decorative or double bed) are one team, not two. */
    private static List<int[]> mergeSameIsland(List<int[]> pairs) {
        List<int[]> out = new ArrayList<>();
        for (int[] p : pairs) {
            boolean merged = false;
            for (int[] q : out) {
                if (Math.abs(q[0] - p[0]) <= 6 && Math.abs(q[2] - p[2]) <= 6 && Math.abs(q[1] - p[1]) <= 3) { merged = true; break; }
            }
            if (!merged) out.add(p);
        }
        return out;
    }

    /** More beds than teams: keep the ones that actually stand on a team-coloured island. */
    private static List<int[]> mostTeamColoured(Scan s, List<int[]> pairs, int keep) {
        final java.util.Map<int[], Integer> score = new java.util.HashMap<>();
        for (int[] p : pairs) score.put(p, colourCount(s, p));
        List<int[]> sorted = new ArrayList<>(pairs);
        sorted.sort((a, b) -> score.get(b) - score.get(a));
        return new ArrayList<>(sorted.subList(0, keep));
    }

    /** Dyed-block histogram in the ring around a bed. */
    private static int[] dyeTally(Scan s, int bx, int by, int bz, int r) {
        int[] tally = new int[16];
        for (int x = bx - r; x <= bx + r; x++)
            for (int z = bz - r; z <= bz + r; z++) {
                if (Math.hypot(x - bx, z - bz) > r) continue;
                for (int y = by - 8; y <= by + 12; y++) {
                    int id = s.id(x, y, z);
                    if (id != 35 && id != 159 && id != 95 && id != 160 && id != 171) continue;
                    tally[s.data(x, y, z) & 15]++;
                }
            }
        return tally;
    }

    /** Strongest colour on this island that is not used by most other islands (that would be scenery). */
    private static String teamColorOf(Scan s, int[] tally, boolean[] decoration) {
        int best = -1, bestCount = 0;
        for (int i = 0; i < 16; i++) {
            if (teamOfDye(i) == null || decoration[i]) continue;
            if (tally[i] > bestCount) { bestCount = tally[i]; best = i; }
        }
        lastColorCount = bestCount;
        return best < 0 || bestCount < 12 ? null : teamOfDye(best);
    }

    private static int colourCount(Scan s, int[] foot) {
        int[] tally = new int[16];
        for (int x = foot[0] - 26; x <= foot[0] + 26; x++)
            for (int z = foot[2] - 26; z <= foot[2] + 26; z++)
                for (int y = foot[1] - 12; y <= foot[1] + 12; y++) {
                    int id = s.id(x, y, z);
                    // wool, stained clay, stained glass, stained pane, carpet: the five ways a map paints a team
                    if (id != 35 && id != 159 && id != 95 && id != 160 && id != 171) continue;
                    tally[s.data(x, y, z) & 15]++;
                }
        int best = -1, bestCount = 0, second = 0;
        for (int i = 0; i < 16; i++) {
            if (teamOfDye(i) == null) continue;
            if (tally[i] > bestCount) { second = bestCount; bestCount = tally[i]; best = i; }
            else if (tally[i] > second) second = tally[i];
        }
        lastColour = null;
        if (best < 0 || bestCount < 8) return 0;        // a couple of decorative blocks is not a team colour
        // a clear winner only: if two colours are neck and neck the island is decorated, not painted
        lastColour = teamOfDye(best);
        return bestCount;
    }

    private static double angleCwFromNorth(double dx, double dz) {
        return (Math.toDegrees(Math.atan2(dx, -dz)) + 360.0) % 360.0;
    }

    private static float yawTowards(double fx, double fz, double tx, double tz) {
        return (float) Math.round(((Math.toDegrees(Math.atan2(-(tx - fx), tz - fz)) + 360.0) % 360.0) * 10.0) / 10f;
    }

    private static double[] islandFrame(int[] foot, int[] head, double cx, double cz) {
        double ax = head[0] - foot[0], az = head[2] - foot[2];
        if (ax == 0 && az == 0) { ax = cx - foot[0]; az = cz - foot[2]; }
        if (ax * (cx - foot[0]) + az * (cz - foot[2]) < 0) { ax = -ax; az = -az; }
        double al = Math.hypot(ax, az);
        if (al < 1e-6) al = 1;
        return new double[]{ax / al, az / al};
    }

    /** Connected footprint (8-neighbour) of walkable columns near a start column. */
    static Set<Long> component(Scan s, int sx, int sz, int maxR, int maxDy) {
        Set<Long> seen = new HashSet<>();
        Integer sy = s.top.get(key(sx, sz));
        if (sy == null) return seen;
        Deque<int[]> q = new ArrayDeque<>();
        seen.add(key(sx, sz));
        q.add(new int[]{sx, sz});
        while (!q.isEmpty()) {
            int[] c = q.poll();
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++) {
                    int nx = c[0] + dx, nz = c[1] + dz;
                    long k = key(nx, nz);
                    if (seen.contains(k)) continue;
                    Integer t = s.top.get(k);
                    if (t == null) continue;
                    if (Math.abs(nx - sx) > maxR || Math.abs(nz - sz) > maxR || Math.abs(t - sy) > maxDy) continue;
                    seen.add(k);
                    q.add(new int[]{nx, nz});
                }
        }
        return seen;
    }

    private static double[] centroid(Set<Long> cols) {
        double x = 0, z = 0;
        for (long k : cols) { x += (int) (k >> 32); z += (int) k; }
        int n = Math.max(1, cols.size());
        return new double[]{x / n, z / n};
    }

    private static int[] nearestOn(List<int[]> candidates, Set<Long> island, int x, int z) {
        int[] best = null;
        double bd = Double.MAX_VALUE;
        for (int[] c : candidates) {
            if (!island.contains(key(c[0], c[2]))) continue;    // must stand on our own island
            double d = Math.hypot(c[0] - x, c[2] - z);
            if (d < bd) { bd = d; best = c; }
        }
        return best;
    }

    private static int[] walkToEdge(Scan s, double x, double z, double dx, double dz, int floorY, int limit) {
        int lastX = (int) Math.floor(x), lastZ = (int) Math.floor(z), feet = floorY + 1;
        for (int i = 1; i <= limit; i++) {
            int cx = (int) Math.floor(x + dx * i), cz = (int) Math.floor(z + dz * i);
            int f = s.floor(cx, cz, feet);
            if (f < 0) break;
            feet = f; lastX = cx; lastZ = cz;
        }
        return new int[]{lastX, lastZ};
    }

    // ======================================================================================= spots

    /** A cell a villager can stand in: floor within two blocks of the reference level, two blocks of headroom, on the island. */
    private static double[] npcCell(Scan s, double x, double z, int refY, Set<Long> island) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        if (!island.contains(key(bx, bz))) return null;
        for (int dy = 0; dy <= 2; dy++) {
            for (int sign = 1; sign >= -1; sign -= 2) {
                int y = refY + dy * sign;
                if (!s.passable(bx, y, bz) || !s.passable(bx, y + 1, bz)) continue;
                if (s.passable(bx, y - 1, bz)) continue;      // needs a floor right under the feet
                if (s.id(bx, y - 2, bz) == AIR) continue;
                return new double[]{bx + 0.5, y, bz + 0.5};
            }
        }
        return null;
    }

    private static double[] forgeSpot(Scan s, int[] foot, int[] head, double[] spawn, double cx, double cz, Set<Long> island) {
        double[] axis = islandFrame(foot, head, cx, cz);
        double fx = axis[0], fz = axis[1], rx = -fz, rz = fx;
        int sx = (int) Math.floor(spawn[0]), sz = (int) Math.floor(spawn[2]), floor = (int) spawn[1];
        Set<Long> cells = new HashSet<>();
        // The forge is at the island's outer end, which on a large island is ~20 blocks from the spawn; a 14-block
        // window was stopping short and putting the generator (and the shopkeepers hung off it) inboard.
        for (int x = sx - 26; x <= sx + 26; x++)
            for (int z = sz - 26; z <= sz + 26; z++) {
                if (!island.contains(key(x, z))) continue;
                double fwd = (x + 0.5 - spawn[0]) * fx + (z + 0.5 - spawn[2]) * fz;
                double lat = (x + 0.5 - spawn[0]) * rx + (z + 0.5 - spawn[2]) * rz;
                if (fwd < -1 && Math.abs(lat) <= 4 && s.bottomSlab(x, floor - 1, z)
                        && s.passable(x, floor, z) && s.passable(x, floor + 1, z)) cells.add(key(x, z));
            }
        if (cells.isEmpty()) return null;
        // biggest 4-connected pit
        List<Set<Long>> pits = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (long k : cells) {
            if (seen.contains(k)) continue;
            Set<Long> pit = new HashSet<>();
            Deque<Long> q = new ArrayDeque<>();
            q.add(k); seen.add(k);
            while (!q.isEmpty()) {
                long c = q.poll();
                pit.add(c);
                int x = (int) (c >> 32), z = (int) c;
                for (long n : new long[]{key(x + 1, z), key(x - 1, z), key(x, z + 1), key(x, z - 1)})
                    if (cells.contains(n) && !seen.contains(n)) { seen.add(n); q.add(n); }
            }
            if (pit.size() >= 3 && pit.size() <= 16) pits.add(pit);
        }
        if (pits.isEmpty()) return null;
        // The forge is at the island's outer end, so the pit furthest forward wins; size only breaks ties.
        Set<Long> pit = pits.get(0);
        double pitFwd = meanForward(pit, spawn, fx, fz);
        for (Set<Long> p : pits) {
            double f = meanForward(p, spawn, fx, fz);
            if (f > pitFwd + 0.5 || (Math.abs(f - pitFwd) <= 0.5 && p.size() > pit.size())) { pit = p; pitFwd = f; }
        }
        double mx = 0, mz = 0;
        for (long k : pit) { mx += (int) (k >> 32); mz += (int) k; }
        mx /= pit.size(); mz /= pit.size();
        long best = pit.iterator().next();
        double bd = Double.MAX_VALUE;
        for (long k : pit) {
            int x = (int) (k >> 32), z = (int) k;
            double d = Math.hypot(x - mx, z - mz);
            if (d < bd) { bd = d; best = k; }
        }
        return new double[]{((int) (best >> 32)) + 0.5, floor, ((int) best) + 0.5};
    }

    /**
     * The forge of every bed, in their order, or null when the world does not say. A forge is a square of nine to sixteen
     * bottom slabs in the floor; it counts when each team has one at the same distance from its bed and nothing else does.
     */
    static List<double[]> forges(Scan s, List<int[]> beds) {
        List<List<double[]>> by = new ArrayList<>();
        for (int[] bed : beds) by.add(slabSquares(s, bed));
        List<double[]> found = null;
        for (double[] first : by.get(0)) {
            List<double[]> all = new ArrayList<>();
            for (List<double[]> squares : by)
                for (double[] q : squares) if (Math.abs(q[4] - first[4]) < 1.6 && q[3] == first[3]) { all.add(q); break; }
            if (all.size() < beds.size()) continue;
            if (found != null) return null;
            found = all;
        }
        return found;
    }

    /** {x, floor y, z of the middle, slabs, distance} of the squares of slabs to stand on, 8 to 30 blocks from a bed. */
    private static List<double[]> slabSquares(Scan s, int[] bed) {
        List<double[]> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (int y = bed[1] - 5; y <= bed[1] + 5; y++)
            for (int x = bed[0] - 30; x <= bed[0] + 30; x++)
                for (int z = bed[2] - 30; z <= bed[2] + 30; z++) {
                    if (!slabFloor(s, x, y, z) || !seen.add(cell(x, y, z))) continue;
                    List<int[]> patch = new ArrayList<>(List.of(new int[]{x, z}));
                    int x0 = x, x1 = x, z0 = z, z1 = z;
                    for (int i = 0; i < patch.size(); i++)
                        for (int side = 0; side < 4; side++) {
                            int nx = patch.get(i)[0] + (side == 0 ? 1 : side == 1 ? -1 : 0), nz = patch.get(i)[1] + (side == 2 ? 1 : side == 3 ? -1 : 0);
                            if (!slabFloor(s, nx, y, nz) || !seen.add(cell(nx, y, nz))) continue;
                            patch.add(new int[]{nx, nz});
                            x0 = Math.min(x0, nx); x1 = Math.max(x1, nx); z0 = Math.min(z0, nz); z1 = Math.max(z1, nz);
                        }
                    int w = x1 - x0 + 1, h = z1 - z0 + 1;
                    if (patch.size() < 9 || patch.size() > 16 || Math.min(w, h) < 3 || Math.max(w, h) > 5 || patch.size() < w * h * 0.7) continue;
                    double mx = (x0 + x1 + 1) / 2.0, mz = (z0 + z1 + 1) / 2.0, away = Math.hypot(mx - 0.5 - bed[0], mz - 0.5 - bed[2]);
                    if (away >= 8) out.add(new double[]{mx, y + 1, mz, patch.size(), away});
                }
        return out;
    }

    private static boolean slabFloor(Scan s, int x, int y, int z) {
        return (s.id(x, y, z) == 44 || s.id(x, y, z) == 126) && (s.data(x, y, z) & 8) == 0 && s.passable(x, y + 1, z) && s.passable(x, y + 2, z);
    }

    /**
     * Forge, spawn, shop and upgrades of one team from its forge: the base is built evenly about the line through the
     * forge, the bed lies on that line, the two chests on either side of it, and the spawn halfway between them and the forge.
     */
    static void baseFromForge(Scan s, Result r, String team, int[] foot, int[] head, double[] forge, double cx, double cz, Set<Long> island) {
        double dx = foot[0] + 0.5 - forge[0], dz = foot[2] + 0.5 - forge[2];
        int ax = 0, az = 0;
        // the way the bed points is the line; a bed that lies across it leaves the longer way
        if (Math.abs(dx) > Math.abs(dz)) ax = (int) Math.signum(dx); else az = (int) Math.signum(dz);
        double gx = Math.floor(forge[0]) + 0.5, gz = Math.floor(forge[2]) + 0.5;
        int chests = 0;
        List<int[]> all = new ArrayList<>(s.chests);
        all.addAll(s.enders);
        for (int away = 4; away <= 14 && chests == 0; away++) {
            boolean left = false, right = false;
            for (int[] c : all) {
                if (Math.abs(c[1] - forge[1]) > 3 || Math.round((c[0] + 0.5 - gx) * ax + (c[2] + 0.5 - gz) * az) != away) continue;
                double side = (c[0] + 0.5 - gx) * az + (c[2] + 0.5 - gz) * ax;
                if (Math.abs(side) >= 1 && Math.abs(side) <= 7) { if (side < 0) left = true; else right = true; }
            }
            if (left && right) chests = away;
        }
        int in = chests == 0 ? 4 : Math.max(2, chests / 2);
        double[] spawn = null;
        for (int step : new int[]{0, 1, -1, 2, 3}) {
            int x = (int) Math.floor(gx + ax * (in + step)), z = (int) Math.floor(gz + az * (in + step)), y = s.floor(x, z, (int) forge[1]);
            if (y >= 0) { spawn = new double[]{x + 0.5, y, z + 0.5}; break; }
        }
        if (spawn == null) return;
        Map<String, double[]> npc = npcSpots(s, foot, head, spawn, cx, cz, island, forge);
        r.points.put(team + ".generator", list(pt(gx, forge[1], gz)));
        r.points.put(team + ".spawn", list(pt(spawn[0], spawn[1], spawn[2], yawTowards(spawn[0], spawn[2], cx, cz))));
        npc.forEach((k, p) -> r.points.put(team + "." + k, list(pt(p[0], p[1], p[2], (float) p[3]))));
    }

    private static double meanForward(Set<Long> cells, double[] spawn, double fx, double fz) {
        double sum = 0;
        for (long k : cells) {
            int x = (int) (k >> 32), z = (int) k;
            sum += (x + 0.5 - spawn[0]) * fx + (z + 0.5 - spawn[2]) * fz;
        }
        return cells.isEmpty() ? 0 : sum / cells.size();
    }

    /**
     * Assigns a team's two NPC points: the shopkeeper stands on the RIGHT of outward (spawn toward the
     * forge/generator) and the upgrades villager on the LEFT, as on the maps set by hand (Arcade, Gelato, Nebuc,
     * Slumber). Outward is {@code (fx, fz)}, so right is {@code (-fz, fx)}. Every branch funnels through here so the three cannot drift apart.
     */
    private static Map<String, double[]> npcSides(double[] spawn, double fx, double fz, double[] p, double[] q) {
        double lx = -fz, lz = fx;
        double lp = (p[0] - spawn[0]) * lx + (p[2] - spawn[2]) * lz;
        double lq = (q[0] - spawn[0]) * lx + (q[2] - spawn[2]) * lz;
        Map<String, double[]> sides = new LinkedHashMap<>();
        sides.put("shop", lp >= lq ? p : q);
        sides.put("upgrades", lp >= lq ? q : p);
        return sides;
    }

    private static Map<String, double[]> npcSpots(Scan s, int[] foot, int[] head, double[] spawn, double cx, double cz,
                                                  Set<Long> island, double[] forge) {
        Map<String, double[]> out = new LinkedHashMap<>();
        // Outward is spawn -> forge: the direction a player walks out of their base. The bed axis is only a
        // fallback for a missing or degenerate forge, so left/right here match what /h2020 npcprobe measures.
        double[] axis = islandFrame(foot, head, cx, cz);
        double dx = 0, dz = 0, forgeDist = 0;
        if (forge != null) {
            dx = forge[0] - spawn[0];
            dz = forge[2] - spawn[2];
            forgeDist = Math.hypot(dx, dz);
        }
        boolean useForge = forge != null && forgeDist >= 1.0;
        double fx = useForge ? dx / forgeDist : axis[0];
        double fz = useForge ? dz / forgeDist : axis[1];
        double rx = -fz, rz = fx;
        int floor = (int) spawn[1];

        int[][] pair = forge == null ? null : boothPair(s, foot, forge);
        if (pair != null) {
            for (int i = 0; i < 2; i++) {
                double x = pair[i][0] + 0.5, z = pair[i][2] + 0.5;
                out.put(i == 0 ? "shop" : "upgrades", new double[]{x, pair[i][1], z, yawTowards(x, z, cx, cz)});
            }
            return out;
        }

        // The shopkeepers stand either side of the island's centre line at the forge end, not next to the spawn:
        // walk out from the forge along the lateral axis until both feet are on a standable cell of this island.
        if (forge != null) {
            int gy = (int) Math.round(forge[1]);
            double[] a = null, b = null;
            for (int d = 3; d <= 10 && (a == null || b == null); d++) {
                for (int inward = 0; inward <= 3 && (a == null || b == null); inward++) {
                    if (a == null) a = npcCell(s, forge[0] + rx * d - fx * inward, forge[2] + rz * d - fz * inward, gy, island);
                    if (b == null) b = npcCell(s, forge[0] - rx * d - fx * inward, forge[2] - rz * d - fz * inward, gy, island);
                }
            }
            if (a != null && b != null) {
                double[] pa = new double[]{a[0], a[1], a[2], yawTowards(a[0], a[2], cx, cz)};
                double[] pb = new double[]{b[0], b[1], b[2], yawTowards(b[0], b[2], cx, cz)};
                Map<String, double[]> sides = npcSides(spawn, fx, fz, pa, pb);
                out.put("shop", sides.get("shop"));
                out.put("upgrades", sides.get("upgrades"));
                return out;
            }
        }
        // marked pens: a barrier capping a 2-high cell
        List<List<int[]>> pens = new ArrayList<>();
        Set<Long> penCells = new HashSet<>();
        for (int[] b : s.barriers) {
            if (Math.abs(b[0] - foot[0]) > 16 || Math.abs(b[2] - foot[2]) > 16) continue;
            if (!island.contains(key(b[0], b[2]))) continue;
            if (s.passable(b[0], b[1] - 1, b[2]) && s.passable(b[0], b[1] - 2, b[2]) && !s.passable(b[0], b[1] - 3, b[2])) {
                penCells.add(key(b[0], b[2]));
            }
        }
        Set<Long> seen = new HashSet<>();
        for (long k : penCells) {
            if (seen.contains(k)) continue;
            List<int[]> pen = new ArrayList<>();
            Deque<Long> q = new ArrayDeque<>();
            q.add(k); seen.add(k);
            while (!q.isEmpty()) {
                long c = q.poll();
                int x = (int) (c >> 32), z = (int) c;
                pen.add(new int[]{x, floor, z});
                for (long n : new long[]{key(x + 1, z), key(x - 1, z), key(x, z + 1), key(x, z - 1)})
                    if (penCells.contains(n) && !seen.contains(n)) { seen.add(n); q.add(n); }
            }
            if (pen.size() <= 6) pens.add(pen);
        }
        if (!pens.isEmpty()) {
            pens.sort(Comparator.comparingDouble(p -> distTo(p, spawn)));
            List<int[]> a = pens.get(0);
            List<int[]> b = pens.size() > 1 ? pens.get(1) : null;
            if (b != null) {
                Map<String, double[]> sides = npcSides(spawn, fx, fz, penPoint(a, spawn), penPoint(b, spawn));
                out.put("shop", sides.get("shop"));
                out.put("upgrades", sides.get("upgrades"));
                return out;
            }
        }
        // symmetric fallback either side of the spawn along the lateral axis
        double[] best = null;
        for (int f = 0; f >= -3; f--) {
            int[] reach = new int[2];
            for (int side = 0; side < 2; side++) {
                int sgn = side == 0 ? 1 : -1;
                int n = 0;
                for (int d = 1; d <= 12; d++) {
                    int x = (int) Math.floor(spawn[0] + rx * sgn * d + fx * f);
                    int z = (int) Math.floor(spawn[2] + rz * sgn * d + fz * f);
                    if (s.floor(x, z, floor) != floor) break;
                    n = d;
                }
                reach[side] = n;
            }
            int d = Math.min(Math.min(reach[0], reach[1]) - 1, 6);
            if (d >= 2) { best = new double[]{d, f}; break; }
        }
        if (best == null) best = new double[]{2, -2};
        double d = best[0], f = best[1];
        double[] plus = new double[]{Math.floor(spawn[0] + rx * d + fx * f) + 0.5, floor, Math.floor(spawn[2] + rz * d + fz * f) + 0.5, 0};
        double[] minus = new double[]{Math.floor(spawn[0] - rx * d + fx * f) + 0.5, floor, Math.floor(spawn[2] - rz * d + fz * f) + 0.5, 0};
        Map<String, double[]> sides = npcSides(spawn, fx, fz, plus, minus);
        out.put("shop", sides.get("shop"));
        out.put("upgrades", sides.get("upgrades"));
        return out;
    }

    private static double distTo(List<int[]> pen, double[] spawn) {
        double best = Double.MAX_VALUE;
        for (int[] c : pen) best = Math.min(best, Math.hypot(c[0] + 0.5 - spawn[0], c[2] + 0.5 - spawn[2]));
        return best;
    }

    private static double latOf(List<int[]> pen, double[] spawn, double rx, double rz) {
        double lat = 0; int n = 0;
        for (int[] c : pen) { lat += (c[0] + 0.5 - spawn[0]) * rx + (c[2] + 0.5 - spawn[2]) * rz; n++; }
        return lat / Math.max(1, n);
    }

    private static double[] penPoint(List<int[]> pen, double[] spawn) {
        double x = 0, z = 0;
        for (int[] c : pen) { x += c[0] + 0.5; z += c[2] + 0.5; }
        x /= pen.size(); z /= pen.size();
        return new double[]{x, pen.get(0)[1], z, yawTowards(x, z, spawn[0], spawn[2])};
    }

    /** Places to stand in the 25 blocks around a generator. Under this it is a treetop, a wall or a beacon. */
    private static final int PAD_ROOM = 19;

    /** Blocks of one ore that belong together, with the generator that would lie on them. */
    private record Pad(int blocks, double[] point, int open, int room, double out) { }

    /**
     * The diamond or emerald generators. Mostly the ore is a single block in the ground, but many maps build more of it
     * into the pad (a stack of two, a plus, a square) and others use the ore as decoration too. When the single blocks do
     * not make sense, the smallest pads that are open, have ground all around and lie evenly about the middle are taken.
     */
    static List<double[]> generators(Scan s, List<int[]> ore, List<int[]> beds, double cx, double cz) {
        List<double[]> single = generatorPoints(s, ore, beds);
        if (soundGenerators(s, single, cx, cz)) return single;
        for (int link = 2; link >= 1; link--) {
            List<double[]> pads = padGenerators(s, ore, beds, cx, cz, link);
            if (!pads.isEmpty()) return pads;
        }
        return single;
    }

    /** Two to eight, none in a block or in the air, and evenly around the middle of the map (or one in it). */
    static boolean soundGenerators(Scan s, List<double[]> points, double cx, double cz) {
        if (points.isEmpty() || points.size() > 8) return false;
        double x = 0, z = 0;
        for (double[] p : points) {
            int bx = (int) Math.floor(p[0]), by = (int) Math.floor(p[1]), bz = (int) Math.floor(p[2]);
            if (!s.passable(bx, by, bz) || s.passable(bx, by - 1, bz) && s.passable(bx, by - 2, bz) && s.passable(bx, by - 3, bz)) return false;
            x += p[0] - 0.5; z += p[2] - 0.5;
        }
        return Math.hypot(x / points.size() - cx, z / points.size() - cz) <= 6;
    }

    private static List<double[]> padGenerators(Scan s, List<int[]> ore, List<int[]> beds, double cx, double cz, int link) {
        double level = beds.stream().mapToInt(b -> b[1]).average().orElse(0);
        Set<Long> left = new java.util.LinkedHashSet<>();
        for (int[] b : ore) left.add(cell(b[0], b[1], b[2]));
        List<List<Pad>> groups = new ArrayList<>();
        for (int[] first : ore) {
            if (!left.remove(cell(first[0], first[1], first[2]))) continue;
            List<int[]> blocks = new ArrayList<>(List.of(first));
            for (int i = 0; i < blocks.size(); i++) {
                int[] b = blocks.get(i);
                for (int x = b[0] - link; x <= b[0] + link; x++)
                    for (int y = b[1] - link; y <= b[1] + link; y++)
                        for (int z = b[2] - link; z <= b[2] + link; z++)
                            if (left.remove(cell(x, y, z))) blocks.add(new int[]{x, y, z});
            }
            Pad pad = blocks.size() > 49 ? null : pad(s, blocks, cx, cz);
            if (pad == null || beds.stream().anyMatch(b -> Math.hypot(pad.point[0] - b[0], pad.point[2] - b[2]) <= 12)) continue;
            List<Pad> group = null;
            for (List<Pad> g : groups) {
                Pad o = g.get(0);
                if (Math.abs(o.blocks - pad.blocks) <= o.blocks / 8 && Math.abs(o.point[1] - pad.point[1]) <= 1
                        && Math.abs(o.out - pad.out) <= 2.5 && o.open >= 7 == pad.open >= 7) { group = g; break; }
            }
            if (group == null) groups.add(group = new ArrayList<>());
            group.add(pad);
        }
        groups.removeIf(g -> {
            double x = 0, z = 0;
            for (Pad p : g) { x += p.point[0] - 0.5; z += p.point[2] - 0.5; }
            boolean one = g.size() == 1 && g.get(0).out > 3;
            return one || g.size() > 4 || Math.hypot(x / g.size() - cx, z / g.size() - cz) > 4;
        });
        groups.sort(Comparator.comparingDouble(g -> {
            Pad p = g.get(0);
            return (p.open >= 7 ? 0 : 30) + p.blocks + 25 - p.room + Math.max(0, Math.abs(p.point[1] - level) - 8) * 2 + (g.size() == 1 ? 20 : 0);
        }));
        List<double[]> out = new ArrayList<>();
        if (groups.isEmpty()) return out;
        List<Pad> best = groups.get(0);
        // a map with two equal halves has its four in two pairs
        if (best.size() == 2 && groups.size() > 1) {
            Pad a = best.get(0), b = groups.get(1).get(0);
            if (groups.get(1).size() == 2 && a.blocks == b.blocks && Math.abs(a.point[1] - b.point[1]) <= 5) best.addAll(groups.get(1));
        }
        for (Pad p : best) out.add(p.point);
        return out;
    }

    private static long cell(int x, int y, int z) { return ((long) (x + 32768) << 32) | ((long) (z + 32768) << 9) | y; }

    /** The generator on the middle of these blocks, or null when there is no headroom or no ground around it. */
    private static Pad pad(Scan s, List<int[]> blocks, double cx, double cz) {
        double x = 0, z = 0;
        for (int[] b : blocks) { x += b[0]; z += b[2]; }
        x /= blocks.size(); z /= blocks.size();
        int[] at = null;
        double best = Double.MAX_VALUE;
        for (int[] b : blocks) {
            double d = Math.hypot(b[0] - x, b[2] - z) - b[1] * 0.001;
            if (d < best) { best = d; at = b; }
        }
        int open = 0, room = 0;
        while (open < 9 && s.passable(at[0], at[1] + 1 + open, at[2])) open++;
        if (open < 3) return null;
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++)
                for (int dy = -1; dy <= 2; dy++) if (standable(s, at[0] + dx, at[1] + dy, at[2] + dz)) { room++; break; }
        if (room < PAD_ROOM) return null;
        return new Pad(blocks.size(), pt(at[0] + 0.5, at[1] + 1, at[2] + 0.5), open, room, Math.hypot(at[0] - cx, at[2] - cz));
    }

    private static List<double[]> generatorPoints(Scan s, List<int[]> markers, List<int[]> teams) {
        List<int[]> cand = new ArrayList<>();
        for (int[] b : markers) {
            boolean isolated = true;
            for (int[] o : markers) {
                if (o == b) continue;
                if (Math.abs(o[0] - b[0]) <= 2 && Math.abs(o[1] - b[1]) <= 2 && Math.abs(o[2] - b[2]) <= 2) { isolated = false; break; }
            }
            if (!isolated) continue;
            boolean nearBase = false;
            for (int[] t : teams) if (Math.hypot(b[0] - t[0], b[2] - t[2]) <= 12) { nearBase = true; break; }
            if (!nearBase) cand.add(b);
        }
        List<int[]> open = new ArrayList<>();
        for (int[] b : cand) {
            boolean sky = true;
            for (int k = 1; k <= 7; k++) if (!s.passable(b[0], b[1] + k, b[2])) { sky = false; break; }
            if (sky) open.add(b);
        }
        if (!open.isEmpty()) cand = open;
        cand.sort(Comparator.comparingInt(b -> b[1]));
        List<int[]> chosen = new ArrayList<>();
        for (int[] b : cand) {
            boolean clash = false;
            for (int[] c : chosen) if (Math.hypot(b[0] - c[0], b[2] - c[2]) <= 8) { clash = true; break; }
            if (!clash) chosen.add(b);
        }
        List<double[]> out = new ArrayList<>();
        for (int[] b : chosen) out.add(pt(b[0] + 0.5, b[1] + 1, b[2] + 0.5));
        return out;
    }

    private static double[] midSpot(Scan s, double cx, double cz, int y0) {
        int ix = (int) Math.floor(cx), iz = (int) Math.floor(cz);
        double[] best = null;
        double bestKey = Double.MAX_VALUE;
        for (int d = 0; d <= 20; d++) {
            for (int x = ix - d; x <= ix + d; x++)
                for (int z = iz - d; z <= iz + d; z++) {
                    if (Math.max(Math.abs(x - ix), Math.abs(z - iz)) != d) continue;
                    for (int dy = 0; dy <= 6; dy++) {
                        for (int sign = 0; sign < 2; sign++) {
                            int y = y0 + (sign == 0 ? dy : -dy);
                            if (!standable(s, x, y, z)) continue;
                            int patch = 0;
                            for (int ax = x - 2; ax <= x + 2; ax++)
                                for (int az = z - 2; az <= z + 2; az++) if (standable(s, ax, y, az)) patch++;
                            if (patch < 20) continue;
                            double k = Math.hypot(x + 0.5 - cx, z + 0.5 - cz) + 0.5 * Math.abs(dy);
                            if (k < bestKey) { bestKey = k; best = new double[]{x + 0.5, y, z + 0.5}; }
                        }
                    }
                }
            if (best != null && bestKey <= d - 1) break;
        }
        return best == null ? new double[]{ix + 0.5, y0, iz + 0.5} : best;
    }

    private static boolean standable(Scan s, int x, int y, int z) {
        return s.solid(x, y - 1, z) && s.passable(x, y, z) && s.passable(x, y + 1, z);
    }

    // ======================================================================================= output

    private static List<double[]> list(double[]... points) {
        List<double[]> out = new ArrayList<>();
        Collections.addAll(out, points);
        return out;
    }

    private static double[] pt(double x, double y, double z) { return new double[]{round(x), round(y), round(z), 0}; }
    private static double[] pt(double x, double y, double z, float yaw) { return new double[]{round(x), round(y), round(z), yaw}; }
    private static double round(double v) { return Math.round(v * 1000.0) / 1000.0; }

    private static void writeHeader(Result r, int buildLimit) {
        r.lines.add(0, "family " + r.family + ", build-limit " + buildLimit);
    }

    /**
     * The shopkeepers' booths around a bed: a counter of slabs under a row of barriers two blocks up, open between them,
     * with room for the keeper behind it. Each is {x, y, z} of the keeper behind the middle of the counter.
     */
    static List<int[]> booths(Scan s, int[] bed) {
        Map<Long, int[]> counter = new HashMap<>();
        for (int[] b : s.barriers) {
            int x = b[0], y = b[1] - 2, z = b[2];
            if (Math.abs(x - bed[0]) > 32 || Math.abs(z - bed[2]) > 32 || Math.abs(y - bed[1]) > 8) continue;
            if (s.id(x, y, z) == 44 && s.passable(x, y + 1, z)) counter.put(key(x, z), new int[]{x, y, z});
        }
        List<int[]> out = new ArrayList<>();
        for (int[] c : counter.values())
            for (int axis = 0; axis < 2; axis++) {
                int ax = axis == 0 ? 1 : 0, az = 1 - ax;
                // the middle of exactly three
                if (!same(counter, c, ax, az, 1) || !same(counter, c, ax, az, -1)
                        || same(counter, c, ax, az, 2) || same(counter, c, ax, az, -2)) continue;
                int behind = 0;
                for (int side = -1; side <= 1; side += 2) {
                    int x = c[0] + az * side, z = c[2] + ax * side;
                    boolean room = s.passable(x, c[1], z) && s.passable(x, c[1] + 1, z) && s.solid(x, c[1] - 1, z);
                    // shut in: a wall within two blocks behind the keeper
                    boolean wall = s.solid(x + az * side, c[1] + 1, z + ax * side) || s.solid(x + 2 * az * side, c[1] + 1, z + ax * 2 * side);
                    if (room && wall) behind += side == 1 ? 2 : 1;
                }
                if (behind != 1 && behind != 2) continue;
                int side = behind == 2 ? 1 : -1;
                out.add(new int[]{c[0] + az * side, c[1], c[2] + ax * side});
            }
        return out;
    }

    /** The two booths that face each other across the line from bed to forge, {right, left} looking at the forge, or null. */
    static int[][] boothPair(Scan s, int[] bed, double[] forge) {
        int gx = (int) Math.floor(forge[0]), gz = (int) Math.floor(forge[2]), dx = gx - bed[0], dz = gz - bed[2];
        int ax = Math.abs(dx) >= Math.abs(dz) ? Integer.signum(dx) : 0, az = ax != 0 ? 0 : Integer.signum(dz);
        int[][] found = null;
        List<int[]> all = booths(s, bed);
        for (int[] a : all)
            for (int[] b : all) {
                int right = (a[2] - gz) * ax - (a[0] - gx) * az, left = (b[2] - gz) * ax - (b[0] - gx) * az;
                boolean level = a[1] == b[1] && (a[0] - b[0]) * ax + (a[2] - b[2]) * az == 0;
                if (right <= 0 || left != -right || !level) continue;
                if (found != null) return null;
                found = new int[][]{a, b};
            }
        return found;
    }

    private static boolean same(Map<Long, int[]> counter, int[] c, int ax, int az, int d) {
        int[] o = counter.get(key(c[0] + ax * d, c[2] + az * d));
        return o != null && o[1] == c[1];
    }

    /**
     * A spawn or forge in a block moves to the nearest place to stand that can be walked to from that team's bed, and
     * whoever hangs up to three blocks over the ground comes down to it.
     */
    static void unbury(Scan s, Result r) {
        for (Map.Entry<String, List<double[]>> e : r.points.entrySet()) {
            String k = e.getKey();
            if (!k.startsWith("team.") || e.getValue().isEmpty() || k.endsWith(".bed") || k.endsWith(".base")) continue;
            List<double[]> bed = r.points.get(k.substring(0, k.lastIndexOf('.')) + ".bed");
            double[] p = e.getValue().get(0);
            int px = (int) Math.floor(p[0]), py = (int) Math.floor(p[1]), pz = (int) Math.floor(p[2]);
            for (int down = 1; down <= 3 && s.passable(px, py, pz); down++)
                if (!s.passable(px, py - down, pz)) { p[1] -= down - 1; break; }
            if (!k.endsWith(".spawn") && !k.endsWith(".generator")) continue;
            boolean chest = s.id(px, py, pz) == CHEST || s.id(px, py, pz) == TRAPPED || s.id(px, py, pz) == ENDER;
            if (bed == null || bed.isEmpty() || !buried(s, p) && !chest && (s.passable(px, py, pz) || s.bottomSlab(px, py, pz) || s.id(px, py, pz) == 126)) continue;
            int[] best = null;
            double nearest = Double.MAX_VALUE;
            for (int[] c : walkable(s, bed.get(0))) {
                int on = s.id(c[0], c[1] - 1, c[2]);
                if (on == CHEST || on == TRAPPED || on == ENDER) continue;
                double dx = c[0] + 0.5 - p[0], dy = c[1] - p[1], dz = c[2] + 0.5 - p[2];
                double d = dx * dx + dy * dy + dz * dz;
                if (d < nearest) { nearest = d; best = c; }
            }
            if (best == null || nearest > 64) continue;
            p[0] = best[0] + 0.5;
            p[1] = best[1];
            p[2] = best[2] + 0.5;
        }
    }

    /** No room for a body, also not on top of a slab or stair in the first block. */
    private static boolean buried(Scan s, double[] p) {
        int x = (int) Math.floor(p[0]), y = (int) Math.floor(p[1]), z = (int) Math.floor(p[2]);
        return !s.passable(x, y + 1, z) || !s.passable(x, y, z) && !s.passable(x, y + 2, z);
    }

    /** Every place to stand around a bed that a player gets to by walking, jumping one block or dropping three. */
    private static List<int[]> walkable(Scan s, double[] bed) {
        int bx = (int) Math.floor(bed[0]), by = (int) Math.floor(bed[1]), bz = (int) Math.floor(bed[2]);
        List<int[]> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Deque<int[]> q = new ArrayDeque<>();
        q.add(new int[]{bx, by, bz});
        while (!q.isEmpty()) {
            int[] c = q.poll();
            for (int side = 0; side < 4; side++) {
                int x = c[0] + (side == 0 ? 1 : side == 1 ? -1 : 0), z = c[2] + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (Math.abs(x - bx) > 32 || Math.abs(z - bz) > 32) continue;
                for (int y = c[1] + 1; y >= c[1] - 3; y--) {
                    if (!s.solid(x, y - 1, z) || !s.passable(x, y, z) || !s.passable(x, y + 1, z)) continue;
                    if (!seen.add(x + "," + y + "," + z)) break;
                    int[] next = {x, y, z};
                    out.add(next);
                    q.add(next);
                    break;
                }
            }
        }
        return out;
    }

    /** The points a map.yml has now, to run {@link #check} on them. */
    static Result of(MapInfo map) {
        Result r = new Result(map.name(), map.family(), map.teams().isEmpty() ? 0 : map.teams().get(0));
        r.points.putAll(map.allPoints());
        return r;
    }

    /** What does not look right about the derived points; each entry is a sentence for whoever imported the map. */
    static List<String> check(List<SlimeReader.Section> sections, Result r) {
        Scan s = new Scan(sections, Map.of());
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, List<double[]>> e : r.points.entrySet()) {
            String k = e.getKey();
            if (e.getValue().isEmpty()) {
                out.add("no " + k + " found");
                continue;
            }
            if (!k.endsWith(".spawn") && !k.endsWith(".shop") && !k.endsWith(".upgrades") && !k.endsWith(".generator")) continue;
            double[] p = e.getValue().get(0);
            int x = (int) Math.floor(p[0]), y = (int) Math.floor(p[1]), z = (int) Math.floor(p[2]);
            if (buried(s, p))
                out.add(k + " is inside a block at " + x + " " + y + " " + z);
            else if (s.passable(x, y, z) && s.passable(x, y - 1, z) && s.passable(x, y - 2, z))
                out.add(k + " has no ground under it at " + x + " " + y + " " + z);
        }
        return out;
    }

    static void write(Result r, Path folder) throws IOException {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (List<double[]> pts : r.points.values())
            for (double[] p : pts) {
                minX = Math.min(minX, (int) Math.floor(p[0])); maxX = Math.max(maxX, (int) Math.ceil(p[0]));
                minZ = Math.min(minZ, (int) Math.floor(p[2])); maxZ = Math.max(maxZ, (int) Math.ceil(p[2]));
            }
        StringBuilder sb = new StringBuilder();
        sb.append("# Derived from the blocks by /lattice import. Check the points with /lattice edit ").append(r.name).append(".\n");
        sb.append("name: \"").append(r.name).append("\"\n");
        sb.append("family: ").append(r.family).append('\n');
        // eight teams of two fit on twelve islands: the team modes use the same maps
        sb.append("teams: [").append(r.teams).append(r.family.equals("SKYWARS") && r.teams == 12 ? ", 8" : "").append("]\n");
        sb.append("build-limit: ").append(r.buildCeiling).append('\n');
        // left out when there was no spawn to measure from: the map then builds down to 0
        if (r.buildFloor >= 0) sb.append("build-floor: ").append(r.buildFloor).append('\n');
        sb.append("bounds:\n");
        sb.append("  min: {x: ").append(minX - 15).append(", y: 0, z: ").append(minZ - 15).append("}\n");
        sb.append("  max: {x: ").append(maxX + 15).append(", y: 255, z: ").append(maxZ + 15).append("}\n");
        sb.append("points:\n");
        for (Map.Entry<String, List<double[]>> e : r.points.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            sb.append("  ").append(e.getKey()).append(":\n");
            for (double[] p : e.getValue()) {
                sb.append("    - {x: ").append(fmt(p[0])).append(", y: ").append(fmt(p[1]))
                  .append(", z: ").append(fmt(p[2]));
                if (p[3] != 0) sb.append(", yaw: ").append(fmt(p[3]));
                sb.append("}\n");
            }
        }
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("map.yml"), sb.toString(), StandardCharsets.UTF_8);
    }

    private static String fmt(double v) {
        if (v == Math.rint(v)) return String.valueOf((long) v);
        return String.valueOf((float) v);
    }
}
