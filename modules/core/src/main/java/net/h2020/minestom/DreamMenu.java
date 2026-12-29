package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Dream Calendar: seven weeks of the rotation; clicking the current entry queues that Dream mode. */
public final class DreamMenu {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final Map<Inventory, Map<Integer, Runnable>> MENUS =
            new LinkedHashMap<Inventory, Map<Integer, Runnable>>();
    private static Games games;
    private static MapCatalog catalog;

    private DreamMenu() { }

    public static void init(Games g, MapCatalog c) { games = g; catalog = c; }

    public static boolean isMenu(Inventory inv) { return inv != null && MENUS.containsKey(inv); }

    public static boolean click(Player p, Inventory inv, int slot) {
        Map<Integer, Runnable> actions = MENUS.remove(inv);
        if (actions == null) return false;
        Runnable r = actions.get(slot);
        currentClicker = p;
        try { if (r != null) r.run(); } finally { currentClicker = null; }
        return true;
    }

    private static ItemStack item(BedwarsDreamRotation.RotationEntry entry, boolean current, long days,
                                  LocalDate today) {
        BedwarsDreamRotation.DreamMode mode = entry.mode();
        List<Component> lore = new ArrayList<Component>();
        lore.add(LEGACY.deserialize("\u00a78Dream Rotation"));
        lore.add(Component.text(""));
        for (String line : wrap(mode.description())) lore.add(LEGACY.deserialize("\u00a77" + line));
        lore.add(Component.text(""));
        lore.add(LEGACY.deserialize("\u00a77" + entry.startsAt() + " - " + entry.endsAt()));
        lore.add(Component.text(""));
        if (current) {
            lore.add(LEGACY.deserialize("\u00a7aThis mode is currently featured."));
            lore.add(LEGACY.deserialize("\u00a7eClick to play!"));
        } else {
            lore.add(LEGACY.deserialize("\u00a7eThis mode will be featured in " + days + " days."));
        }
        String name = (current ? "\u00a76\u2738 \u00a7l" : "\u00a7f\u00a7l") + mode.displayName();
        return ItemStack.of(mode.icon()).withCustomName(LEGACY.deserialize(name)).withLore(lore);
    }

    private static List<String> wrap(String text) {
        List<String> out = new ArrayList<String>();
        String[] words = text.split(" ");
        StringBuilder line = new StringBuilder();
        for (String w : words) {
            if (line.length() > 0 && line.length() + w.length() + 1 > 34) {
                out.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(w);
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }

    public static Inventory build() {
        Inventory inv = new Inventory(InventoryType.CHEST_4_ROW,
                LEGACY.deserialize("Dream Calendar"));
        Map<Integer, Runnable> actions = new LinkedHashMap<Integer, Runnable>();
        MENUS.put(inv, actions);
        LocalDate today = LocalDate.now();
        List<BedwarsDreamRotation.RotationEntry> entries = BedwarsDreamRotation.upcoming(today, 7);
        int[] slots = {10, 11, 12, 13, 14, 15, 16};
        for (int i = 0; i < entries.size(); i++) {
            BedwarsDreamRotation.RotationEntry e = entries.get(i);
            boolean current = e.current();
            long days = Math.max(0, ChronoUnit.DAYS.between(today, e.startsAt()));
            inv.setItemStack(slots[i], item(e, current, days, today));
            if (current) {
                actions.put(slots[i], () -> queue(e));
            }
        }
        actions.put(31, () -> { });
        inv.setItemStack(31, ItemStack.of(net.minestom.server.item.Material.BARRIER)
                .withCustomName(LEGACY.deserialize("\u00a7cClose")));
        ItemStack glass = ItemStack.of(net.minestom.server.item.Material.GRAY_STAINED_GLASS_PANE)
                .withCustomName(Component.text(" "));
        for (int i = 0; i < inv.getSize(); i++) if (inv.getItemStack(i).isAir()) inv.setItemStack(i, glass);
        return inv;
    }

    public static void open(Player p) {
        if (p != null) MenuStyle.open(p, "dream-modes", build());
    }

    private static void queue(BedwarsDreamRotation.RotationEntry e) {
        Player p = currentClicker;
        if (p == null || games == null || catalog == null) return;
        p.closeInventory();
        GameModes.Mode mode = GameModes.byId(e.mode().modeId());
        if (mode == null) {
            p.sendMessage(Component.text("\u00a7cDream mode is not registered: " + e.mode().modeId()));
            return;
        }
        Lobby.enterGame(p);
        p.sendMessage(Component.text(GameStart.byMode(games, catalog, p, mode)));
    }

    private static Player currentClicker;
}
