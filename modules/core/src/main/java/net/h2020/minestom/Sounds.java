package net.h2020.minestom;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.minestom.server.entity.Player;

/** Adventure sound helpers shared by the game modules (modern sound keys for the 1.8 Bukkit calls). */
public final class Sounds {

    public static final Sound NOTE_STICKS = sound("minecraft:block.note_block.hat", 1f, 1f);
    public static final Sound NOTE_PLING = sound("minecraft:entity.experience_orb.pickup", 1f, 2f);
    public static final Sound LEVEL_UP = sound("minecraft:entity.player.levelup", 1f, 1f);
    public static final Sound ORB_PICKUP = sound("minecraft:entity.experience_orb.pickup", 1f, 1f);
    public static final Sound CLICK = sound("minecraft:ui.button.click", 1f, 1.6f);
    public static final Sound WITHER_SPAWN = sound("minecraft:entity.wither.spawn", 0.5f, 1.2f);
    public static final Sound ENDERDRAGON_GROWL = sound("minecraft:entity.ender_dragon.growl", 1f, 1f);
    public static final Sound GLASS = sound("minecraft:block.glass.break", 1f, 1f);
    public static final Sound CHEST_OPEN = sound("minecraft:block.chest.open", 0.5f, 1.6f);
    public static final Sound SUCCESSFUL_HIT = sound("minecraft:entity.player.attack.strong", 1f, 1f);
    public static final Sound BOW_SHOOT = sound("minecraft:entity.arrow.shoot", 1f, 1f);
    public static final Sound FIREWORK_LAUNCH = sound("minecraft:entity.firework_rocket.launch", 1f, 1f);

    private Sounds() { }

    public static Sound sound(String key, float volume, float pitch) {
        return Sound.sound(Key.key(key), Sound.Source.MASTER, volume, pitch);
    }

    public static void play(Player p, Sound s) {
        if (p == null || s == null) return;
        try { p.playSound(s); } catch (Throwable ignored) { }
    }

    public static void play(Player p, Sound s, double x, double y, double z) {
        if (p == null || s == null) return;
        try { p.playSound(s, x, y, z); } catch (Throwable ignored) { }
    }
}
