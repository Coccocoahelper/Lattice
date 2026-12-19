package net.h2020.api.map;

import net.h2020.api.game.GameFamily;
import net.h2020.api.game.GameMode;
import net.h2020.api.game.GameType;
import net.minestom.server.instance.Instance;

import java.io.File;
import java.util.List;

/** Owned by the map module. Registered once templates are generated/loaded. */
public interface MapService {
    List<MapTemplate> templates(GameFamily family);
    List<MapTemplate> templatesFor(GameMode type);
    MapTemplate byName(String name);
    default MapTemplate byName(GameFamily family, String name) { return byName(name); }
    void reload();
    File folderOf(String name);
    Instance mainLobby();
    Instance familyLobby(GameFamily family);
    MapTemplate templateOf(Instance w);
    int convertToSlime(String mapName);
    List<String> slimeMaps();
    default void registerTemplate(MapTemplate template) { }
    default void unregisterTemplate(MapTemplate template) { }
}
