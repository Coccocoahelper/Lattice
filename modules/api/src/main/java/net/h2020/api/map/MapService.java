package net.h2020.api.map;

import net.h2020.api.game.GameFamily;
import net.h2020.api.game.GameType;
import org.bukkit.World;

import java.util.List;

/** Owned by maps. Registered in MapsModule.enable() after templates are generated/loaded. */
public interface MapService {
    List<MapTemplate> templates(GameFamily family);
    /** Templates usable for this type (team count matches). */
    List<MapTemplate> templatesFor(net.h2020.api.game.GameMode type);
    MapTemplate byName(String name);

    /**
     * Exact lookup within one family.
     *
     * <p>A map name is not unique across families - the archive has a Bedwars and a Duels
     * 'Lighthouse', 'Rooftop' and 'Grave' - so {@link #byName(String)} can only answer with the
     * first family that has the name. Anything that knows which family it wants must use this.
     */
    default MapTemplate byName(GameFamily family, String name) { return byName(name); }
    /** Re-read every map folder (used after editing a map.yml in place). */
    void reload();
    /** Folder of a map, or null if there is no such map. */
    java.io.File folderOf(String name);
    /** The main lobby world and the per-family lobby worlds (generated Hypixel-style hubs). */
    World mainLobby();
    World familyLobby(GameFamily family);
    /** Template an instance world was created from (null if not an instance). */
    MapTemplate templateOf(World w);
    /** Convert a map's world folder into the slime data source ("all" for every map). -1 when there is no manager. */
    int convertToSlime(String mapName);
    /** Map names that have a slime copy, so games and replays can be given their own world. */
    List<String> slimeMaps();

    /**
     * A template with no folder behind it, for a family that builds its arena in code (duels). It shows up in
     * templates()/templatesFor()/byName() like any map, so the queue, the admin commands and the menus work
     * unchanged; its createInstance() is the family's own business.
     */
    default void registerTemplate(MapTemplate template) { }

    /** Remove a template registered with {@link #registerTemplate}. */
    default void unregisterTemplate(MapTemplate template) { }
}
