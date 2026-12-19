package net.h2020.minestom;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.minestom.server.entity.Player;

/** Adventure sound helpers for the Bukkit Bed Wars sound calls (modern sound keys). */
public final class BedwarsSounds {

    public static final Sound NOTE_STICKS = sound("minecraft:block.note_block.hat", 1f, 1f);
    public static final Sound NOTE_PLING = sound("minecraft:entity.experience_orb.pickup", 1f, 2f);
    public static final Sound ENDERMAN_TELEPORT = sound("minecraft:entity.enderman.teleport", 1f, 0.5f);
    public static final Sound ENDERDRAGON_GROWL = sound("minecraft:entity.ender_dragon.growl", 1f, 1f);
    public static final Sound WITHER_DEATH = sound("minecraft:entity.wither.death", 1f, 1f);
    public static final Sound ORB_PICKUP = sound("minecraft:entity.experience_orb.pickup", 1f, 1f);
    public static final Sound ITEM_PICKUP = sound("minecraft:entity.item.pickup", 0.2f, 1.6f);
    public static final Sound BURP = sound("minecraft:entity.player.burp", 0.5f, 1f);
    public static final Sound CHEST_OPEN = sound("minecraft:block.chest.open", 0.5f, 1.6f);
    public static final Sound PORTAL_TRAVEL = sound("minecraft:block.portal.travel", 0.5f, 1.9f);
    public static final Sound ITEM_BREAK = sound("minecraft:entity.item.break", 0.6f, 1.6f);
    public static final Sound FUSE = sound("minecraft:entity.tnt.primed", 1f, 1f);
    public static final Sound CHICKEN_EGG_POP = sound("minecraft:entity.chicken.egg", 1f, 1f);

    private BedwarsSounds() { }

    public static Sound sound(String key, float volume, float pitch) {
        return Sound.sound(Key.key(key), Sound.Source.MASTER, volume, pitch);
    }

    public static void play(Player p, Sound s) {
        if (p != null) {
            try { p.playSound(s); } catch (Throwable ignored) { }
        }
    }
}
