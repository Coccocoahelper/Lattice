package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.network.packet.server.play.SetTitleSubTitlePacket;
import net.minestom.server.network.packet.server.play.SetTitleTextPacket;
import net.minestom.server.network.packet.server.play.SetTitleTimePacket;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Legacy-colour titles sent through Minestom's title packets, with the last line kept for headless checks. */
public final class Titles {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final Map<UUID, String[]> LAST = new ConcurrentHashMap<UUID, String[]>();

    private Titles() { }

    public static void show(Player p, String title, String subtitle, int fadeIn, int stay, int fadeOut) {
        if (p == null) return;
        String t = title == null ? "" : title;
        String s = subtitle == null ? "" : subtitle;
        LAST.put(p.getUuid(), new String[]{t, s, fadeIn + ":" + stay + ":" + fadeOut});
        Component tc = LEGACY.deserialize(t);
        Component sc = LEGACY.deserialize(s);
        try {
            p.sendPacket(new SetTitleTimePacket(fadeIn, stay, fadeOut));
            p.sendPacket(new SetTitleSubTitlePacket(sc));
            p.sendPacket(new SetTitleTextPacket(tc));
        } catch (Throwable ignored) {
            // a fake or closing connection has no channel to receive packets
        }
    }

    /** {title, subtitle, "fadeIn:stay:fadeOut"} of the last title shown to this player, or null. */
    public static String[] last(UUID id) {
        String[] v = LAST.get(id);
        return v == null ? null : v.clone();
    }

    public static void clear(UUID id) { LAST.remove(id); }

    public static String[] death(int seconds) {
        return new String[]{"\u00a7c\u00a7lYOU DIED!",
                "\u00a7eYou will respawn in \u00a7c" + seconds + "\u00a7e " + (seconds == 1 ? "second!" : "seconds!")};
    }

    public static String[] spectator() {
        return new String[]{"\u00a7c\u00a7lYOU DIED!", "\u00a7aYou are now a spectator!"};
    }

    public static String[] respawned() {
        return new String[]{"\u00a7a\u00a7lRESPAWNED!", ""};
    }

    public static String[] bedDestroyed() {
        return new String[]{"\u00a7c\u00a7lBED DESTROYED!", "\u00a7fYou will no longer respawn!"};
    }
}
