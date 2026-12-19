package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.inventory.click.ClickType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** /lattice bot settings: the in-game settings screen, mirroring main's BotSettingsMenu. */
public final class BotSettingsMenu {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private static final int SLOT_SKILL = 4;
    private static final int SLOT_LATENCY = 19;
    private static final int SLOT_BLOCKS = 21;
    private static final int SLOT_FIREBALL = 23;
    private static final int SLOT_BED = 25;
    private static final int SLOT_DIAG = 27;
    private static final int SLOT_RESET = 40;
    private static final int SLOT_ML = 31;
    private static final int SLOT_CLASSICAL = 33;
    private static final int SLOT_CLOSE = 36;

    private static final Map<Inventory, Page> PAGES = new LinkedHashMap<Inventory, Page>();

    private static final class Page {
        final Inventory inventory;
        final BotSettings settings;
        final Map<Integer, ItemStack> display = new LinkedHashMap<Integer, ItemStack>();
        final Map<Integer, Consumer<ClickType>> actions = new LinkedHashMap<Integer, Consumer<ClickType>>();
        Page(Inventory inventory, BotSettings settings) {
            this.inventory = inventory;
            this.settings = settings;
        }
    }

    private final BotSettings settings;

    public BotSettingsMenu(BotSettings settings) { this.settings = settings; }

    public void open(Player p) {
        Inventory inv = new Inventory(InventoryType.CHEST_5_ROW, Component.text("Bot settings"));
        Page page = new Page(inv, settings);
        PAGES.put(inv, page);
        render(page);
        p.openInventory(inv);
    }

    public boolean isMenu(Inventory inv) { return PAGES.containsKey(inv); }

    private static ItemStack item(Material m, String name, String... lore) {
        ItemStack s = ItemStack.of(m).withCustomName(LEGACY.deserialize(name));
        if (lore.length > 0) {
            Component[] ls = new Component[lore.length];
            for (int i = 0; i < lore.length; i++) ls[i] = LEGACY.deserialize(lore[i]);
            s = s.withLore(ls);
        }
        return s;
    }

    private static void set(Page page, int slot, ItemStack icon, Consumer<ClickType> click) {
        page.inventory.setItemStack(slot, icon);
        page.display.put(slot, icon);
        page.actions.put(slot, click);
    }

    private static void render(Page page) {
        BotSettings s = page.settings;
        set(page, SLOT_SKILL, skillItem(s), type -> {
            boolean shift = type == ClickType.SHIFT_CLICK || type == ClickType.START_SHIFT_CLICK;
            double step = shift ? 0.15 : 0.05;
            if (type == ClickType.RIGHT_CLICK) step = -step;
            if (type != ClickType.LEFT_CLICK && type != ClickType.RIGHT_CLICK && !shift) return;
            double v = s.averageSkill;
            if (v < 0) v = 0.5;
            v = Math.max(0.05, Math.min(0.97, v + step));
            s.averageSkill = Math.round(v * 100.0) / 100.0;
            BotRegistry.setAverageSkill(s.averageSkill);
            s.save();
        });
        set(page, SLOT_LATENCY, toggle("Perceived latency", s.perceivedLatency, Material.CLOCK,
                "Bots only see where other players were", "half a round trip ago, delayed by",
                "(their ping + your ping) / 2, and react over", "that. Off = omniscient (the old behaviour)."),
                type -> { s.perceivedLatency = !s.perceivedLatency; s.save(); s.apply(); });
        set(page, SLOT_BLOCKS, toggle("Combat block play", s.blockPlay, Material.WHITE_WOOL,
                "Stomps, 2-block duel pillars with the", "strafe around them, middle exits and",
                "head hitters in fights.", "Off = only the old tower / wall / cut."),
                type -> { s.blockPlay = !s.blockPlay; s.save(); s.apply(); });
        set(page, SLOT_FIREBALL, toggle("Fireball play", s.fireballPlay, Material.FIRE_CHARGE,
                "Punch incoming fireballs back (sword", "swing inside reach) or step off their",
                "line when that is not realistic."),
                type -> { s.fireballPlay = !s.fireballPlay; s.save(); s.apply(); });
        set(page, SLOT_BED, toggle("Bed raid in fights", s.bedRaid, Material.RED_BED,
                "Rushers break the bed while they fight", "when the defender is busy, instead of",
                "waiting for the brain to send them."),
                type -> { s.bedRaid = !s.bedRaid; s.save(); s.apply(); });
        set(page, SLOT_DIAG, toggle("Diagonal stance", s.diagonalStance, Material.STRING,
                "Back down the bridge, S-key travel, two", "blocks a stance. Off: the straight bridge",
                "handles diagonals one block at a time."),
                type -> {
                    s.diagonalStance = !s.diagonalStance;
                    s.save();
                    s.apply();
                    if (s.diagonalStance) net.h2020.minestom.ai.motor.BridgeTuning.resetParked();
                });
        boolean botsTrain = net.h2020.minestom.ai.ml.MlSettings.trainFromBots();
        set(page, SLOT_ML, toggle("Learn from bots", botsTrain, Material.WRITABLE_BOOK,
                "Players always train the behaviour, intent,", "shop, placement and role models.",
                "Our own bots only do when this is on.", "", "Leave it off: a hundred bots on guard duty",
                "make \"idle, wants to defend\" the answer to", "everything, because that is what they do.",
                "On is only for filling gaps in a fresh server."),
                type -> {
                    net.h2020.minestom.ai.ml.MlSettings.setTrainFromBots(
                            !net.h2020.minestom.ai.ml.MlSettings.trainFromBots());
                });
        boolean classicalOnly = net.h2020.minestom.ai.ml.MlSettings.classicalOnly();
        set(page, SLOT_CLASSICAL, toggle("Classical checks only", classicalOnly, Material.CLOCK,
                "On: the bots never ask a player anything.", "Every belief comes from what is visible -",
                "standing in a generator, holding a sword,", "the block that just went down by a bed.",
                "", "Off: they ask when unsure, and learn the", "answer as a label they could not observe.",
                "", "On is the honest test of the checks, and", "what an empty server has to run on."),
                type -> net.h2020.minestom.ai.ml.MlSettings.setClassicalOnly(
                        !net.h2020.minestom.ai.ml.MlSettings.classicalOnly()));
        set(page, SLOT_RESET, item(Material.BARRIER, "\u00a7cReset to defaults",
                "\u00a77 2020 lobby skill mix, all switches on."), type -> {
                    s.reset();
                    BotRegistry.setAverageSkill(s.averageSkill);
                });
        set(page, SLOT_CLOSE, item(Material.ARROW, "\u00a77Close"), type -> { });
        // Fill the empty slots with a dark pane so the screen has the same shape as main's.
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < page.inventory.getSize(); i++) {
            if (page.inventory.getItemStack(i).isAir()) {
                page.inventory.setItemStack(i, filler);
                page.display.put(i, filler);
            }
        }
    }

    private static ItemStack skillItem(BotSettings s) {
        String value = s.averageSkill < 0 ? "default mix" : String.format(java.util.Locale.ROOT, "%.2f", s.averageSkill);
        List<String> lore = new ArrayList<String>();
        lore.add("\u00a77Where new bots are rolled on the 0-1 skill curve:");
        lore.add("\u00a77aim, CPS, reaction time, bridging, and how");
        lore.add("\u00a77often they use blocks all follow from it.");
        lore.add("\u00a77Applies to bots spawned from now on.");
        lore.add("");
        lore.add("\u00a7eLeft click \u00a77+0.05   \u00a7eRight click \u00a77-0.05");
        lore.add("\u00a7eShift + click \u00a77+/-0.15");
        lore.add("\u00a78(-1 = the 2020 public lobby distribution)");
        return item(Material.EXPERIENCE_BOTTLE, "\u00a76Average bot skill: \u00a7f" + value
                + "\u00a77 (" + s.skillLabel() + ")", lore.toArray(new String[0]));
    }

    private static ItemStack toggle(String name, boolean on, Material m, String... about) {
        List<String> lore = new ArrayList<String>();
        for (String a : about) lore.add(a);
        lore.add("");
        lore.add(on ? "\u00a7aClick to turn off" : "\u00a7eClick to turn on");
        return item(on ? m : Material.GLASS, on ? "\u00a7a" + name + ": ON" : "\u00a7c" + name + ": OFF",
                lore.toArray(new String[0]));
    }

    /** Handle a click in the settings screen; returns true when the inventory is ours. */
    public static boolean handleClick(Player p, Inventory inv, int slot, ClickType type) {
        Page page = PAGES.get(inv);
        if (page == null) return false;
        if (slot >= 0 && slot < inv.getSize()) {
            ItemStack display = page.display.get(slot);
            if (display != null) inv.setItemStack(slot, display);
        }
        Consumer<ClickType> action = page.actions.get(slot);
        if (slot == SLOT_CLOSE) { p.closeInventory(); return true; }
        if (action != null) {
            action.accept(type == null ? ClickType.LEFT_CLICK : type);
            render(page);
        }
        return true;
    }
}
