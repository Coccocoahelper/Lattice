package net.h2020.api.core;

import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

/** Owned by core. Per-player cosmetic network data. Bots get theirs set from BotProfile when they spawn. */
public interface ProfileService {
    Rank rank(Player p);
    ChatColor plusColor(Player p);
    void setRank(Player p, Rank rank, ChatColor plusColor);
    int networkLevel(Player p);
    void setNetworkLevel(Player p, int level);
    /** Rank prefix + name, e.g. "§b[MVP§c+§b] Notch". */
    String displayName(Player p);

    /**
     * Which hub this player picked for a mode family, or null for "the server default".
     *
     * <p>Kept as plain strings on the service so map/queue code can read it without depending on
     * core's ProfileData (this module is a library the other plugins compile against).
     */
    String lobbyChoice(Player p, String family);

    /** Record a hub pick for a family; null clears it. */
    void setLobbyChoice(Player p, String family, String world);

    /**
     * A blob of plugin-owned data for this player, persisted in profiles.yml under its own namespace.
     *
     * <p>This is how a module keeps per-player state without depending on core's ProfileData: it stores
     * a string under its own key and gets it back on the next login. Null when nothing is stored.
     *
     * @param namespace the owning plugin or feature, e.g. "bedwars.quickbuy"
     */
    String playerData(Player p, String namespace);

    /** Store plugin-owned data; null removes it. Written to disk with the rest of the profile. */
    void setPlayerData(Player p, String namespace, String value);
}
