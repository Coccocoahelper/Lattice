package net.h2020.api.core;

import net.minestom.server.entity.Player;

import java.util.List;

/** Owned by the server: per-player sidebar + name tags. Lines top-to-bottom; title/lines use legacy colour codes. */
public interface ScoreboardService {
    void setSidebar(Player viewer, String title, List<String> lines);
    void clearSidebar(Player viewer);
    void setNametag(Player target, String prefix, String suffix, String nameColor);
    void resetNametag(Player target);
    void setTabHeaderFooter(Player viewer, String header, String footer);
}
