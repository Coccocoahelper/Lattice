package net.h2020.api.map;

import net.h2020.api.game.GameFamily;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.instance.Instance;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * A playable map. Positions are block-relative world coordinates stored as Vectors (x,y,z; may be fractional for
 * spawns), keyed by MapKeys constants. Yaw for spawn-like keys is stored in yaw(key, index).
 */
public interface MapTemplate {
    String name();
    GameFamily family();
    List<Integer> supportedTeamCounts();
    List<Vec> points(String key);
    Vec point(String key);
    float yaw(String key, int index);
    Map<String, List<Vec>> allPoints();
    default List<String> tags() { return Collections.emptyList(); }
    int buildLimitY();
    default int buildFloorY() { return -1; }
    default String addedDate() { return ""; }
    default String generatorSpeed() { return ""; }
    Vec boundsMin();
    Vec boundsMax();
    Instance createInstance(String instanceWorldName);
    void destroyInstance(Instance instance);
}
