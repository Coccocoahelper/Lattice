package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.component.DataComponents;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityProjectile;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.Player;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.timer.TaskSchedule;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.enchant.Enchantment;

/**
 * The fireball-deflecting practice drill, from the Bukkit {@code FireballDrill}: a 26-block lane with the player's
 * pad at one end and the launcher's obsidian pad at the other, and a low rim so a deflected fireball has something
 * to hit.
 *
 * <p>Ported so far: the arena, the spawn and muzzle points and the kit (an Unbreaking "Deflector" iron sword).
 * Launching fireballs down the lane and counting deflects/hits is not wired yet.
 */
public final class FireballDrill {

    public static final int LANE = 26;
    public static final double FIREBALL_SPEED = 0.55;

    public Pos spawn() { return new Pos(0.5, 65, 0.5, 0f, 0f); }
    public Pos muzzle() { return new Pos(0.5, 66.2, -LANE + 0.5, 0f, 0f); }

    /** The lane: a sandstone pad at z 0 (radius 3), an obsidian pad at z -26 (radius 2), a rim at the middle. */
    public void build(Instance instance) {
        for (int y = 63; y <= 64; y++)
            for (int x = -3; x <= 3; x++)
                for (int z = -3; z <= 3; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
        for (int y = 63; y <= 64; y++)
            for (int x = -2; x <= 2; x++)
                for (int z = -LANE - 2; z <= -LANE + 2; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:obsidian"));
        // rim around the lane's middle: centre (0, -13), radius 4, at y 65
        int cz = -LANE / 2;
        for (int d = -4; d <= 4; d++) {
            instance.setBlock(d, 65, cz - 4, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(d, 65, cz + 4, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(-4, 65, cz + d, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(4, 65, cz + d, Block.fromKey("minecraft:stone_bricks"));
        }
    }

    /** Slot 0: the "Deflector" iron sword with Unbreaking 10 (the Bukkit kit's DURABILITY 10). */
    public void applyKit(PlayerInventory inv) {
        ItemStack sword = ItemStack.of(Material.IRON_SWORD)
                .with(DataComponents.ENCHANTMENTS, EnchantmentList.EMPTY.with(Enchantment.UNBREAKING, 10))
                .withCustomName(net.kyori.adventure.text.Component.text("Deflector"));
        inv.setItemStack(0, sword);
    }

    public static final int MIN_GAP = 26;
    public static final int MAX_GAP = 46;

    /** Fireballs in the air down the lane. */
    private final java.util.List<EntityProjectile> inFlight = new java.util.ArrayList<EntityProjectile>();
    /** {deflected, hit, streak, best} per player. */
    private final java.util.Map<java.util.UUID, int[]> score =
            new java.util.LinkedHashMap<java.util.UUID, int[]>();
    private int next = 40;
    private int launched;

    public int launched() { return launched; }
    public int[] score(java.util.UUID id) {
        return score.computeIfAbsent(id, k -> new int[4]);
    }

    public void start() { next = 30; }

    /**
     * One server tick of the drill: drop fireballs that are gone or have flown past the player's end of the lane,
     * then on the countdown launch one at a random player aimed at their chest with a small lead.
     */
    public void tick(Instance instance, java.util.List<Player> alive, java.util.Random rnd) {
        for (int i = inFlight.size() - 1; i >= 0; i--) {
            EntityProjectile f = inFlight.get(i);
            if (f.isRemoved() || f.getPosition().z() > spawn().z() + 6) {
                if (!f.isRemoved()) f.remove();
                inFlight.remove(i);
            }
        }
        if (--next > 0) {
            checkHits(alive);
            return;
        }
        checkHits(alive);
        if (alive.isEmpty()) { next = 20; return; }
        Player target = alive.get(alive.size() > 1 ? rnd.nextInt(alive.size()) : 0);
        double lead = 0.35 + rnd.nextDouble() * 0.35;
        Vec eye = new Vec(target.getPosition().x() + target.getVelocity().x() * lead,
                target.getPosition().y() + target.getEyeHeight() + target.getVelocity().y() * lead,
                target.getPosition().z() + target.getVelocity().z() * lead);
        Pos m = muzzle();
        Vec dir = new Vec(eye.x() - m.x(), eye.y() - m.y(), eye.z() - m.z());
        double len = Math.sqrt(dir.x() * dir.x() + dir.y() * dir.y() + dir.z() * dir.z());
        if (len < 1.0E-4) return;
        dir = new Vec(dir.x() / len, dir.y() / len, dir.z() / len);
        EntityProjectile f = new EntityProjectile(target, EntityType.FIREBALL);
        f.setInstance(instance, m);
        f.setVelocity(dir.mul(FIREBALL_SPEED * net.minestom.server.ServerFlag.SERVER_TICKS_PER_SECOND));
        inFlight.add(f);
        launched++;
        next = MIN_GAP + rnd.nextInt(MAX_GAP - MIN_GAP);
    }

    /**
     * A player hit one of the lane's fireballs (the Bukkit onAttack): within 6 blocks, it is sent back the way it
     * came and the deflect is counted with the streak.
     *
     * @return true when the entity was one of this drill's fireballs
     */
    public boolean deflect(Player p, Entity e) {
        if (!(e instanceof EntityProjectile f) || !inFlight.contains(f)) return false;
        double dx = f.getPosition().x() - p.getPosition().x(), dy = f.getPosition().y() - p.getPosition().y(),
                dz = f.getPosition().z() - p.getPosition().z();
        if (dx * dx + dy * dy + dz * dz > 36.0) return false;
        Pos eye = p.getPosition();
        Vec back = new Vec(f.getPosition().x() - eye.x(), f.getPosition().y() - (eye.y() + p.getEyeHeight()),
                f.getPosition().z() - eye.z());
        double len = Math.sqrt(back.x() * back.x() + back.y() * back.y() + back.z() * back.z());
        if (len < 1.0E-4) return true;   // at the eye: treat as a deflect without a direction
        Vec v = new Vec(back.x() / len * 1.4, back.y() / len * 1.4, back.z() / len * 1.4);
        f.setVelocity(v.mul(net.minestom.server.ServerFlag.SERVER_TICKS_PER_SECOND));
        int[] s = score(p.getUuid());
        s[0]++;
        s[2]++;
        if (s[2] > s[3]) s[3] = s[2];
        return true;
    }

    /** A fireball that reached the player: a hit, streak reset (the Bukkit onDamage). */
    public void hit(Player p) {
        int[] s = score(p.getUuid());
        s[1]++;
        s[2] = 0;
    }

    /** Any fireball heading at a player and touching them counts as a hit and is consumed. */
    private void checkHits(java.util.List<Player> alive) {
        for (int i = inFlight.size() - 1; i >= 0; i--) {
            EntityProjectile f = inFlight.get(i);
            if (f.isRemoved()) { inFlight.remove(i); continue; }
            if (f.getVelocity().z() <= 0) continue;
            for (Player p : alive) {
                double dx = f.getPosition().x() - p.getPosition().x();
                double dy = f.getPosition().y() - (p.getPosition().y() + p.getEyeHeight() * 0.5);
                double dz = f.getPosition().z() - p.getPosition().z();
                if (dx * dx + dy * dy + dz * dz <= 1.8 * 1.8) {
                    hit(p);
                    f.remove();
                    inFlight.remove(i);
                    break;
                }
            }
        }
    }

    public String hud(java.util.UUID id) {
        int[] s = score(id);
        return "Deflected " + s[0] + " | Hit " + s[1] + " | Streak " + s[2] + " (best " + s[3] + ")";
    }
}
