package net.h2020.minestom;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.EquipmentSlot;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.network.packet.server.play.ParticlePacket;
import net.minestom.server.particle.Particle;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Collectibles and lobby-shop cosmetics with real effects: hats/clothing/armour in lobby (banners stored but not
 * worn as helmets), pets following the player and mounts ridden, particle packs, usable gadgets/emotes/sprays,
 * morph scale, and the game hooks (shopkeeper skins, projectile trails, kill effects/messages, glyphs, bed-destroy
 * lines, victory dances, SkyWars kits/perks/cages).
 *
 * <p>Selections are per-player profile plugin data under {@code cosmetics.<slot>}; shop unlocks live in
 * {@code cosmetics.unlocked}. Collectibles are always owned, shop items are bought with Bed Wars or SkyWars coins.
 */
public final class Cosmetics {

    public record Entry(String id, String name, String description, Material icon, int price, String category) { }

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<String, Entry>();
    private static final Map<String, List<String>> CATEGORIES = new LinkedHashMap<String, List<String>>();
    private static final Map<UUID, Entity> COMPANIONS = new ConcurrentHashMap<UUID, Entity>();
    private static final Map<UUID, String> COMPANION_IDS = new ConcurrentHashMap<UUID, String>();

    /** Counters for headless checks that an effect path really ran. */
    private static final java.util.concurrent.atomic.AtomicInteger PARTICLE_SENDS = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger KILL_EFFECTS = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger TRAILS_STARTED = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger VICTORY_DANCES = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger GADGET_USES = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger EMOTE_USES = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger SPRAY_USES = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger MYSTERY_OPENED = new java.util.concurrent.atomic.AtomicInteger();

    private Cosmetics() { }

    private static void entry(String id, String name, String desc, Material icon, int price, String cat) {
        ENTRIES.put(id, new Entry(id, name, desc, icon, price, cat));
        CATEGORIES.computeIfAbsent(cat, k -> new ArrayList<String>()).add(id);
    }

    static {
        // ---- Collectibles (free) ----
        entry("pet_wolf", "Wolf Pet", "A loyal wolf that follows you around the lobby.", Material.BONE, 0, "pets");
        entry("pet_cat", "Cat Pet", "A curious cat that follows you around the lobby.", Material.STRING, 0, "pets");
        entry("pet_parrot", "Parrot Pet", "A parrot that rides on your shoulder... almost.", Material.FEATHER, 0, "pets");
        entry("mount_horse", "Horse Mount", "A horse companion for the lobby.", Material.SADDLE, 0, "mounts");
        entry("mount_skeleton_horse", "Skeleton Horse Mount", "A spooky skeletal steed.", Material.BONE_BLOCK, 0, "mounts");
        entry("gadget_firework", "Firework Gadget", "Right-click the hotbar gadget to launch a firework burst.", Material.FIREWORK_ROCKET, 0, "gadgets");
        entry("gadget_snowball", "Snowball Gadget", "Right-click the hotbar gadget to throw a puff of snow.", Material.SNOWBALL, 0, "gadgets");
        entry("particle_flame", "Flame Pack", "Flames trail behind you.", Material.BLAZE_POWDER, 0, "particle");
        entry("particle_heart", "Heart Pack", "Hearts trail behind you.", Material.PINK_DYE, 0, "particle");
        entry("particle_endrod", "End Rod Pack", "End rods trail behind you.", Material.END_ROD, 0, "particle");
        entry("particle_cherry", "Cherry Pack", "Cherry leaves trail behind you.", Material.CHERRY_SAPLING, 0, "particle");
        entry("hat_gold", "Golden Hat", "A golden helmet on your head.", Material.GOLDEN_HELMET, 0, "hats");
        entry("hat_iron", "Iron Hat", "An iron helmet on your head.", Material.IRON_HELMET, 0, "hats");
        entry("hat_diamond", "Diamond Hat", "A diamond helmet on your head.", Material.DIAMOND_HELMET, 0, "hats");
        entry("hat_pumpkin", "Pumpkin Hat", "A carved pumpkin on your head.", Material.CARVED_PUMPKIN, 0, "hats");
        entry("cloth_leather", "Leather Outfit", "Leather chestplate, leggings and boots.", Material.LEATHER_CHESTPLATE, 0, "clothing");
        entry("cloth_iron", "Iron Outfit", "Iron chestplate, leggings and boots.", Material.IRON_CHESTPLATE, 0, "clothing");
        entry("cloth_gold", "Golden Outfit", "Golden chestplate, leggings and boots.", Material.GOLDEN_CHESTPLATE, 0, "clothing");
        entry("cloth_diamond", "Diamond Outfit", "Diamond chestplate, leggings and boots.", Material.DIAMOND_CHESTPLATE, 0, "clothing");
        entry("banner_red", "Red Cape", "A red banner worn as a cape.", Material.RED_BANNER, 0, "banners");
        entry("banner_blue", "Blue Cape", "A blue banner worn as a cape.", Material.BLUE_BANNER, 0, "banners");
        entry("banner_green", "Green Cape", "A green banner worn as a cape.", Material.GREEN_BANNER, 0, "banners");
        entry("morph_tiny", "Tiny Morph", "Shrink to half size in the lobby.", Material.PLAYER_HEAD, 0, "morphs");
        entry("morph_wide", "Wide Morph", "Grow slightly bigger in the lobby.", Material.PLAYER_HEAD, 0, "morphs");
        entry("morph_giant", "Giant Morph", "Grow to one and a half size in the lobby.", Material.PLAYER_HEAD, 0, "morphs");
        entry("emote_wave", "Wave Emote", "Wave at everyone in the lobby.", Material.PAPER, 0, "emotes");
        entry("emote_gg", "GG Emote", "Say GG with a burst of particles.", Material.PAPER, 0, "emotes");
        entry("emote_dance", "Dance Emote", "Dance around the lobby.", Material.PAPER, 0, "emotes");
        entry("mystery_1", "Mystery Box I", "Open for a random cosmetic unlock.", Material.CHEST, 0, "vault");
        entry("mystery_2", "Mystery Box II", "Open for a random cosmetic unlock.", Material.ENDER_CHEST, 0, "vault");
        entry("mystery_3", "Mystery Box III", "Open for a random cosmetic unlock.", Material.TRAPPED_CHEST, 0, "vault");

        // ---- Bed Wars shop ----
        entry("skin_zombie", "Zombie Shopkeeper", "Your team's item shopkeeper becomes a zombie.", Material.ZOMBIE_SPAWN_EGG, 500, "bw_shopkeeper");
        entry("skin_skeleton", "Skeleton Shopkeeper", "Your team's item shopkeeper becomes a skeleton.", Material.SKELETON_SPAWN_EGG, 750, "bw_shopkeeper");
        entry("skin_witch", "Witch Shopkeeper", "Your team's item shopkeeper becomes a witch.", Material.WITCH_SPAWN_EGG, 1000, "bw_shopkeeper");
        entry("trail_flame", "Flame Projectile Trail", "Bows leave a trail of flame.", Material.BLAZE_POWDER, 300, "bw_projectile");
        entry("trail_heart", "Heart Projectile Trail", "Bows leave a trail of hearts.", Material.PINK_DYE, 400, "bw_projectile");
        entry("trail_endrod", "End Rod Projectile Trail", "Bows leave a trail of end rods.", Material.END_ROD, 500, "bw_projectile");
        entry("kill_explosion", "Explosion Kill Effect", "An explosion when you get a kill.", Material.TNT, 500, "bw_killeffect");
        entry("kill_heart", "Heart Kill Effect", "Hearts burst from your victim.", Material.PINK_DYE, 500, "bw_killeffect");
        entry("kill_firework", "Firework Kill Effect", "A firework burst on a kill.", Material.FIREWORK_ROCKET, 750, "bw_killeffect");
        entry("msg_gg", "GG Kill Message", "A cheerful kill message.", Material.PAPER, 300, "bw_killmessage");
        entry("msg_rekt", "REKT Kill Message", "A bold kill message.", Material.PAPER, 400, "bw_killmessage");
        entry("msg_void", "Void Kill Message", "A message for void kills.", Material.PAPER, 400, "bw_killmessage");
        entry("glyph_star", "Star Glyph", "A star particle glyph on kills.", Material.NETHER_STAR, 400, "bw_glyph");
        entry("glyph_heart", "Heart Glyph", "A heart particle glyph on kills.", Material.PINK_DYE, 400, "bw_glyph");
        entry("bed_boom", "Boom Bed Destroy", "A loud bed-destroy line.", Material.RED_BED, 500, "bw_beddestroy");
        entry("bed_gg", "GG Bed Destroy", "A cheerful bed-destroy line.", Material.RED_BED, 500, "bw_beddestroy");
        entry("bed_bold", "Bold Bed Destroy", "The classic bold bed-destroy line.", Material.RED_BED, 500, "bw_beddestroy");
        entry("victory_firework", "Firework Victory Dance", "Fireworks when you win.", Material.FIREWORK_ROCKET, 750, "bw_victory");
        entry("victory_heart", "Heart Victory Dance", "Hearts when you win.", Material.PINK_DYE, 750, "bw_victory");
        entry("victory_rain", "Star Rain Victory Dance", "Stars when you win.", Material.NETHER_STAR, 750, "bw_victory");
        entry("spray_heart", "Heart Spray", "Use the hotbar spray for a heart burst.", Material.PINK_DYE, 250, "bw_spray");
        entry("spray_flame", "Flame Spray", "Use the hotbar spray for a flame burst.", Material.BLAZE_POWDER, 250, "bw_spray");
        entry("wood_spruce", "Spruce Wood Skin", "Your purchased wood planks are spruce.", Material.SPRUCE_PLANKS, 300, "bw_wood");
        entry("wood_birch", "Birch Wood Skin", "Your purchased wood planks are birch.", Material.BIRCH_PLANKS, 300, "bw_wood");
        entry("wood_jungle", "Jungle Wood Skin", "Your purchased wood planks are jungle.", Material.JUNGLE_PLANKS, 400, "bw_wood");
        entry("wood_acacia", "Acacia Wood Skin", "Your purchased wood planks are acacia.", Material.ACACIA_PLANKS, 400, "bw_wood");
        entry("wood_dark_oak", "Dark Oak Wood Skin", "Your purchased wood planks are dark oak.", Material.DARK_OAK_PLANKS, 500, "bw_wood");

        // ---- SkyWars shop ----
        entry("kit_knight", "Knight Kit", "Select the Knight SkyWars kit.", Material.GOLDEN_SWORD, 500, "sw_kits");
        entry("kit_archer", "Archer Kit", "Select the Archer SkyWars kit.", Material.BOW, 500, "sw_kits");
        entry("kit_armorer", "Armorer Kit", "Select the Armorer SkyWars kit.", Material.GOLDEN_CHESTPLATE, 500, "sw_kits");
        entry("kit_scout", "Scout Kit", "Select the Scout SkyWars kit.", Material.DIAMOND_BOOTS, 500, "sw_kits");
        entry("kit_ecologist", "Ecologist Kit", "Select the Ecologist SkyWars kit.", Material.OAK_SAPLING, 500, "sw_kits");
        entry("perk_gapple", "Golden Apple Perk", "Spawn with two golden apples in SkyWars.", Material.GOLDEN_APPLE, 500, "sw_perks");
        entry("perk_arrows", "Archer Perk", "Spawn with 16 extra arrows in SkyWars.", Material.ARROW, 500, "sw_perks");
        entry("perk_iron", "Iron Sword Perk", "Spawn with an iron sword in SkyWars.", Material.IRON_SWORD, 750, "sw_perks");
        entry("cage_gold", "Golden Cage", "A golden SkyWars cage.", Material.GOLD_BLOCK, 400, "sw_cages");
        entry("cage_ice", "Ice Cage", "A packed-ice SkyWars cage.", Material.PACKED_ICE, 400, "sw_cages");
        entry("cage_obsidian", "Obsidian Cage", "An obsidian SkyWars cage.", Material.OBSIDIAN, 600, "sw_cages");
    }

    // ---------------------------------------------------------------- catalogue / ownership

    public static Entry entry(String id) { return ENTRIES.get(id); }

    public static List<String> itemsFor(String category) {
        List<String> l = CATEGORIES.get(category);
        return l == null ? List.of() : new ArrayList<String>(l);
    }

    public static List<String> categoryIds() { return new ArrayList<String>(CATEGORIES.keySet()); }

    /** Categories a collectible menu page opens: names match LobbyMenus' ten categories. */
    public static String collectibleCategoryId(int index) {
        return switch (index) {
            case 0 -> "pets"; case 1 -> "mounts"; case 2 -> "gadgets"; case 3 -> "particle";
            case 4 -> "hats"; case 5 -> "clothing"; case 6 -> "banners"; case 7 -> "morphs";
            case 8 -> "emotes"; default -> "vault";
        };
    }

    public static String shopCategoryId(boolean bedwars, int index) {
        if (bedwars) {
            return switch (index) {
                case 0 -> "bw_shopkeeper"; case 1 -> "bw_projectile"; case 2 -> "bw_killeffect";
                case 3 -> "bw_killmessage"; case 4 -> "bw_glyph"; case 5 -> "bw_beddestroy";
                case 6 -> "bw_victory"; case 7 -> "bw_spray"; default -> "bw_wood";
            };
        }
        return switch (index) {
            case 0 -> "sw_kits"; case 1 -> "sw_perks"; case 2 -> "sw_cages";
            case 3 -> "bw_killeffect"; case 4 -> "bw_killmessage"; case 5 -> "bw_projectile";
            case 6 -> "bw_victory"; case 7 -> "bw_spray"; default -> "bw_wood";
        };
    }

    public static boolean isCollectible(String id) {
        Entry e = ENTRIES.get(id);
        if (e == null) return false;
        return e.category.equals("pets") || e.category.equals("mounts") || e.category.equals("gadgets")
                || e.category.equals("particle") || e.category.equals("hats") || e.category.equals("clothing")
                || e.category.equals("banners") || e.category.equals("morphs") || e.category.equals("emotes")
                || e.category.equals("vault");
    }

    public static String slotOf(String id) {
        if (id == null) return null;
        if (id.startsWith("pet_")) return "pet";
        if (id.startsWith("mount_")) return "mount";
        if (id.startsWith("gadget_")) return "gadget";
        if (id.startsWith("particle_")) return "particle";
        if (id.startsWith("hat_")) return "hat";
        if (id.startsWith("cloth_")) return "clothing";
        if (id.startsWith("banner_")) return "banner";
        if (id.startsWith("morph_")) return "morph";
        if (id.startsWith("emote_")) return "emote";
        if (id.startsWith("mystery_")) return "vault";
        if (id.startsWith("skin_")) return "shop.shopkeeper";
        if (id.startsWith("trail_")) return "shop.projectile";
        if (id.startsWith("kill_")) return "shop.killeffect";
        if (id.startsWith("msg_")) return "shop.killmessage";
        if (id.startsWith("glyph_")) return "shop.glyph";
        if (id.startsWith("bed_")) return "shop.beddestroy";
        if (id.startsWith("victory_")) return "shop.victory";
        if (id.startsWith("spray_")) return "shop.spray";
        if (id.startsWith("wood_")) return "shop.wood";
        if (id.startsWith("kit_")) return "shop.skywars.kit";
        if (id.startsWith("perk_")) return "shop.skywars.perk";
        if (id.startsWith("cage_")) return "shop.skywars.cage";
        return null;
    }

    public static String selected(UUID id, String slot) {
        return Profiles.playerData(id, "cosmetics." + slot);
    }

    private static Set<String> unlocked(UUID id) {
        String raw = Profiles.playerData(id, "cosmetics.unlocked");
        Set<String> out = new LinkedHashSet<String>();
        if (raw != null) for (String s : raw.split(",")) if (!s.isBlank()) out.add(s.trim());
        return out;
    }

    private static void saveUnlocked(UUID id, Set<String> set) {
        Profiles.setPlayerData(id, "cosmetics.unlocked", String.join(",", set));
    }

    public static boolean owned(UUID id, String itemId) {
        if (isCollectible(itemId)) return true;
        return unlocked(id).contains(itemId);
    }

    public static int unlockedCount(UUID id) { return unlocked(id).size(); }

    /** Click an item in a collectible/shop page: buy (shop), select/toggle, or open a mystery box. */
    public static String click(Player p, String id) {
        if (p == null || id == null) return "?";
        Entry e = ENTRIES.get(id);
        if (e == null) return "Unknown cosmetic.";
        if (id.startsWith("mystery_")) return openMysteryBox(p, new Random());
        String slot = slotOf(id);
        String cur = selected(p.getUuid(), slot);
        if (id.equals(cur)) {
            Profiles.setPlayerData(p, "cosmetics." + slot, null);
            applyLoadout(p);
            return "\u00a77Unequipped " + e.name + ".";
        }
        if (!owned(p.getUuid(), id)) {
            Profiles.Profile pr = Profiles.get(p);
            boolean sw = id.startsWith("kit_") || id.startsWith("perk_") || id.startsWith("cage_");
            int have = sw ? pr.swCoins : pr.bwCoins;
            if (have < e.price) {
                return "\u00a7cNot enough " + (sw ? "SkyWars" : "Bed Wars") + " coins for " + e.name
                        + " (" + e.price + ").";
            }
            if (sw) pr.swCoins -= e.price; else pr.bwCoins -= e.price;
            Set<String> set = unlocked(p.getUuid());
            set.add(id);
            saveUnlocked(p.getUuid(), set);
            Profiles.save();
        }
        Profiles.setPlayerData(p, "cosmetics." + slot, id);
        // one companion at a time: a mount is ridden, a pet follows, so picking one retires the other
        if (slot.equals("mount")) Profiles.setPlayerData(p, "cosmetics.pet", null);
        else if (slot.equals("pet")) Profiles.setPlayerData(p, "cosmetics.mount", null);
        applyLoadout(p);
        if (slot.equals("emote")) performEmote(p, id);
        return "\u00a7aEquipped " + e.name + "!";
    }

    // ---------------------------------------------------------------- apply / tick

    private static ItemStack equip(Material m) { return ItemStack.of(m); }

    /** Apply the player's selected lobby cosmetics: armour, scale, pets/mounts and hotbar gadget/emote/spray. */
    public static void applyLoadout(Player p) {
        if (p == null || !Lobby.isInLobby(p)) return;
        PlayerInventory inv = p.getInventory();
        Material helmet = null, chest = null, legs = null, boots = null;
        String hat = selected(p.getUuid(), "hat");
        if (hat != null) helmet = switch (hat) {
            case "hat_gold" -> Material.GOLDEN_HELMET;
            case "hat_iron" -> Material.IRON_HELMET;
            case "hat_diamond" -> Material.DIAMOND_HELMET;
            case "hat_pumpkin" -> Material.CARVED_PUMPKIN;
            default -> null;
        };
        String cloth = selected(p.getUuid(), "clothing");
        if (cloth != null) {
            Material base = switch (cloth) {
                case "cloth_leather" -> Material.LEATHER_CHESTPLATE;
                case "cloth_iron" -> Material.IRON_CHESTPLATE;
                case "cloth_gold" -> Material.GOLDEN_CHESTPLATE;
                case "cloth_diamond" -> Material.DIAMOND_CHESTPLATE;
                default -> null;
            };
            if (base != null) {
                chest = base;
                legs = switch (cloth) {
                    case "cloth_leather" -> Material.LEATHER_LEGGINGS;
                    case "cloth_iron" -> Material.IRON_LEGGINGS;
                    case "cloth_gold" -> Material.GOLDEN_LEGGINGS;
                    default -> Material.DIAMOND_LEGGINGS;
                };
                boots = switch (cloth) {
                    case "cloth_leather" -> Material.LEATHER_BOOTS;
                    case "cloth_iron" -> Material.IRON_BOOTS;
                    case "cloth_gold" -> Material.GOLDEN_BOOTS;
                    default -> Material.DIAMOND_BOOTS;
                };
            }
        }
        inv.setEquipment(EquipmentSlot.HELMET, (byte) 0, helmet == null ? ItemStack.AIR : equip(helmet));
        inv.setEquipment(EquipmentSlot.CHESTPLATE, (byte) 0, chest == null ? ItemStack.AIR : equip(chest));
        inv.setEquipment(EquipmentSlot.LEGGINGS, (byte) 0, legs == null ? ItemStack.AIR : equip(legs));
        inv.setEquipment(EquipmentSlot.BOOTS, (byte) 0, boots == null ? ItemStack.AIR : equip(boots));

        String morph = selected(p.getUuid(), "morph");
        double scale = switch (morph == null ? "" : morph) {
            case "morph_tiny" -> 0.5;
            case "morph_wide" -> 1.2;
            case "morph_giant" -> 1.5;
            default -> 1.0;
        };
        try { p.getAttribute(net.minestom.server.entity.attribute.Attribute.SCALE).setBaseValue(scale); }
        catch (Throwable ignored) { }

        updateCompanion(p);
        applyHotbarExtras(p, inv);
    }

    private static void applyHotbarExtras(Player p, PlayerInventory inv) {
        // menus.yml may have put a lobby item in either slot
        if (!LobbyItems.isLobbyItem(inv.getItemStack(5))) inv.setItemStack(5, ItemStack.AIR);
        if (!LobbyItems.isLobbyItem(inv.getItemStack(6))) inv.setItemStack(6, ItemStack.AIR);
        String gadget = selected(p.getUuid(), "gadget");
        if (gadget != null && inv.getItemStack(5).isAir()) {
            Material m = "gadget_snowball".equals(gadget) ? Material.SNOWBALL : Material.FIREWORK_ROCKET;
            inv.setItemStack(5, ItemStack.of(m).withCustomName(
                    net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection()
                            .deserialize("\u00a7d\u00a7lGadget: " + ENTRIES.get(gadget).name)));
        }
        String emote = selected(p.getUuid(), "emote");
        String spray = selected(p.getUuid(), "shop.spray");
        if (!inv.getItemStack(6).isAir()) return;
        if (emote != null) {
            inv.setItemStack(6, ItemStack.of(Material.PAPER).withCustomName(
                    net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection()
                            .deserialize("\u00a7d\u00a7lEmote: " + ENTRIES.get(emote).name)));
        } else if (spray != null) {
            inv.setItemStack(6, ItemStack.of(Material.FIREWORK_ROCKET).withCustomName(
                    net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection()
                            .deserialize("\u00a7d\u00a7lSpray: " + ENTRIES.get(spray).name)));
        }
    }

    /** Drop lobby-only visuals when a game starts (selections stay saved for the next lobby visit). */
    public static void leaveLobby(Player p) {
        if (p == null) return;
        Entity c = COMPANIONS.remove(p.getUuid());
        COMPANION_IDS.remove(p.getUuid());
        if (c != null) {
            try { c.removePassenger(p); } catch (Throwable ignored) { }
            if (!c.isRemoved()) c.remove();
        }
        try { p.getAttribute(net.minestom.server.entity.attribute.Attribute.SCALE).setBaseValue(1.0); }
        catch (Throwable ignored) { }
    }

    private static boolean isMount(String id) {
        return id != null && id.startsWith("mount_");
    }

    private static EntityType companionType(String id) {
        if (id == null) return null;
        return switch (id) {
            case "pet_wolf" -> EntityType.WOLF;
            case "pet_cat" -> EntityType.CAT;
            case "pet_parrot" -> EntityType.PARROT;
            case "mount_horse" -> EntityType.HORSE;
            case "mount_skeleton_horse" -> EntityType.SKELETON_HORSE;
            default -> null;
        };
    }

    private static void dropCompanion(Player p) {
        Entity old = COMPANIONS.remove(p.getUuid());
        COMPANION_IDS.remove(p.getUuid());
        if (old == null) return;
        try { old.removePassenger(p); } catch (Throwable ignored) { }
        if (!old.isRemoved()) old.remove();
    }

    private static void updateCompanion(Player p) {
        String pet = selected(p.getUuid(), "pet");
        String mount = selected(p.getUuid(), "mount");
        String want = pet != null ? pet : mount;
        EntityType type = companionType(want);
        if (type == null || !Lobby.isInLobby(p)) {
            dropCompanion(p);
            return;
        }
        String cur = COMPANION_IDS.get(p.getUuid());
        Entity existing = COMPANIONS.get(p.getUuid());
        if (existing != null && !existing.isRemoved() && want.equals(cur)) {
            if (isMount(want) && p.getVehicle() != existing) {
                try { existing.addPassenger(p); } catch (Throwable ignored) { }
            }
            return;
        }
        dropCompanion(p);
        Entity e = new Entity(type);
        e.setNoGravity(true);
        try { e.setHasPhysics(false); } catch (Throwable ignored) { }
        e.setCustomName(net.kyori.adventure.text.Component.text("\u00a7b" + ENTRIES.get(want).name));
        e.setCustomNameVisible(true);
        e.setInstance(p.getInstance(), companionSpot(p)).join();
        COMPANIONS.put(p.getUuid(), e);
        COMPANION_IDS.put(p.getUuid(), want);
        if (isMount(want)) {
            try { e.addPassenger(p); } catch (Throwable ignored) { }
        }
    }

    private static Pos companionSpot(Player p) {
        Pos at = p.getPosition();
        double yaw = Math.toRadians(at.yaw());
        double dx = Math.sin(yaw) * 1.6, dz = -Math.cos(yaw) * 1.6;
        return new Pos(at.x() + dx, at.y(), at.z() + dz, at.yaw(), 0f);
    }

    public static Entity companion(Player p) {
        return p == null ? null : COMPANIONS.get(p.getUuid());
    }

    /** Per-player cosmetic tick (called every 5 ticks from the lobby task): particles, companion follow. */
    public static void tick(Player p) {
        if (p == null || p.getInstance() == null) return;
        if (!Lobby.isInLobby(p)) return;
        Entity c = COMPANIONS.get(p.getUuid());
        if (c != null && !c.isRemoved()) {
            if (isMount(COMPANION_IDS.get(p.getUuid()))) {
                if (p.getVehicle() != c) {
                    try { c.addPassenger(p); } catch (Throwable ignored) { }
                }
            } else {
                try { c.teleport(companionSpot(p)); } catch (Throwable ignored) { }
            }
        }
        String pack = selected(p.getUuid(), "particle");
        if (pack != null) {
            Particle particle = particleFor(pack);
            if (particle != null) {
                Pos pos = p.getPosition();
                sendParticles(p.getInstance(), pos.add(0, 0.9, 0), particle, 0.25f, 4);
                PARTICLE_SENDS.incrementAndGet();
            }
        }
    }

    public static void tickAll() {
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) {
            if (Lobby.isBot(p)) continue;
            tick(p);
        }
    }

    private static Particle particleFor(String id) {
        if (id == null) return null;
        return switch (id) {
            case "particle_flame", "trail_flame", "kill_firework", "victory_firework", "spray_flame" -> Particle.FLAME;
            case "particle_heart", "trail_heart", "kill_heart", "victory_heart", "spray_heart", "emote_wave" -> Particle.HEART;
            case "particle_endrod", "trail_endrod" -> Particle.END_ROD;
            case "particle_cherry" -> Particle.CHERRY_LEAVES;
            case "kill_explosion" -> Particle.EXPLOSION;
            case "victory_rain", "glyph_star" -> Particle.END_ROD;
            case "glyph_heart" -> Particle.HEART;
            default -> Particle.HAPPY_VILLAGER;
        };
    }

    private static void sendParticles(Instance inst, Pos at, Particle particle, float spread, int count) {
        if (inst == null) return;
        ParticlePacket packet = new ParticlePacket(particle, at.x(), at.y(), at.z(),
                spread, spread, spread, 0f, count);
        for (Player viewer : inst.getPlayers()) {
            try { viewer.sendPacket(packet); } catch (Throwable ignored) { }
        }
    }

    // ---------------------------------------------------------------- usable gadget / emote / spray

    private static String plain(ItemStack item) {
        if (item == null || item.isAir()) return "";
        try {
            return PlainTextComponentSerializer.plainText().serialize(
                    item.get(net.minestom.server.component.DataComponents.CUSTOM_NAME));
        } catch (Throwable ignored) { return ""; }
    }

    public static boolean isCosmeticItem(ItemStack item) {
        String n = plain(item);
        return n.startsWith("Gadget: ") || n.startsWith("Emote: ") || n.startsWith("Spray: ");
    }

    public static void useItem(Player p, ItemStack item) {
        String n = plain(item);
        if (n.startsWith("Gadget: ")) {
            Pos at = p.getPosition().add(0, 1, 0);
            boolean snow = item.material() == Material.SNOWBALL;
            sendParticles(p.getInstance(), at, snow ? Particle.SNOWFLAKE : Particle.FIREWORK, 0.4f, 12);
            GADGET_USES.incrementAndGet();
            p.sendActionBar(net.kyori.adventure.text.Component.text(
                    "\u00a7d" + n + " \u00a77used!"));
        } else if (n.startsWith("Emote: ")) {
            String emote = selected(p.getUuid(), "emote");
            performEmote(p, emote == null ? "emote_wave" : emote);
        } else if (n.startsWith("Spray: ")) {
            String spray = selected(p.getUuid(), "shop.spray");
            spray(p, spray == null ? "spray_heart" : spray);
        }
    }

    /** Trigger an emote: title + particle burst, counts a use. */
    public static void performEmote(Player p, String emote) {
        if (p == null) return;
        String label = switch (emote == null ? "emote_wave" : emote) {
            case "emote_gg" -> "\u00a7a\u00a7lGG!";
            case "emote_dance" -> "\u00a7d\u00a7l*DANCE*";
            default -> "\u00a7b\u00a7l*WAVE*";
        };
        Titles.show(p, "\u00a7d\u00a7lEMOTE", label, 0, 30, 10);
        sendParticles(p.getInstance(), p.getPosition().add(0, 1, 0),
                emote != null && emote.equals("emote_gg") ? Particle.HAPPY_VILLAGER : Particle.HEART, 0.5f, 10);
        EMOTE_USES.incrementAndGet();
    }

    /** Place a particle spray in front of the player. */
    public static void spray(Player p, String sprayId) {
        if (p == null || p.getInstance() == null) return;
        Pos at = p.getPosition().add(0, 1.2, 0).add(p.getPosition().direction().mul(1.5));
        Particle particle = "spray_flame".equals(sprayId) ? Particle.FLAME : Particle.HEART;
        sendParticles(p.getInstance(), at, particle, 0.6f, 16);
        SPRAY_USES.incrementAndGet();
        p.sendActionBar(net.kyori.adventure.text.Component.text("\u00a7dSprayed!"));
    }

    // ---------------------------------------------------------------- mystery box

    private static final List<String> MYSTERY_POOL = List.of(
            "skin_zombie", "skin_skeleton", "skin_witch", "trail_flame", "trail_heart", "trail_endrod",
            "kill_explosion", "kill_heart", "kill_firework", "msg_gg", "msg_rekt", "msg_void",
            "glyph_star", "glyph_heart", "bed_boom", "bed_gg", "bed_bold",
            "victory_firework", "victory_heart", "victory_rain", "spray_heart", "spray_flame",
            "kit_knight", "kit_archer", "kit_armorer", "kit_scout", "kit_ecologist",
            "perk_gapple", "perk_arrows", "perk_iron", "cage_gold", "cage_ice", "cage_obsidian");

    public static String openMysteryBox(Player p, Random r) {
        if (p == null) return "";
        String pick = MYSTERY_POOL.get(Math.abs((r == null ? new Random() : r).nextInt()) % MYSTERY_POOL.size());
        Entry e = ENTRIES.get(pick);
        Set<String> set = unlocked(p.getUuid());
        MYSTERY_OPENED.incrementAndGet();
        if (set.contains(pick)) {
            // duplicate: convert into Bed Wars coins as Hypixel's mystery boxes do
            Profiles.Profile pr = Profiles.get(p);
            pr.bwCoins += 100;
            Profiles.save();
            return "\u00a7eDuplicate " + e.name + " \u2192 \u00a7a+100 Bed Wars coins!";
        }
        set.add(pick);
        saveUnlocked(p.getUuid(), set);
        Profiles.save();
        return "\u00a6\u00a76Mystery Box \u2192 \u00a7aUnlocked \u00a7e" + e.name + "\u00a7a!";
    }

    // ---------------------------------------------------------------- game hooks

    /** The shopkeeper entity type selected by this team's first member with a skin, or VILLAGER. */
    public static EntityType shopkeeperType(Collection<UUID> teamPlayers) {
        if (teamPlayers != null) {
            for (UUID id : teamPlayers) {
                String skin = selected(id, "shop.shopkeeper");
                if (skin == null) continue;
                return switch (skin) {
                    case "skin_zombie" -> EntityType.ZOMBIE;
                    case "skin_skeleton" -> EntityType.SKELETON;
                    case "skin_witch" -> EntityType.WITCH;
                    default -> EntityType.VILLAGER;
                };
            }
        }
        return EntityType.VILLAGER;
    }

    public static Particle trailParticle(UUID shooter) {
        String id = selected(shooter, "shop.projectile");
        if (id == null) return null;
        return switch (id) {
            case "trail_heart" -> Particle.HEART;
            case "trail_endrod" -> Particle.END_ROD;
            default -> Particle.FLAME;
        };
    }

    /** Start a projectile trail on a freshly launched projectile; returns true when a trail is active. */
    public static boolean trailArrow(net.minestom.server.entity.Entity projectile, UUID shooter) {
        Particle particle = trailParticle(shooter);
        if (particle == null || projectile == null || projectile.getInstance() == null) return false;
        TRAILS_STARTED.incrementAndGet();
        final int[] left = {20};
        MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (left[0]-- <= 0 || projectile.isRemoved() || projectile.getInstance() == null) return;
            sendParticles(projectile.getInstance(), projectile.getPosition(), particle, 0.02f, 1);
        }).repeat(TaskSchedule.tick(2)).schedule();
        return true;
    }

    /** A particle burst at the victim when the killer has a kill effect selected; null when none. */
    public static boolean killEffect(UUID killer, Instance inst, Pos at, boolean finalKill) {
        if (killer == null) return false;
        String id = selected(killer, "shop.killeffect");
        if (id == null) return false;
        Particle particle = switch (id) {
            case "kill_heart" -> Particle.HEART;
            case "kill_firework" -> Particle.FIREWORK;
            default -> Particle.EXPLOSION;
        };
        sendParticles(inst, at.add(0, 1, 0), particle, finalKill ? 0.8f : 0.4f, finalKill ? 24 : 10);
        String glyph = selected(killer, "shop.glyph");
        if (glyph != null) sendParticles(inst, at.add(0, 1.4, 0), particleFor(glyph), 0.5f, 8);
        KILL_EFFECTS.incrementAndGet();
        return true;
    }

    /** The planks material for a player's selected wood skin (oak when none). */
    public static Material woodPlankMaterial(UUID id) {
        String sel = selected(id, "shop.wood");
        if (sel == null) return Material.OAK_PLANKS;
        return switch (sel) {
            case "wood_spruce" -> Material.SPRUCE_PLANKS;
            case "wood_birch" -> Material.BIRCH_PLANKS;
            case "wood_jungle" -> Material.JUNGLE_PLANKS;
            case "wood_acacia" -> Material.ACACIA_PLANKS;
            case "wood_dark_oak" -> Material.DARK_OAK_PLANKS;
            default -> Material.OAK_PLANKS;
        };
    }

    /** The killer's custom kill-message line, or null for the default line. */
    public static String killMessage(UUID killer, String victimName, String killerName, boolean finalKill,
                                     boolean voidDeath) {
        if (killer == null) return null;
        String id = selected(killer, "shop.killmessage");
        if (id == null) return null;
        String tail = finalKill ? " \u00a7b\u00a7lFINAL KILL!" : "";
        return switch (id) {
            case "msg_gg" -> "\u00a7f" + victimName + " \u00a77was defeated by \u00a7a" + killerName + "\u00a77. \u00a7aGG!" + tail;
            case "msg_rekt" -> "\u00a7c\u00a7lREKT! \u00a7f" + victimName + " \u00a77got destroyed by \u00a7c" + killerName + "\u00a77." + tail;
            case "msg_void" -> voidDeath ? "\u00a7f" + victimName + " \u00a77took the scenic route off the map thanks to \u00a7b" + killerName + "\u00a77." + tail
                    : "\u00a7f" + victimName + " \u00a77was slain by \u00a7b" + killerName + "\u00a77." + tail;
            default -> null;
        };
    }

    /** The breaker's custom bed-destroy line, or null for the default line. */
    public static String bedDestroyMessage(UUID breaker, String breakerName, String team) {
        if (breaker == null) return null;
        String id = selected(breaker, "shop.beddestroy");
        if (id == null) return null;
        return switch (id) {
            case "bed_boom" -> "\u00a7f\u00a7lBED DESTRUCTION > \u00a76" + team + " \u00a77was blown up by \u00a7c" + breakerName + "\u00a77!";
            case "bed_gg" -> "\u00a7f\u00a7lBED DESTRUCTION > \u00a76" + team + " \u00a77was GG'd by \u00a7a" + breakerName + "\u00a77!";
            case "bed_bold" -> "\u00a7f\u00a7lBED DESTRUCTION > \u00a7f" + team + " Team \u00a77bed was destroyed by " + breakerName + "\u00a77!";
            default -> null;
        };
    }

    /** Fireworks/particles around a winner with a victory dance selected. */
    public static boolean victoryDance(Player p) {
        if (p == null || p.getInstance() == null) return false;
        String id = selected(p.getUuid(), "shop.victory");
        if (id == null) return false;
        Particle particle = switch (id) {
            case "victory_heart" -> Particle.HEART;
            case "victory_rain" -> Particle.END_ROD;
            default -> Particle.FIREWORK;
        };
        sendParticles(p.getInstance(), p.getPosition().add(0, 1.5, 0), particle, 1.2f, 30);
        VICTORY_DANCES.incrementAndGet();
        return true;
    }

    /** Add the SkyWars perk's items to an inventory; returns the material name added or null. */
    public static String applySkywarsPerk(PlayerInventory inv, UUID id) {
        if (inv == null || id == null) return null;
        String perk = selected(id, "shop.skywars.perk");
        if (perk == null) return null;
        return switch (perk) {
            case "perk_gapple" -> { inv.addItemStack(ItemStack.of(Material.GOLDEN_APPLE, 2)); yield "GOLDEN_APPLE"; }
            case "perk_arrows" -> { inv.addItemStack(ItemStack.of(Material.ARROW, 16)); yield "ARROW"; }
            case "perk_iron" -> { inv.addItemStack(ItemStack.of(Material.IRON_SWORD)); yield "IRON_SWORD"; }
            default -> null;
        };
    }

    /** The block a player's SkyWars cage is built from (default glass). */
    public static Block cageBlock(UUID id) {
        String cage = selected(id, "shop.skywars.cage");
        if (cage == null) return Block.GLASS;
        return switch (cage) {
            case "cage_gold" -> Block.GOLD_BLOCK;
            case "cage_ice" -> Block.PACKED_ICE;
            case "cage_obsidian" -> Block.OBSIDIAN;
            default -> Block.GLASS;
        };
    }

    /** SkyWars kit chosen through the shop's Kits page, or null. */
    public static String skywarsKitChoice(UUID id) {
        String id2 = selected(id, "shop.skywars.kit");
        if (id2 == null || !id2.startsWith("kit_")) return null;
        return id2.substring("kit_".length()).toUpperCase(Locale.ROOT);
    }

    /** Human label for a slot status, used by the menu lore. */
    public static String status(Player p, String id) {
        if (p == null) return "";
        String slot = slotOf(id);
        if (id.equals(selected(p.getUuid(), slot))) return "\u00a7aSelected";
        if (!owned(p.getUuid(), id)) return "\u00a7cLocked \u00a77- \u00a76" + ENTRIES.get(id).price + " coins";
        return "\u00a7eClick to equip";
    }

    // ---------------------------------------------------------------- counters

    public static int particleSends() { return PARTICLE_SENDS.get(); }
    public static int killEffectsPlayed() { return KILL_EFFECTS.get(); }
    public static int projectileTrailsStarted() { return TRAILS_STARTED.get(); }
    public static int victoryDancesPlayed() { return VICTORY_DANCES.get(); }
    public static int gadgetUses() { return GADGET_USES.get(); }
    public static int emoteUses() { return EMOTE_USES.get(); }
    public static int sprayUses() { return SPRAY_USES.get(); }
    public static int mysteryBoxesOpened() { return MYSTERY_OPENED.get(); }
}
