package net.h2020.bedwars.world;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;


/**
 * A team's island forge: iron + gold, emeralds from Emerald Forge on. Forge levels speed up spawning
 * (+50% / +100% / +100% & emeralds / +200%). Items carry {@link #META} so pickups can be split between teammates.
 */
public final class TeamForge {
    public static final String META = "bw_forge";

    private static final int IRON_CAP = 48, GOLD_CAP = 16, EMERALD_CAP = 4;

    private final Plugin plugin;
    private final String teamKey;
    private final Location at;
    private final boolean bigMode;
    /** The map's authored speed category; null falls back to the server default. */
    private final GeneratorSpeed speed;
    private double ironProgress, goldProgress, emeraldProgress;
    private int level;
    /** Iron ingots this forge has produced, for a diagnostic that measures the cadence. */
    public int ironProduced;

    public TeamForge(Plugin plugin, String teamKey, Location at, boolean bigMode) {
        this(plugin, teamKey, at, bigMode, null);
    }

    public TeamForge(Plugin plugin, String teamKey, Location at, boolean bigMode, GeneratorSpeed speed) {
        this.plugin = plugin; this.teamKey = teamKey; this.at = at; this.bigMode = bigMode;
        this.speed = speed;
    }

    /** Ticks between iron drops at forge level 0, from the map's own category. */
    private int baseIronTicks() {
        GeneratorSpeed s = speed == null ? GeneratorSpeed.FAST : speed;
        return s.ironTicks(bigMode);
    }

    /** Ingots handed over per drop: 3 on a fast map, 2 on a medium one, 1 on a slow one. */
    private int ironPerDrop() {
        GeneratorSpeed s = speed == null ? GeneratorSpeed.FAST : speed;
        return s.ironPerDrop();
    }

    public Location location() { return at.clone(); }

    /** Ticks per iron ingot at this forge's current level, for a diagnostic. */
    public double ironIntervalTicks() {
        return baseIronTicks() / Math.max(0.01, multiplier());
    }
    public void setLevel(int level) { this.level = level; }

    private double multiplier() {
        switch (level) {
            case 1: return 1.5;
            case 2: case 3: return 2.0;
            case 4: return 3.0;
            default: return 1.0;
        }
    }

    /** Called every tick. */
    public void tick() {
        double m = multiplier();
        // Iron cadence comes from the map's category (Fast / Medium / Slow Iron), not a fixed
        // constant, because Hypixel authors it per map. Gold is 6x the iron interval and an emerald
        // forge is 60x, so a fast map speeds all three up together the way the real one does.
        int ironTicks = baseIronTicks();
        ironProgress += m / ironTicks;
        goldProgress += m / (ironTicks * 6.0);
        if (level >= 3) emeraldProgress += 1.0 / (ironTicks * 60.0);
        if (ironProgress >= 1) {
            ironProgress -= 1;
            // The batch comes from the map's category rather than a per-drop roll: fast hands over three, medium
            // two, slow one. Counting ingots rather than drops keeps ironProduced meaning what its name says.
            int batch = ironPerDrop();
            drop(Material.IRON_INGOT, batch, IRON_CAP);
            ironProduced += batch;
        }
        if (goldProgress >= 1) { goldProgress -= 1; drop(Material.GOLD_INGOT, 1, GOLD_CAP); }
        if (emeraldProgress >= 1) { emeraldProgress -= 1; drop(Material.EMERALD, 1, EMERALD_CAP); }
    }

    private void drop(Material m, int amount, int cap) {
        int present = 0;
        for (Entity e : at.getWorld().getNearbyEntities(at, 1.6, 1.5, 1.6)) {
            if (e instanceof Item && ((Item) e).getItemStack().getType() == m) present += ((Item) e).getItemStack().getAmount();
        }
        if (present >= cap) return;
        amount = Math.min(amount, cap - present);
        Item it = at.getWorld().dropItem(at.clone().add(0, 0.2, 0), new ItemStack(m, amount));
        it.setVelocity(new Vector(0, 0, 0));
        it.setMetadata(META, new FixedMetadataValue(plugin, teamKey));
    }
}
