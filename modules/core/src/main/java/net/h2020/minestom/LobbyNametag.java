package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.scoreboard.Team;
import net.minestom.server.scoreboard.TeamManager;

/** Lobby rank nametag prefix, using a scoreboard team per player (main's ScoreboardService.setNametag). */
public final class LobbyNametag {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private LobbyNametag() { }

    public static void apply(Player p, Profiles.Profile pr) {
        if (p == null) return;
        String prefix = pr.prefix();
        if (prefix.length() > 16) prefix = prefix.substring(0, 16);
        String teamName = "lb_" + p.getUuid().toString().substring(0, 8);
        TeamManager tm = MinecraftServer.getTeamManager();
        try {
            Team old = tm.getTeam(teamName);
            if (old != null) tm.deleteTeam(old);
            Team team = tm.createTeam(teamName, Component.empty(),
                    net.minestom.server.color.TeamColor.WHITE,
                    Component.text(prefix));
            team.setPrefix(LEGACY.deserialize(prefix));
            team.addMember(p.getUsername());
        } catch (Throwable ignored) { }
    }

    public static void clear(Player p) {
        if (p == null) return;
        String teamName = "lb_" + p.getUuid().toString().substring(0, 8);
        try {
            Team t = MinecraftServer.getTeamManager().getTeam(teamName);
            if (t != null) {
                t.removeMember(p.getUsername());
                MinecraftServer.getTeamManager().deleteTeam(t);
            }
        } catch (Throwable ignored) { }
    }
}
