package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.entity.Player;
import net.minestom.server.event.entity.EntityAttackEvent;
import net.minestom.server.event.player.PlayerBlockBreakEvent;
import net.minestom.server.event.player.PlayerBlockPlaceEvent;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/** Practice: launcher, drill event hooks and the game-sense answer command. */
public final class PracticeModule implements LatticeModule {

    @Override
    public void install(LatticeContext ctx) {
        final Games games = ctx.games();

        GameStart.register("PRACTICE", new GameStart.Launcher() {
            @Override public String start(Games g, Player player, MapInfo map, boolean insane) {
                return "No practice map.";
            }

            @Override public String startMode(Games g, Player player, GameModes.Mode mode) {
                PracticeGame game = new PracticeGame(mode);
                g.add(game.instance(), game);
                game.start();
                game.join(player);
                return "Practice: " + mode.displayName()
                        + " - started. Use /lobby to leave.";
            }
            @Override public Object createGame(Games g, MapInfo map, GameModes.Mode mode) {
                PracticeGame game = new PracticeGame(mode);
                g.add(game.instance(), game);
                game.start();
                return game;
            }
        });

        // a disconnecting player leaves their practice session
        ctx.events().addListener(net.minestom.server.event.player.PlayerDisconnectEvent.class, event -> {
            Object g = games.gameAt(event.getPlayer().getInstance());
            if (g instanceof PracticeGame pg) pg.leave(event.getPlayer().getUuid());
        });

        // fireball-deflect drill: hitting one of the lane's fireballs sends it back and scores the deflect
        ctx.events().addListener(EntityAttackEvent.class, event -> {
            if (!(event.getEntity() instanceof Player attacker)) return;
            if (games.gameAt(attacker.getInstance()) instanceof PracticeGame pg && pg.fireballDrill() != null
                    && pg.fireballDrill().deflect(attacker, event.getTarget())) {
                attacker.sendMessage(Component.text("Deflected! " + pg.fireballDrill().hud(attacker.getUuid())));
            }
        });

        ctx.events().addListener(PlayerUseItemEvent.class, event -> {
            if (event.getItemStack().material() != Material.FIRE_CHARGE) return;
            Player p = event.getPlayer();
            Object g = games.gameAt(p.getInstance());
            if (!(g instanceof PracticeGame pg)) return;
            FireballGadget.launch(p);
            if (pg.fireballJump() != null)
                pg.fireballJump().onThrow(p.getUuid(), pg.ticks());
            int slot = p.getHeldSlot();
            ItemStack st = p.getInventory().getItemStack(slot);
            p.getInventory().setItemStack(slot, st.amount() > 1
                    ? st.withAmount(st.amount() - 1) : ItemStack.AIR);
        });

        // block placing in a drill: bridging, block clutch, bed defence and block in each score their own
        ctx.events().addListener(PlayerBlockPlaceEvent.class, event -> {
            Object g = games.gameAt(event.getInstance());
            if (!(g instanceof PracticeGame prg)) return;
            // a block placed in a bridging drill counts toward that player's crossing
            if (prg.bridging() != null)
                prg.bridging().blocksPlaced(event.getPlayer().getUuid());
            // a block placed after a block-clutch knock is what turns the fall into a save
            if (prg.blockClutch() != null)
                prg.blockClutch().placed(event.getPlayer().getUuid());
            // bed defence: placing the last correct block finishes the level and moves the model on
            if (prg.bedDefence() != null) {
                net.minestom.server.coordinate.BlockVec dv = event.getBlockPosition();
                prg.bedDefence().placed(event.getPlayer().getUuid(), dv.blockX(), dv.blockY(), dv.blockZ(),
                        prg.ticks());
                if (prg.bedDefence().complete(event.getInstance())) {
                    long ms = prg.bedDefence().finish(event.getPlayer().getUuid(), prg.ticks());
                    event.getPlayer().sendMessage(Component.text("Defence up in " + ms + " ms! Level "
                            + prg.bedDefence().level() + " done."));
                    prg.bedDefence().advance(event.getInstance());
                }
            }
            // a block placed into the block-in drill's hole: sealing the last cell finishes the run
            if (prg.blockIn() != null) {
                net.minestom.server.coordinate.BlockVec pv = event.getBlockPosition();
                long ms = prg.blockIn().onPlace(event.getPlayer().getUuid(), pv.blockX(), pv.blockY(), pv.blockZ(),
                        prg.ticks());
                if (ms >= 0) event.getPlayer().sendMessage(Component.text(
                        "Sealed in " + ms + " ms! " + prg.blockIn().hud(event.getPlayer().getUuid())));
            }
        });

        // a block broken out of the block-in drill's defence opens the hole and starts the clock
        ctx.events().addListener(PlayerBlockBreakEvent.class, event -> {
            Object g = games.gameAt(event.getPlayer().getInstance());
            if (g instanceof PracticeGame prg && prg.blockIn() != null) {
                net.minestom.server.coordinate.BlockVec pv = event.getBlockPosition();
                prg.blockIn().onBreak(event.getPlayer().getUuid(), pv.blockX(), pv.blockY(), pv.blockZ(),
                        prg.ticks());
            }
        });

        // /lattice answer <1-3> - answer the game-sense question you were served
        ctx.command().addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            int n = context.get("n");
            Object g = games.gameAt(player.getInstance());
            if (g instanceof PracticeGame pg && pg.gameSense() != null) {
                if (!pg.gameSense().answer(player, n, pg.ticks())) sender.sendMessage("No question pending.");
            } else {
                sender.sendMessage("Game sense is not running here.");
            }
        }, ArgumentType.Literal("answer"), ArgumentType.Integer("n"));
    }
}
