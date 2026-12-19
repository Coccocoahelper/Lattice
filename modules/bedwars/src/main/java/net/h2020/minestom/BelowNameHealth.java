package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.network.packet.server.play.DisplayScoreboardPacket;
import net.minestom.server.network.packet.server.play.ScoreboardObjectivePacket;
import net.minestom.server.network.packet.server.play.UpdateScorePacket;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * "20 ❤" health under every player's name tag during a Bed Wars game, ported from the Bukkit BelowNameHealth.
 * Sent as raw packets on a private objective so it never clashes with core's sidebar.
 */
public final class BelowNameHealth {

    private static final String NAME = "bw_hp";
    private static final byte SLOT_BELOW_NAME = 2;
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private final Set<UUID> viewers = new HashSet<UUID>();
    private final Map<UUID, Integer> lastSent = new HashMap<UUID, Integer>();

    public void addViewer(Player viewer, java.util.Collection<Player> targets) {
        if (viewer == null) return;
        if (!viewers.add(viewer.getUuid())) return;
        try {
            viewer.sendPacket(new ScoreboardObjectivePacket(NAME, (byte) 0,
                    LEGACY.deserialize("\u00a7c\u2764"),
                    ScoreboardObjectivePacket.Type.INTEGER, null));
            viewer.sendPacket(new DisplayScoreboardPacket(SLOT_BELOW_NAME, NAME));
            for (Player t : targets) {
                if (t == null) continue;
                int hp = health(t);
                viewer.sendPacket(new UpdateScorePacket(t.getUsername(), NAME, hp, Component.empty(), null));
            }
        } catch (Throwable ignored) { }
    }

    public void removeViewer(Player viewer) {
        if (viewer == null) return;
        if (!viewers.remove(viewer.getUuid())) return;
        try {
            viewer.sendPacket(new ScoreboardObjectivePacket(NAME, (byte) 1, Component.empty(),
                    ScoreboardObjectivePacket.Type.INTEGER, null));
        } catch (Throwable ignored) { }
    }

    public boolean isViewer(Player p) { return p != null && viewers.contains(p.getUuid()); }

    /** Push changed health values to every viewer. */
    public void update(java.util.Collection<Player> viewersNow, java.util.Collection<Player> targets) {
        for (Player t : targets) {
            if (t == null) continue;
            int hp = health(t);
            Integer last = lastSent.get(t.getUuid());
            if (last != null && last == hp) continue;
            lastSent.put(t.getUuid(), hp);
            UpdateScorePacket packet = new UpdateScorePacket(t.getUsername(), NAME, hp, Component.empty(), null);
            for (Player v : viewersNow) {
                if (v == null || !viewers.contains(v.getUuid())) continue;
                try { v.sendPacket(packet); } catch (Throwable ignored) { }
            }
        }
    }

    public void clear() {
        viewers.clear();
        lastSent.clear();
    }

    private static int health(Player p) { return (int) Math.ceil(p.getHealth()); }
}
