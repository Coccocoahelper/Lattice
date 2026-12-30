package net.h2020.minestom.via;

import java.util.HashMap;
import java.util.Map;

/**
 * Tracks legacy entity ids, types and positions seen on the wire. Entity type ids are from the 1.8 table
 * (ViaVersion EntityIds1_8, GPL-3.0).
 */
final class LegacyEntityTracker {

    static final class TrackedEntity {
        int id;
        String typeKey = "minecraft:pig";
        int legacyType = 90;
        boolean living;
        double x, y, z;
        float yaw, pitch;
        boolean spawned;
        /** Modern flag byte and using-an-item, which 1.8 packs into one byte; a change brings only one of them. */
        int flags;
        boolean usingItem;
        /** A floating block: 1.8 shows it as an invisible armor stand with the block on its head. */
        boolean display;
        double lift;
    }

    private final Map<Integer, TrackedEntity> entities = new HashMap<>();

    TrackedEntity get(int id) {
        return entities.get(id);
    }

    TrackedEntity track(int id, String typeKey) {
        TrackedEntity e = entities.get(id);
        if (e == null) {
            e = new TrackedEntity();
            e.id = id;
            entities.put(id, e);
        }
        e.typeKey = typeKey;
        int legacy = legacyType(typeKey);
        e.legacyType = legacy;
        e.living = isLiving(e.typeKey);
        e.display = typeKey.endsWith("block_display");
        e.lift = e.display ? -1.42 : 0;
        return e;
    }

    void updatePosition(int id, double x, double y, double z, float yaw, float pitch) {
        TrackedEntity e = entities.get(id);
        if (e == null) {
            e = track(id, "minecraft:pig");
        }
        e.x = x;
        e.y = y;
        e.z = z;
        e.yaw = yaw;
        e.pitch = pitch;
    }

    void remove(int id) {
        entities.remove(id);
    }

    void clear() {
        entities.clear();
    }

    static int legacyType(String key) {
        if (key == null) return 90;
        String base = key.startsWith("minecraft:") ? key.substring(10) : key;
        return switch (base) {
            // things are numbered on their own, apart from the creatures below
            case "item", "experience_orb", "painting" -> 2;
            case "egg" -> 62;
            case "leash_knot" -> 77;
            case "arrow", "spectral_arrow", "trident" -> 60;
            case "snowball", "wind_charge", "breeze_wind_charge" -> 61;
            case "fireball", "dragon_fireball" -> 63;
            case "small_fireball" -> 64;
            case "ender_pearl" -> 65;
            case "eye_of_ender" -> 72;
            case "potion", "splash_potion", "lingering_potion" -> 73;
            case "experience_bottle" -> 75;
            case "item_frame", "glow_item_frame" -> 71;
            case "wither_skull" -> 66;
            case "tnt" -> 50;
            case "falling_block" -> 70;
            case "firework_rocket" -> 76;
            case "fishing_bobber" -> 90;
            case "armor_stand", "block_display" -> 30;
            case "boat", "oak_boat", "spruce_boat", "birch_boat", "jungle_boat", "acacia_boat", "dark_oak_boat" -> 1;
            case "minecart", "chest_minecart", "furnace_minecart", "tnt_minecart", "hopper_minecart", "spawner_minecart" -> 10;
            case "creeper" -> 50;
            case "skeleton", "stray", "bogged", "wither_skeleton" -> 51;
            case "spider" -> 52;
            case "giant" -> 53;
            case "zombie", "zombie_villager", "husk", "drowned" -> 54;
            case "slime" -> 55;
            case "ghast" -> 56;
            case "zombified_piglin", "zombie_pigman" -> 57;
            case "enderman" -> 58;
            case "cave_spider" -> 59;
            case "silverfish" -> 60;
            case "blaze" -> 61;
            case "magma_cube" -> 62;
            case "ender_dragon" -> 63;
            case "wither" -> 64;
            case "bat" -> 65;
            case "witch" -> 66;
            case "endermite" -> 67;
            case "guardian", "elder_guardian" -> 68;
            case "pig" -> 90;
            case "sheep" -> 91;
            case "cow" -> 92;
            case "chicken" -> 93;
            case "squid", "glow_squid" -> 94;
            case "wolf" -> 95;
            case "mooshroom" -> 96;
            case "snow_golem" -> 97;
            case "ocelot", "cat" -> 98;
            case "iron_golem" -> 99;
            case "horse", "donkey", "mule", "skeleton_horse", "zombie_horse" -> 100;
            case "rabbit" -> 101;
            case "villager", "wandering_trader" -> 120;
            case "end_crystal" -> 51;
            default -> isLiving(base) ? 54 : -1;
        };
    }

    static boolean isLiving(String key) {
        if (key == null) return false;
        String base = key.startsWith("minecraft:") ? key.substring(10) : key;
        if (base.equals("player") || base.equals("armor_stand")) return true;
        return switch (base) {
            case "creeper", "skeleton", "stray", "bogged", "wither_skeleton", "spider", "giant", "zombie",
                 "zombie_villager", "husk", "drowned", "slime", "ghast", "zombified_piglin", "enderman",
                 "cave_spider", "silverfish", "blaze", "magma_cube", "ender_dragon", "wither", "bat", "witch",
                 "endermite", "guardian", "elder_guardian", "pig", "sheep", "cow", "chicken", "squid", "wolf",
                 "mooshroom", "snow_golem", "ocelot", "cat", "iron_golem", "horse", "donkey", "mule",
                 "skeleton_horse", "zombie_horse", "rabbit", "villager", "wandering_trader", "axolotl", "goat",
                 "fox", "panda", "bee", "strider", "hoglin", "zoglin", "piglin", "piglin_brute" -> true;
            default -> false;
        };
    }
}
