package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.event.entity.EntityAttackEvent;
import net.minestom.server.event.player.PlayerDeathEvent;
import net.minestom.server.event.player.PlayerRespawnEvent;
import net.minestom.server.instance.InstanceContainer;

/** Duels: game launcher, death/respawn rules and Boxing hit counting. */
public final class DuelsModule implements LatticeModule {

    @Override
    public void install(LatticeContext ctx) {
        final Games games = ctx.games();

        GameStart.register("DUELS", new GameStart.Launcher() {
            @Override public String start(Games g, Player player, MapInfo map, boolean insane) {
                InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
                DuelsGame game = new DuelsGame(new Arena(map, instance, g.slimeRoot()));
                g.add(instance, game);
                game.start();
                int slot = game.join(player.getUuid());
                if (slot < 0) return map.name() + " is full.";
                player.setInstance(game.arena().instance(), game.spawnFor(player.getUuid()));
                DuelsScoreboard board = new DuelsScoreboard(game);
                board.show(player);
                game.onSecond(board::update);
                return "Playing " + map.family() + "/" + map.name() + " in slot " + slot + ".";
            }
        });

        ctx.events().addListener(PlayerDeathEvent.class, event -> {
            Object game = games.gameAt(event.getPlayer().getInstance());
            if (game instanceof DuelsGame dg) dg.playerDied(event.getPlayer().getUuid());
        });
        ctx.events().addListener(PlayerRespawnEvent.class, event -> {
            Object any = games.gameAt(event.getPlayer().getInstance());
            Player p = event.getPlayer();
            if (any instanceof DuelsGame dg) {
                if (dg.state() != DuelsGame.State.ENDING && dg.spawnFor(p.getUuid()) != null)
                    event.setRespawnPosition(dg.spawnFor(p.getUuid()));
                else p.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
            }
        });

        // melee hit: Boxing counts hits, and the hit that reaches the target or the mercy lead ends the duel
        ctx.events().addListener(EntityAttackEvent.class, event -> {
            if (!(event.getEntity() instanceof Player attacker)) return;
            if (!(event.getTarget() instanceof Player victim)) return;
            Object game = games.gameAt(attacker.getInstance());
            if (!(game instanceof DuelsGame dg)) return;
            if (dg.onHit(attacker.getUuid(), victim.getUuid()))
                attacker.sendMessage(Component.text("You won the duel on hits."));
        });
    }
}
