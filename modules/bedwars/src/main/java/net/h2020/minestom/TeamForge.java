package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.ItemEntity;
import net.minestom.server.instance.Instance;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.time.Duration;

/**
 * A team's island forge, ported from the Bukkit module.
 *
 * <p>Same rule as the Bukkit server, from the same {@link GeneratorSpeed}: iron at a cadence set by the map's
 * category, and a batch size that is 3 on a fast map, 2 on a medium one and 1 on a slow one. Gold runs at six times
 * the iron interval, which is how the Bukkit forge scales it.
 *
 * <p>Items are real Minestom {@link ItemEntity}s dropped on the forge block, with a short pickup delay so a player
 * standing on it does not hoover it up the same tick it appears - the same shape as the ground items the Bukkit
 * forge puts down.
 */
public final class TeamForge {

    private final Instance instance;
    private final Pos at;
    private final String team;
    private final GeneratorSpeed speed;
    private final boolean bigMode;

    private static final int EMERALD_CAP = 4;

    private double ironProgress, goldProgress, emeraldProgress;
    private int level;

    /** Ingots produced since the forge started, counted in ingots rather than drops. */
    public int ironProduced;

    public TeamForge(Instance instance, String team, Pos at, GeneratorSpeed speed, boolean bigMode) {
        this.instance = instance;
        this.team = team;
        this.at = at;
        this.speed = speed == null ? GeneratorSpeed.FAST : speed;
        this.bigMode = bigMode;
    }

    public String team() { return team; }
    public int ironProduced() { return ironProduced; }
    public void setLevel(int level) { this.level = level; }

    private double multiplier() {
        switch (level) {
            case 1: return 1.5;
            case 2: case 3: return 2.0;
            case 4: return 3.0;
            default: return 1.0;
        }
    }

    /** Ticks between iron drops at the current level. */
    public double ironIntervalTicks() {
        return speed.ironTicks(bigMode) / Math.max(0.01, multiplier());
    }

    /** Called every server tick. */
    public void tick() {
        double m = multiplier();
        int ironTicks = speed.ironTicks(bigMode);
        ironProgress += m / ironTicks;
        goldProgress += m / (ironTicks * 6.0);
        // Molten Forge (level 3+) also produces emeralds, every 60 iron intervals
        if (level >= 3) emeraldProgress += 1.0 / (ironTicks * 60.0);

        if (ironProgress >= 1) {
            ironProgress -= 1;
            int batch = speed.ironPerDrop;
            drop(Material.IRON_INGOT, batch, 48);
            ironProduced += batch;
        }
        if (goldProgress >= 1) {
            goldProgress -= 1;
            drop(Material.GOLD_INGOT, 1, 16);
        }
        if (emeraldProgress >= 1) {
            emeraldProgress -= 1;
            drop(Material.EMERALD, 1, EMERALD_CAP);
        }
    }

    /** Drop an item on the forge, up to the per-material cap that is already lying there. */
    private void drop(Material material, int amount, int cap) {
        int present = 0;
        for (net.minestom.server.entity.Entity e : instance.getNearbyEntities(at, 2.0)) {
            if (!(e instanceof ItemEntity item)) continue;
            ItemStack s = item.getItemStack();
            if (s.material() == material) present += s.amount();
        }
        if (present >= cap) return;
        int give = Math.min(amount, cap - present);
        ItemEntity item = new ItemEntity(ItemStack.of(material, give));
        item.setPickupDelay(Duration.ofMillis(500));
        item.setTag(net.minestom.server.tag.Tag.String("bw_forge"), team);
        item.setInstance(instance, at.add(0, 0.2, 0));
    }
}
