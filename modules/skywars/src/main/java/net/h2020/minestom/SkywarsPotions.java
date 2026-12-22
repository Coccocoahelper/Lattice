package net.h2020.minestom;

import net.minestom.server.component.DataComponents;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.PotionContents;
import net.minestom.server.potion.CustomPotionEffect;
import net.minestom.server.potion.PotionEffect;
import net.minestom.server.potion.PotionType;

import java.util.List;

/**
 * SkyWars 1.8 potions with their real amplifier: Bukkit's Potion(type, level) stores the level in the item
 * durability, which Minestom's base PotionType alone does not carry. The item keeps its base type for the icon
 * and name, and carries an explicit custom effect with the exact 1.8 amplifier and duration so drinking applies
 * Speed II, Regeneration II, Instant Health II, etc.
 */
public final class SkywarsPotions {

    private SkywarsPotions() { }

    public static ItemStack potion(PotionType type, int level, boolean splash) {
        int lvl = Math.max(1, Math.min(level, 2));
        PotionEffect effect = null;
        int baseSeconds = 0;
        if (type == PotionType.SWIFTNESS) { effect = PotionEffect.SPEED; baseSeconds = 180; }
        else if (type == PotionType.LEAPING) { effect = PotionEffect.JUMP_BOOST; baseSeconds = 180; }
        else if (type == PotionType.FIRE_RESISTANCE) { effect = PotionEffect.FIRE_RESISTANCE; baseSeconds = 180; }
        else if (type == PotionType.REGENERATION) { effect = PotionEffect.REGENERATION; baseSeconds = 45; }
        else if (type == PotionType.STRENGTH) { effect = PotionEffect.STRENGTH; baseSeconds = 180; }
        else if (type == PotionType.POISON) { effect = PotionEffect.POISON; baseSeconds = 45; }
        else if (type == PotionType.HEALING) { effect = PotionEffect.INSTANT_HEALTH; baseSeconds = 0; }
        else if (type == PotionType.HARMING) { effect = PotionEffect.INSTANT_DAMAGE; baseSeconds = 0; }
        else if (type == PotionType.INVISIBILITY) { effect = PotionEffect.INVISIBILITY; baseSeconds = 180; }
        else if (type == PotionType.NIGHT_VISION) { effect = PotionEffect.NIGHT_VISION; baseSeconds = 180; }
        ItemStack stack = ItemStack.of(splash ? Material.SPLASH_POTION : Material.POTION);
        if (effect == null) {
            return stack.with(DataComponents.POTION_CONTENTS, new PotionContents(type));
        }
        boolean instant = baseSeconds == 0;
        // 1.8 doubling a level halves the duration (Speed II 1:30, Regeneration II 0:22, Poison II 0:21)
        int duration = instant ? 1 : (lvl >= 2 ? baseSeconds * 20 / 2 : baseSeconds * 20);
        CustomPotionEffect custom = new CustomPotionEffect(effect, lvl - 1, duration, false, true, true);
        return stack.with(DataComponents.POTION_CONTENTS, new PotionContents(type, null, List.of(custom)));
    }
}
