package net.h2020.minestom;

import net.h2020.api.H2020;
import net.h2020.api.core.AdminHooks;
import net.h2020.api.core.Messages;
import net.h2020.api.core.SidebarTemplate;
import net.h2020.api.core.Sidebars;
import net.h2020.api.game.BedwarsTools;
import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.CommandContext;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The {@code /h2020} admin and video command surface, ported from main's AdminCommand onto the Minestom server
 * pieces. Kept in the api module because it talks to both core and the shared API services (BedwarsTools,
 * AdminHooks, Messages, Sidebars).
 */
public final class AdminCommand extends Command {

    private static final Pattern DATE = Pattern.compile("\\d{2}/\\d{2}/\\d{2}");
    private static final String[] SUBS = {
            "statsprobe", "quickbuy", "lobbychoose", "lobbypick", "lobbyprobe", "forgespeed", "genspeed", "gens", "games",
            "create", "start", "addmode", "fill", "join", "bots", "watch", "end", "replay", "train", "reload",
            "date", "messages", "sidebar", "modes", "maplist", "teamchest", "testdeposit", "placecheck", "tower",
            "rank", "level", "setspawn", "npc", "ping", "pingselftest", "cheaters", "fillspeed", "background",
            "build", "help", "edit", "setlobby", "setpoi", "teamshift", "maptag", "tags", "arena", "spar",
            "mapimport", "mapimportdir", "slimeimport", "convert", "private", "joincode"
    };

    /** Top-level admin roots (main's AdminRoots) mapped to the subcommand they forward to. */
    private static final Map<String, String> ROOTS = new LinkedHashMap<String, String>();
    static {
        ROOTS.put("games", "games");
        ROOTS.put("replay", "replay");
        ROOTS.put("train", "train");
        ROOTS.put("bots", "bots");
        ROOTS.put("watch", "watch");
        ROOTS.put("lreload", "reload");
        ROOTS.put("date", "date");
        ROOTS.put("messages", "messages");
        ROOTS.put("sidebar", "sidebar");
        ROOTS.put("modes", "modes");
        ROOTS.put("ping", "ping");
        ROOTS.put("maptags", "tags");
        ROOTS.put("maptag", "maptag");
        ROOTS.put("edit", "edit");
        ROOTS.put("gens", "gens");
        ROOTS.put("setpoi", "setpoi");
        ROOTS.put("setspawn", "setspawn");
        ROOTS.put("npc", "npc");
        ROOTS.put("arena", "arena");
        ROOTS.put("lbuild", "build");
        ROOTS.put("join", "join");
        ROOTS.put("start", "start");
        ROOTS.put("end", "end");
        ROOTS.put("fill", "fill");
        ROOTS.put("rank", "rank");
        ROOTS.put("level", "level");
        ROOTS.put("cheaters", "cheaters");
        ROOTS.put("fillspeed", "fillspeed");
        ROOTS.put("background", "background");
        ROOTS.put("teamchest", "teamchest");
        ROOTS.put("private", "private");
        ROOTS.put("joincode", "joincode");
    }

    private static LatticeContext ctx;
    private static AdminCommand instance;

    private AdminCommand(LatticeContext context) {
        super("h2020");
        setDefaultExecutor(this::onCommand);
    }

    public static void install(LatticeContext context) {
        if (context == null || instance != null) return;
        ctx = context;
        instance = new AdminCommand(context);
        MinecraftServer.getCommandManager().register(instance);
        registerRoots();
    }

    private static void registerRoots() {
        for (Map.Entry<String, String> e : ROOTS.entrySet()) {
            String root = e.getKey(), sub = e.getValue();
            if (MinecraftServer.getCommandManager().commandExists(root)) continue;
            Command c = new Command(root);
            c.setDefaultExecutor((sender, context) -> {
                String[] rest = parseRootArgs(context.getInput(), root);
                handle(sender, prepend(sub, rest));
            });
            try { MinecraftServer.getCommandManager().register(c); } catch (Throwable ignored) { }
        }
        if (!MinecraftServer.getCommandManager().commandExists("lat")) {
            Command lat = new Command("lat");
            lat.setDefaultExecutor((sender, context) -> handle(sender, parseRootArgs(context.getInput(), "lat")));
            try { MinecraftServer.getCommandManager().register(lat); } catch (Throwable ignored) { }
        }
    }

    private static String[] parseRootArgs(String input, String root) {
        String raw = input == null ? "" : input.trim();
        if (raw.startsWith("/")) raw = raw.substring(1);
        if (raw.isEmpty()) return new String[0];
        String[] all = raw.split("\\s+");
        if (all.length > 0 && all[0].equalsIgnoreCase(root)) return Arrays.copyOfRange(all, 1, all.length);
        return all;
    }

    private static String[] prepend(String sub, String[] rest) {
        String[] all = new String[rest.length + 1];
        all[0] = sub;
        System.arraycopy(rest, 0, all, 1, rest.length);
        return all;
    }

    /** Dispatch the admin tree from another root (/lattice fallback, /lat). False when the subcommand is unknown. */
    public static boolean dispatch(CommandSender sender, String[] args) {
        if (args == null || args.length == 0) return false;
        String sub = args[0].toLowerCase(Locale.ROOT);
        for (String known : SUBS) if (known.equals(sub)) { handle(sender, args); return true; }
        return false;
    }

    /** Run the admin tree with these arguments (/lat, /lattice fallback). */
    public static void run(CommandSender sender, String[] args) { handle(sender, args); }

    /** The top-level admin roots this command registers. */
    public static List<String> roots() {
        List<String> out = new ArrayList<String>(ROOTS.keySet());
        out.add("lat");
        return out;
    }

    private void onCommand(CommandSender sender, CommandContext context) {
        handle(sender, parseArgs(context.getInput()));
    }

    private static String[] parseArgs(String input) {
        String raw = input == null ? "" : input.trim();
        if (raw.startsWith("/")) raw = raw.substring(1);
        if (raw.isEmpty()) return new String[0];
        String[] all = raw.split("\\s+");
        if (all.length == 0) return all;
        if (all[0].equalsIgnoreCase("h2020")) return Arrays.copyOfRange(all, 1, all.length);
        return all;
    }

    private static void handle(CommandSender s, String[] a) {
        if (!ManagementCommands.isOperator(s)) {
            s.sendMessage("\u00a7cYou do not have permission to use this command.");
            return;
        }
        if (a.length == 0 || a[0].equalsIgnoreCase("help")) { help(s); return; }
        String sub = a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "games": games(s); return;
            case "create": create(s, a); return;
            case "addmode": addMode(s, a); return;
            case "start": start(s, a); return;
            case "end": end(s, a); return;
            case "watch": watch(s, a); return;
            case "join": join(s, a); return;
            case "bots": hook(s, a, "h2020.bots", "Bots module not loaded."); return;
            case "fill": hook(s, a, "h2020.fill", "Bots module not loaded."); return;
            case "replay": hook(s, a, "replay", "Replay module not loaded."); return;
            case "train": hook(s, a, "train", "Replay module not loaded."); return;
            case "teamchest": bedwarsTools(s, bt -> bt.teamChest(s, s instanceof Player p ? p : null)); return;
            case "gens": bedwarsTools(s, bt -> bt.generators(s, s instanceof Player p ? p : null)); return;
            case "testdeposit": testDeposit(s, a); return;
            case "placecheck": placeCheck(s, a); return;
            case "tower": tower(s, a); return;
            case "reload": reload(s); return;
            case "date": date(s, a); return;
            case "messages": messages(s, a); return;
            case "sidebar": sidebar(s, a); return;
            case "modes": MapAdmin.modes(s); return;
            case "maplist": MapAdmin.maplist(s, slice(a, 1), ctx.catalog()); return;
            case "edit": MapAdmin.edit(s, slice(a, 1), ctx.catalog(), MapEditService.instance()); return;
            case "setlobby": MapAdmin.setlobby(s, slice(a, 1)); return;
            case "setpoi": MapAdmin.setpoi(s, slice(a, 1), ctx.catalog()); return;
            case "teamshift": MapAdmin.teamshift(s, slice(a, 1), ctx.catalog(), MapEditService.instance()); return;
            case "maptag": MapAdmin.maptag(s, slice(a, 1), ctx.catalog()); return;
            case "tags": MapAdmin.tags(s, ctx.catalog()); return;
            case "arena": PvpArena.command(s, slice(a, 1)); return;
            case "spar": CoreApiModule.spar(s, slice(a, 1)); return;
            case "genspeed": genspeed(s, a); return;
            case "forgespeed": forgespeed(s, a); return;
            case "statsprobe": statsProbe(s, a); return;
            case "quickbuy": quickBuy(s, a); return;
            case "lobbychoose": lobbyChoose(s, a); return;
            case "lobbypick": lobbyPick(s, a); return;
            case "lobbyprobe": lobbyProbe(s); return;
            case "rank": rank(s, a); return;
            case "level": level(s, a); return;
            case "setspawn": setSpawn(s, a); return;
            case "ping": ping(s, a); return;
            case "pingselftest": pingSelfTest(s); return;
            case "cheaters": cheaters(s, a); return;
            case "fillspeed": fillSpeed(s, a); return;
            case "background": background(s, a); return;
            case "npc": s.sendMessage("\u00a7c/h2020 npc placement is not ported on Minestom (no hub NPC manager)."); return;
            case "build": s.sendMessage("\u00a7c/h2020 build is not ported on Minestom."); return;
            case "private":
            case "joincode":
                s.sendMessage("\u00a7cPrivate games are not ported on Minestom (no queue filler / private codes).");
                return;
            case "mapimport":
                MapImport.command(s, slice(a, 1), ctx.catalog(),
                        java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds")));
                return;
            case "mapimportdir":
            case "slimeimport":
            case "convert":
                s.sendMessage("\u00a7c/h2020 " + sub + " is not ported on Minestom; /lattice import brings in one world.");
                return;
            case "islandcolors":
            case "genspeedmap":
            case "waitingbox":
            case "blockat":
            case "slimeprobe":
            case "npcprobe":
            case "menuprobe":
            case "settingsprobe":
            case "fastboard":
            case "playagainprobe":
            case "forgespeedprobe":
                s.sendMessage("\u00a7c/h2020 " + sub + " is a Bukkit map/editor probe and is not ported on Minestom.");
                return;
            default:
                s.sendMessage("\u00a7cUnknown subcommand " + sub + ".");
                help(s);
        }
    }

    private static void hook(CommandSender s, String[] a, String name, String missing) {
        AdminHooks.Hook h = AdminHooks.get(name);
        if (h == null) { s.sendMessage("\u00a7c" + missing); return; }
        h.run(s, a);
    }

    /** Everything after the subcommand token, for forwarding to the shared core/api handlers. */
    private static String[] slice(String[] a, int from) {
        if (a == null || from >= a.length) return new String[0];
        return Arrays.copyOfRange(a, from, a.length);
    }

    private static void bedwarsTools(CommandSender s, java.util.function.Consumer<BedwarsTools> action) {
        BedwarsTools bt = H2020.find(BedwarsTools.class);
        if (bt == null) { s.sendMessage("\u00a7cThe Bed Wars module is not loaded."); return; }
        action.accept(bt);
    }

    // ------------------------------------------------------------------ games

    private static void games(CommandSender s) {
        java.util.Collection<Object> all = ctx.games().all();
        if (all.isEmpty()) { s.sendMessage("\u00a77No running games."); return; }
        for (Object g : all) {
            if (!(g instanceof LatticeGame lg)) continue;
            boolean bot = false;
            s.sendMessage("\u00a7e" + lg.gameId() + "\u00a77 " + lg.family().toLowerCase(Locale.ROOT)
                    + " \u00a7f" + lg.gameMap() + "\u00a77 [" + lg.gameState() + "] \u00a7a"
                    + lg.gamePlayerCount());
        }
    }

    private static void create(CommandSender s, String[] a) {
        if (a.length < 2) { s.sendMessage("\u00a7c/h2020 create <mode> [map]"); return; }
        GameModes.Mode mode = GameModes.byId(a[1]);
        if (mode == null) { s.sendMessage("\u00a7cUnknown mode " + a[1] + "."); return; }
        MapInfo map = null;
        if (a.length >= 3) {
            String spec = join(a, 2);
            map = ctx.catalog().resolve(spec);
            if (map == null) {
                for (MapInfo m : ctx.catalog().arenas(mode.family()))
                    if (m.name().equalsIgnoreCase(spec)) { map = m; break; }
            }
            if (map == null) { s.sendMessage("\u00a7cUnknown map " + spec + "."); return; }
            if (!map.family().equalsIgnoreCase(mode.family())) {
                s.sendMessage("\u00a7c" + map.name() + " is a " + map.family() + " map, not " + mode.family() + ".");
                return;
            }
            if (map.isLobby()) { s.sendMessage("\u00a7c" + map.name() + " is a lobby map."); return; }
            if (!mode.family().equalsIgnoreCase("PRACTICE") && !map.teams().isEmpty()
                    && !map.teams().contains(mode.teams())) {
                s.sendMessage("\u00a7c" + map.name() + " is not a " + mode.id() + " map (teams "
                        + map.teams() + ", needs " + mode.teams() + ").");
                return;
            }
        } else if (!mode.family().equalsIgnoreCase("PRACTICE")) {
            List<MapInfo> fitting = new ArrayList<MapInfo>();
            for (MapInfo m : ctx.catalog().arenas(mode.family())) {
                if (m.isLobby()) continue;
                if (m.teams().isEmpty() || m.teams().contains(mode.teams())) fitting.add(m);
            }
            if (fitting.isEmpty()) {
                for (MapInfo m : ctx.catalog().arenas(mode.family())) if (!m.isLobby()) fitting.add(m);
            }
            if (fitting.isEmpty()) { s.sendMessage("\u00a7cNo " + mode.family().toLowerCase(Locale.ROOT) + " map for " + mode.id() + "."); return; }
            map = fitting.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(fitting.size()));
        }
        Object game = GameStart.create(ctx.games(), map, mode);
        if (game == null) { s.sendMessage("\u00a7cCould not create a " + mode.id() + " game (provider/maps missing?)."); return; }
        LatticeGame lg = game instanceof LatticeGame g ? g : null;
        s.sendMessage("\u00a7aCreated " + (lg == null ? "?" : lg.gameId()) + " (" + mode.id() + " on "
                + (map == null ? lg == null ? "?" : lg.gameMap() : map.name()) + ")");
    }

    private static void addMode(CommandSender s, String[] a) {
        if (a.length < 5) { s.sendMessage("\u00a7c/h2020 addmode <id> <family> <teams> <teamSize>"); return; }
        String fam = a[2].toUpperCase(Locale.ROOT);
        if (!fam.equals("BEDWARS") && !fam.equals("SKYWARS") && !fam.equals("DUELS") && !fam.equals("PRACTICE")) {
            s.sendMessage("\u00a7cUnknown family " + a[2] + "."); return;
        }
        int teams = parseInt(a[3], 1), size = parseInt(a[4], 1);
        String id = a[1].toLowerCase(Locale.ROOT);
        GameModes.register(new GameModes.Mode(fam, id, id, Math.max(1, size), Math.max(1, teams)));
        s.sendMessage("\u00a7aRegistered mode " + id + " in " + fam + " (" + teams + "x" + size + ")");
    }

    private static LatticeGame gameById(String id) {
        Object g = ctx.games().byId(id);
        if (g == null) {
            for (Object o : ctx.games().all())
                if (o instanceof LatticeGame lg && lg.gameId().equalsIgnoreCase(id)) return lg;
            return null;
        }
        return g instanceof LatticeGame lg ? lg : null;
    }

    private static void start(CommandSender s, String[] a) {
        if (a.length < 2) { s.sendMessage("\u00a7c/h2020 start <gameId>"); return; }
        LatticeGame game = gameById(a[1]);
        if (game == null) { s.sendMessage("\u00a7cNo game " + a[1] + "."); return; }
        String st = game.gameState();
        if (st.equalsIgnoreCase("PLAYING") || st.equalsIgnoreCase("ENDING")) {
            s.sendMessage("\u00a7c" + game.gameId() + " already started."); return;
        }
        game.forceStart();
        s.sendMessage("\u00a7aStarted " + game.gameId() + " (" + game.gameState() + ").");
    }

    private static void end(CommandSender s, String[] a) {
        if (a.length < 2) { s.sendMessage("\u00a7c/h2020 end <gameId>"); return; }
        LatticeGame game = gameById(a[1]);
        if (game == null) { s.sendMessage("\u00a7cNo game " + a[1] + "."); return; }
        game.shutdown();
        ctx.games().remove(game);
        s.sendMessage("\u00a7aEnded " + a[1] + ".");
    }

    private static void watch(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) { s.sendMessage("\u00a7cRun this in game."); return; }
        if (a.length < 2) { s.sendMessage("\u00a7c/h2020 watch <gameId>"); return; }
        LatticeGame game = gameById(a[1]);
        if (game == null || game.instance() == null) { s.sendMessage("\u00a7cNo game " + a[1] + "."); return; }
        Object cur = ctx.games().gameAt(p.getInstance());
        if (cur instanceof LatticeGame lg && lg != game) lg.leave(p.getUuid());
        Lobby.hideSidebar(p);
        p.getInventory().clear();
        p.setGameMode(GameMode.SPECTATOR);
        Pos spawn = game.spectatorSpawn();
        p.setInstance(game.instance(), spawn == null ? new Pos(0, 64, 0) : spawn);
        s.sendMessage("\u00a7aYou are now spectating " + game.gameId() + " (" + game.gameMap() + ").");
    }

    private static void join(CommandSender s, String[] a) {
        if (a.length < 3) { s.sendMessage("\u00a7c/h2020 join <player> <mode>"); return; }
        Player target = findPlayer(a[1]);
        GameModes.Mode mode = GameModes.byId(a[2]);
        if (target == null || mode == null) {
            s.sendMessage("\u00a7cUnknown player or type."); return;
        }
        Lobby.enterGame(target);
        s.sendMessage("\u00a7a" + GameStart.byMode(ctx.games(), ctx.catalog(), target, mode));
    }

    // ------------------------------------------------------------------ bedwars tools

    private static void testDeposit(CommandSender s, String[] a) {
        if (a.length < 2) { s.sendMessage("\u00a7c/h2020 testdeposit <player> [team|ender]"); return; }
        Player target = findPlayer(a[1]);
        if (target == null) { s.sendMessage("\u00a7cNo player " + a[1] + "."); return; }
        bedwarsTools(s, bt -> bt.testDeposit(s, target, a.length >= 3 && a[2].equalsIgnoreCase("ender")));
    }

    private static void placeCheck(CommandSender s, String[] a) {
        if (a.length < 4) { s.sendMessage("\u00a7c/h2020 placecheck <x> <y> <z>"); return; }
        int x = parseInt(a[1], 0), y = parseInt(a[2], 64), z = parseInt(a[3], 0);
        Block block;
        net.minestom.server.instance.Instance inst = s instanceof Player p ? p.getInstance()
                : (Lobby.instance() == null ? null : Lobby.instance());
        if (inst != null) block = inst.getBlock(x, y, z);
        else block = Block.STONE;
        BlockVec pos = new BlockVec(x, y, z);
        bedwarsTools(s, bt -> bt.placeCheck(s, block, pos));
    }

    private static void tower(CommandSender s, String[] a) {
        if (a.length < 4) { s.sendMessage("\u00a7c/h2020 tower <x> <y> <z>"); return; }
        Pos at = new Pos(parseInt(a[1], 0), parseInt(a[2], 64), parseInt(a[3], 0));
        bedwarsTools(s, bt -> bt.tower(s, at));
        s.sendMessage("\u00a7aPop-up tower under construction at " + at.blockX() + "," + at.blockY() + ","
                + at.blockZ());
    }

    // ------------------------------------------------------------------ config / messages / date

    /** Reload every YAML config file and re-apply the settings to the running server. */
    public static void reloadConfig(CommandSender s) {
        LatticeConfig.reload();
        LobbySidebar.applyConfig();
        bedwarsTools(s, BedwarsTools::reload);
        s.sendMessage("\u00a7aHypixel2020 core config reloaded. Reloaded " + Messages.defaults().size()
                + " message keys, " + Sidebars.names().size() + " sidebars and "
                + LatticeConfig.get().boards.size() + " sidebar boards from " + LatticeConfig.configFile() + ".");
    }

    private static void reload(CommandSender s) {
        reloadConfig(s);
    }

    private static void date(CommandSender s, String[] a) {
        if (a.length < 2) {
            s.sendMessage("\u00a7aScoreboard date: " + currentDateText());
            return;
        }
        String raw = a[1];
        if (raw.equalsIgnoreCase("2020")) raw = "07/14/20";
        if (raw.equalsIgnoreCase("today")) raw = "today";
        else if (!DATE.matcher(raw).matches()) {
            s.sendMessage("\u00a7cFormat: MM/dd/yy (e.g. 07/14/20), 'today' or '2020'"); return;
        }
        setConfigPath(new String[]{"core", "date"}, raw);
        LatticeConfig.reload();
        String shown = raw.equalsIgnoreCase("today")
                ? new SimpleDateFormat("MM/dd/yy").format(new Date()) : raw;
        LobbySidebar.setDateText(shown);
        bedwarsTools(s, BedwarsTools::reload);
        s.sendMessage("\u00a7aScoreboard date set to " + shown + (raw.equals("today") ? " (today)" : "")
                + ". New games use it; the lobby updates now.");
    }

    private static String currentDateText() {
        Object raw = configPath("core", "date");
        if (raw != null && !String.valueOf(raw).isBlank() && !String.valueOf(raw).equalsIgnoreCase("today"))
            return String.valueOf(raw);
        return new SimpleDateFormat("MM/dd/yy").format(new Date());
    }

    private static void messages(CommandSender s, String[] a) {
        if (a.length < 2) {
            s.sendMessage("\u00a7amessages: " + Messages.defaults().size() + " keys, edit " + Messages.path());
            s.sendMessage("\u00a7a  /h2020 messages <key> to print one, /h2020 messages list to dump them");
            return;
        }
        if (a[1].equalsIgnoreCase("list")) {
            for (Map.Entry<String, String> e : Messages.defaults().entrySet())
                s.sendMessage("\u00a77" + e.getKey() + " \u00a78= \u00a7f" + e.getValue());
            return;
        }
        if (!Messages.has(a[1])) { s.sendMessage("\u00a7cNo such message key: " + a[1]); return; }
        s.sendMessage("\u00a7a" + a[1] + " = \u00a7r" + Messages.get(a[1]));
    }

    private static void sidebar(CommandSender s, String[] a) {
        String action = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "list";
        if (action.equals("list")) {
            s.sendMessage("\u00aaboards: " + String.join(", ", Sidebars.names())
                    + " (PlaceholderAPI: no)");
            return;
        }
        if (action.equals("reload")) {
            try {
                LatticeConfig.reload();
                Sidebars.reload();
                s.sendMessage("\u00a7asidebar.yml reloaded (" + Sidebars.names().size() + " boards)");
            } catch (Throwable t) {
                s.sendMessage("\u00a7csidebar.yml reload failed: " + t.getMessage());
            }
            return;
        }
        if (action.equals("preview")) {
            if (a.length < 3) { s.sendMessage("\u00a7c/h2020 sidebar preview <board> [player]"); return; }
            String boardName = a[2].toLowerCase(Locale.ROOT);
            LatticeConfig.Board board = LatticeConfig.get().board(boardName);
            if (board == null) {
                SidebarTemplate t = Sidebars.get(boardName);
                if (t == null) {
                    s.sendMessage("\u00a7cNo enabled board '" + a[2] + "'. Boards: " + String.join(", ", Sidebars.names()));
                    return;
                }
                Map<String, String> vars = new LinkedHashMap<String, String>();
                Profiles.Profile pr = previewProfile(s, a);
                String fam = familyOfBoard(boardName);
                if (fam != null && pr != null) vars = LobbySidebar.varsFor(pr, fam);
                s.sendMessage("\u00a7a" + t.name + ": \u00a7r" + t.renderTitle(vars));
                List<String> lines = t.render(vars, null, null);
                for (int i = 0; i < lines.size(); i++)
                    s.sendMessage("\u00a77" + (i + 1) + ": \u00a7r" + lines.get(i));
                return;
            }
            if (!board.enabled) {
                s.sendMessage("\u00a7cBoard '" + a[2] + "' is disabled.");
                return;
            }
            Map<String, String> vars = new LinkedHashMap<String, String>();
            Profiles.Profile pr = previewProfile(s, a);
            String fam = familyOfBoard(boardName);
            if (fam != null && pr != null) vars = LobbySidebar.varsFor(pr, fam);
            if (fam != null && fam.equals(Lobby.MAIN) && pr != null) {
                vars.put("players", HypixelFormat.commas(PlayerCounts.network()));
            }
            s.sendMessage("\u00a7a" + board.name + ": \u00a7r" + board.renderTitle(vars));
            List<String> lines = board.render(vars, fam == null ? null : LobbySidebar.flagsFor(fam), null);
            for (int i = 0; i < lines.size(); i++)
                s.sendMessage("\u00a77" + (i + 1) + ": \u00a7r" + lines.get(i));
            return;
        }
        s.sendMessage("\u00a7c/h2020 sidebar [list] | reload | preview <board> [player]");
    }

    private static Profiles.Profile previewProfile(CommandSender s, String[] a) {
        if (a.length > 3) {
            Player p = findPlayer(a[3]);
            if (p != null) return Profiles.get(p);
        }
        if (s instanceof Player p) return Profiles.get(p);
        return new Profiles.Profile(new java.util.UUID(0, 0), "");
    }

    private static String familyOfBoard(String board) {
        if (board == null) return null;
        if (board.equals("main")) return Lobby.MAIN;
        if (board.startsWith("bedwars")) return Lobby.BEDWARS;
        if (board.startsWith("skywars")) return Lobby.SKYWARS;
        if (board.startsWith("duels")) return Lobby.DUELS;
        return null;
    }

    private static void modes(CommandSender s) {
        for (String fam : new String[]{"BEDWARS", "SKYWARS", "DUELS", "PRACTICE"}) {
            StringBuilder line = new StringBuilder();
            for (GameModes.Mode m : GameModes.of(fam))
                line.append("  ").append(m.id()).append(" (").append(m.teams()).append("x").append(m.teamSize()).append(")");
            s.sendMessage("\u00a7a" + fam + ":" + (line.length() == 0 ? "  none" : line.toString()));
        }
    }

    private static void maplist(CommandSender s, String[] a) {
        if (a.length < 2) { s.sendMessage("\u00a7c/h2020 maplist <mode-id>"); return; }
        GameModes.Mode gm = GameModes.byId(a[1]);
        if (gm == null) { s.sendMessage("\u00a7cUnknown mode " + a[1]); return; }
        List<String> names = new ArrayList<String>();
        int lobbies = 0;
        for (MapInfo t : ctx.catalog().arenas(gm.family())) {
            if (t.isLobby()) { lobbies++; continue; }
            if (!t.teams().isEmpty() && !t.teams().contains(gm.teams())) continue;
            names.add(t.name());
        }
        s.sendMessage("\u00a7amaplist " + gm.id() + ": " + names.size() + " maps (selector view)");
        if (lobbies > 0) s.sendMessage("\u00a7a  lobbies excluded by the filter: " + lobbies);
    }

    private static void genspeed(CommandSender s, String[] a) {
        String family = "BEDWARS";
        if (a.length > 1) {
            String f = family(a[1]);
            if (f != null) family = f;
        }
        int fast = 0, medium = 0, slow = 0, unset = 0, total = 0;
        for (MapInfo m : ctx.catalog().arenas(family)) {
            total++;
            GeneratorSpeed sp = GeneratorSpeed.parse(m.generatorSpeed());
            if (sp == null) unset++;
            else switch (sp) { case FAST -> fast++; case MEDIUM -> medium++; case SLOW -> slow++; }
        }
        s.sendMessage("\u00aagenerator speed (" + family + "): fast=" + fast + " medium=" + medium + " slow="
                + slow + " unset=" + unset + " | " + total + " maps, ticks/iron: fast=20 medium=30 slow=40");
    }

    private static void forgespeed(CommandSender s, String[] a) {
        if (a.length < 2) { s.sendMessage("\u00a7c/h2020 forgespeed <gameId>"); return; }
        LatticeGame g = gameById(a[1]);
        if (g == null) { s.sendMessage("\u00a7cNo game " + a[1]); return; }
        s.sendMessage("\u00a7a" + g.gameId() + " " + g.report());
    }

    private static void statsProbe(CommandSender s, String[] a) {
        if (a.length < 2) { s.sendMessage("\u00a7c/h2020 statsprobe <player>"); return; }
        Player p = findPlayer(a[1]);
        if (p == null) { s.sendMessage("\u00a7cNo player " + a[1]); return; }
        Profiles.Profile d = Profiles.get(p);
        s.sendMessage("\u00a7astats " + p.getUsername() + ": star=" + d.bwStar + " exp=" + d.bwExp
                + " coins=" + d.bwCoins + " kills=" + d.bwKills + " finals=" + d.bwFinalKills
                + " wins=" + d.bwWins + " beds=" + d.bwBedsBroken + " loot=" + d.bwLootChests);
        s.sendMessage("\u00a7a  skywars: level=" + d.swLevel + " coins=" + d.swCoins + " souls=" + d.swSouls
                + " tokens=" + d.swTokens + " kills=" + d.swKills + " wins=" + d.swWins);
    }

    private static void quickBuy(CommandSender s, String[] a) {
        if (a.length < 2) { s.sendMessage("\u00a7c/h2020 quickbuy <player> [name]"); return; }
        Player p = findPlayer(a[1]);
        if (p == null) { s.sendMessage("\u00a7cNo player " + a[1]); return; }
        BedwarsTools bt = H2020.find(BedwarsTools.class);
        if (bt == null) { s.sendMessage("\u00a7cbedwars module not loaded"); return; }
        String name = a.length > 2 ? a[2] : "default";
        List<String> before = bt.quickBuyLayout(p);
        List<String> got = bt.namedQuickBuyLayout(name);
        if (got == null) {
            s.sendMessage("\u00a7cno layout for '" + name + "' (a username needs an API key; 'default' always works)");
            return;
        }
        String problem = bt.setQuickBuyLayout(p, got);
        if (problem != null) { s.sendMessage("\u00a7capply failed: " + problem); return; }
        List<String> after = bt.quickBuyLayout(p);
        int used = 0;
        for (String i : after) if (i != null) used++;
        s.sendMessage("\u00a7aquickbuy " + p.getUsername() + " from '" + name + "': " + used + " items");
        s.sendMessage("\u00a7a  before: " + before);
        s.sendMessage("\u00a7a  after : " + after);
    }

    private static void lobbyChoose(CommandSender s, String[] a) {
        if (a.length < 4) { s.sendMessage("\u00a7c/h2020 lobbychoose <player> <family> <world|default>"); return; }
        Player p = findPlayer(a[1]);
        if (p == null) { s.sendMessage("\u00a7cNo player " + a[1]); return; }
        String fam = a[2].toUpperCase(Locale.ROOT);
        if (!fam.equals("BEDWARS") && !fam.equals("SKYWARS") && !fam.equals("DUELS")) {
            s.sendMessage("\u00a7cUnknown family " + a[2]); return;
        }
        String world = join(a, 3);
        if (world.equalsIgnoreCase("default")) world = null;
        Profiles.setLobbyChoice(p, fam, world);
        s.sendMessage("\u00a7astored " + fam + " pick = " + (world == null ? "default" : world));
    }

    private static void lobbyPick(CommandSender s, String[] a) {
        StringBuilder sb = new StringBuilder("lobby picker: ");
        for (String fam : new String[]{"BEDWARS", "SKYWARS", "DUELS"}) {
            List<String> choices = ctx.catalog().lobbyChoices(fam);
            sb.append(fam).append("{default=").append(Lobby.spawnKey(fam))
              .append(" choices=").append(choices.size()).append("}");
            if (!choices.isEmpty()) {
                sb.append(" [").append(choices.get(0));
                if (choices.size() > 1) sb.append(" .. ").append(choices.get(choices.size() - 1));
                sb.append("]");
            }
            sb.append("  ");
        }
        s.sendMessage("\u00a7a" + sb);
        if (a.length > 1) {
            Player lp = findPlayer(a[1]);
            if (lp == null) { s.sendMessage("\u00a7cno player " + a[1]); return; }
            for (String fam : new String[]{"BEDWARS", "SKYWARS", "DUELS"}) {
                String picked = Profiles.lobbyChoice(lp, fam);
                String resolves = Lobby.probeResolvedName(lp, fam);
                String waitable = picked == null || picked.isEmpty() ? "-"
                        : String.valueOf(Lobby.choiceMaterialisable(fam, picked));
                s.sendMessage("\u00a7a  " + fam + " picked=" + picked + " resolves=" + resolves
                        + " waitable=" + waitable);
            }
        }
    }

    private static void lobbyProbe(CommandSender s) {
        Pos spawn = Lobby.spawn();
        s.sendMessage("\u00a7alobby instance=" + (Lobby.instance() == null ? "none" : "loaded")
                + " spawn=" + (spawn == null ? "none"
                : spawn.blockX() + "," + spawn.blockY() + "," + spawn.blockZ())
                + " online=" + allOnline().size());
    }

    private static void rank(CommandSender s, String[] a) {
        if (a.length < 3) { s.sendMessage("\u00a7c/h2020 rank <player> <rank> [color]"); return; }
        Player p = findPlayer(a[1]);
        Rank rank = Rank.parse(a[2]);
        if (p == null || rank == null) {
            s.sendMessage("\u00a7cUnknown player or rank. Ranks: NONE, VIP, VIP_PLUS, MVP, MVP_PLUS, MVP_PLUS_PLUS, YOUTUBE, ADMIN");
            return;
        }
        Profiles.setRank(p, rank, a.length >= 4 ? a[3] : null);
        s.sendMessage("\u00a7aSet " + p.getUsername() + " to " + Profiles.get(p).displayName(p.getUsername()));
    }

    private static void level(CommandSender s, String[] a) {
        if (a.length < 3) { s.sendMessage("\u00a7c/h2020 level <player> <level>"); return; }
        Player p = findPlayer(a[1]);
        int lvl = parseInt(a[2], -1);
        if (p == null || lvl < 1) { s.sendMessage("\u00a7cUnknown player or bad level."); return; }
        Profiles.setNetworkLevel(p, lvl);
        s.sendMessage("\u00a7aSet " + p.getUsername() + "'s network level to " + lvl + ".");
    }

    private static void setSpawn(CommandSender s, String[] a) {
        Pos pos;
        String family = null;
        if (s instanceof Player p && a.length == 1) {
            pos = p.getPosition();
            family = Lobby.familyOf(p);
        } else if (a.length >= 4) {
            pos = new Pos(parseDouble(a[1], 0), parseDouble(a[2], 64), parseDouble(a[3], 0),
                    a.length > 4 ? (float) parseDouble(a[4], 0) : 0f, 0f);
            if (a.length > 5) family = Lobby.familyForWorldName(a[5]);
            else if (s instanceof Player p) family = Lobby.familyOf(p);
        } else {
            s.sendMessage("\u00a7c/h2020 setspawn <x> <y> <z> [yaw] [world] (or run it in-game)");
            return;
        }
        if (a.length > 5 && family == null) {
            s.sendMessage("\u00a7cno lobby world " + a[5]);
            return;
        }
        if (family == null) family = Lobby.MAIN;
        boolean saved = Lobby.persistSpawn(family, pos);
        s.sendMessage("\u00a7aLobby spawn set to " + pos.blockX() + "," + pos.blockY() + "," + pos.blockZ()
                + " (" + pos.x() + "," + pos.y() + "," + pos.z() + ")"
                + (saved ? " \u00a77saved to core.lobby-spawns." + Lobby.spawnKey(family)
                : " \u00a7c(config write failed; live only)"));
    }

    // ------------------------------------------------------------------ ping / config knobs

    private static void ping(CommandSender s, String[] a) {
        if (a.length < 2 || a[1].equalsIgnoreCase("status")) {
            s.sendMessage(PingSimulator.enabled()
                    ? "\u00a7asimulated ping is enabled (config core.simulated-ping)"
                    : "\u00a7csimulated ping is disabled (config core.simulated-ping)");
            return;
        }
        if (a[1].equalsIgnoreCase("enable") || a[1].equalsIgnoreCase("disable")) {
            boolean on = a[1].equalsIgnoreCase("enable");
            PingSimulator.setEnabled(on);
            s.sendMessage(on ? "\u00a7aSimulated ping is enabled." : "\u00a7cSimulated ping is disabled.");
            return;
        }
        if (a[1].equalsIgnoreCase("off")) {
            if (!(s instanceof Player p)) { s.sendMessage("\u00a7cA player must run /h2020 ping off."); return; }
            PingSimulator.clear(p.getUuid());
            Profiles.Profile pr = Profiles.get(p);
            pr.simulatedPing = 0;
            pr.simulatedJitter = 0;
            Profiles.save();
            s.sendMessage("\u00a7aSimulated ping cleared for " + p.getUsername() + ".");
            return;
        }
        if (!PingSimulator.enabled()) {
            s.sendMessage("\u00a7cSimulated ping is disabled."); return;
        }
        Player t = findPlayer(a[1]);
        if (t == null) { s.sendMessage("\u00a7cUnknown player " + a[1]); return; }
        if (a.length >= 3) {
            int ms = parseInt(a[2], -1);
            if (ms < 0) { s.sendMessage("\u00a7c/h2020 ping <player> [ms] [jitter] (ms 0-1000, jitter 0-500)"); return; }
            int jitter = PingSimulator.jitter(t.getUuid());
            if (a.length >= 4) {
                jitter = parseInt(a[3], -1);
                if (jitter < 0) { s.sendMessage("\u00a7c/h2020 ping <player> [ms] [jitter] (ms 0-1000, jitter 0-500)"); return; }
            }
            PingSimulator.set(t, ms, jitter);
        }
        s.sendMessage("\u00a7aping " + t.getUsername() + ": " + PingSimulator.delay(t.getUuid()) + " ms +/- "
                + PingSimulator.jitter(t.getUuid()) + " ms");
    }

    private static void pingSelfTest(CommandSender s) {
        boolean ok = PingSimulator.packetDelay(200, 0) == 100
                && PingSimulator.packetDelay(0, 0) == 0
                && PingSimulator.clamp(5000) == PingSimulator.MAX_PING
                && PingSimulator.clampJitter(5000) == PingSimulator.MAX_JITTER;
        s.sendMessage((ok ? "\u00a7a" : "\u00a7c") + "pingselftest: packet delay 200/0 -> "
                + PingSimulator.packetDelay(200, 0) + "ms, " + (ok ? "ok" : "FAILED"));
    }

    private static void cheaters(CommandSender s, String[] a) {
        if (a.length < 2) {
            s.sendMessage("\u00a7aCheater %: " + configPath("core", "bot-fill", "cheater-percent"));
            return;
        }
        double v = Math.max(0, Math.min(100, parseDouble(a[1], 0)));
        setConfigPath(new String[]{"core", "bot-fill", "cheater-percent"}, v);
        LatticeConfig.reload();
        s.sendMessage("\u00a7aQueue-filler cheater percentage set to " + v + "%");
    }

    private static void fillSpeed(CommandSender s, String[] a) {
        if (a.length < 2) {
            s.sendMessage("\u00a7aFill speed: " + configPath("core", "bot-fill", "speed"));
            return;
        }
        double v = Math.max(0.05, parseDouble(a[1], 1));
        setConfigPath(new String[]{"core", "bot-fill", "speed"}, v);
        LatticeConfig.reload();
        s.sendMessage("\u00a7aBot fill speed set to x" + v);
    }

    private static void background(CommandSender s, String[] a) {
        if (a.length < 2) {
            s.sendMessage("\u00a7aBackground games: " + configPath("core", "background-games"));
            return;
        }
        int v = Math.max(0, parseInt(a[1], 0));
        setConfigPath(new String[]{"core", "background-games"}, v);
        LatticeConfig.reload();
        s.sendMessage("\u00a7aBackground bot-only games set to " + v);
    }

    // ------------------------------------------------------------------ helpers

    private static void help(CommandSender s) {
        s.sendMessage("\u00a76Hypixel2020 admin:");
        s.sendMessage("\u00a7e/h2020 games\u00a77 - list running games");
        s.sendMessage("\u00a7e/h2020 create <type> [map]\u00a77 - create a game");
        s.sendMessage("\u00a7e/h2020 addmode <id> <family> <teams> <size>\u00a77 - register a mode");
        s.sendMessage("\u00a7e/h2020 start <gameId>\u00a77 - start a waiting game");
        s.sendMessage("\u00a7e/h2020 fill <type> [n]\u00a77 - add bots to a waiting game");
        s.sendMessage("\u00a7e/h2020 join <player> <type>\u00a77 - put a player in a game");
        s.sendMessage("\u00a7e/h2020 bots <n> [family]\u00a77 - idle bots in the lobby");
        s.sendMessage("\u00a7e/h2020 watch <gameId> | end <gameId>\u00a77 - spectate or end a game");
        s.sendMessage("\u00a7e/h2020 replay ... | train ...\u00a77 - replays and self-play training");
        s.sendMessage("\u00a7e/h2020 teamchest | gens | testdeposit | placecheck | tower\u00a77 - Bed Wars tools");
        s.sendMessage("\u00a7e/h2020 date [MM/dd/yy|today|2020]\u00a77 - scoreboard date");
        s.sendMessage("\u00a7e/h2020 rank <player> <rank> [color] | level <player> <n>");
        s.sendMessage("\u00a7e/h2020 messages | sidebar | modes | genspeed | maplist | statsprobe | quickbuy");
        s.sendMessage("\u00a7e/h2020 lobbychoose | lobbyprobe | setspawn | ping | pingselftest");
        s.sendMessage("\u00a7e/h2020 cheaters <%> | fillspeed <x> | background <n> | reload");
    }

    private static String family(String raw) {
        if (raw == null) return null;
        String s = raw.toUpperCase(Locale.ROOT);
        if (s.equals("BEDWARS") || s.equals("SKYWARS") || s.equals("DUELS") || s.equals("PRACTICE")) return s;
        if (s.startsWith("B") || s.equals("BW")) return "BEDWARS";
        if (s.startsWith("S") || s.equals("SW")) return "SKYWARS";
        if (s.startsWith("D")) return "DUELS";
        if (s.startsWith("P")) return "PRACTICE";
        GameModes.Mode m = GameModes.byId(raw);
        return m == null ? null : m.family();
    }

    private static List<Player> allOnline() {
        LinkedHashMap<UUID, Player> map = new LinkedHashMap<UUID, Player>();
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) map.put(p.getUuid(), p);
        if (Lobby.instance() != null)
            for (Player p : Lobby.instance().getPlayers()) map.putIfAbsent(p.getUuid(), p);
        if (ctx != null) {
            for (Map.Entry<InstanceContainer, Object> e : ctx.games().entries().entrySet())
                for (Player p : e.getKey().getPlayers()) map.putIfAbsent(p.getUuid(), p);
        }
        return new ArrayList<Player>(map.values());
    }

    private static Player findPlayer(String name) {
        if (name == null) return null;
        for (Player p : allOnline()) if (p.getUsername().equalsIgnoreCase(name)) return p;
        return null;
    }

    private static String join(String[] a, int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < a.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(a[i]);
        }
        return sb.toString();
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (Throwable t) { return def; }
    }

    private static double parseDouble(String s, double def) {
        try { return Double.parseDouble(s); } catch (Throwable t) { return def; }
    }

    private static Path configPath() {
        return Path.of(System.getProperty("lattice.config", "run/plugins/Lattice/config.yml"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readConfig() {
        Path file = configPath();
        try {
            if (!Files.isRegularFile(file)) return new LinkedHashMap<String, Object>();
            Object root = new Yaml().load(Files.readString(file, StandardCharsets.UTF_8));
            if (!(root instanceof Map)) return new LinkedHashMap<String, Object>();
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) root).entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
            return out;
        } catch (Throwable t) {
            return new LinkedHashMap<String, Object>();
        }
    }

    private static void writeConfig(Map<String, Object> root) {
        try {
            Path file = configPath();
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            DumperOptions opts = new DumperOptions();
            opts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            opts.setIndent(2);
            opts.setPrettyFlow(true);
            opts.setAllowUnicode(true);
            opts.setWidth(4096);
            Files.writeString(file, new Yaml(opts).dump(root), StandardCharsets.UTF_8);
        } catch (Throwable ignored) { }
    }

    @SuppressWarnings("unchecked")
    private static Object configPath(String... path) {
        Map<String, Object> node = readConfig();
        Object cur = node;
        for (String key : path) {
            if (!(cur instanceof Map)) return null;
            cur = ((Map<String, Object>) cur).get(key);
        }
        return cur;
    }

    @SuppressWarnings("unchecked")
    private static void setConfigPath(String[] path, Object value) {
        Map<String, Object> root = readConfig();
        Map<String, Object> node = root;
        for (int i = 0; i < path.length - 1; i++) {
            Object child = node.get(path[i]);
            Map<String, Object> next = new LinkedHashMap<String, Object>();
            if (child instanceof Map<?, ?> m) {
                for (Map.Entry<?, ?> e : m.entrySet()) next.put(String.valueOf(e.getKey()), e.getValue());
            }
            node.put(path[i], next);
            node = next;
        }
        node.put(path[path.length - 1], value);
        writeConfig(root);
    }
}
