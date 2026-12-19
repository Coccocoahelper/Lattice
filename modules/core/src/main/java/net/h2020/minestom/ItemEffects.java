package net.h2020.minestom;

import net.minestom.server.component.DataComponents;
import net.minestom.server.entity.Player;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.PotionContents;
import net.minestom.server.potion.Potion;
import net.minestom.server.potion.PotionEffect;
import net.minestom.server.potion.PotionType;

/**
 * What the Bed Wars consumables do when used: the potions and the golden apple. Potions carry a base type, so the
 * effect, amplifier and standard 3:00 / 8:00 durations come from that type; the golden apple gives Regeneration
 * and Absorption.
 *
 * <p>Amplifiers the Bukkit potion encoded in its durability are not part of the item here, so a potion's own tier
 * (STRONG_*, LONG_*) is what decides them.
 */
public final class ItemEffects {

    private ItemEffects() { }

    /** Apply a consumable's effect to the player. Returns true when the item was one we know. */
    public static boolean use(Player player, ItemStack item) {
        if (item == null) return false;
        Material m = item.material();
        if (m == Material.GOLDEN_APPLE) {
            player.addEffect(new Potion(PotionEffect.REGENERATION, 1, 100));
            player.addEffect(new Potion(PotionEffect.ABSORPTION, 0, 2400));
            return true;
        }
        if (m == Material.POTION || m == Material.SPLASH_POTION) {
            PotionContents pc = item.get(DataComponents.POTION_CONTENTS);
            if (pc == null) return false;
            if (pc.customEffects() != null && !pc.customEffects().isEmpty()) {
                for (net.minestom.server.potion.CustomPotionEffect e : pc.customEffects())
                    player.addEffect(new Potion(e.id(), e.amplifier(), e.duration()));
                return true;
            }
            Potion p = potionFor(pc.potion());
            if (p == null) return false;
            player.addEffect(p);
            return true;
        }
        return false;
    }

    /** The effect a potion type gives with standard durations, or null when there is none we model. */
    static Potion potionFor(PotionType t) {
        if (t == null) return null;
        // speed
        if (t == PotionType.SWIFTNESS) return new Potion(PotionEffect.SPEED, 0, 3600);
        if (t == PotionType.LONG_SWIFTNESS) return new Potion(PotionEffect.SPEED, 0, 9600);
        if (t == PotionType.STRONG_SWIFTNESS) return new Potion(PotionEffect.SPEED, 1, 1800);
        // jumping
        if (t == PotionType.LEAPING) return new Potion(PotionEffect.JUMP_BOOST, 0, 3600);
        if (t == PotionType.LONG_LEAPING) return new Potion(PotionEffect.JUMP_BOOST, 0, 9600);
        if (t == PotionType.STRONG_LEAPING) return new Potion(PotionEffect.JUMP_BOOST, 1, 1800);
        // invisibility
        if (t == PotionType.INVISIBILITY) return new Potion(PotionEffect.INVISIBILITY, 0, 3600);
        if (t == PotionType.LONG_INVISIBILITY) return new Potion(PotionEffect.INVISIBILITY, 0, 9600);
        // regeneration
        if (t == PotionType.REGENERATION) return new Potion(PotionEffect.REGENERATION, 0, 900);
        if (t == PotionType.LONG_REGENERATION) return new Potion(PotionEffect.REGENERATION, 0, 2400);
        if (t == PotionType.STRONG_REGENERATION) return new Potion(PotionEffect.REGENERATION, 1, 450);
        // poison
        if (t == PotionType.POISON) return new Potion(PotionEffect.POISON, 0, 900);
        if (t == PotionType.LONG_POISON) return new Potion(PotionEffect.POISON, 0, 2400);
        if (t == PotionType.STRONG_POISON) return new Potion(PotionEffect.POISON, 1, 450);
        // strength
        if (t == PotionType.STRENGTH) return new Potion(PotionEffect.STRENGTH, 0, 3600);
        if (t == PotionType.LONG_STRENGTH) return new Potion(PotionEffect.STRENGTH, 0, 9600);
        if (t == PotionType.STRONG_STRENGTH) return new Potion(PotionEffect.STRENGTH, 1, 1800);
        // fire resistance
        if (t == PotionType.FIRE_RESISTANCE) return new Potion(PotionEffect.FIRE_RESISTANCE, 0, 3600);
        if (t == PotionType.LONG_FIRE_RESISTANCE) return new Potion(PotionEffect.FIRE_RESISTANCE, 0, 9600);
        // instant
        if (t == PotionType.HEALING) return new Potion(PotionEffect.INSTANT_HEALTH, 0, 1);
        if (t == PotionType.STRONG_HEALING) return new Potion(PotionEffect.INSTANT_HEALTH, 1, 1);
        if (t == PotionType.HARMING) return new Potion(PotionEffect.INSTANT_DAMAGE, 0, 1);
        if (t == PotionType.STRONG_HARMING) return new Potion(PotionEffect.INSTANT_DAMAGE, 1, 1);
        // night vision
        if (t == PotionType.NIGHT_VISION) return new Potion(PotionEffect.NIGHT_VISION, 0, 3600);
        if (t == PotionType.LONG_NIGHT_VISION) return new Potion(PotionEffect.NIGHT_VISION, 0, 9600);
        return null;
    }
}
