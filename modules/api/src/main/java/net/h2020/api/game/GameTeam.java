package net.h2020.api.game;

import net.minestom.server.entity.Player;

import java.util.List;

public interface GameTeam {
    TeamColor color();
    List<Player> members();
    boolean alive();
}
