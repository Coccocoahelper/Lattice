package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.CommandContext;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.command.builder.arguments.ArgumentWord;
import net.minestom.server.command.builder.suggestion.Suggestion;
import net.minestom.server.command.builder.suggestion.SuggestionEntry;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.attribute.Attribute;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.Weather;
import net.minestom.server.instance.gamerule.GameRule;
import net.minestom.server.instance.gamerule.GameRuleKeys;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.network.packet.server.play.GameRuleValuesPacket;
import net.minestom.server.registry.RegistryKey;
import net.minestom.server.world.Difficulty;

import net.minestom.server.network.player.GameProfile;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.ServiceLoader;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * The common server management commands on the Minestom core: /tps, /op, /deop, /gamemode, /tp, /give, /kill,
 * /time, /weather, /difficulty, /gamerule, /list, /say, /tell, /heal, /feed, /fly, /speed, /spawnpoint,
 * /worldspawn, /setworldspawn, /kick, /ban, /pardon, /whitelist, /stop, /save-all, /plugins, /help, /seed, /xp.
 *
 * <p>Operator checks use the port's existing rank/profile helpers plus a persisted op list: the console, a player
 * with vanilla permission level 2+, a player in {@link ManagementState}'s op list, or a player whose profile rank
 * is {@link Rank#ADMIN}. Normal players can always use /list, /help, /plugins, /tell, /msg and the self forms of
 * /heal, /feed, /fly, /speed and /spawnpoint.
 */
public final class ManagementCommands {

    private static final String NO_PERM = "\u00a7cYou do not have permission to use this command.";
    private static final String[] MODES = {"survival", "creative", "adventure", "spectator"};

    /** normalized gamerule name (lowercase, no underscores) -> registry key. */
    private static final Map<String, RegistryKey<GameRule<?>>> RULES =
            new LinkedHashMap<String, RegistryKey<GameRule<?>>>();
    /** classic/alias name -> normalized game rule name. */
    private static final Map<String, String> RULE_ALIASES = new LinkedHashMap<String, String>();

    static {
        for (Field f : GameRuleKeys.class.getFields()) {
            if (!RegistryKey.class.isAssignableFrom(f.getType())) continue;
            try {
                @SuppressWarnings("unchecked")
                RegistryKey<GameRule<?>> key = (RegistryKey<GameRule<?>>) f.get(null);
                RULES.put(normalizeRule(f.getName()), key);
            } catch (Throwable ignored) { }
        }
        alias("dodaylightcycle", "advancetime");
        alias("doweathercycle", "advanceweather");
        alias("domobspawning", "spawnmobs");
        alias("domobloot", "mobdrops");
        alias("dotiledrops", "blockdrops");
        alias("dofiretick", "fire_damage".replace("_", ""));
        alias("drowningdamage", "drowningdamage");
        alias("falldamage", "falldamage");
        alias("firedamage", "firedamage");
        alias("keepinventory", "keepinventory");
        alias("naturalregeneration", "naturalhealthregeneration");
        alias("showdeathmessages", "showdeathmessages");
        alias("randomtickspeed", "randomtickspeed");
        alias("commandblocksenabled", "commandblockswork");
        alias("announceadvancements", "showadvancementmessages");
        alias("spawnradius", "respawnradius");
    }

    private ManagementCommands() { }

    private static String normalizeRule(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("minecraft:")) s = s.substring("minecraft:".length());
        return s.replaceAll("[^a-z0-9]", "");
    }

    private static void alias(String from, String to) {
        RULE_ALIASES.put(normalizeRule(from), normalizeRule(to));
    }

    /** Register every management command and start the tick sampler. Called once during boot. */
    public static void register() {
        TickStats.install();
        MinecraftServer.getCommandManager().register(
                tpsCommand(),
                command("op", new String[]{"operator"}, ManagementCommands::op),
                command("deop", new String[0], ManagementCommands::deop),
                gamemodeCommand(),
                command("tp", new String[]{"teleport"}, ManagementCommands::teleport),
                command("give", new String[]{"i"}, ManagementCommands::give),
                command("kill", new String[]{"suicide"}, ManagementCommands::kill),
                command("time", new String[0], ManagementCommands::time),
                command("weather", new String[0], ManagementCommands::weather),
                command("difficulty", new String[0], ManagementCommands::difficulty),
                command("gamerule", new String[]{"gr"}, ManagementCommands::gamerule),
                command("list", new String[0], ManagementCommands::list),
                command("say", new String[0], ManagementCommands::say),
                command("tell", new String[]{"w", "whisper"}, ManagementCommands::tell),
                command("msg", new String[]{"m"}, ManagementCommands::tell),
                command("heal", new String[0], ManagementCommands::heal),
                command("feed", new String[0], ManagementCommands::feed),
                command("fly", new String[0], ManagementCommands::fly),
                command("speed", new String[0], ManagementCommands::speed),
                command("spawnpoint", new String[0], ManagementCommands::spawnpoint),
                command("worldspawn", new String[0], ManagementCommands::worldspawn),
                command("setworldspawn", new String[0], ManagementCommands::setWorldSpawn),
                command("kick", new String[0], ManagementCommands::kick),
                command("ban", new String[0], ManagementCommands::ban),
                command("pardon", new String[]{"unban"}, ManagementCommands::pardon),
                command("whitelist", new String[]{"wl"}, ManagementCommands::whitelist),
                command("stop", new String[0], ManagementCommands::stop),
                command("save-all", new String[]{"saveall"}, ManagementCommands::saveAll),
                command("plugins", new String[]{"pl"}, ManagementCommands::plugins),
                command("modules", new String[0], ManagementCommands::plugins),
                HelpMenu.command(),
                command("seed", new String[0], ManagementCommands::seed),
                command("xp", new String[]{"experience"}, ManagementCommands::xp)
        );
    }

    private static Command command(String name, String[] aliases, BiConsumer<CommandSender, String[]> handler) {
        Command c = aliases == null || aliases.length == 0 ? new Command(name) : new Command(name, aliases);
        c.setDefaultExecutor((sender, context) ->
                handler.accept(sender, rawArgs(context, name, aliases)));
        return c;
    }

    private static String[] rawArgs(CommandContext context, String name, String[] aliases) {
        String raw = context.getInput();
        if (raw == null) return new String[0];
        raw = raw.trim();
        if (raw.startsWith("/")) raw = raw.substring(1);
        if (raw.isEmpty()) return new String[0];
        String[] all = raw.split("\\s+");
        if (all.length == 0) return all;
        boolean strip = name != null && all[0].equalsIgnoreCase(name);
        if (!strip && aliases != null)
            for (String a : aliases) if (all[0].equalsIgnoreCase(a)) { strip = true; break; }
        if (!strip && context.getCommandName() != null
                && all[0].equalsIgnoreCase(context.getCommandName())) strip = true;
        return strip ? Arrays.copyOfRange(all, 1, all.length) : all;
    }

    // ------------------------------------------------------------------ permissions

    /** Vanilla offline-mode UUID: UUID v3 of "OfflinePlayer:<name>" (what Bukkit/vanilla use when Mojang auth is off). */
    public static UUID offlineUuid(String username) {
        if (username == null) return null;
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
    }

    /** True for null or the all-zero UUID an offline/ViaProxy login start can send. */
    public static boolean isZeroUuid(UUID id) {
        return id == null || (id.getMostSignificantBits() == 0L && id.getLeastSignificantBits() == 0L);
    }

    /**
     * Replace a null/all-zero login GameProfile UUID with the vanilla offline UUID, keeping the username and skin
     * properties. Minestom's ConnectionManager.transitionLoginToConfig reads event.getGameProfile() after the
     * AsyncPlayerPreLoginEvent and passes it to createPlayer, so replacing it here fixes the real Player UUID.
     */
    public static GameProfile normalizeGameProfile(GameProfile profile) {
        if (profile == null) return null;
        String name = profile.name();
        if (name == null || name.isBlank()) return profile;
        UUID id = profile.uuid();
        if (!isZeroUuid(id)) return profile;
        UUID offline = offlineUuid(name);
        if (offline == null) return profile;
        List<GameProfile.Property> props = profile.properties();
        return new GameProfile(offline, name, props == null ? List.of() : props);
    }

    /** The console, a vanilla op (permission level 2+), an op list entry (by UUID or username), or an ADMIN rank. */
    public static boolean isOperator(CommandSender sender) {
        if (!(sender instanceof Player p)) return true;
        if (p.getPermissionLevel() >= 2) return true;
        if (ManagementState.isOp(p.getUuid())) return true;
        if (ManagementState.isOpByName(p.getUsername())) return true;
        try {
            return Profiles.get(p).rank == Rank.ADMIN;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean requireOp(CommandSender sender) {
        if (isOperator(sender)) return true;
        sender.sendMessage(NO_PERM);
        return false;
    }

    private static void deny(CommandSender sender, String detail) {
        sender.sendMessage("\u00a7c" + detail);
    }

    /** Called during login configuration. True when the player must not spawn. */
    public static boolean blockJoin(Player player) {
        if (Lobby.isBot(player)) return false;
        if (ManagementState.isBanned(player.getUuid(), player.getUsername())) {
            String reason = ManagementState.banReason(player.getUuid(), player.getUsername());
            player.kick(Component.text("\u00a7cYou are banned from this server.\n\u00a77Reason: \u00a7f"
                    + (reason == null ? "Banned by an operator." : reason)));
            return true;
        }
        if (ManagementState.whitelistEnabled() && !ManagementState.isWhitelisted(player.getUsername())
                && !isOperator(player)) {
            player.kick(Component.text("\u00a7cYou are not whitelisted on this server."));
            return true;
        }
        return false;
    }

    /**
     * Somebody who joins again takes over from their older connection, which may hang without having ended. Runs on
     * the thread of the login and waits until the older one is out, so its place in a game is free to rejoin.
     */
    static void dropOlder(Player player) {
        if (Lobby.isBot(player)) return;
        List<Player> older = new ArrayList<Player>();
        for (Player o : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (o != player && !Lobby.isBot(o) && o.getUuid().equals(player.getUuid())) older.add(o);
        for (Player o : older) o.kick(Component.text("\u00a7cYou logged in from another location."));
        long until = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < until && older.stream().anyMatch(o -> !o.isRemoved() || o.isOnline())) {
            try { Thread.sleep(20); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
        }
    }

    /** Called on a real player's first spawn: enforce bans/whitelist and sync op permission level. */
    public static void onSpawn(Player player) {
        if (Lobby.isBot(player)) return;
        if (blockJoin(player)) return;
        if (LatticeConfig.get().opLocalPlayers && isLocalAddress(player) && !isOperator(player)) {
            ManagementState.op(player.getUuid(), player.getUsername());
        }
        if (isOperator(player)) player.setPermissionLevel(4);
    }

    /** True for a connection from this machine (loopback), used by core.op-local-players. */
    public static boolean isLocalAddress(Player player) {
        if (player == null || player.getPlayerConnection() == null) return false;
        return isLoopback(Origins.of(player.getPlayerConnection().getRemoteAddress()));
    }

    public static boolean isLoopback(java.net.SocketAddress address) {
        if (!(address instanceof java.net.InetSocketAddress isa)) return false;
        java.net.InetAddress addr = isa.getAddress();
        if (addr == null) return false;
        return addr.isLoopbackAddress() || "127.0.0.1".equals(addr.getHostAddress()) || "::1".equals(addr.getHostAddress());
    }

    // ------------------------------------------------------------------ player helpers

    public static Player findPlayer(String name) {
        if (name == null || name.isBlank()) return null;
        String trimmed = name.trim();
        Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUsername(trimmed);
        if (p != null) return p;
        for (Player o : new ArrayList<Player>(MinecraftServer.getConnectionManager().getOnlinePlayers()))
            if (o.getUsername().equalsIgnoreCase(trimmed)) return o;
        for (Instance inst : MinecraftServer.getInstanceManager().getInstances())
            for (Player o : new ArrayList<Player>(inst.getPlayers()))
                if (o.getUsername().equalsIgnoreCase(trimmed)) return o;
        return null;
    }

    public static List<String> playerNames() {
        Set<String> names = new LinkedHashSet<String>();
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) names.add(p.getUsername());
        for (Instance inst : MinecraftServer.getInstanceManager().getInstances())
            for (Player p : inst.getPlayers()) names.add(p.getUsername());
        return new ArrayList<String>(names);
    }

    private static Set<Player> onlinePlayers() {
        return new LinkedHashSet<Player>(MinecraftServer.getConnectionManager().getOnlinePlayers());
    }

    private static List<String> modeSuggestions() {
        List<String> out = new ArrayList<String>(Arrays.asList(MODES));
        out.addAll(playerNames());
        return out;
    }

    private static String join(String[] args, int from) {
        if (args == null || from >= args.length) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < args.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(args[i]);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ /tps

    private static Command tpsCommand() {
        return command("tps", new String[0], (s, a) -> {
            if (!requireOp(s)) return;
            s.sendMessage(TickStats.report());
        });
    }

    // ------------------------------------------------------------------ /op /deop

    private static void op(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        if (a.length < 1) { deny(s, "Usage: /op <player>"); return; }
        Player t = findPlayer(a[0]);
        if (t == null) { deny(s, "Unknown player " + a[0]); return; }
        ManagementState.op(t.getUuid(), t.getUsername());
        t.setPermissionLevel(4);
        s.sendMessage("\u00a7aOpped " + t.getUsername() + ".");
        if (t != s) t.sendMessage("\u00a7eYou are now a server operator.");
    }

    private static void deop(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        if (a.length < 1) { deny(s, "Usage: /deop <player>"); return; }
        Player t = findPlayer(a[0]);
        if (t == null) { deny(s, "Unknown player " + a[0]); return; }
        ManagementState.deop(t.getUuid(), t.getUsername());
        t.setPermissionLevel(0);
        s.sendMessage("\u00a7aDe-opped " + t.getUsername() + ".");
    }

    // ------------------------------------------------------------------ /gamemode

    private static ArgumentWord suggestedWord(String id, java.util.function.Supplier<List<String>> values) {
        ArgumentWord arg = (ArgumentWord) ArgumentType.Word(id);
        arg.setSuggestionCallback((sender, context, suggestion) -> {
            for (String v : values.get()) suggestion.addEntry(new SuggestionEntry(v));
        });
        return arg;
    }

    private static Command gamemodeCommand() {
        Command c = new Command("gamemode", "gm");
        ArgumentWord first = suggestedWord("mode", ManagementCommands::modeSuggestions);
        ArgumentWord second = suggestedWord("player", ManagementCommands::modeSuggestions);
        c.addSyntax((sender, context) -> applyGameMode(sender, context.get("mode"), null),
                first);
        c.addSyntax((sender, context) -> applyGameModePair(sender, context.get("mode"), context.get("player")),
                first, second);
        c.setDefaultExecutor((sender, context) -> {
            String[] a = rawArgs(context, "gamemode", new String[]{"gm"});
            if (a.length == 0) { applyGameMode(sender, null, null); return; }
            if (a.length == 1) { applyGameMode(sender, a[0], null); return; }
            applyGameModePair(sender, a[0], a[1]);
        });
        return c;
    }

    private static GameMode parseGameMode(String raw) {
        if (raw == null) return null;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "survival", "s", "0", "surv" -> GameMode.SURVIVAL;
            case "creative", "c", "1", "creat" -> GameMode.CREATIVE;
            case "adventure", "a", "2", "adv" -> GameMode.ADVENTURE;
            case "spectator", "sp", "spec", "3" -> GameMode.SPECTATOR;
            default -> null;
        };
    }

    private static void applyGameModePair(CommandSender s, String first, String second) {
        if (!isOperator(s)) { deny(s, NO_PERM.replace("\u00a7c", "")); return; }
        GameMode mode = parseGameMode(first);
        String target = second;
        if (mode == null) {
            mode = parseGameMode(second);
            target = first;
        }
        applyGameModeResolved(s, mode, target);
    }

    private static void applyGameMode(CommandSender s, String modeRaw, String targetName) {
        if (!isOperator(s)) { deny(s, NO_PERM.replace("\u00a7c", "")); return; }
        if (modeRaw == null) { deny(s, "Usage: /gamemode <survival|creative|adventure|spectator> [player]"); return; }
        applyGameModeResolved(s, parseGameMode(modeRaw), targetName);
    }

    private static void applyGameModeResolved(CommandSender s, GameMode mode, String targetName) {
        if (mode == null) {
            deny(s, "Unknown game mode. Use survival, creative, adventure or spectator.");
            return;
        }
        Player t = targetName == null ? (s instanceof Player p ? p : null) : findPlayer(targetName);
        if (t == null) {
            deny(s, targetName == null ? "Run this in game or give a player." : "Unknown player " + targetName);
            return;
        }
        t.setGameMode(mode);
        String label = mode.name().toLowerCase(Locale.ROOT);
        if (t == s) s.sendMessage("\u00a7aSet your game mode to " + label + ".");
        else s.sendMessage("\u00a7aSet " + t.getUsername() + "'s game mode to " + label + ".");
    }

    // ------------------------------------------------------------------ /tp

    private static void teleport(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        if (a.length == 1) {
            if (!(s instanceof Player self)) { deny(s, "Usage: /tp <player> <target> or /tp <player> <x> <y> <z>"); return; }
            Player dest = findPlayer(a[0]);
            if (dest == null) { deny(s, "Unknown player " + a[0]); return; }
            teleportTo(self, dest.getInstance(), dest.getPosition());
            s.sendMessage("\u00a7aTeleported to " + dest.getUsername() + ".");
            return;
        }
        if (a.length == 2) {
            Player target = findPlayer(a[0]), dest = findPlayer(a[1]);
            if (target == null) { deny(s, "Unknown player " + a[0]); return; }
            if (dest == null) { deny(s, "Unknown player " + a[1]); return; }
            teleportTo(target, dest.getInstance(), dest.getPosition());
            s.sendMessage("\u00a7aTeleported " + target.getUsername() + " to " + dest.getUsername() + ".");
            return;
        }
        if (a.length == 3) {
            if (!(s instanceof Player self)) { deny(s, "Usage: /tp <player> <x> <y> <z>"); return; }
            Pos at = parsePos(self.getPosition(), a[0], a[1], a[2], self.getPosition().yaw(), self.getPosition().pitch());
            if (at == null) { deny(s, "Coordinates must be numbers or ~relative."); return; }
            teleportTo(self, self.getInstance(), at);
            s.sendMessage("\u00a7aTeleported to " + formatPos(at) + ".");
            return;
        }
        if (a.length >= 4) {
            Player target = findPlayer(a[0]);
            if (target == null) { deny(s, "Unknown player " + a[0]); return; }
            Pos base = target.getPosition();
            Pos at = parsePos(base, a[1], a[2], a[3], base.yaw(), base.pitch());
            if (at == null) { deny(s, "Coordinates must be numbers or ~relative."); return; }
            teleportTo(target, target.getInstance(), at);
            s.sendMessage("\u00a7aTeleported " + target.getUsername() + " to " + formatPos(at) + ".");
            return;
        }
        deny(s, "Usage: /tp [player] <target> | /tp [player] <x> <y> <z>");
    }

    private static void teleportTo(Player target, Instance instance, Pos pos) {
        if (target.getInstance() == instance) target.teleport(pos);
        else target.setInstance(instance, pos);
    }

    private static Pos parsePos(Pos base, String xs, String ys, String zs, float yaw, float pitch) {
        double x = parseCoord(xs, base.x()), y = parseCoord(ys, base.y()), z = parseCoord(zs, base.z());
        if (Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(z)) return null;
        return new Pos(x, y, z, yaw, pitch);
    }

    private static double parseCoord(String raw, double base) {
        if (raw == null) return Double.NaN;
        String r = raw.trim();
        try {
            if (r.startsWith("~")) {
                String rest = r.substring(1);
                return rest.isEmpty() ? base : base + Double.parseDouble(rest);
            }
            return Double.parseDouble(r);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static String formatPos(Pos p) {
        return Math.round(p.x() * 10) / 10.0 + ", " + Math.round(p.y() * 10) / 10.0 + ", "
                + Math.round(p.z() * 10) / 10.0;
    }

    // ------------------------------------------------------------------ /give

    private static Material parseMaterial(String raw) {
        if (raw == null) return null;
        String name = raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        if (name.isEmpty()) return null;
        try {
            Material m = Material.fromKey(name.contains(":") ? name : "minecraft:" + name);
            if (m != null) return m;
        } catch (Throwable ignored) { }
        try {
            return Material.fromKey(name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void give(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        if (a.length < 2) { deny(s, "Usage: /give <player> <item> [amount]"); return; }
        Player t = findPlayer(a[0]);
        String itemName;
        int amountIndex;
        if (t != null) {
            itemName = a[1];
            amountIndex = 2;
        } else if (s instanceof Player self) {
            t = self;
            itemName = a[0];
            amountIndex = 1;
        } else {
            deny(s, "Unknown player " + a[0]);
            return;
        }
        int amount = 1;
        if (a.length > amountIndex) {
            try { amount = Integer.parseInt(a[amountIndex]); }
            catch (NumberFormatException e) { deny(s, "Amount must be a number."); return; }
        }
        if (amount < 1) { deny(s, "Amount must be at least 1."); return; }
        Material material = parseMaterial(itemName);
        if (material == null || material == Material.AIR) { deny(s, "Unknown item " + itemName); return; }
        int max = Math.max(1, material.maxStackSize());
        int left = amount;
        while (left > 0) {
            int stack = Math.min(max, left);
            if (!t.getInventory().addItemStack(ItemStack.of(material, stack))) break;
            left -= stack;
        }
        int given = amount - left;
        if (given == 0) { deny(s, t.getUsername() + "'s inventory is full."); return; }
        s.sendMessage("\u00a7aGave " + given + " " + material.key().value() + " to " + t.getUsername() + ".");
    }

    // ------------------------------------------------------------------ /kill

    private static void kill(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        Player t = a.length >= 1 ? findPlayer(a[0]) : (s instanceof Player p ? p : null);
        if (t == null) {
            deny(s, a.length >= 1 ? "Unknown player " + a[0] : "Usage: /kill <player>");
            return;
        }
        t.kill();
        s.sendMessage("\u00a7aKilled " + t.getUsername() + ".");
    }

    // ------------------------------------------------------------------ /time

    private static long parseTime(String raw) {
        if (raw == null) return Long.MIN_VALUE;
        switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "day", "morning": return 1000L;
            case "noon": return 6000L;
            case "sunset": return 12000L;
            case "night": return 13000L;
            case "midnight": return 18000L;
            case "sunrise": return 0L;
            default:
                try { return Long.parseLong(raw.trim()); }
                catch (NumberFormatException e) { return Long.MIN_VALUE; }
        }
    }

    private static long normalizeTime(long ticks) {
        long t = ticks % 24000L;
        if (t < 0) t += 24000L;
        return t;
    }

    static String timePhase(long ticks) {
        long t = normalizeTime(ticks);
        if (t < 1000) return "sunrise";
        if (t < 12000) return "day";
        if (t < 13000) return "sunset";
        if (t < 18000) return "night";
        return "midnight";
    }

    private static Instance targetInstance(CommandSender s) {
        if (s instanceof Player p && p.getInstance() != null) return p.getInstance();
        return Lobby.instance();
    }

    private static void time(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        Instance inst = targetInstance(s);
        if (inst == null) { deny(s, "No world to change time in."); return; }
        if (a.length == 0 || a[0].equalsIgnoreCase("query")) {
            long now = normalizeTime(inst.getTime());
            s.sendMessage("\u00a7eTime is \u00a7f" + now + "\u00a7e ticks (" + timePhase(now) + ").");
            return;
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        if ((sub.equals("set") || sub.equals("add")) && a.length >= 2) {
            long value = parseTime(a[1]);
            if (value == Long.MIN_VALUE) { deny(s, "Time must be day, noon, sunset, night, midnight or ticks."); return; }
            if (sub.equals("set")) inst.setTime(normalizeTime(value));
            else inst.setTime(normalizeTime(inst.getTime() + value));
            long now = normalizeTime(inst.getTime());
            s.sendMessage("\u00a7aTime " + sub + " to \u00a7f" + now + "\u00a7a ticks (" + timePhase(now) + ").");
            return;
        }
        // /time <value> is an alias for set
        long value = parseTime(a[0]);
        if (value != Long.MIN_VALUE) {
            inst.setTime(normalizeTime(value));
            s.sendMessage("\u00a7aTime set to \u00a7f" + normalizeTime(value) + "\u00a7a ticks.");
            return;
        }
        deny(s, "Usage: /time [query|set <value>|add <value>]");
    }

    // ------------------------------------------------------------------ /weather

    private static void weather(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        Instance inst = targetInstance(s);
        if (inst == null) { deny(s, "No world to change weather in."); return; }
        if (a.length == 0 || a[0].equalsIgnoreCase("query")) {
            Weather w = inst.getWeather();
            String label = w == null ? "clear" : w == Weather.THUNDER ? "thunder"
                    : w.isRaining() ? "rain" : "clear";
            s.sendMessage("\u00a7eWeather is \u00a7f" + label + "\u00a7e.");
            return;
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        Weather target;
        String label;
        switch (sub) {
            case "clear", "sun", "off" -> { target = Weather.CLEAR; label = "clear"; }
            case "rain", "rainy" -> { target = Weather.RAIN; label = "rain"; }
            case "thunder", "storm" -> { target = Weather.THUNDER; label = "thunder"; }
            default -> { deny(s, "Usage: /weather <clear|rain|thunder>"); return; }
        }
        inst.setWeather(target);
        s.sendMessage("\u00a7aSet weather to " + label + ".");
    }

    // ------------------------------------------------------------------ /difficulty

    private static Difficulty parseDifficulty(String raw) {
        if (raw == null) return null;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "peaceful", "0", "p" -> Difficulty.PEACEFUL;
            case "easy", "1", "e" -> Difficulty.EASY;
            case "normal", "2", "n" -> Difficulty.NORMAL;
            case "hard", "3", "h" -> Difficulty.HARD;
            default -> null;
        };
    }

    private static void difficulty(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        if (a.length == 0 || a[0].equalsIgnoreCase("query")) {
            Difficulty d = MinecraftServer.getDifficulty();
            s.sendMessage("\u00a7eDifficulty is \u00a7f" + d.name().toLowerCase(Locale.ROOT) + "\u00a7e.");
            return;
        }
        Difficulty d = parseDifficulty(a[0]);
        if (d == null) { deny(s, "Usage: /difficulty <peaceful|easy|normal|hard>"); return; }
        MinecraftServer.setDifficulty(d);
        s.sendMessage("\u00a7aSet difficulty to " + d.name().toLowerCase(Locale.ROOT) + ".");
    }

    // ------------------------------------------------------------------ /gamerule

    public static String canonicalRule(String raw) {
        String norm = normalizeRule(raw);
        if (norm.isEmpty()) return null;
        String alias = RULE_ALIASES.get(norm);
        if (alias != null) norm = alias;
        if (RULES.containsKey(norm)) return norm;
        return null;
    }

    private static Object defaultRuleValue(String canonical) {
        try {
            RegistryKey<GameRule<?>> key = RULES.get(canonical);
            GameRule<?> rule = key == null ? null : key.asValue();
            return rule == null ? null : rule.defaultValue();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Effective gamerule value (stored override, else the registry default, else false). */
    public static String gameruleValue(String raw) {
        String canonical = canonicalRule(raw);
        if (canonical == null) return null;
        String stored = ManagementState.gamerule(canonical);
        if (stored != null) return stored;
        Object def = defaultRuleValue(canonical);
        return def == null ? "false" : String.valueOf(def);
    }

    private static void broadcastGamerules(Instance inst) {
        Map<RegistryKey<GameRule<?>>, String> values = new LinkedHashMap<RegistryKey<GameRule<?>>, String>();
        for (Map.Entry<String, String> e : ManagementState.gamerules().entrySet()) {
            RegistryKey<GameRule<?>> key = RULES.get(e.getKey());
            if (key != null) values.put(key, e.getValue());
        }
        if (values.isEmpty() || inst == null) return;
        GameRuleValuesPacket packet = new GameRuleValuesPacket(values);
        for (Player p : inst.getPlayers()) {
            try { p.sendPacket(packet); } catch (Throwable ignored) { }
        }
    }

    private static void gamerule(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        if (a.length < 1) { deny(s, "Usage: /gamerule <rule> [value]"); return; }
        String canonical = canonicalRule(a[0]);
        if (canonical == null) { deny(s, "Unknown gamerule " + a[0]); return; }
        if (a.length == 1) {
            s.sendMessage("\u00a7e" + a[0] + " = \u00a7f" + gameruleValue(a[0]));
            return;
        }
        String value = a[1];
        Object def = defaultRuleValue(canonical);
        if (def instanceof Boolean) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                deny(s, a[0] + " must be true or false.");
                return;
            }
            value = value.toLowerCase(Locale.ROOT);
        } else if (def instanceof Integer) {
            try { value = Integer.toString(Integer.parseInt(value)); }
            catch (NumberFormatException e) { deny(s, a[0] + " must be a number."); return; }
        }
        ManagementState.setGamerule(canonical, value);
        broadcastGamerules(targetInstance(s));
        s.sendMessage("\u00a7aSet gamerule " + a[0] + " to " + value + ".");
    }

    // ------------------------------------------------------------------ /list /say /tell

    private static void list(CommandSender s, String[] a) {
        Collection<Player> online = onlinePlayers();
        if (online.isEmpty()) {
            s.sendMessage("\u00a7eThere are \u00a7f0\u00a7e players online.");
            return;
        }
        StringBuilder names = new StringBuilder();
        for (Player p : online) {
            if (names.length() > 0) names.append("\u00a77, ");
            names.append("\u00a7f").append(p.getUsername());
        }
        s.sendMessage("\u00a7eThere are \u00a7f" + online.size() + "\u00a7e players online: " + names);
    }

    private static void say(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        if (a.length == 0) { deny(s, "Usage: /say <message>"); return; }
        String msg = join(a, 0);
        Component line = Component.text("\u00a7d[Server] \u00a7f" + msg);
        Set<Player> targets = onlinePlayers();
        if (s instanceof Player p) targets.add(p);
        for (Player p : targets) p.sendMessage(line);
    }

    private static void tell(CommandSender s, String[] a) {
        if (a.length < 2) { deny(s, "Usage: /tell <player> <message>"); return; }
        Player t = findPlayer(a[0]);
        if (t == null) { deny(s, "Unknown player " + a[0]); return; }
        String msg = join(a, 1);
        String from = s instanceof Player p ? p.getUsername() : "Console";
        t.sendMessage("\u00a77[\u00a7f" + from + " \u00a77-> \u00a7fyou\u00a77] \u00a7f" + msg);
        if (!(s instanceof Player sp) || sp != t)
            s.sendMessage("\u00a77[\u00a7fyou \u00a77-> \u00a7f" + t.getUsername() + "\u00a77] \u00a7f" + msg);
    }

    // ------------------------------------------------------------------ /heal /feed /fly /speed

    private static Player selfOrTarget(CommandSender s, String targetName, boolean requireOpForOther) {
        if (targetName != null) {
            if (requireOpForOther && !requireOp(s)) return null;
            Player t = findPlayer(targetName);
            if (t == null) { deny(s, "Unknown player " + targetName); return null; }
            return t;
        }
        if (s instanceof Player p) return p;
        deny(s, "Run this in game or give a player.");
        return null;
    }

    private static void heal(CommandSender s, String[] a) {
        String name = a.length >= 1 ? a[0] : null;
        Player t = selfOrTarget(s, name, true);
        if (t == null) return;
        float max = (float) t.getAttributeValue(Attribute.MAX_HEALTH);
        if (max <= 0) max = 20f;
        t.setHealth(max);
        t.sendMessage("\u00a7aYou were healed.");
        if (t != s) s.sendMessage("\u00a7aHealed " + t.getUsername() + ".");
    }

    private static void feed(CommandSender s, String[] a) {
        String name = a.length >= 1 ? a[0] : null;
        Player t = selfOrTarget(s, name, true);
        if (t == null) return;
        t.setFood(20);
        t.setFoodSaturation(20f);
        t.sendMessage("\u00a7aYou were fed.");
        if (t != s) s.sendMessage("\u00a7aFed " + t.getUsername() + ".");
    }

    private static void fly(CommandSender s, String[] a) {
        Boolean state = null;
        String targetName = null;
        for (String arg : a) {
            String lower = arg.toLowerCase(Locale.ROOT);
            if (lower.equals("on") || lower.equals("true") || lower.equals("1")) state = Boolean.TRUE;
            else if (lower.equals("off") || lower.equals("false") || lower.equals("0")) state = Boolean.FALSE;
            else targetName = arg;
        }
        Player t = selfOrTarget(s, targetName, true);
        if (t == null) return;
        boolean want = state != null ? state : !(t.isAllowFlying() && t.isFlying());
        if (want) {
            t.setAllowFlying(true);
            t.setFlying(true);
        } else {
            t.setFlying(false);
            t.setAllowFlying(false);
        }
        String label = want ? "enabled" : "disabled";
        t.sendMessage("\u00a7aFlight " + label + ".");
        if (t != s) s.sendMessage("\u00a7aFlight " + label + " for " + t.getUsername() + ".");
    }

    private static void speed(CommandSender s, String[] a) {
        if (a.length == 0) { deny(s, "Usage: /speed <amount> [player]"); return; }
        int i = 0;
        Boolean flying = null;
        String first = a[0].toLowerCase(Locale.ROOT);
        if (first.equals("walk") || first.equals("walking")) { flying = Boolean.FALSE; i++; }
        else if (first.equals("fly") || first.equals("flying")) { flying = Boolean.TRUE; i++; }
        if (i >= a.length) { deny(s, "Usage: /speed <amount> [player]"); return; }
        double value;
        try { value = Double.parseDouble(a[i]); }
        catch (NumberFormatException e) { deny(s, "Speed must be a number (1..10)."); return; }
        if (Double.isNaN(value) || value < 0 || value > 10) { deny(s, "Speed must be between 0 and 10."); return; }
        String targetName = i + 1 < a.length ? a[i + 1] : null;
        Player t = selfOrTarget(s, targetName, true);
        if (t == null) return;
        boolean useFly = flying != null ? flying : t.isFlying();
        if (useFly) t.getAttribute(Attribute.FLYING_SPEED).setBaseValue(value * 0.05);
        else t.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(value * 0.1);
        String label = String.valueOf(value);
        if (t != s) s.sendMessage("\u00a7aSet " + t.getUsername() + "'s speed to " + label + ".");
        else s.sendMessage("\u00a7aSet your speed to " + label + ".");
    }

    // ------------------------------------------------------------------ /spawnpoint /worldspawn

    private static void spawnpoint(CommandSender s, String[] a) {
        Player t;
        Pos at;
        if (a.length == 0) {
            if (!(s instanceof Player p)) { deny(s, "Usage: /spawnpoint <player> [x y z]"); return; }
            t = p;
            at = p.getPosition();
        } else if (a.length == 1) {
            if (!requireOp(s)) return;
            t = findPlayer(a[0]);
            if (t == null) { deny(s, "Unknown player " + a[0]); return; }
            at = t.getPosition();
        } else if (a.length == 3) {
            if (!(s instanceof Player p)) { deny(s, "Usage: /spawnpoint <player> <x> <y> <z>"); return; }
            t = p;
            at = parsePos(p.getPosition(), a[0], a[1], a[2], p.getPosition().yaw(), 0f);
            if (at == null) { deny(s, "Coordinates must be numbers or ~relative."); return; }
        } else if (a.length == 4) {
            if (!requireOp(s)) return;
            t = findPlayer(a[0]);
            if (t == null) { deny(s, "Unknown player " + a[0]); return; }
            at = parsePos(t.getPosition(), a[1], a[2], a[3], t.getPosition().yaw(), 0f);
            if (at == null) { deny(s, "Coordinates must be numbers or ~relative."); return; }
        } else {
            deny(s, "Usage: /spawnpoint [player] [x y z]");
            return;
        }
        t.setRespawnPoint(at);
        s.sendMessage("\u00a7aSet spawn point for " + t.getUsername() + " to " + formatPos(at) + ".");
    }

    private static void worldspawn(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        Pos spawn = Lobby.spawn();
        if (spawn == null) { deny(s, "No world spawn is set."); return; }
        if (s instanceof Player p) {
            teleportTo(p, Lobby.instance(), spawn);
            s.sendMessage("\u00a7aTeleported to the world spawn.");
        } else {
            s.sendMessage("\u00a7eWorld spawn: \u00a7f" + formatPos(spawn));
        }
    }

    private static void setWorldSpawn(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        Pos at;
        if (a.length >= 3) {
            Pos base = s instanceof Player p ? p.getPosition() : (Lobby.spawn() == null
                    ? new Pos(0, 64, 0) : Lobby.spawn());
            at = parsePos(base, a[0], a[1], a[2], base.yaw(), base.pitch());
            if (at == null) { deny(s, "Coordinates must be numbers or ~relative."); return; }
        } else if (s instanceof Player p) {
            at = p.getPosition();
        } else {
            deny(s, "Usage: /setworldspawn [x y z]");
            return;
        }
        boolean ok = Lobby.persistSpawn(at);
        s.sendMessage((ok ? "\u00a7a" : "\u00a7e") + "World spawn set to " + formatPos(Lobby.spawn()));
    }

    // ------------------------------------------------------------------ /kick /ban /pardon /whitelist

    private static void kick(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        if (a.length < 1) { deny(s, "Usage: /kick <player> [reason]"); return; }
        Player t = findPlayer(a[0]);
        if (t == null) { deny(s, "Unknown player " + a[0]); return; }
        String reason = a.length > 1 ? join(a, 1) : "Kicked by an operator.";
        t.kick(Component.text("\u00a7c" + reason));
        s.sendMessage("\u00a7aKicked " + t.getUsername() + ".");
    }

    private static void ban(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        if (a.length < 1) { deny(s, "Usage: /ban <player> [reason]"); return; }
        Player t = findPlayer(a[0]);
        String name = t == null ? a[0] : t.getUsername();
        UUID id = t == null ? null : t.getUuid();
        String reason = a.length > 1 ? join(a, 1) : "Banned by an operator.";
        if (name == null || name.isBlank()) { deny(s, "Usage: /ban <player> [reason]"); return; }
        ManagementState.ban(id, name, reason);
        if (t != null) t.kick(Component.text("\u00a7cYou are banned.\n\u00a77Reason: \u00a7f" + reason));
        s.sendMessage("\u00a7aBanned " + name + ".");
    }

    private static void pardon(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        if (a.length < 1) { deny(s, "Usage: /pardon <player>"); return; }
        Player t = findPlayer(a[0]);
        boolean removed = ManagementState.pardon(a[0], t == null ? null : t.getUuid());
        s.sendMessage(removed ? "\u00a7aPardoned " + a[0] + "." : "\u00a7e" + a[0] + " was not banned.");
    }

    private static void whitelist(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        if (a.length == 0 || a[0].equalsIgnoreCase("status")) {
            s.sendMessage("\u00a7eWhitelist is " + (ManagementState.whitelistEnabled() ? "\u00a7aon" : "\u00a7coff")
                    + "\u00a7e with " + ManagementState.whitelistNames().size() + " entries.");
            return;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "on" -> {
                ManagementState.setWhitelistEnabled(true);
                s.sendMessage("\u00a7aWhitelist enabled.");
            }
            case "off" -> {
                ManagementState.setWhitelistEnabled(false);
                s.sendMessage("\u00a7aWhitelist disabled.");
            }
            case "add" -> {
                if (a.length < 2) { deny(s, "Usage: /whitelist add <player>"); return; }
                ManagementState.whitelistAdd(a[1]);
                s.sendMessage("\u00a7aAdded " + a[1] + " to the whitelist.");
            }
            case "remove", "del" -> {
                if (a.length < 2) { deny(s, "Usage: /whitelist remove <player>"); return; }
                ManagementState.whitelistRemove(a[1]);
                s.sendMessage("\u00a7aRemoved " + a[1] + " from the whitelist.");
            }
            case "list" -> {
                Set<String> names = ManagementState.whitelistNames();
                s.sendMessage("\u00a7eWhitelisted (" + names.size() + "): \u00a7f"
                        + (names.isEmpty() ? "none" : String.join(", ", names)));
            }
            default -> deny(s, "Usage: /whitelist <on|off|add|remove|list>");
        }
    }

    // ------------------------------------------------------------------ /stop /save-all

    private static void stop(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        s.sendMessage("\u00a7cStopping the server...");
        try { Profiles.save(); } catch (Throwable ignored) { }
        try { ManagementState.save(); } catch (Throwable ignored) { }
        MinecraftServer.stopCleanly();
    }

    private static void saveAll(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        int saved = 0;
        for (Instance inst : MinecraftServer.getInstanceManager().getInstances()) {
            try {
                inst.saveInstance();
                saved++;
            } catch (Throwable ignored) { }
        }
        try { Profiles.save(); } catch (Throwable ignored) { }
        try { ManagementState.save(); } catch (Throwable ignored) { }
        s.sendMessage("\u00a7aSaved " + saved + " world(s) and all profiles.");
    }

    // ------------------------------------------------------------------ /plugins /modules

    /** Loaded modules by simple class name plus the core. */
    public static List<String> moduleNames() {
        List<String> out = new ArrayList<String>();
        out.add("Lattice core");
        try {
            for (LatticeModule m : ServiceLoader.load(LatticeModule.class))
                out.add(m.getClass().getSimpleName().replace("Module", ""));
        } catch (Throwable ignored) { }
        return out;
    }

    private static void plugins(CommandSender s, String[] a) {
        List<String> names = moduleNames();
        s.sendMessage("\u00a7eModules (" + names.size() + "): \u00a7f" + String.join("\u00a77, \u00a7f", names));
    }

    // ------------------------------------------------------------------ /help

    static List<String> helpLines(boolean admin) {
        List<String> out = new ArrayList<String>();
        out.add("\u00a76\u00a7m-----------------------------------------------------");
        out.add("\u00a7e\u00a7lLattice \u00a77- \u00a7eclick a command or type it");
        out.add("\u00a76Playing:");
        out.add(" \u00a7e/play <mode> \u00a78- \u00a77Join a game (e.g. bedwars_eight_one)");
        out.add(" \u00a7e/lobby \u00a78- \u00a77Return to the lobby (/l, /hub)");
        out.add(" \u00a7e/spectate <player> \u00a78- \u00a77Spectate a player");
        out.add(" \u00a7e/settings \u00a78- \u00a77Open the settings menu");
        out.add(" \u00a7e/list \u00a78- \u00a77Players online");
        out.add(" \u00a7e/tell <player> <message> \u00a78- \u00a77Private message (/msg)");
        if (admin) {
            out.add("\u00a76Server management (operator):");
            out.add(" \u00a7e/tps \u00a78- \u00a77TPS and tick time");
            out.add(" \u00a7e/op <player> \u00a7f/deop <player> \u00a78- \u00a77Operators");
            out.add(" \u00a7e/gamemode <mode> [player] \u00a78- \u00a77SURVIVAL, CREATIVE, ADVENTURE, SPECTATOR");
            out.add(" \u00a7e/tp [player] <target|x y z> \u00a78- \u00a77Teleport");
            out.add(" \u00a7e/give <player> <item> [amount] \u00a78- \u00a77Give items");
            out.add(" \u00a7e/kill <player> \u00a7f/time \u00a7f/weather \u00a7f/difficulty \u00a78- \u00a77World controls");
            out.add(" \u00a7e/gamerule <rule> [value] \u00a7f/seed \u00a7f/save-all");
            out.add(" \u00a7e/heal \u00a7f/feed \u00a7f/fly \u00a7f/speed \u00a7f/xp \u00a7f/spawnpoint \u00a78- \u00a77Player tools");
            out.add(" \u00a7e/say <message> \u00a78- \u00a77Broadcast");
            out.add(" \u00a7e/kick \u00a7f/ban \u00a7f/pardon \u00a7f/whitelist \u00a78- \u00a77Access control");
            out.add(" \u00a7e/worldspawn \u00a7f/setworldspawn \u00a7f/plugins \u00a7f/stop \u00a78- \u00a77Server");
        } else {
            out.add("\u00a76More:");
            out.add(" \u00a7e/heal \u00a7f/feed \u00a7f/fly \u00a7f/speed \u00a7f/spawnpoint \u00a78- \u00a77Player tools");
            out.add(" \u00a7e/plugins \u00a78- \u00a77Loaded modules");
        }
        out.add("\u00a76\u00a7m-----------------------------------------------------");
        return out;
    }

    private static void help(CommandSender s, String[] a) {
        boolean adminPage = a.length >= 1 && (a[0].equalsIgnoreCase("2") || a[0].equalsIgnoreCase("admin"));
        boolean showAdmin = adminPage && isOperator(s);
        for (String line : helpLines(showAdmin)) s.sendMessage(line);
        if (!showAdmin && isOperator(s)) s.sendMessage("\u00a7bUse /help 2 for server management commands.");
    }

    // ------------------------------------------------------------------ /seed

    private static void seed(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        Instance inst = targetInstance(s);
        if (inst == null) { deny(s, "No world to read a seed from."); return; }
        long seed = inst.getUuid().getMostSignificantBits() ^ inst.getUuid().getLeastSignificantBits();
        s.sendMessage("\u00a7eSeed: \u00a7f" + seed);
    }

    // ------------------------------------------------------------------ /xp

    private static int xpForNextLevel(int level) {
        if (level <= 15) return 2 * level + 7;
        if (level <= 30) return 5 * level - 38;
        return 9 * level - 158;
    }

    static void addExperience(Player p, int points) {
        int level = p.getLevel();
        float exp = p.getExp();
        int left = points;
        while (left > 0) {
            int need = Math.max(1, xpForNextLevel(level));
            int toNext = (int) Math.ceil((1f - Math.min(1f, Math.max(0f, exp))) * need - 1e-6);
            if (left >= toNext) {
                left -= toNext;
                level++;
                exp = 0f;
            } else {
                exp += left / (float) need;
                left = 0;
            }
        }
        while (left < 0) {
            int need = Math.max(1, xpForNextLevel(Math.max(0, level)));
            int down = (int) Math.ceil(Math.min(1f, Math.max(0f, exp)) * need - 1e-6);
            if (-left >= down && level > 0) {
                left += down;
                level--;
                exp = 0.999f;
            } else {
                exp = Math.max(0f, exp + left / (float) need);
                left = 0;
            }
        }
        p.setLevel(Math.max(0, level));
        p.setExp(Math.min(0.999999f, Math.max(0f, exp)));
    }

    private static void xp(CommandSender s, String[] a) {
        if (!requireOp(s)) return;
        if (a.length < 1) { deny(s, "Usage: /xp <amount>[L] [player]"); return; }
        String raw = a[0];
        boolean levels = raw.endsWith("L") || raw.endsWith("l");
        if (levels) raw = raw.substring(0, raw.length() - 1);
        int amount;
        try { amount = Integer.parseInt(raw); }
        catch (NumberFormatException e) { deny(s, "Usage: /xp <amount>[L] [player]"); return; }
        Player t = a.length >= 2 ? findPlayer(a[1]) : (s instanceof Player p ? p : null);
        if (t == null) {
            deny(s, a.length >= 2 ? "Unknown player " + a[1] : "Run this in game or give a player.");
            return;
        }
        if (levels) t.setLevel(Math.max(0, t.getLevel() + amount));
        else addExperience(t, amount);
        s.sendMessage("\u00a7aGave " + Math.abs(amount) + (levels ? " level(s)" : " experience point(s)")
                + " " + (amount < 0 ? "from " : "to ") + t.getUsername() + ".");
    }
}
