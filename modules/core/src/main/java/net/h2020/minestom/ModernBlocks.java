package net.h2020.minestom;

import net.minestom.server.instance.block.Block;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Current block states back to the 1.8 id and data the arena files hold, the reverse of {@link LegacyBlocks}.
 *
 * <p>A block 1.8 does not have becomes the nearest one it has: the same shape and colour where there is one, stone for
 * anything else solid and air for the rest.
 */
final class ModernBlocks {

    private static final int TERRACOTTA = 159 << 4, WOOL = 35 << 4;
    private static final List<String> DYES = List.of("white", "orange", "magenta", "light_blue", "yellow", "lime", "pink",
            "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black");
    /** Woods 1.8 does not have, and the one closest in colour. */
    private static final String[][] WOODS = {{"pale_oak", "birch"}, {"cherry", "birch"}, {"mangrove", "acacia"},
            {"crimson", "acacia"}, {"warped", "spruce"}, {"bamboo", "birch"}};

    /** One legacy value and the state it stands for. */
    private record Known(int packed, Map<String, String> properties) { }

    private static Map<Integer, Integer> byState;
    private static final Map<String, List<Known>> BY_NAME = new HashMap<String, List<Known>>();

    private ModernBlocks() { }

    /** {@code id << 4 | data}; {@code replaced} counts the names 1.8 has no block for. */
    static synchronized int legacy(Block block, Map<String, Integer> replaced) {
        if (byState == null) build();
        Integer exact = byState.get(block.stateId());
        if (exact != null) return exact;
        String name = block.key().value();
        List<Known> same = BY_NAME.get(name);
        if (same != null) return closest(same, block.properties());
        replaced.merge(name, 1, Integer::sum);
        return substitute(block, name);
    }

    /** The dye of a bed: 1.8 beds have none, but it says whose island this is. */
    static int bedDye(Block block) {
        String name = block.key().value();
        return name.endsWith("_bed") ? DYES.indexOf(name.substring(0, name.length() - 4)) : -1;
    }

    private static void build() {
        int unknown = LegacyBlocks.unknown;
        byState = new HashMap<Integer, Integer>();
        for (int id = 0; id < 256; id++)
            for (int data = 0; data < 16; data++) {
                int before = LegacyBlocks.unknown;
                Block b = LegacyBlocks.block(id, data);
                if (LegacyBlocks.unknown != before || b.air() && id != 0) continue;
                if (byState.putIfAbsent(b.stateId(), id << 4 | data) == null)
                    BY_NAME.computeIfAbsent(b.key().value(), k -> new ArrayList<Known>())
                            .add(new Known(id << 4 | data, b.properties()));
            }
        LegacyBlocks.unknown = unknown;
        for (String air : new String[]{"cave_air", "void_air"}) BY_NAME.put(air, List.of(new Known(0, Map.of())));
        for (int dye = 0; dye < 16; dye++)
            if (!DYES.get(dye).equals("red") && BY_NAME.containsKey("red_bed"))
                BY_NAME.put(DYES.get(dye) + "_bed", BY_NAME.get("red_bed"));
    }

    private static int closest(List<Known> choices, Map<String, String> wanted) {
        Known best = choices.get(0);
        int most = -1;
        for (Known k : choices) {
            int same = 0;
            for (Map.Entry<String, String> e : wanted.entrySet())
                if (e.getValue().equals(k.properties.get(e.getKey()))) same++;
            if (same > most) { most = same; best = k; }
        }
        return best.packed;
    }

    private static int substitute(Block block, String name) {
        for (int dye = 0; dye < 16; dye++) {
            String prefix = DYES.get(dye) + "_";
            if (!name.startsWith(prefix)) continue;
            String rest = name.substring(prefix.length());
            if (rest.contains("concrete") || rest.contains("terracotta")) return TERRACOTTA | dye;
            if (rest.equals("shulker_box")) return WOOL | dye;
        }
        String plain = name.replace("stripped_", "").replace("waxed_", "");
        for (String[] w : WOODS) plain = plain.replace(w[0], w[1]);
        plain = plain.replace("_stem", "_log").replace("_hyphae", "_wood");
        if (BY_NAME.containsKey(plain)) return closest(BY_NAME.get(plain), block.properties());
        String[] shapes = {"_stairs", "stone_brick_stairs", "_slab", "stone_brick_slab", "_wall", "cobblestone_wall",
                "_fence_gate", "oak_fence_gate", "_fence", "oak_fence", "_trapdoor", "oak_trapdoor", "_door", "oak_door",
                "_leaves", "oak_leaves", "_planks", "oak_planks", "_log", "oak_log", "_wood", "oak_log",
                "_wall_sign", "oak_wall_sign", "_sign", "oak_sign", "_button", "oak_button",
                "_pressure_plate", "oak_pressure_plate", "chain", "iron_bars", "lantern", "torch"};
        for (int i = 0; i < shapes.length; i += 2)
            if (plain.endsWith(shapes[i]) && BY_NAME.containsKey(shapes[i + 1]))
                return closest(BY_NAME.get(shapes[i + 1]), block.properties());
        return block.solid() ? 1 << 4 : 0;
    }
}
