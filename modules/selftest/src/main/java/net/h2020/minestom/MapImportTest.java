package net.h2020.minestom;

import net.kyori.adventure.identity.Identity;
import net.kyori.adventure.nbt.BinaryTagIO;
import net.kyori.adventure.nbt.BinaryTagTypes;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.ListBinaryTag;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.command.CommandSender;
import net.minestom.server.instance.block.Block;
import net.minestom.server.tag.TagHandler;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * {@code /lattice import} against the shipped maps: a map written out as an ordinary world of three Minecraft versions
 * has to come back with the points it had, and {@code -Dlattice.mapaudit=<regex>} compares every map's map.yml with
 * what the importer finds in its world and with the blocks at its points.
 */
final class MapImportTest {

    private MapImportTest() { }

    static void run(MapCatalog catalog) {
        Path slime = Path.of(System.getProperty("lattice.slime", "slime_worlds"));
        try {
            Path keep = System.getProperty("lattice.importtest") == null ? null : Path.of(System.getProperty("lattice.importtest"));
            Path dir = keep != null ? Files.createDirectories(keep) : Files.createTempDirectory("lattice-import");
            MapCatalog into = new MapCatalog(Files.createDirectories(dir.resolve("maps")));
            Files.createDirectories(dir.resolve("slime"));
            into.reload();
            List<SlimeReader.Section> sections = SlimeReader.read(SlimeWorldBuilder.slimeFile(slime, "BEDWARS", "Airshow"));
            MapImporter.Result want = MapImporter.derive(sections, Map.of(), "Airshow", "BEDWARS");
            int low = sections.stream().mapToInt(x -> x.sectionY).min().orElse(0);
            boolean ok = importAs(dir, into, sections, want, "Old World", 0, 0, 0);
            ok &= importAs(dir, into, sections, want, "Flat World", 1631, 0, 0);
            // two sections below zero, which the import has to lift again
            ok &= importAs(dir, into, sections, want, "New World", 3700, -low - 2, -low * 16);
            boolean refused = command(dir, into, "bedwars \"" + dir.resolve("Old World") + "\" \"Old World\"").contains("already");
            System.out.println("[selftest] map import: ok=" + (ok && refused) + " (existing map refused=" + refused + ")");
        } catch (Exception e) {
            System.out.println("[selftest] map import: ok=false " + e);
        }
    }

    private static boolean importAs(Path dir, MapCatalog into, List<SlimeReader.Section> sections, MapImporter.Result want,
                                    String name, int version, int shift, int offset) throws Exception {
        write(dir.resolve(name), sections, version, shift);
        String said = command(dir, into, "bedwars \"" + dir.resolve(name) + "\" \"" + name + "\"");
        MapInfo got = into.byName("BEDWARS", name);
        String wrong = got == null ? "not in the catalogue: " + said : "";
        if (got != null)
            for (Map.Entry<String, List<double[]>> e : want.points.entrySet()) {
                List<double[]> moved = new ArrayList<>();
                for (double[] p : e.getValue()) moved.add(new double[]{p[0], p[1] + offset, p[2], p[3]});
                if (!moved.isEmpty() && !same(moved, got.pointsOf(e.getKey()), 0.01)) wrong += " " + e.getKey();
            }
        List<SlimeReader.Section> back = SlimeReader.read(SlimeWorldBuilder.slimeFile(dir.resolve("slime"), "BEDWARS", name));
        int blocks = different(sections, back, offset / 16);
        System.out.println("[selftest]   import " + name + ": points " + (wrong.isEmpty() ? "ok" : "wrong:" + wrong)
                + ", blocks changed " + blocks);
        return wrong.isEmpty() && blocks == 0;
    }

    /** How many blocks came back as another block; the state a 1.8 id cannot express is not one. */
    private static int different(List<SlimeReader.Section> a, List<SlimeReader.Section> b, int up) {
        Map<String, SlimeReader.Section> by = new HashMap<>();
        for (SlimeReader.Section s : b) by.put(s.worldChunkX + "," + s.sectionY + "," + s.worldChunkZ, s);
        int n = 0;
        for (SlimeReader.Section s : a) {
            SlimeReader.Section o = by.get(s.worldChunkX + "," + (s.sectionY + up) + "," + s.worldChunkZ);
            for (int i = 0; i < 4096; i++) {
                Block was = LegacyBlocks.block(s.blocks[i], nibble(s, i));
                Block is = o == null ? Block.AIR : LegacyBlocks.block(o.blocks[i], nibble(o, i));
                if (was.stateId() != is.stateId()) n++;
            }
        }
        return n;
    }

    /** Run the command as an operator would and wait for its answer. */
    private static String command(Path dir, MapCatalog into, String line) throws InterruptedException {
        StringBuffer said = new StringBuffer();
        CommandSender sender = new CommandSender() {
            private final TagHandler tags = TagHandler.newHandler();
            @Override public void sendMessage(Component message) {
                said.append(LegacyComponentSerializer.legacySection().serialize(message)).append('\n');
            }
            @Override public void sendMessage(String message) { said.append(message).append('\n'); }
            @Override public TagHandler tagHandler() { return tags; }
            @Override public Identity identity() { return Identity.nil(); }
        };
        MapImport.command(sender, line.split(" "), into, dir.resolve("slime"));
        for (int i = 0; i < 300; i++) {
            String s = said.toString();
            if (s.contains("Adjust it") || s.contains("\u00a7c")) break;
            Thread.sleep(50);
        }
        if (System.getProperty("lattice.importtest") != null) System.out.println(said);
        return said.toString();
    }

    private static int nibble(SlimeReader.Section s, int i) { return s.data[i >> 1] >> ((i & 1) * 4) & 15; }

    /** Sections as {@code region/*.mca}: ids before 1.13, a palette in "Level" up to 1.17, "block_states" from 1.18. */
    private static void write(Path world, List<SlimeReader.Section> sections, int version, int shift) throws IOException {
        Map<Long, ListBinaryTag.Builder<CompoundBinaryTag>> chunks = new HashMap<>();
        for (SlimeReader.Section s : sections) {
            CompoundBinaryTag.Builder out = CompoundBinaryTag.builder().putByte("Y", (byte) (s.sectionY + shift));
            if (version < 1451) {
                byte[] ids = new byte[4096];
                for (int i = 0; i < 4096; i++) ids[i] = (byte) s.blocks[i];
                out.putByteArray("Blocks", ids).putByteArray("Data", s.data);
            } else {
                List<Integer> palette = new ArrayList<>();
                ListBinaryTag.Builder<CompoundBinaryTag> names = ListBinaryTag.builder(BinaryTagTypes.COMPOUND);
                int[] index = new int[4096];
                for (int i = 0; i < 4096; i++) {
                    Block b = LegacyBlocks.block(s.blocks[i], nibble(s, i));
                    if (!palette.contains(b.stateId())) {
                        palette.add(b.stateId());
                        CompoundBinaryTag.Builder properties = CompoundBinaryTag.builder();
                        b.properties().forEach(properties::putString);
                        names.add(CompoundBinaryTag.builder().putString("Name", b.key().asString())
                                .put("Properties", properties.build()).build());
                    }
                    index[i] = palette.indexOf(b.stateId());
                }
                int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
                long[] data = version >= 2529 ? new long[(4096 + 64 / bits - 1) / (64 / bits)] : new long[64 * bits];
                for (int i = 0; i < 4096; i++)
                    for (int bit = 0; bit < bits; bit++) {
                        int at = version >= 2529 ? i / (64 / bits) * 64 + i % (64 / bits) * bits + bit : i * bits + bit;
                        if ((index[i] >> bit & 1) != 0) data[at >> 6] |= 1L << (at & 63);
                    }
                if (version >= 2860) {
                    CompoundBinaryTag.Builder states = CompoundBinaryTag.builder().put("palette", names.build());
                    if (palette.size() > 1) states.putLongArray("data", data);
                    out.put("block_states", states.build());
                } else {
                    out.put("Palette", names.build()).putLongArray("BlockStates", data);
                }
            }
            chunks.computeIfAbsent((long) s.worldChunkX << 32 | s.worldChunkZ & 0xFFFFFFFFL,
                    k -> ListBinaryTag.builder(BinaryTagTypes.COMPOUND)).add(out.build());
        }
        Map<String, ByteArrayOutputStream> bodies = new HashMap<>();
        Map<String, ByteBuffer> tables = new HashMap<>();
        for (Map.Entry<Long, ListBinaryTag.Builder<CompoundBinaryTag>> e : chunks.entrySet()) {
            int cx = (int) (e.getKey() >> 32), cz = (int) (long) e.getKey();
            CompoundBinaryTag.Builder root = CompoundBinaryTag.builder().putInt("DataVersion", version);
            if (version >= 2860) root.put("sections", e.getValue().build());
            else root.put("Level", CompoundBinaryTag.builder().put("Sections", e.getValue().build()).build());
            ByteArrayOutputStream packed = new ByteArrayOutputStream();
            BinaryTagIO.writer().write(root.build(), packed, BinaryTagIO.Compression.ZLIB);
            String region = "r." + (cx >> 5) + "." + (cz >> 5) + ".mca";
            ByteArrayOutputStream body = bodies.computeIfAbsent(region, k -> new ByteArrayOutputStream());
            int size = (packed.size() + 5 + 4095) / 4096;
            tables.computeIfAbsent(region, k -> ByteBuffer.allocate(8192))
                    .putInt(((cz & 31) * 32 + (cx & 31)) * 4, (body.size() / 4096 + 2) << 8 | size);
            body.write(ByteBuffer.allocate(size * 4096).putInt(packed.size() + 1).put((byte) 2).put(packed.toByteArray()).array());
        }
        Path regions = Files.createDirectories(world.resolve("region"));
        for (String region : bodies.keySet()) {
            ByteArrayOutputStream file = new ByteArrayOutputStream();
            file.write(tables.get(region).array());
            file.write(bodies.get(region).toByteArray());
            Files.write(regions.resolve(region), file.toByteArray());
        }
    }

    /** Runs when {@code lattice.mapaudit} is set; returns true when it did. */
    static boolean audit(MapCatalog catalog) {
        if (System.getProperty("lattice.mapaudit") == null) return false;
        Path slime = Path.of(System.getProperty("lattice.slime", "slime_worlds"));
        Map<String, int[]> sum = new TreeMap<>();
        for (MapInfo m : catalog.allIncludingDisabled()) {
            if (m.isLobby() || m.tags().contains("lobby")) continue;
            Path file = SlimeWorldBuilder.slimeFile(slime, m.family(), m.name());
            if (!m.name().matches(System.getProperty("lattice.mapaudit"))) continue;
            if (file == null) { System.out.println("[audit] " + m.family() + "/" + m.name() + ": no world"); continue; }
            List<SlimeReader.Section> sections;
            MapImporter.Result r = null;
            String failed = "";
            try {
                sections = SlimeReader.read(file);
                MapImporter.Result shipped = MapImporter.of(m);
                for (String w : MapImporter.check(sections, shipped))
                    System.out.println("[audit] " + m.family() + "/" + m.name() + ": " + w);
                try { r = MapImporter.derive(sections, Map.of(), m.name(), m.family()); }
                catch (IllegalStateException e) { failed = e.getMessage(); }
            } catch (Exception e) { System.out.println("[audit] " + m.name() + ": " + e); continue; }
            if (r == null) { sum.computeIfAbsent(m.family() + " cannot derive: " + failed, k -> new int[2])[0]++; continue; }
            for (Map.Entry<String, List<double[]>> e : r.points.entrySet()) {
                List<double[]> have = m.pointsOf(e.getKey());
                String kind = m.family() + " " + e.getKey().replaceAll("^(team|island)\\.[^.]+", "$1");
                int[] n = sum.computeIfAbsent(kind, k -> new int[2]);
                n[1]++;
                if (have.size() == e.getValue().size() && same(have, e.getValue(), 0.6)) n[0]++;
            }
        }
        for (Map.Entry<String, int[]> e : sum.entrySet())
            System.out.println("[audit] sum " + e.getKey() + ": " + e.getValue()[0] + " of " + e.getValue()[1]);
        return true;
    }

    private static boolean same(List<double[]> a, List<double[]> b, double off) {
        for (int i = 0; i < a.size(); i++)
            for (int k = 0; k < 3; k++) if (Math.abs(a.get(i)[k] - b.get(i)[k]) > off) return false;
        return true;
    }
}
