package net.h2020.minestom;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.minestom.server.component.DataComponents;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityProjectile;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.entity.projectile.ProjectileCollideWithBlockEvent;
import net.minestom.server.event.entity.projectile.ProjectileCollideWithEntityEvent;
import net.minestom.server.event.inventory.InventoryButtonClickEvent;
import net.minestom.server.event.inventory.InventoryCloseEvent;
import net.minestom.server.event.inventory.InventoryItemChangeEvent;
import net.minestom.server.event.inventory.InventoryPreClickEvent;
import net.minestom.server.event.player.PlayerBlockInteractEvent;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.click.Click;
import net.minestom.server.inventory.type.EnchantmentTableInventory;
import net.minestom.server.inventory.type.EnchantmentTableInventory.EnchantmentSlot;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.enchant.Enchantment;
import net.minestom.server.registry.RegistryKey;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/**
 * Bottles o' enchanting and enchanting tables with the 1.8 rules: three offers, their level from the bookshelves around
 * the table, one to three levels taken. The lapis lies in the table already, there is none to find in the chests.
 */
public final class Enchanting {

    /** What a table can give. Only what does something here, so no looting, fortune, silk touch, thorns or respiration. */
    private enum Offer {
        PROTECTION(Enchantment.PROTECTION, 10, 4, 1, 11, 20, Enchanting::armor),
        FIRE_PROTECTION(Enchantment.FIRE_PROTECTION, 5, 4, 10, 8, 12, Enchanting::armor),
        FEATHER_FALLING(Enchantment.FEATHER_FALLING, 5, 4, 5, 6, 10, n -> n.endsWith("_boots")),
        BLAST_PROTECTION(Enchantment.BLAST_PROTECTION, 2, 4, 5, 8, 12, Enchanting::armor),
        PROJECTILE_PROTECTION(Enchantment.PROJECTILE_PROTECTION, 5, 4, 3, 6, 15, Enchanting::armor),
        AQUA_AFFINITY(Enchantment.AQUA_AFFINITY, 2, 1, 1, 0, 40, n -> n.endsWith("_helmet")),
        DEPTH_STRIDER(Enchantment.DEPTH_STRIDER, 2, 3, 10, 10, 15, n -> n.endsWith("_boots")),
        SHARPNESS(Enchantment.SHARPNESS, 10, 5, 1, 11, 20, n -> n.endsWith("_sword")),
        SMITE(Enchantment.SMITE, 5, 5, 5, 8, 20, n -> n.endsWith("_sword")),
        BANE_OF_ARTHROPODS(Enchantment.BANE_OF_ARTHROPODS, 5, 5, 5, 8, 20, n -> n.endsWith("_sword")),
        KNOCKBACK(Enchantment.KNOCKBACK, 5, 2, 5, 20, 50, n -> n.endsWith("_sword")),
        FIRE_ASPECT(Enchantment.FIRE_ASPECT, 2, 2, 10, 20, 50, n -> n.endsWith("_sword")),
        EFFICIENCY(Enchantment.EFFICIENCY, 10, 5, 1, 10, 50, Enchanting::tool),
        UNBREAKING(Enchantment.UNBREAKING, 5, 3, 5, 8, 50, n -> tool(n) || n.endsWith("_sword") || n.equals("bow") || armor(n)),
        POWER(Enchantment.POWER, 10, 5, 1, 10, 15, n -> n.equals("bow")),
        PUNCH(Enchantment.PUNCH, 2, 2, 12, 20, 25, n -> n.equals("bow")),
        FLAME(Enchantment.FLAME, 2, 1, 20, 0, 30, n -> n.equals("bow")),
        INFINITY(Enchantment.INFINITY, 1, 1, 20, 0, 30, n -> n.equals("bow"));

        final RegistryKey<Enchantment> key;
        final int weight, max, from, step, width;
        final Predicate<String> fits;

        Offer(RegistryKey<Enchantment> key, int weight, int max, int from, int step, int width, Predicate<String> fits) {
            this.key = key; this.weight = weight; this.max = max; this.from = from; this.step = step; this.width = width; this.fits = fits;
        }

        /** The highest level that power reaches, 0 for none. */
        int level(int power) {
            for (int l = max; l > 0; l--) {
                int least = from + step * (l - 1);
                if (power >= least && power <= least + width) return l;
            }
            return 0;
        }

        /** Only one kind of protection on a piece (feather falling goes with any), one kind of damage on a sword. */
        boolean with(Offer o) {
            if (this == o) return false;
            return !(protection() && o.protection()) && !(damage() && o.damage());
        }

        private boolean protection() { return this == PROTECTION || this == FIRE_PROTECTION || this == BLAST_PROTECTION || this == PROJECTILE_PROTECTION; }
        private boolean damage() { return this == SHARPNESS || this == SMITE || this == BANE_OF_ARTHROPODS; }
    }

    private record Rolled(Offer what, int level) { }

    /** An open table: who uses it, how many bookshelves stand around it. */
    private record Use(UUID player, int shelves) { }

    private static final int ITEM = 0, LAPIS = 1, SHELVES = 15;
    private static final double REACH = 8;
    private static final Map<EnchantmentTableInventory, Use> OPEN = new ConcurrentHashMap<>();
    /** The offers stay the same until something is enchanted, putting the item in again does not change them. */
    private static final Map<UUID, Long> SEEDS = new ConcurrentHashMap<>();

    private Enchanting() { }

    static void install(EventNode<Event> events, Games games) {
        events.addListener(PlayerUseItemEvent.class, event -> {
            Player p = event.getPlayer();
            if (event.isCancelled() || event.getItemStack().material() != Material.EXPERIENCE_BOTTLE || !playing(games, p)) return;
            event.setCancelled(true);
            if (p.getGameMode() != GameMode.CREATIVE) p.setItemInHand(event.getHand(), event.getItemStack().consume(1));
            toss(p);
        });
        events.addListener(ProjectileCollideWithBlockEvent.class, event -> smash(games, event.getEntity(), event.getCollisionPosition()));
        events.addListener(ProjectileCollideWithEntityEvent.class, event -> smash(games, event.getEntity(), event.getCollisionPosition()));
        events.addListener(PlayerBlockInteractEvent.class, event -> {
            Player p = event.getPlayer();
            if (event.isCancelled() || !event.getBlock().compare(Block.ENCHANTING_TABLE) || !playing(games, p)
                    || p.isSneaking() && !p.getItemInMainHand().isAir()) return;
            event.setBlockingItemUse(true);
            open(p, shelves(p.getInstance(), event.getBlockPosition().blockX(), event.getBlockPosition().blockY(), event.getBlockPosition().blockZ()));
        });
        events.addListener(InventoryItemChangeEvent.class, event -> {
            if (event.getInventory() instanceof EnchantmentTableInventory table && event.getSlot() == ITEM) offer(table);
        });
        events.addListener(InventoryPreClickEvent.class, event -> {
            Player p = event.getPlayer();
            if (event.isCancelled() || !(p.getOpenInventory() instanceof EnchantmentTableInventory table) || !OPEN.containsKey(table)) return;
            Click c = event.getClick();
            boolean top = event.getInventory() == table;
            if (c instanceof Click.Double || top && (event.getSlot() == LAPIS || c instanceof Click.LeftDrag || c instanceof Click.RightDrag)) {
                event.setCancelled(true);
            } else if (!top && (c instanceof Click.LeftShift || c instanceof Click.RightShift)) {
                event.setCancelled(true);
                ItemStack from = p.getInventory().getItemStack(event.getSlot());
                if (from.isAir() || !table.getItemStack(ITEM).isAir()) return;
                p.getInventory().setItemStack(event.getSlot(), from.consume(1));
                table.setItemStack(ITEM, from.withAmount(1));
            }
        });
        events.addListener(InventoryButtonClickEvent.class, event -> {
            if (event.getInventory() instanceof EnchantmentTableInventory table && playing(games, event.getPlayer()))
                enchant(event.getPlayer(), table, event.getButtonId());
        });
        events.addListener(InventoryCloseEvent.class, event -> {
            if (!(event.getInventory() instanceof EnchantmentTableInventory table) || OPEN.remove(table) == null) return;
            ItemStack left = table.getItemStack(ITEM);
            if (left.isAir() || !playing(games, event.getPlayer())) return;
            if (!event.getPlayer().getInventory().addItemStack(left)) event.getPlayer().dropItem(left);
        });
    }

    private static boolean playing(Games games, Player p) {
        return games.gameAt(p.getInstance()) instanceof SkywarsGame sw && sw.state() == SkywarsGame.State.PLAYING
                && sw.alive().contains(p.getUuid());
    }

    // ---- bottles

    private static void toss(Player p) {
        Pos at = p.getPosition();
        EntityProjectile bottle = new EntityProjectile(p, EntityType.EXPERIENCE_BOTTLE);
        bottle.setAerodynamics(new net.minestom.server.collision.Aerodynamics(0.07, 0.99, 0.99));
        // thrown upwards: 20 degrees over where one looks
        bottle.setInstance(p.getInstance(), new Pos(at.x(), at.y() + p.getEyeHeight() - 0.1, at.z(), at.yaw(), at.pitch()));
        bottle.setVelocity(at.withPitch(at.pitch() - 20).direction().mul(0.7 * net.minestom.server.ServerFlag.SERVER_TICKS_PER_SECOND));
        sound(p.getInstance(), at, "entity.experience_bottle.throw", 0.5f, 0.45f);
    }

    /** The experience goes to who threw it if they are near, otherwise to the nearest player. */
    private static void smash(Games games, Entity bottle, Pos at) {
        if (bottle.getEntityType() != EntityType.EXPERIENCE_BOTTLE || bottle.isRemoved()) return;
        Instance world = bottle.getInstance();
        Entity by = bottle instanceof EntityProjectile thrown ? thrown.getShooter() : null;
        bottle.remove();
        if (world == null) return;
        sound(world, at, "entity.splash_potion.break", 1f, 1f);
        Player best = null;
        double least = REACH;
        for (Player p : world.getPlayers()) {
            double d = p.getPosition().distance(at);
            if (d > REACH || !playing(games, p)) continue;
            if (p == by) { best = p; break; }
            if (d < least) { least = d; best = p; }
        }
        if (best == null) return;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        give(best, 3 + random.nextInt(5) + random.nextInt(5));
    }

    /** Points a level takes in 1.8. */
    private static int points(int level) {
        return level >= 30 ? 112 + (level - 30) * 9 : level >= 15 ? 37 + (level - 15) * 5 : 7 + level * 2;
    }

    public static void give(Player p, int points) {
        int level = p.getLevel();
        float bar = p.getExp() + (float) points / points(level);
        while (bar >= 1f) {
            bar = (bar - 1f) * points(level);
            level++;
            bar /= points(level);
        }
        boolean up = level / 5 > p.getLevel() / 5;
        p.setLevel(level);
        p.setExp(Math.max(0f, Math.min(0.999f, bar)));
        p.playSound(Sound.sound(Key.key(up ? "entity.player.levelup" : "entity.experience_orb.pickup"), Sound.Source.PLAYER, up ? 0.75f : 0.2f, 1f));
    }

    // ---- the table

    public static void open(Player p, int shelves) {
        EnchantmentTableInventory table = new EnchantmentTableInventory(Component.text("Enchant"));
        SEEDS.computeIfAbsent(p.getUuid(), id -> ThreadLocalRandom.current().nextLong());
        OPEN.put(table, new Use(p.getUuid(), shelves));
        table.setItemStack(LAPIS, ItemStack.of(Material.LAPIS_LAZULI, 3));
        if (!p.openInventory(table)) { OPEN.remove(table); return; }
        offer(table);
    }

    /** Bookshelves two blocks away, on the table's height or one over it, with nothing in between. */
    private static int shelves(Instance world, int x, int y, int z) {
        int n = 0;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (dx == 0 && dz == 0 || !air(world, x + dx, y, z + dz) || !air(world, x + dx, y + 1, z + dz)) continue;
            for (int up = 0; up < 2; up++) {
                n += shelf(world, x + dx * 2, y + up, z + dz * 2);
                if (dx != 0 && dz != 0) n += shelf(world, x + dx * 2, y + up, z + dz) + shelf(world, x + dx, y + up, z + dz * 2);
            }
        }
        return Math.min(n, SHELVES);
    }

    private static boolean air(Instance world, int x, int y, int z) { return world.isChunkLoaded(x >> 4, z >> 4) && world.getBlock(x, y, z).air(); }

    private static int shelf(Instance world, int x, int y, int z) {
        return world.isChunkLoaded(x >> 4, z >> 4) && world.getBlock(x, y, z).compare(Block.BOOKSHELF) ? 1 : 0;
    }

    /** Level the offer in a slot asks for, 0 for no offer. */
    private static int asks(Random random, int slot, int shelves) {
        int base = random.nextInt(8) + 1 + (shelves >> 1) + random.nextInt(shelves + 1);
        int level = slot == 0 ? Math.max(base / 3, 1) : slot == 1 ? base * 2 / 3 + 1 : Math.max(base, shelves * 2);
        return level < slot + 1 ? 0 : level;
    }

    /** The levels of the three slots; they belong to the seed, not to the item. */
    private static int[] asks(Use use) {
        Random random = new Random(SEEDS.getOrDefault(use.player(), 0L));
        int[] out = new int[3];
        for (int i = 0; i < 3; i++) out[i] = asks(random, i, use.shelves());
        return out;
    }

    private static void offer(EnchantmentTableInventory table) {
        Use use = OPEN.get(table);
        if (use == null) return;
        ItemStack item = table.getItemStack(ITEM);
        int[] asks = asks(use);
        for (EnchantmentSlot slot : EnchantmentSlot.values()) {
            int i = slot.ordinal();
            List<Rolled> rolled = asks[i] == 0 || !takes(item) ? List.of() : roll(item, asks[i], SEEDS.getOrDefault(use.player(), 0L) + i);
            Rolled shown = rolled.isEmpty() ? null : rolled.get(new Random(i + asks[i]).nextInt(rolled.size()));
            table.setLevelRequirement(slot, (short) (shown == null ? 0 : asks[i]));
            table.setEnchantmentShown(slot, shown == null ? null : shown.what().key);
            table.setEnchantmentLevel(slot, (short) (shown == null ? -1 : shown.level()));
        }
    }

    private static void enchant(Player p, EnchantmentTableInventory table, int slot) {
        Use use = OPEN.get(table);
        if (use == null || slot < 0 || slot > 2) return;
        ItemStack item = table.getItemStack(ITEM);
        int asks = asks(use)[slot];
        if (asks == 0 || !takes(item) || p.getGameMode() != GameMode.CREATIVE && p.getLevel() < Math.max(asks, slot + 1)) return;
        List<Rolled> rolled = roll(item, asks, SEEDS.getOrDefault(use.player(), 0L) + slot);
        if (rolled.isEmpty()) return;
        EnchantmentList list = EnchantmentList.EMPTY;
        for (Rolled r : rolled) list = list.with(r.what().key, r.level());
        if (p.getGameMode() != GameMode.CREATIVE) p.setLevel(p.getLevel() - slot - 1);
        SEEDS.put(use.player(), ThreadLocalRandom.current().nextLong());
        table.setItemStack(ITEM, item.with(DataComponents.ENCHANTMENTS, list));
        offer(table);
        sound(p.getInstance(), p.getPosition(), "block.enchantment_table.use", 1f, 1f);
    }

    private static boolean takes(ItemStack item) {
        if (item.isAir() || item.amount() != 1 || enchantability(item.material().key().value()) == 0) return false;
        EnchantmentList has = item.get(DataComponents.ENCHANTMENTS);
        return has == null || has.enchantments().isEmpty();
    }

    private static List<Rolled> roll(ItemStack item, int asks, long seed) {
        String name = item.material().key().value();
        Random random = new Random(seed);
        int half = enchantability(name) / 2;
        int power = asks + 1 + random.nextInt((half >> 1) + 1) + random.nextInt((half >> 1) + 1);
        power = Math.max(1, (int) (power * (1 + (random.nextFloat() + random.nextFloat() - 1) * 0.15f) + 0.5f));
        List<Rolled> can = new ArrayList<>(), out = new ArrayList<>();
        for (Offer o : Offer.values()) {
            int level = o.fits.test(name) ? o.level(power) : 0;
            if (level > 0) can.add(new Rolled(o, level));
        }
        for (int left = power; !can.isEmpty() && (out.isEmpty() || random.nextInt(50) <= left); left = out.size() == 1 ? left : left / 2) {
            Rolled pick = pick(random, can);
            out.add(pick);
            can.removeIf(r -> !r.what().with(pick.what()));
        }
        return out;
    }

    private static Rolled pick(Random random, List<Rolled> from) {
        int all = 0;
        for (Rolled r : from) all += r.what().weight;
        int at = random.nextInt(all);
        for (Rolled r : from) if ((at -= r.what().weight) < 0) return r;
        return from.getLast();
    }

    private static boolean armor(String n) {
        return n.endsWith("_helmet") || n.endsWith("_chestplate") || n.endsWith("_leggings") || n.endsWith("_boots");
    }

    private static boolean tool(String n) { return n.endsWith("_pickaxe") || n.endsWith("_axe") || n.endsWith("_shovel"); }

    private static int enchantability(String n) {
        boolean armor = armor(n);
        if (n.equals("bow")) return 1;
        if (!armor && !tool(n) && !n.endsWith("_sword")) return 0;
        String of = n.substring(0, n.indexOf('_'));
        return switch (of) {
            case "leather", "wooden" -> 15;
            case "stone" -> 5;
            case "chainmail" -> 12;
            case "iron" -> armor ? 9 : 14;
            case "golden" -> armor ? 25 : 22;
            case "diamond" -> 10;
            default -> 0;
        };
    }

    private static void sound(Instance world, Pos at, String name, float volume, float pitch) {
        world.playSound(Sound.sound(Key.key(name), Sound.Source.PLAYER, volume, pitch), at.x(), at.y(), at.z());
    }
}
