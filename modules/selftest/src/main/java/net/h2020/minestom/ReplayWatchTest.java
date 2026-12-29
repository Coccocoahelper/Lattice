package net.h2020.minestom;

import net.h2020.minestom.via.LegacyTestClient;
import net.h2020.replay.Recorder;
import net.h2020.replay.ReplayViewer;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.event.EventDispatcher;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Records a bot game in real time, then watches the recording with a 1.8 client and checks what that client can draw.
 *
 * <p>{@code -Dlattice.replaytest=<map>} with {@code .mode} (any mode id of the map's family) and {@code .seconds} of game. Needs the
 * 1.8 listener ({@code lattice.via.enabled}).
 */
final class ReplayWatchTest {

    private ReplayWatchTest() { }

    /** Runs when {@code lattice.replaytest} is set; returns true when it did. */
    static boolean run(MapCatalog catalog) {
        String name = System.getProperty("lattice.replaytest");
        if (name == null || name.isBlank()) return false;
        int seconds = Integer.getInteger("lattice.replaytest.seconds", 45);
        GameModes.Mode mode = GameModes.byId(System.getProperty("lattice.replaytest.mode", "bedwars_eight_one"));
        try {
            watch(catalog.resolve(name), mode, seconds);
        } catch (Throwable t) {
            System.out.println("[replaytest] FAILED: " + t);
            t.printStackTrace(System.out);
        }
        return true;
    }

    private static int failures;

    private static void watch(MapInfo map, GameModes.Mode mode, int seconds) throws Exception {
        File dir = new File("build/replaytest");
        dir.mkdirs();
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) f.delete();
        Recorder.setDir(dir);
        LegacyTestClient client = new LegacyTestClient("ReplayWatcher");
        LatticeGame game = (LatticeGame) GameStart.create(Games.current(), map, mode);
        List<Bot> bots = SelfTestModule.fill(game, game.maxPlayers());
        List<String> names = new ArrayList<>();
        for (Bot b : bots) names.add(b.name());
        Thread.sleep(500);
        Player watcher = MinecraftServer.getConnectionManager().getOnlinePlayerByUsername("ReplayWatcher");
        watcher.setInstance(game.instance(), game.spectatorSpawn()).join();
        // on the server's own tick, as an admin's /lattice start does it: the game is ticking already
        MinecraftServer.getSchedulerManager().scheduleNextTick(game::forceStart);
        // a duel is over long before a Bed Wars game: record until it ends
        long until = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < until && !game.gameState().equals("ENDING")) Thread.sleep(100);
        LegacyTestClient.Totals live = new LegacyTestClient.Totals();
        for (LegacyTestClient.Totals t : client.totals.values()) {
            live.spawns += t.spawns; live.swings += t.swings; live.hurts += t.hurts; live.equips += t.equips; live.sneaks += t.sneaks;
        }
        System.out.println("[replaytest] live game: spawns=" + live.spawns + " swings=" + live.swings + " hurts="
                + live.hurts + " equipment=" + live.equips + " sneaks=" + live.sneaks);
        for (Bot b : bots) BotRegistry.remove(b);
        MinecraftServer.getSchedulerManager().scheduleNextTick(game::shutdown);
        Thread.sleep(500);
        File[] files = dir.listFiles((d, n) -> n.endsWith(".jsonl"));
        if (files == null || files.length == 0) { System.out.println("[replaytest] nothing was recorded"); return; }
        String id = files[0].getName().replace(".jsonl", "");
        System.out.println("[replaytest] recorded " + id + " " + ReplayViewer.verifyReport(id) + " bytes=" + files[0].length());

        Map<String, int[]> written = written(files[0]);
        java.util.Set<String> skins = skins(files[0]);       // none for a bot that had none while the skin service was away
        Player viewer = MinecraftServer.getConnectionManager().getOnlinePlayerByUsername("ReplayWatcher");
        client.totals.clear();
        client.players.clear();
        client.unknownSpawns = 0;
        client.mobLabels.clear();
        client.sounds.clear();
        client.malformed = client.cracks = client.particles = client.objects = client.blockChanges = 0;
        java.util.concurrent.atomic.AtomicInteger ticks = new java.util.concurrent.atomic.AtomicInteger();
        var counter = MinecraftServer.getSchedulerManager().buildTask(ticks::incrementAndGet)
                .repeat(net.minestom.server.timer.TaskSchedule.tick(1)).schedule();
        ReplayViewer.startFromMenu(viewer, id);
        double worst = 0;
        int mostDrawn = 0, samples = 0, drawn = 0;
        // (a stall holds the playback clock, so on a busy machine it takes longer than the recording did)
        for (int i = 0; i < 8 * (seconds + 15) && ReplayViewer.running(viewer.getUuid()); i++) {
            Thread.sleep(250);
            int now = 0;
            for (LegacyTestClient.Seen e : client.players.values()) if (names.contains(e.name) && !e.invisible) now++;
            mostDrawn = Math.max(mostDrawn, now);
            drawn += now; samples++;
            if (i == 40) for (LegacyTestClient.Seen e : client.players.values())
                System.out.println(String.format(Locale.ROOT, "[replaytest] at 10s: %s at %.1f %.1f %.1f yaw %d head %d "
                                + "worn %s flags %d label %s", e.name, e.x, e.y, e.z, e.yaw, e.headYaw,
                        java.util.Arrays.toString(e.worn), e.flags, String.join("", tag(client, e.name))));
        }
        counter.cancel();
        Thread.sleep(500);          // the session is gone before the packets that take its bots away have arrived
        System.out.println("[replaytest] playback had " + ticks + " ticks for " + frames(files[0]) + " frames");
        int right = 0;
        for (String n : names) {
            LegacyTestClient.Totals t = client.totals.getOrDefault(n, new LegacyTestClient.Totals());
            int[] w = written.getOrDefault(n, new int[5]);
            // the playback clock runs beside the recording's, so a frame at the very end may not be reached
            boolean ok = t.skin == skins.contains(n) && t.spawns == w[3] && near(t.moves, w[0])
                    && near(t.swings, w[1]) && near(t.hurts, w[2]) && near(t.sneaks, w[4]);
            if (ok) right++;
            System.out.println("[replaytest] " + n + " seen/recorded: spawns " + t.spawns + "/" + w[3]
                    + ", moves " + t.moves + "/" + w[0] + ", swings " + t.swings + "/" + w[1] + ", hurts " + t.hurts
                    + "/" + w[2] + ", sneaks " + t.sneaks + "/" + w[4] + ", equipment " + t.equips + ", skin " + t.skin
                    + (ok ? "" : "  <-- differs"));
        }
        System.out.println("[replaytest] bots shown as recorded: " + right + " of " + names.size() + ", malformed fields="
                + client.malformed + " cracks=" + client.cracks + " particles=" + client.particles + " objects="
                + client.objects + " sounds=" + client.sounds);
        System.out.println("[replaytest] bots=" + names.size() + " drawn at most " + mostDrawn + ", on average "
                + (samples == 0 ? 0 : drawn / samples) + "; spawns without a profile=" + client.unknownSpawns
                + " block changes=" + client.blockChanges + " labels=" + client.mobLabels.size()
                + " left over after the end=" + client.players.size() + " client=" + client.closedBy);
        check(right == names.size(), "every bot is shown with the moves, swings, hurts, crouches and deaths recorded");
        check(client.unknownSpawns == 0, "no player is spawned before its profile");
        check(client.malformed == 0, "every item and team is readable for a 1.8 client");
        check(client.players.values().stream().noneMatch(e -> names.contains(e.name)), "no bot is left after the end");
        controls(client, viewer, id, files[0], names);
        client.close();
        System.out.println("[replaytest] " + (failures == 0 ? "PASSED" : "FAILED: " + failures + " checks"));
    }

    private static void check(boolean ok, String what) {
        if (!ok) failures++;
        System.out.println("[replaytest] " + (ok ? "ok      " : "NOT OK  ") + what);
    }

    /** Pause, jump, change speed and stop, each through the item in the hotbar. */
    private static void controls(LegacyTestClient client, Player viewer, String id, File file, List<String> names)
            throws Exception {
        ReplayViewer.startFromMenu(viewer, id);
        Thread.sleep(3000);
        press(viewer, Material.SLIME_BALL, 4);
        long paused = ReplayViewer.sessionPosition(viewer.getUuid());
        Thread.sleep(500);
        check(ReplayViewer.sessionPosition(viewer.getUuid()) == paused, "pausing holds the clock");
        press(viewer, Material.PAPER, 5);
        long ahead = ReplayViewer.sessionPosition(viewer.getUuid());
        check(ahead == Math.min(paused + 10_000, length(file)), "ten seconds ahead, or to the end, while paused");
        check(standing(client, file, ahead, names), "paused after the jump, the bots stand where they were recorded");
        if (length(file) < ahead + 8000) {      // a short duel: play on from further back, not over its end
            press(viewer, Material.PAPER, 3);
            ahead = ReplayViewer.sessionPosition(viewer.getUuid());
        }
        press(viewer, Material.CLOCK, 6);
        check(Math.abs(ReplayViewer.sessionPosition(viewer.getUuid()) - ahead) <= 2, "changing the speed keeps the place");
        press(viewer, Material.SLIME_BALL, 4);
        Thread.sleep(2000);
        long later = ReplayViewer.sessionPosition(viewer.getUuid()) - ahead;
        check(later > 3500 && later < 5500, "double speed plays about 4 s in 2 s (" + later + " ms)");
        press(viewer, Material.SLIME_BALL, 4);
        press(viewer, Material.PAPER, 3);
        long back = ReplayViewer.sessionPosition(viewer.getUuid());
        check(standing(client, file, back, names), "the same after a jump back");
        press(viewer, Material.BARRIER, 8);
        Thread.sleep(500);
        check(!ReplayViewer.running(viewer.getUuid()) && ReplayViewer.lastStopClean()
                && client.players.values().stream().noneMatch(e -> names.contains(e.name)), "stopping takes the bots away");
    }

    private static int frames(File file) throws java.io.IOException {
        int n = 0;
        for (String line : java.nio.file.Files.readAllLines(file.toPath())) if (line.contains("\"p\":[[")) n++;
        return n;
    }

    private static long length(File file) throws java.io.IOException {
        long last = 0;
        for (String line : java.nio.file.Files.readAllLines(file.toPath())) if (line.contains("\"p\":[["))
            last = Long.parseLong(line.substring(line.indexOf(':') + 1, line.indexOf(',')));
        return last;
    }

    private static void press(Player viewer, Material item, int slot) throws InterruptedException {
        MinecraftServer.getSchedulerManager().scheduleNextTick(() -> {
            viewer.setHeldItemSlot((byte) slot);
            EventDispatcher.call(new PlayerUseItemEvent(viewer, PlayerHand.MAIN, ItemStack.of(item), 0));
        });
        Thread.sleep(400);
    }

    /** Whether the client sees every bot where the frame at {@code t} has it, and none that is dead in it. */
    private static boolean standing(LegacyTestClient client, File file, long t, List<String> names) throws java.io.IOException {
        String frame = null;
        for (String line : java.nio.file.Files.readAllLines(file.toPath())) {
            if (!line.contains("\"p\":[[")) continue;
            frame = line;
            if (Long.parseLong(line.substring(line.indexOf(':') + 1, line.indexOf(','))) >= t) break;
        }
        boolean ok = frame != null;
        for (String row : frame == null ? new String[0] : frame.substring(frame.indexOf("\"p\":[") + 5).split("\\],\\[")) {
            String[] c = row.replaceAll("[\\[\\]\"}]", "").split(",");
            if (c.length < 15 || !names.contains(c[0])) continue;
            LegacyTestClient.Seen seen = client.players.values().stream().filter(e -> e.name.equals(c[0])).findFirst().orElse(null);
            boolean alive = !c[7].equals("0");
            double off = seen == null ? 0 : Math.abs(seen.x - Double.parseDouble(c[2]))
                    + Math.abs(seen.y - Double.parseDouble(c[3])) + Math.abs(seen.z - Double.parseDouble(c[4]));
            int turned = seen == null ? 0 : Math.abs((byte) (seen.headYaw - (int) (Double.parseDouble(c[5]) * 256 / 360)));
            if (alive == (seen != null) && off < 0.2 && turned <= 2) continue;
            ok = false;
            System.out.println("[replaytest]   " + c[0] + " alive=" + alive + " seen=" + (seen != null) + " off by " + off
                    + " blocks, head by " + turned + "/256");
        }
        return ok;
    }

    private static boolean near(int seen, int recorded) { return Math.abs(seen - recorded) <= 2 + recorded / 20; }

    private static String[] tag(LegacyTestClient client, String name) {
        String[] t = client.tags.get(name);
        return t == null ? new String[]{"none"} : new String[]{t[0], name, t[1]};
    }

    /** The players that were recorded with a skin. */
    private static java.util.Set<String> skins(File f) throws java.io.IOException {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (String line : java.nio.file.Files.readAllLines(f.toPath())) {
            int i = line.indexOf("\"s\":[\"");
            if (i >= 0) out.add(line.substring(i + 6, line.indexOf('"', i + 6)));
        }
        return out;
    }

    /** Per player: frames alive, swings, hurts, times coming into the game, times starting to crouch. */
    private static Map<String, int[]> written(File f) throws java.io.IOException {
        Map<String, int[]> out = new java.util.HashMap<>();
        Map<String, boolean[]> last = new java.util.HashMap<>();
        for (String line : java.nio.file.Files.readAllLines(f.toPath())) {
            int i = line.indexOf("\"p\":[");
            if (i < 0) continue;
            for (String row : line.substring(i + 5).split("\\],\\[")) {
                String[] c = row.replaceAll("[\\[\\]\"}]", "").split(",");
                if (c.length < 15) continue;
                int[] n = out.computeIfAbsent(c[0], k -> new int[5]);
                boolean alive = !c[7].equals("0"), crouch = alive && c[8].equals("1");
                boolean[] was = last.put(c[0], new boolean[]{alive, crouch});
                if (!alive) continue;
                int flags = Integer.parseInt(c[14]);
                n[0]++;
                n[1] += flags & 1;
                n[2] += flags >> 1 & 1;
                if (was == null || !was[0]) n[3]++;
                if (crouch && (was == null || !was[1])) n[4]++;
            }
        }
        return out;
    }
}
