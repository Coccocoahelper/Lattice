package net.h2020.api.core;

import net.minestom.server.entity.Player;

/** Owned by core. Per-player cosmetic network data. */
public interface ProfileService {
    Rank rank(Player p);
    String plusColor(Player p);
    void setRank(Player p, Rank rank, String plusColor);
    int networkLevel(Player p);
    void setNetworkLevel(Player p, int level);
    /** Rank prefix + name, e.g. "§b[MVP§c+§b] Notch". */
    String displayName(Player p);
    String lobbyChoice(Player p, String family);
    void setLobbyChoice(Player p, String family, String world);
    String playerData(Player p, String namespace);
    void setPlayerData(Player p, String namespace, String value);
}
