package net.h2020.replay;

import net.h2020.api.core.Messages;
import net.h2020.api.core.ScoreboardService;
import net.kyori.adventure.text.Component;
import net.minestom.server.entity.Player;
import net.minestom.server.scoreboard.Sidebar;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Minestom sidebar implementation of the API ScoreboardService, used by the replay viewer board. */
public final class ReplayScoreboard implements ScoreboardService {

    private final Map<UUID, Sidebar> boards = new HashMap<>();

    @Override public void setSidebar(Player viewer, String title, List<String> lines) {
        if (viewer == null) return;
        clearSidebar(viewer);
        Sidebar sidebar = new Sidebar(Messages.component(title == null ? "" : title));
        int score = lines == null ? 0 : lines.size();
        if (lines != null) {
            for (int i = 0; i < lines.size(); i++) {
                sidebar.createLine(new Sidebar.ScoreboardLine("l" + i,
                        Messages.component(lines.get(i) == null ? "" : lines.get(i)), score - i));
            }
        }
        sidebar.addViewer(viewer);
        boards.put(viewer.getUuid(), sidebar);
    }

    @Override public void clearSidebar(Player viewer) {
        if (viewer == null) return;
        Sidebar old = boards.remove(viewer.getUuid());
        if (old != null) {
            try { old.removeViewer(viewer); } catch (Throwable ignored) { }
        }
    }

    @Override public void setNametag(Player target, String prefix, String suffix, String nameColor) { }

    @Override public void resetNametag(Player target) { }

    @Override public void setTabHeaderFooter(Player viewer, String header, String footer) {
        if (viewer == null) return;
        viewer.sendPlayerListHeaderAndFooter(Component.text(header == null ? "" : header),
                Component.text(footer == null ? "" : footer));
    }
}
