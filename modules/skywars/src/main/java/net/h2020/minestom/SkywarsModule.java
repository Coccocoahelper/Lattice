package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.event.player.PlayerDeathEvent;
import net.minestom.server.event.player.PlayerRespawnEvent;
import net.minestom.server.instance.InstanceContainer;

/** SkyWars: game launcher and death/respawn rules. */
public final class SkywarsModule implements LatticeModule {

    @Override
    public void install(LatticeContext ctx) {
        final Games games = ctx.games();

        GameStart.register("SKYWARS", new GameStart.Launcher() {
            @Override public String start(Games g, Player player, MapInfo map, boolean insane) {
                InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
                SkywarsGame game = new SkywarsGame(new Arena(map, instance, g.slimeRoot()), insane);
                g.add(instance, game);
                game.start();
                int i = game.join(player.getUuid());
                if (i < 0) return map.name() + " has no free island spawn.";
                player.setInstance(game.arena().instance(), game.spawnFor(player.getUuid()));
                game.forceStart();
                SkywarsScoreboard board = new SkywarsScoreboard(game);
                board.show(player);
                game.onSecond(board::update);
                return "Playing " + map.family() + "/" + map.name() + " on island " + i + ".";
            }
        });

        ctx.events().addListener(PlayerDeathEvent.class, event -> {
            Object game = games.gameAt(event.getPlayer().getInstance());
            if (game instanceof SkywarsGame sw) sw.playerDied(event.getPlayer().getUuid());
        });
        ctx.events().addListener(PlayerRespawnEvent.class, event -> {
            Object any = games.gameAt(event.getPlayer().getInstance());
            Player p = event.getPlayer();
            if (any instanceof SkywarsGame sw) {
                // alive -> back on their island; out -> spectator
                if (sw.alive().contains(p.getUuid()) && sw.spawnFor(p.getUuid()) != null)
                    event.setRespawnPosition(sw.spawnFor(p.getUuid()));
                else p.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
            }
        });
    }
}
