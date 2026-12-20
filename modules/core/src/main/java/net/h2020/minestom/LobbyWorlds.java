package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Loads the per-game lobby worlds (Bed Wars, SkyWars, Duels, Practice) as Minestom instances.
 *
 * <p>Bed Wars and SkyWars use the same swofty hub captures as the Bukkit server ({@code swofty_lobby_bedwars},
 * {@code swofty_lobby_skywars}); Duels uses its default lobby map template ({@code Duels Lobby 2021}) from the
 * map archive; Practice gets a generated hub because the archive has no Practice lobby capture. Only the chunks
 * around the spawn are placed, matching the main lobby's limited load. The spawn comes from
 * {@code core.lobby-spawns}, then the lobby's {@code lobby-npcs.yml} section, then the known Hypixel/Swofty
 * position, snapped to the floor when it was not explicitly saved.
 */
public final class LobbyWorlds {

    public record Loaded(InstanceContainer instance, Pos spawn, boolean real, String report) { }

    private LobbyWorlds() { }

    public static Loaded load(String family, MapCatalog catalog, Path slimeRoot) {
        String fam = Lobby.familyKey(family);
        InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
        Pos saved = Lobby.savedSpawn(fam);
        Pos at = saved != null ? saved : LobbyNpcs.readSpawn(Lobby.npcFile(), fam);
        if (at == null) at = defaultSpawn(fam);
        boolean real = false;
        String report = "generated platform";
        if (!Lobby.PRACTICE.equals(fam)) {
            String worldName = Lobby.spawnKey(fam);
            Path file = resolveSlime(slimeRoot, fam, worldName, catalog);
            if (file != null) {
                try {
                    int beforeUnknown = LegacyBlocks.unknown;
                    List<SlimeReader.Section> sections = SlimeReader.read(file);
                    int cx = Math.floorDiv((int) Math.floor(at.x()), 16);
                    int cz = Math.floorDiv((int) Math.floor(at.z()), 16);
                    SlimeWorldBuilder.Stats st = SlimeWorldBuilder.placeWithin(instance, sections, cx, cz, 3);
                    int unmapped = LegacyBlocks.unknown - beforeUnknown;
                    report = "slime " + st.sections() + " sections, " + st.blocks() + " blocks"
                            + (st.unknownNames() > 0 ? ", " + st.unknownNames() + " unknown names" : "")
                            + (unmapped > 0 ? ", " + unmapped + " unmapped legacy ids" : "");
                    real = true;
                } catch (Exception e) {
                    report = "slime load failed (" + e.getClass().getSimpleName() + ": " + e.getMessage() + ")";
                }
            } else {
                report = "no slime capture (" + worldName + ")";
            }
        }
        if (!real) buildPlatform(instance, at);
        if (saved == null) at = snapToFloor(instance, at);
        Lobby.registerLobby(fam, instance, at);
        return new Loaded(instance, at, real, report);
    }

    private static Pos defaultSpawn(String fam) {
        return switch (fam) {
            case Lobby.BEDWARS -> new Pos(-39.5, 72, 0, -90f, 0f);
            case Lobby.SKYWARS -> new Pos(-3.5, 66, 0.5, -90f, 0f);
            case Lobby.DUELS -> new Pos(0.5, 70, 0.5, 90f, 0f);
            case Lobby.PRACTICE -> new Pos(0.5, 65, 0.5, 0f, 0f);
            default -> new Pos(0.5, 65, 0.5, 0f, 0f);
        };
    }

    private static Path resolveSlime(Path slimeRoot, String family, String worldName, MapCatalog catalog) {
        if (slimeRoot == null || worldName == null || worldName.isBlank()) return null;
        Path flat = slimeRoot.resolve(worldName + ".swofty");
        if (Files.isRegularFile(flat)) return flat;
        MapInfo info = catalog == null ? null : catalog.byName(family, worldName);
        if (info != null) {
            Path f = SlimeWorldBuilder.slimeFile(slimeRoot, info.family(), info.name());
            if (f != null) return f;
        }
        return SlimeWorldBuilder.slimeFile(slimeRoot, family, worldName);
    }

    private static void buildPlatform(InstanceContainer instance, Pos at) {
        int bx = (int) Math.floor(at.x()), bz = (int) Math.floor(at.z());
        int floorY = (int) Math.floor(at.y()) - 1;
        int r = 10;
        for (int x = bx - r; x <= bx + r; x++)
            for (int z = bz - r; z <= bz + r; z++) {
                boolean edge = Math.abs(x - bx) == r || Math.abs(z - bz) == r;
                instance.setBlock(x, floorY, z, edge ? Block.STONE_BRICKS
                        : (((x + z) & 1) == 0 ? Block.SMOOTH_QUARTZ : Block.QUARTZ_BLOCK));
                for (int y = floorY + 1; y <= floorY + 4; y++)
                    if (!instance.getBlock(x, y, z).air()) instance.setBlock(x, y, z, Block.AIR);
            }
    }

    private static Pos snapToFloor(InstanceContainer instance, Pos at) {
        int bx = (int) Math.floor(at.x()), bz = (int) Math.floor(at.z());
        int start = (int) Math.floor(at.y());
        for (int yy = start; yy > start - 12 && yy > 1; yy--) {
            if (!instance.getBlock(bx, yy - 1, bz).air()) return new Pos(at.x(), yy, at.z(), at.yaw(), at.pitch());
        }
        return at;
    }
}
