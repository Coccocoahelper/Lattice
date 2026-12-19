package net.h2020.minestom.ai.api.game;

import net.h2020.minestom.ai.compat.Material;

public interface GameMode {
    String id();
    GameFamily family();
    String displayName();
    int teamSize();
    int teams();
    default int maxPlayers() { return teamSize() * teams(); }
    default Material icon() { return Material.BED_BLOCK; }
    default short iconData() { return 0; }
    default String menuName() { return displayName(); }
    default String menuSubtitle() { return displayName(); }
    default String description() { return ""; }
    default boolean insane() { return false; }
    default int menuOrder() { return 50; }
}
