package net.h2020.minestom.ai.api.game;

import net.h2020.minestom.ai.compat.entity.Player;

import java.util.List;

public interface GameTeam {
    TeamColor color();
    List<Player> members();
    boolean alive();
}
