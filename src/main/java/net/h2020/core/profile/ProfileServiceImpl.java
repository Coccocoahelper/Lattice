package net.h2020.core.profile;

import net.h2020.api.core.ProfileService;
import net.h2020.api.core.Rank;
import net.h2020.core.CoreConfig;
import net.h2020.core.CoreUtil;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/** Ranks / plus colours / network levels / lobby stats. Humans persisted in plugins/Hypixel2020/profiles.yml. */
public final class ProfileServiceImpl implements ProfileService, Listener {
    /** Called (main thread) after a player's rank or level changed so nametags/boards can refresh. */
    public interface ChangeListener { void profileChanged(Player p); }

    private final JavaPlugin plugin;
    private final CoreConfig config;
    private final File file;
    private final YamlConfiguration yml;
    private final Map<UUID, ProfileData> profiles = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> botFlag = new ConcurrentHashMap<>();
    private volatile ChangeListener changeListener;

    public ProfileServiceImpl(JavaPlugin plugin, CoreConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.file = new File(plugin.getDataFolder(), "profiles.yml");
        this.yml = file.exists() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
        wipeInventedStats();
    }

    public void setChangeListener(ChangeListener l) { this.changeListener = l; }

    /** The (possibly freshly created) profile of an online player. Thread-safe. */
    public ProfileData data(Player p) {
        ProfileData d = profiles.get(p.getUniqueId());
        if (d != null) return d;
        // after PlayerQuitEvent (late scheduled tasks, async chat) never re-cache: it would leak and go stale
        if (!p.isOnline()) return create(p);
        synchronized (this) {
            d = profiles.get(p.getUniqueId());
            if (d != null) return d;
            d = create(p);
            botFlag.put(p.getUniqueId(), CoreUtil.isBot(p));
            profiles.put(p.getUniqueId(), d);
            return d;
        }
    }

    private ProfileData create(Player p) {
        ProfileData d = new ProfileData(p.getUniqueId(), p.getName());
        boolean bot = CoreUtil.isBot(p);
        d.lobbyNumber = config.lobbyNumber;
        if (bot) {
            d.rank = Rank.NONE;
            d.networkLevel = 1 + (Math.abs(p.getUniqueId().hashCode()) % 40);
            d.randomizeStats(p.getUniqueId().getMostSignificantBits());
            return d;
        }
        ConfigurationSection s = yml.getConfigurationSection(p.getUniqueId().toString());
        if (s != null) {
            d.load(s);
        } else {
            d.rank = config.defaultRank;
            d.plusColor = config.defaultPlusColor;
            d.networkLevel = Math.max(1, config.defaultLevel);
            // A real player starts with nothing earned. randomizeStats() used to invent a history here,
            // which is why levels and tokens never moved: they began at a made-up number and the scoreboard
            // was showing decoration rather than a record of play.
            d.resetProgress();
            d.lobbyNumber = config.lobbyNumber;
        }
        d.name = p.getName();
        return d;
    }

    public boolean isBotProfile(Player p) {
        Boolean b = botFlag.get(p.getUniqueId());
        return b != null ? b : CoreUtil.isBot(p);
    }

    @Override public Rank rank(Player p) { return data(p).rank; }

    @Override public ChatColor plusColor(Player p) { return data(p).plusColor; }

    @Override
    public void setRank(Player p, Rank rank, ChatColor plusColor) {
        ProfileData d = data(p);
        d.rank = rank == null ? Rank.NONE : rank;
        if (plusColor != null && plusColor.isColor()) d.plusColor = plusColor;
        else if (d.rank == Rank.MVP_PLUS || d.rank == Rank.MVP_PLUS_PLUS) d.plusColor = ChatColor.RED;
        fireChange(p);
    }

    @Override public int networkLevel(Player p) { return data(p).networkLevel; }

    @Override
    public void setNetworkLevel(Player p, int level) {
        ProfileData d = data(p);
        d.networkLevel = Math.max(1, level);
        if (isBotProfile(p)) d.randomizeStats(p.getUniqueId().getMostSignificantBits() ^ level);
        fireChange(p);
    }

    @Override
    public String displayName(Player p) {
        ProfileData d = data(p);
        return d.rank.prefix(d.plusColor) + p.getName();
    }

    /** Name tag prefix (rank prefix, max 16 chars) for lobbies. */
    public String nametagPrefix(Player p) {
        ProfileData d = data(p);
        String pre = d.rank.prefix(d.plusColor);
        return pre.length() > 16 ? pre.substring(0, 16) : pre;
    }

    private void fireChange(final Player p) {
        final ChangeListener l = changeListener;
        if (l == null) return;
        if (Bukkit.isPrimaryThread()) l.profileChanged(p);
        else Bukkit.getScheduler().runTask(plugin, new Runnable() { @Override public void run() { l.profileChanged(p); } });
    }

    // ---- persistence ----

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        ProfileData d = data(p);
        d.name = p.getName();
        if (config.opLocalPlayers && !p.isOp() && !isBotProfile(p) && p.getAddress() != null
                && p.getAddress().getAddress().isLoopbackAddress()) {
            p.setOp(true);
            plugin.getLogger().info("Made " + p.getName() + " op (joined from localhost; core.op-local-players).");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        ProfileData d = profiles.remove(p.getUniqueId());
        Boolean bot = botFlag.remove(p.getUniqueId());
        if (d != null && (bot == null || !bot)) {
            store(d);
            saveFile();
        }
    }

    /** Set by Core once the game manager exists; the stat listeners then need no game plumbing of their own. */
    private net.h2020.api.game.GameManager games;
    public void bindGames(net.h2020.api.game.GameManager gm) { this.games = gm; }

    /** The game a player is in, if any. */
    public net.h2020.api.game.Game gameOf(Player p) {
        if (games == null || p == null) return null;
        return games.gameOf(p);
    }

    /**
     * A stat changed during play: write it and refresh what the player is looking at.
     *
     * <p>StatsListener increments totals on every kill and win, and used to do nothing else - no store, no
     * refresh - so the lobby scoreboard kept its old numbers until the player relogged, and a crash lost
     * the game entirely. Saving per event is cheap here (a few fields into a YamlConfiguration that is
     * already in memory) and is what makes the numbers actually move.
     */
    public void statsChanged(Player p) {
        if (p == null) return;
        ProfileData d = profiles.get(p.getUniqueId());
        if (d == null) return;
        // Bots have invented stats by design and live only in memory: writing them out would fill
        // profiles.yml with thousands of fake accounts, and their numbers would then read as real.
        Boolean bot = botFlag.get(p.getUniqueId());
        if (bot == null ? CoreUtil.isBot(p) : bot) return;
        store(d);
        saveFile();
        fireChange(p);
    }

    /**
     * One-shot: clear the stats that were invented rather than earned.
     *
     * <p>Every profile created before this change was seeded by randomizeStats() with a plausible history -
     * stars, coins, kills, tokens - that the player never earned, and the scoreboard showed it as fact. Now
     * that stats are recorded properly, those numbers are worse than zero: they are fiction that cannot be
     * distinguished from real play. This zeroes every existing profile once, then records that it ran.
     *
     * <p>Guarded by a version key rather than a date, so it happens exactly once per data folder and a second
     * boot does not wipe a week of genuine progress.
     */
    private void wipeInventedStats() {
        final int target = 2;                       // 2 = stats are real; anything below is pre-fix
        if (yml.getInt("stats-version", 0) >= target) return;
        int n = 0;
        for (String key : yml.getKeys(false)) {
            if (key.equals("stats-version")) continue;
            ConfigurationSection s = yml.getConfigurationSection(key);
            if (s == null) continue;
            for (String path : new String[]{
                    "bedwars.star", "bedwars.exp", "bedwars.coins", "bedwars.kills", "bedwars.final-kills",
                    "bedwars.wins", "bedwars.beds-broken", "bedwars.loot-chests",
                    "skywars.level", "skywars.exp-progress", "skywars.coins", "skywars.souls",
                    "skywars.tokens", "skywars.kills", "skywars.wins"}) {
                s.set(path, 0);
            }
            s.set("achievement-points", 0);
            s.set("karma", 0);
            s.set("level-progress", 0);
            n++;
        }
        yml.set("stats-version", target);
        saveFile();
        if (n > 0) plugin.getLogger().info("[profiles] cleared invented stats on " + n
                + " profile(s): everyone starts from zero");
    }

    private void store(ProfileData d) {
        ConfigurationSection s = yml.getConfigurationSection(d.uuid.toString());
        if (s == null) s = yml.createSection(d.uuid.toString());
        d.save(s);
    }

    /** Flush all online humans to disk. */
    public void saveAll() {
        for (ProfileData d : profiles.values()) {
            Boolean bot = botFlag.get(d.uuid);
            if (bot == null || !bot) store(d);
        }
        saveFile();
    }

    private void saveFile() {
        try {
            if (!plugin.getDataFolder().exists()) plugin.getDataFolder().mkdirs();
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Could not save profiles.yml", ex);
        }
    }

    // ---------------------------------------------------------------- lobby preference

    @Override
    public String playerData(Player p, String namespace) {
        return namespace == null ? null : data(p).pluginData.get(namespace);
    }

    @Override
    public void setPlayerData(Player p, String namespace, String value) {
        if (namespace == null) return;
        ProfileData d = data(p);
        if (value == null) d.pluginData.remove(namespace);
        else d.pluginData.put(namespace, value);
        store(d);
        saveFile();
        fireChange(p);
    }

    @Override
    public String lobbyChoice(Player p, String family) {
        return data(p).lobbyFor(family);
    }

    /** The family whose hub this player picked most recently, or null. */
    public String mostRecentLobbyFamily(Player p) {
        return data(p).mostRecentLobbyFamily();
    }

    /**
     * Clear a hub choice that can never be honoured, and persist it.
     *
     * <p>Called when a stored hub name matches nothing the server has and nothing is being cloned for it.
     * Without the write-back the same dead name is re-read on every login and the player is parked again.
     */
    public void healLobbyChoice(Player p, String deadWorld) {
        ProfileData d = data(p);
        // Clear every family pointing at this dead name. Keying on the NAME rather than a family means a
        // plain login - which knows only that the resolved world did not exist - clears the right entry.
        for (String key : new java.util.ArrayList<String>(d.lobbyChoice.keySet())) {
            String w = d.lobbyChoice.get(key);
            if (w == null || w.equalsIgnoreCase(deadWorld)) d.forgetLobby(key);
        }
        store(d);
        saveFile();
        fireChange(p);
    }

    @Override
    public void setLobbyChoice(Player p, String family, String world) {
        ProfileData d = data(p);
        d.setLobbyFor(family, world);
        store(d);
        saveFile();
        fireChange(p);
    }
}
