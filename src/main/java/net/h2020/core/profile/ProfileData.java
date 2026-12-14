package net.h2020.core.profile;

import net.h2020.api.core.Rank;
import net.h2020.core.HypixelFormat;
import org.bukkit.ChatColor;
import org.bukkit.configuration.ConfigurationSection;

import java.util.Random;
import java.util.UUID;

/**
 * Network profile + the lobby-scoreboard stats Hypixel showed in 2020. Real players are persisted to profiles.yml,
 * bots get plausible values derived deterministically from their UUID and network level.
 */
public final class ProfileData {
    public final UUID uuid;
    public volatile String name;
    public volatile Rank rank = Rank.NONE;
    public volatile ChatColor plusColor = ChatColor.RED;
    public volatile int networkLevel = 1;
    /** Progress 0..1 towards the next network level (XP bar in lobbies). */
    public volatile double levelProgress = 0;
    public volatile int achievementPoints;
    public volatile int karma;
    public volatile String guild; // null = none
    public volatile int lobbyNumber;

    // Bed Wars
    public volatile int bwStar, bwExp, bwCoins, bwKills, bwFinalKills, bwWins, bwBedsBroken, bwLootChests;
    // SkyWars
    public volatile int swLevel, swExpProgressPct, swCoins, swSouls, swTokens, swKills, swWins;
    /**
     * Lifetime SkyWars XP. This is the source of truth for the level - Hypixel derives the level from the
     * total rather than counting up a percentage, so a rebalance of the curve re-levels existing players
     * instead of leaving them stranded on a number with no basis.
     */
    public volatile int swExp;

    public volatile boolean playersHidden = false;
    /** Client-side latency simulation in milliseconds (0 = off). Real players only. */
    public volatile int simulatedPing = 0;
    /** Per-packet latency variability in milliseconds (0 = fixed). Real players only. */
    public volatile int simulatedJitter = 0;

    /**
     * Which hub to send this player to for a given mode family: bedwars / skywars / duels / main.
     *
     * <p>A lobby world is not an arena - it is the hub a queue's players wait in. Different players
     * want different ones (a seasonal build, the newest, or the classic), so the choice is per
     * player and per family rather than one server-wide world. An unset entry means "the configured
     * default for that family", which is what the config already names.
     */
    public final java.util.Map<String, String> lobbyChoice = new java.util.concurrent.ConcurrentHashMap<String, String>();

    /**
     * Plugin-owned per-player data, keyed by namespace (for example "bedwars.quickbuy").
     *
     * <p>Other plugins keep their own state here rather than in their own files, so a player's
     * settings travel with their profile and survive a restart. Values are opaque strings: the owner
     * decides the format.
     */
    public final java.util.Map<String, String> pluginData = new java.util.concurrent.ConcurrentHashMap<String, String>();

    /** Nested sections use '.' as a path separator, so a namespace has to be escaped. */
    private static String dataKey(String namespace) {
        return "data." + namespace.replace('.', '/');
    }

    /**
     * When each family's hub was picked, so "where does this player belong on login" has a real answer.
     *
     * <p>The family a player picked most recently is the one they get on join, because a join has no
     * family of its own. Deriving that from map iteration order would be wrong - the loaded order is
     * whatever the YAML happens to hold - so the pick carries a timestamp.
     */
    public final java.util.Map<String, Long> lobbyPickedAt = new java.util.concurrent.ConcurrentHashMap<String, Long>();

    /** The hub this player picked for a family, or null when they have not chosen. */
    public String lobbyFor(String family) {
        return family == null ? null : lobbyChoice.get(family.toLowerCase(java.util.Locale.ROOT));
    }

    /** Pick a hub, or clear the choice when {@code world} is null. */
    public void setLobbyFor(String family, String world) {
        if (family == null) return;
        String key = family.toLowerCase(java.util.Locale.ROOT);
        if (world == null || world.isEmpty()) {
            lobbyChoice.remove(key);
            lobbyPickedAt.remove(key);
        } else {
            lobbyChoice.put(key, world);
            lobbyPickedAt.put(key, System.currentTimeMillis());
        }
    }

    /** Drop a stored hub that no longer exists, so the player falls back instead of asking forever. */
    public void forgetLobby(String family) {
        if (family == null) return;
        String key = family.toLowerCase(java.util.Locale.ROOT);
        lobbyChoice.remove(key);
        lobbyPickedAt.remove(key);
    }

    /** The family whose hub was picked most recently, or null when nothing is picked. */
    public String mostRecentLobbyFamily() {
        // Prefer a family that has a real timestamp. Older profiles, and any choice written before the
        // timestamps existed, carry no stamp at all - those all scored 0 and the ">=" let hash order pick
        // the winner, so a player with two hubs would land in a different one on different logins.
        String best = null;
        long at = Long.MIN_VALUE;
        for (java.util.Map.Entry<String, String> e : lobbyChoice.entrySet()) {
            Long when = lobbyPickedAt.get(e.getKey());
            long stamp = when == null ? 0L : when;
            if (best == null || stamp > at) { at = stamp; best = e.getKey(); }
        }
        return best;
    }

    public ProfileData(UUID uuid, String name) { this.uuid = uuid; this.name = name; }

    /** Fill stats with plausible values for a given network level (used for new players and bots). */
    public void randomizeStats(long seed) {
        Random r = new Random(seed);
        int lvl = Math.max(1, networkLevel);
        levelProgress = r.nextDouble();
        achievementPoints = (int) (lvl * (40 + r.nextInt(60)) + r.nextInt(300));
        karma = (int) (lvl * (1500 + r.nextInt(5000)) + r.nextInt(10000));
        guild = null;
        double grind = 0.3 + r.nextDouble() * 1.4;
        bwStar = Math.max(1, (int) Math.round(lvl * 0.9 * grind * (0.4 + r.nextDouble())));
        bwExp = r.nextInt(HypixelFormat.bedwarsExpForStar(bwStar));
        bwWins = (int) (bwStar * (2 + r.nextDouble() * 9));
        bwKills = (int) (bwWins * (2 + r.nextDouble() * 4) + r.nextInt(80));
        bwFinalKills = (int) (bwKills * (0.4 + r.nextDouble() * 0.5));
        bwBedsBroken = (int) (bwWins * (0.6 + r.nextDouble() * 1.4));
        bwCoins = (int) (bwStar * (600 + r.nextInt(2000)) + r.nextInt(5000));
        bwLootChests = r.nextInt(6);
        swLevel = Math.max(1, Math.min(60, (int) Math.round(Math.sqrt(lvl) * (0.8 + r.nextDouble() * 2.0))));
        swExpProgressPct = r.nextInt(100);
        swWins = (int) (swLevel * swLevel * (1.5 + r.nextDouble() * 6));
        swKills = (int) (swWins * (1.5 + r.nextDouble() * 3) + r.nextInt(60));
        swCoins = (int) (swLevel * (2000 + r.nextInt(8000)) + r.nextInt(5000));
        swSouls = r.nextInt(100);
        swTokens = r.nextInt(25000);
    }

    /**
     * Reset a player to a brand-new account: no stars, no coins, no tokens, nothing earned.
     *
     * <p>This is what a first join gives a real player. It exists as its own method because the alternative
     * used to be randomizeStats(), which INVENTED a plausible history - so levels never moved from a value
     * nobody had earned, and the scoreboard was decoration rather than a record.
     */
    public void resetProgress() {
        bwStar = 0; bwExp = 0; bwCoins = 0; bwKills = 0; bwFinalKills = 0;
        bwWins = 0; bwBedsBroken = 0; bwLootChests = 0;
        swExp = 0; swLevel = 0; swExpProgressPct = 0; swCoins = 0; swSouls = 0; swTokens = 0;
        swKills = 0; swWins = 0;
        achievementPoints = 0;
        karma = 0;
        levelProgress = 0;
    }

    /** Add Bed Wars XP and roll over stars. */
    public void addBedwarsExp(int exp) {
        bwExp += exp;
        int need;
        while (bwExp >= (need = HypixelFormat.bedwarsExpForStar(bwStar))) { bwExp -= need; bwStar++; }
    }

    /** Add network experience fractionally (levelProgress), rolling levels. */
    public void addNetworkExp(int exp) {
        double p = levelProgress + exp / (double) HypixelFormat.networkExpForLevel(networkLevel);
        while (p >= 1) { p -= 1; networkLevel++; }
        levelProgress = p;
    }

    public void save(ConfigurationSection s) {
        s.set("name", name);
        s.set("rank", rank.name());
        s.set("plus-color", plusColor.name());
        s.set("level", networkLevel);
        s.set("level-progress", levelProgress);
        s.set("achievement-points", achievementPoints);
        s.set("karma", karma);
        s.set("guild", guild);
        s.set("lobby-number", lobbyNumber);
        s.set("players-hidden", playersHidden);
        s.set("simulated-ping", simulatedPing);
        s.set("simulated-jitter", simulatedJitter);
        // Clear the section first, then rewrite it. s.set() only ADDS keys, so a family the player cleared
        // kept its old entry in the file and was read straight back on the next login - "Back to the server
        // default" appeared to do nothing, and a dead hub name could never be healed away.
        s.set("lobbies", null);
        s.set("lobbies-picked-at", null);
        for (java.util.Map.Entry<String, String> e : lobbyChoice.entrySet())
            s.set("lobbies." + e.getKey(), e.getValue());
        for (java.util.Map.Entry<String, Long> e : lobbyPickedAt.entrySet())
            s.set("lobbies-picked-at." + e.getKey(), e.getValue());
        for (java.util.Map.Entry<String, String> e : pluginData.entrySet())
            s.set(dataKey(e.getKey()), e.getValue());
        s.set("bedwars.star", bwStar);
        s.set("bedwars.exp", bwExp);
        s.set("bedwars.coins", bwCoins);
        s.set("bedwars.kills", bwKills);
        s.set("bedwars.final-kills", bwFinalKills);
        s.set("bedwars.wins", bwWins);
        s.set("bedwars.beds-broken", bwBedsBroken);
        s.set("bedwars.loot-chests", bwLootChests);
        // the level is DERIVED from the XP total, using Hypixel's own curve, so a hand-edited file or a
        // curve change cannot leave a player on a level the XP does not justify
        int lvl = net.h2020.core.HypixelFormat.skywarsLevelForExp(swExp);
        swLevel = Math.max(1, lvl);
        swExpProgressPct = (int) Math.round(100.0 * net.h2020.core.HypixelFormat.skywarsProgressInto(swExp)
                / Math.max(1, net.h2020.core.HypixelFormat.skywarsExpForLevel(swLevel)));
        s.set("skywars.exp", swExp);
        s.set("skywars.level", swLevel);
        s.set("skywars.progress", swExpProgressPct);
        s.set("skywars.coins", swCoins);
        s.set("skywars.souls", swSouls);
        s.set("skywars.tokens", swTokens);
        s.set("skywars.kills", swKills);
        s.set("skywars.wins", swWins);
    }

    public void load(ConfigurationSection s) {
        name = s.getString("name", name);
        try { rank = Rank.valueOf(s.getString("rank", rank.name())); } catch (IllegalArgumentException ignored) {}
        try { plusColor = ChatColor.valueOf(s.getString("plus-color", plusColor.name())); } catch (IllegalArgumentException ignored) {}
        networkLevel = s.getInt("level", networkLevel);
        levelProgress = s.getDouble("level-progress", levelProgress);
        achievementPoints = s.getInt("achievement-points", achievementPoints);
        karma = s.getInt("karma", karma);
        guild = s.getString("guild", null);
        lobbyNumber = s.getInt("lobby-number", lobbyNumber);
        playersHidden = s.getBoolean("players-hidden", false);
        simulatedPing = Math.max(0, Math.min(1000, s.getInt("simulated-ping", simulatedPing)));
        simulatedJitter = Math.max(0, Math.min(500, s.getInt("simulated-jitter", simulatedJitter)));
        pluginData.clear();
        ConfigurationSection data = s.getConfigurationSection("data");
        if (data != null) {
            // walk it flat so a nested namespace comes back as the dotted key it was stored under
            for (String path : data.getKeys(true)) {
                if (data.isConfigurationSection(path)) continue;
                String value = data.getString(path);
                if (value != null) pluginData.put(path.replace('/', '.'), value);
            }
        }
        lobbyChoice.clear();
        ConfigurationSection lob = s.getConfigurationSection("lobbies");
        if (lob != null) for (String k : lob.getKeys(false)) {
            String v = lob.getString(k, null);
            if (v != null && !v.isEmpty()) lobbyChoice.put(k.toLowerCase(java.util.Locale.ROOT), v);
        }
        lobbyPickedAt.clear();
        ConfigurationSection when = s.getConfigurationSection("lobbies-picked-at");
        if (when != null) for (String k : when.getKeys(false))
            lobbyPickedAt.put(k.toLowerCase(java.util.Locale.ROOT), when.getLong(k, 0L));
        bwStar = s.getInt("bedwars.star", bwStar);
        bwExp = s.getInt("bedwars.exp", bwExp);
        bwCoins = s.getInt("bedwars.coins", bwCoins);
        bwKills = s.getInt("bedwars.kills", bwKills);
        bwFinalKills = s.getInt("bedwars.final-kills", bwFinalKills);
        bwWins = s.getInt("bedwars.wins", bwWins);
        bwBedsBroken = s.getInt("bedwars.beds-broken", bwBedsBroken);
        bwLootChests = s.getInt("bedwars.loot-chests", bwLootChests);
        swExp = s.getInt("skywars.exp", swExp);
        swLevel = s.getInt("skywars.level", swLevel);
        swExpProgressPct = s.getInt("skywars.progress", swExpProgressPct);
        swCoins = s.getInt("skywars.coins", swCoins);
        swSouls = s.getInt("skywars.souls", swSouls);
        swTokens = s.getInt("skywars.tokens", swTokens);
        swKills = s.getInt("skywars.kills", swKills);
        swWins = s.getInt("skywars.wins", swWins);
    }
}
