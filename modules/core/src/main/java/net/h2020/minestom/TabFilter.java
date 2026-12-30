package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.event.instance.AddEntityToInstanceEvent;
import net.minestom.server.instance.Instance;
import net.minestom.server.network.packet.server.play.PlayerInfoRemovePacket;
import net.minestom.server.network.packet.server.play.PlayerInfoUpdatePacket;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Per-world tab list filtering: the tab shows only players in the viewer's instance (main's TabFilter). */
public final class TabFilter {

    private static final Map<UUID, Set<UUID>> SHOWN = new HashMap<UUID, Set<UUID>>();
    private static boolean started;

    private TabFilter() { }

    public static synchronized void start() {
        if (started) return;
        started = true;
        MinecraftServer.getSchedulerManager().buildTask(TabFilter::refreshAll)
                .delay(TaskSchedule.tick(40)).repeat(TaskSchedule.tick(20)).schedule();
        MinecraftServer.getGlobalEventHandler().addListener(AddEntityToInstanceEvent.class, e -> {
            if (e.getEntity() instanceof Player p) entering(p, e.getInstance());
        });
    }

    /**
     * A client draws no player it has no profile of, and the ones from other worlds were taken away: give them back
     * before the two sides come into view, not at the next refresh.
     */
    private static synchronized void entering(Player p, Instance to) {
        List<PlayerInfoUpdatePacket.Entry> there = new ArrayList<PlayerInfoUpdatePacket.Entry>();
        Set<UUID> mine = SHOWN.get(p.getUuid());
        for (Player o : to.getPlayers()) {
            if (o == p) continue;
            Set<UUID> theirs = SHOWN.get(o.getUuid());
            if (!Lobby.isBot(o) && (theirs == null || theirs.add(p.getUuid()))) add(o, List.of(entry(p)));
            if (mine == null || mine.add(o.getUuid())) there.add(entry(o));
        }
        if (!there.isEmpty() && !Lobby.isBot(p)) add(p, there);
    }

    private static void add(Player viewer, List<PlayerInfoUpdatePacket.Entry> entries) {
        try {
            viewer.sendPacket(new PlayerInfoUpdatePacket(EnumSet.of(PlayerInfoUpdatePacket.Action.ADD_PLAYER), entries));
        } catch (Throwable ignored) { }
    }

    private static PlayerInfoUpdatePacket.Entry entry(Player p) {
        List<PlayerInfoUpdatePacket.Property> props = new ArrayList<PlayerInfoUpdatePacket.Property>();
        if (p.getSkin() != null && p.getSkin().textures() != null && !p.getSkin().textures().isEmpty()) {
            props.add(new PlayerInfoUpdatePacket.Property("textures", p.getSkin().textures(), p.getSkin().signature()));
        }
        return new PlayerInfoUpdatePacket.Entry(p.getUuid(), p.getUsername(), props, true,
                p.getLatency(), p.getGameMode(), p.getDisplayName(), null, 0, true);
    }

    public static synchronized void refreshAll() {
        for (Player viewer : MinecraftServer.getConnectionManager().getOnlinePlayers()) {
            if (Lobby.isBot(viewer)) continue;
            try { refresh(viewer); } catch (Throwable ignored) { }
        }
    }

    /** Drop a viewer's remembered state so the next refresh rebuilds it. */
    public static synchronized void reset(UUID viewer) { SHOWN.remove(viewer); }

    public static synchronized void resetForTest() { SHOWN.clear(); }

    public static synchronized void refresh(Player viewer) {
        if (viewer == null || viewer.getInstance() == null) return;
        List<Player> online = new ArrayList<Player>(MinecraftServer.getConnectionManager().getOnlinePlayers());
        if (!online.contains(viewer)) online.add(viewer);
        Set<UUID> want = new HashSet<UUID>();
        for (Player p : online) {
            if (p.isRemoved() || p.getInstance() == null) continue;
            if (p.getInstance() == viewer.getInstance()) want.add(p.getUuid());
        }
        Set<UUID> have = SHOWN.get(viewer.getUuid());
        if (have == null) {
            have = new HashSet<UUID>();
            for (Player p : online) if (!p.isRemoved()) have.add(p.getUuid());
        }
        List<UUID> remove = new ArrayList<UUID>();
        for (UUID id : have) if (!want.contains(id)) remove.add(id);
        if (!remove.isEmpty()) {
            try { viewer.sendPacket(new PlayerInfoRemovePacket(remove)); } catch (Throwable ignored) { }
        }
        List<PlayerInfoUpdatePacket.Entry> add = new ArrayList<PlayerInfoUpdatePacket.Entry>();
        for (UUID id : want) {
            if (have.contains(id)) continue;
            Player p = find(online, id);
            if (p == null) continue;
            add.add(entry(p));
        }
        if (!add.isEmpty()) {
            add(viewer, add);
        }
        SHOWN.put(viewer.getUuid(), want);
    }

    /** Players currently shown in a viewer's tracked tab, for tests. */
    public static synchronized Set<UUID> shownFor(UUID viewer) {
        Set<UUID> s = SHOWN.get(viewer);
        return s == null ? Set.of() : new HashSet<UUID>(s);
    }

    private static Player find(List<Player> online, UUID id) {
        for (Player p : online) if (p.getUuid().equals(id)) return p;
        return null;
    }
}
