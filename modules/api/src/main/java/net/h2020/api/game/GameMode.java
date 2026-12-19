package net.h2020.api.game;

import net.minestom.server.item.Material;

/** One playable mode of a family, as data rather than as an enum constant. */
public interface GameMode {
    String id();
    GameFamily family();
    String displayName();
    int teamSize();
    int teams();
    default int maxPlayers() { return teamSize() * teams(); }

    Material icon();
    default short iconData() { return 0; }
    default String menuName() { return displayName() + " (" + menuSubtitle() + ")"; }
    String menuSubtitle();
    String description();
    default boolean insane() { return false; }
    default int menuOrder() { return 50; }
}
