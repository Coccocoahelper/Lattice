package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.potion.Potion;
import net.minestom.server.potion.PotionEffect;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Functional spectator settings (night vision, fly speed, flight) behind the spectator hotbar book. */
public final class SpectatorSettingsMenu {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final Map<Inventory, Map<Integer, Runnable>> MENUS =
            new LinkedHashMap<Inventory, Map<Integer, Runnable>>();
    private static final float[] SPEEDS = {0.05f, 0.1f, 0.2f, 0.35f, 0.5f};
    private static final Map<UUID, Integer> SPEED_INDEX = new java.util.concurrent.ConcurrentHashMap<UUID, Integer>();
    private static final Map<UUID, Boolean> NIGHT_VISION = new java.util.concurrent.ConcurrentHashMap<UUID, Boolean>();
    private static final Map<UUID, Boolean> FLIGHT = new java.util.concurrent.ConcurrentHashMap<UUID, Boolean>();

    private SpectatorSettingsMenu() { }

    public static boolean isMenu(Inventory inv) { return inv != null && MENUS.containsKey(inv); }

    public static boolean click(Player p, Inventory inv, int slot) {
        Map<Integer, Runnable> actions = MENUS.remove(inv);
        if (actions == null) return false;
        Runnable r = actions.get(slot);
        if (r != null) r.run();
        return true;
    }

    private static ItemStack item(Material m, String name, String... lore) {
        ItemStack s = ItemStack.of(m).withCustomName(LEGACY.deserialize(name));
        if (lore.length > 0) {
            java.util.List<Component> ls = new java.util.ArrayList<Component>();
            for (String l : lore) ls.add(LEGACY.deserialize(l));
            s = s.withLore(ls);
        }
        return s;
    }

    public static int speedIndex(Player p) {
        return SPEED_INDEX.getOrDefault(p.getUuid(), 1);
    }

    public static Inventory build(Player p) {
        Inventory inv = new Inventory(InventoryType.CHEST_3_ROW,
                LEGACY.deserialize("Spectator Settings"));
        Map<Integer, Runnable> actions = new LinkedHashMap<Integer, Runnable>();
        MENUS.put(inv, actions);

        boolean nv = NIGHT_VISION.getOrDefault(p.getUuid(), false);
        inv.setItemStack(10, item(Material.ENDER_EYE, "\u00a7aNight Vision: " + (nv ? "\u00a7aON" : "\u00a7cOFF"),
                "\u00a77Toggle night vision."));
        actions.put(10, () -> {
            boolean now = !NIGHT_VISION.getOrDefault(p.getUuid(), false);
            NIGHT_VISION.put(p.getUuid(), now);
            apply(p);
            MenuStyle.open(p, "spectator-settings", build(p));
        });

        int idx = speedIndex(p);
        inv.setItemStack(12, item(Material.FEATHER, "\u00a7aSpeed: \u00a7e" + idx,
                "\u00a77Change your spectator flight speed.", "\u00a77Levels 1-5."));
        actions.put(12, () -> {
            int next = speedIndex(p) + 1;
            if (next > SPEEDS.length) next = 1;
            SPEED_INDEX.put(p.getUuid(), next);
            apply(p);
            MenuStyle.open(p, "spectator-settings", build(p));
        });

        boolean fly = FLIGHT.getOrDefault(p.getUuid(), true);
        inv.setItemStack(14, item(Material.ELYTRA, "\u00a7aFlight: " + (fly ? "\u00a7aON" : "\u00a7cOFF"),
                "\u00a77Toggle spectator flight."));
        actions.put(14, () -> {
            boolean now = !FLIGHT.getOrDefault(p.getUuid(), true);
            FLIGHT.put(p.getUuid(), now);
            apply(p);
            MenuStyle.open(p, "spectator-settings", build(p));
        });

        inv.setItemStack(22, item(Material.BARRIER, "\u00a7cClose"));
        actions.put(22, () -> p.closeInventory());
        ItemStack glass = ItemStack.of(Material.GRAY_STAINED_GLASS_PANE).withCustomName(Component.text(" "));
        for (int i = 0; i < inv.getSize(); i++) if (inv.getItemStack(i).isAir()) inv.setItemStack(i, glass);
        return inv;
    }

    /** Apply the stored settings to a spectator. */
    public static void apply(Player p) {
        if (p == null) return;
        boolean nv = NIGHT_VISION.getOrDefault(p.getUuid(), false);
        if (nv) p.addEffect(new Potion(PotionEffect.NIGHT_VISION, 0, Potion.INFINITE_DURATION));
        else p.removeEffect(PotionEffect.NIGHT_VISION);
        boolean fly = FLIGHT.getOrDefault(p.getUuid(), true);
        p.setAllowFlying(fly);
        p.setFlying(fly);
        p.setFlyingSpeed(SPEEDS[Math.max(0, Math.min(SPEEDS.length - 1, speedIndex(p) - 1))]);
    }
}
