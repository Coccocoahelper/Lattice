package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.command.CommandSender;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code /lattice import <bedwars|skywars|duels> <world folder> [name] [at <x> <z> [radius]] [replace]}: an ordinary
 * Minecraft world into a map that can be played, with its points found from the blocks.
 */
public final class MapImport {

    static final String USAGE = "/lattice import <bedwars|skywars|duels> <world folder> [name] [at <x> <z> [radius]] [replace]";
    /** Without {@code at}, more chunks than this are a landscape rather than an arena. */
    private static final int MOST_SECTIONS = 12_000;

    /** What one import made, for the caller to report. */
    public record Done(MapImporter.Result result, AnvilWorld world, List<String> warnings) { }

    private MapImport() { }

    public static void command(CommandSender s, String[] raw, MapCatalog catalog, Path slimeRoot) {
        List<String> args = words(String.join(" ", raw));
        String family = args.isEmpty() ? "" : args.getFirst().toUpperCase(Locale.ROOT);
        if (args.size() < 2 || !List.of("BEDWARS", "SKYWARS", "DUELS").contains(family)) {
            s.sendMessage("\u00a7c" + USAGE);
            s.sendMessage("\u00a77The folder is one in " + LatticeConfig.dataDir().resolve("imports")
                    + ", or a full path. Put names with spaces in quotes.");
            return;
        }
        boolean replace = args.size() > 2 && args.getLast().equalsIgnoreCase("replace");
        if (replace) args.removeLast();
        int[] limit = null;
        for (int i = 2; i < args.size(); i++) {
            if (!args.get(i).equalsIgnoreCase("at")) continue;
            try {
                int x = Integer.parseInt(args.get(i + 1)), z = Integer.parseInt(args.get(i + 2));
                int radius = i + 3 < args.size() ? Integer.parseInt(args.get(i + 3)) : 128;
                limit = new int[]{x - radius, z - radius, x + radius, z + radius};
            } catch (RuntimeException e) {
                s.sendMessage("\u00a7cat needs whole numbers: at <x> <z> [radius]");
                return;
            }
            args = new ArrayList<String>(args.subList(0, i));
        }
        Path world;
        try { world = LatticeConfig.dataDir().resolve("imports").resolve(args.get(1)); }
        catch (InvalidPathException e) { s.sendMessage("\u00a7cNot a folder: " + args.get(1)); return; }
        if (!Files.isDirectory(world)) { s.sendMessage("\u00a7cThere is no folder " + world.toAbsolutePath()); return; }
        String name = args.size() > 2 ? String.join(" ", args.subList(2, args.size())) : title(world.getFileName().toString());
        if (!name.matches("[\\p{L}\\p{N}][\\p{L}\\p{N} '()&+-]{0,47}")) {
            s.sendMessage("\u00a7cA map name is letters, digits, spaces and ' ( ) & + -");
            return;
        }
        if (!replace && (catalog.byName(family, name) != null || SlimeWorldBuilder.slimeFile(slimeRoot, family, name) != null)) {
            s.sendMessage("\u00a7cThere is a " + family.toLowerCase(Locale.ROOT) + " map " + name
                    + " already. Add replace to the end to overwrite it.");
            return;
        }
        s.sendMessage("\u00a77Reading " + world.getFileName() + "...");
        int[] within = limit;
        Thread.ofVirtual().name("map-import").start(() -> {
            try {
                Done done = run(world, within, family, name, catalog.dir(), slimeRoot);
                MinecraftServer.getSchedulerManager().scheduleNextTick(() -> {
                    catalog.reload();
                    report(s, done);
                });
            } catch (IOException | RuntimeException e) {
                s.sendMessage("\u00a7cNot imported: " + (e.getMessage() == null ? e : e.getMessage()));
            }
        });
    }

    /** Read, derive and write both files; nothing is written when the points cannot be found. */
    public static Done run(Path world, int[] limit, String family, String name, Path mapsDir, Path slimeRoot) throws IOException {
        AnvilWorld read = AnvilWorld.read(world, limit);
        if (read.sections.size() > MOST_SECTIONS)
            throw new IOException("the world is " + read.sections.size() + " sections of 16 blocks, more than an arena; "
                    + "say where the arena is with at <x> <z> [radius]");
        MapImporter.Result r = MapImporter.derive(read.sections, read.bedDyes, name, family);
        List<String> warnings = MapImporter.check(read.sections, r);
        if (read.cutOff > 0) warnings.add(read.cutOff + " blocks lie outside the 256 blocks of height an arena has and are gone");
        Path slime = SlimeWorldBuilder.slimeFile(slimeRoot, family, name);
        SlimeWriter.write(slime != null ? slime : SlimeWorldBuilder.newSlimeFile(slimeRoot, family, name), read.sections);
        MapImporter.write(r, mapsDir.resolve(family.toLowerCase(Locale.ROOT)).resolve(name));
        return new Done(r, read, warnings);
    }

    private static void report(CommandSender s, Done done) {
        MapImporter.Result r = done.result;
        s.sendMessage("\u00a7aImported " + r.name + ": " + r.teams + (r.family.equals("SKYWARS") ? " islands" : " teams")
                + ", build limit " + r.buildCeiling + (done.world.movedUp == 0 ? ""
                : ", moved " + (done.world.movedUp > 0 ? "up " : "down ") + Math.abs(done.world.movedUp) + " blocks"));
        for (String line : r.lines) s.sendMessage("\u00a77  " + line);
        if (!done.world.replaced.isEmpty()) {
            StringBuilder names = new StringBuilder();
            done.world.replaced.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(6)
                    .forEach(e -> names.append(names.isEmpty() ? "" : ", ").append(e.getKey()).append(" x").append(e.getValue()));
            s.sendMessage("\u00a7e  " + done.world.replaced.size() + " kinds of block are newer than 1.8 and became similar ones: " + names);
        }
        for (String w : done.warnings) s.sendMessage("\u00a7e  Check: " + w);
        for (GameModes.Mode m : GameModes.of(r.family))
            if ((m.teams() == r.teams || !r.family.equals("BEDWARS")) && !m.id().endsWith("_duel")) {
                s.sendMessage("\u00a7aPlay it: \u00a7f/h2020 create " + m.id() + " " + r.name);
                break;
            }
        s.sendMessage("\u00a7aAdjust it: \u00a7f/lattice edit " + r.name);
    }

    private static List<String> words(String line) {
        List<String> out = new ArrayList<String>();
        Matcher m = Pattern.compile("\"([^\"]*)\"|(\\S+)").matcher(line);
        while (m.find()) out.add(m.group(1) != null ? m.group(1) : m.group(2));
        return out;
    }

    private static String title(String folder) {
        StringBuilder out = new StringBuilder();
        for (String w : folder.replaceAll("[^\\p{L}\\p{N}]+", " ").trim().split(" "))
            if (!w.isEmpty()) out.append(out.isEmpty() ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        return out.toString();
    }
}
