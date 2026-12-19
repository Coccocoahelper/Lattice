package net.h2020.api.packet;

import net.minestom.server.entity.Player;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Single choke point for client/server packet listeners (Minestom packets are plain objects here). */
public final class PacketHub {
    public interface Listener {
        boolean onInbound(Player player, Object packet);
        default void onOutbound(Player player, Object packet) {}
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private PacketHub() {}

    public static void register(Listener l) { LISTENERS.add(l); }
    public static void unregister(Listener l) { LISTENERS.remove(l); }

    public static boolean dispatchInbound(Player player, Object packet) {
        boolean pass = true;
        for (Listener l : LISTENERS) {
            try { if (!l.onInbound(player, packet)) pass = false; } catch (Throwable ignored) {}
        }
        return pass;
    }

    public static void dispatchOutbound(Player player, Object packet) {
        for (Listener l : LISTENERS) {
            try { l.onOutbound(player, packet); } catch (Throwable ignored) {}
        }
    }
}
