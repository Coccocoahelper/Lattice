package net.h2020.minestom;

import net.h2020.minestom.ai.api.bot.BotSkill;
import net.h2020.minestom.ai.brain.BridgeBrain;
import net.h2020.minestom.ai.motor.Bridger;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How well every bridging technique does on its own: {@code -Dlattice.bridges=<runs>} has each one cross a long gap that
 * many times, straight and diagonally, and prints crossings, falls, speed, the time to the first block, how often the
 * view moved while the bot was walking and clicking, and where on the block's side the clicks landed.
 * {@code -Dlattice.bridges.log=true} adds a line per tick for the first crossing of each,
 * {@code -Dlattice.bridges.skill=0.9} runs it with better bots than the average one.
 */
final class BridgeTrace {
    private BridgeTrace() {}

    private static final int GAP = 20, Y = 119;

    static boolean run() {
        int runs = Integer.getInteger("lattice.bridges", 0);
        if (runs <= 0) return false;
        LatticeGame rule = new LatticeGame() {
            @Override public String report() { return "bridges"; }
            @Override public void leave(java.util.UUID u) { }
        };
        // {clicks, lowest and highest point on the side}, standing and crouched
        double[][] hits = new double[2][];
        var clicks = net.minestom.server.event.EventNode.type("bridge-clicks", net.minestom.server.event.EventFilter.PLAYER);
        clicks.addListener(net.minestom.server.event.player.PlayerBlockPlaceEvent.class, e -> {
            double[] h = hits[e.getPlayer().isSneaking() ? 1 : 0];
            h[0]++;
            h[1] = Math.min(h[1], e.getCursorPosition().y());
            h[2] = Math.max(h[2], e.getCursorPosition().y());
        });
        MinecraftServer.getGlobalEventHandler().addChild(clicks);
        for (int dz = 0; dz <= 1; dz++) for (Bridger.Tech tech : Bridger.Tech.values()) {
            int crossed = 0, fell = 0;
            long ticks = 0, blocks = 0, first = 0, moved = 0, walked = 0, turns = 0, crouched = 0, strafed = 0;
            // ticks between the clicks of a pair (two blocks at one corner) and from pair to pair
            List<Integer> placedAt = new ArrayList<>();
            double within = 0, between = 0, pairs = 0, skill = 0;
            hits[0] = new double[]{0, 9, -9};
            hits[1] = new double[]{0, 9, -9};
            for (int i = 0; i < runs; i++) {
                InstanceContainer in = MinecraftServer.getInstanceManager().createInstanceContainer();
                Games.current().add(in, rule);
                for (int x = -2; x <= GAP + 6; x++) for (int z = -2; z <= dz * (GAP + 6) + 2; z++) {
                    in.loadChunk(x >> 4, z >> 4).join();
                    int along = dz == 0 ? x : Math.max(x, z);
                    if (along <= 2 || along > 2 + GAP) in.setBlock(x, Y, z, Block.STONE);
                }
                Pos start = new Pos(2.5, Y + 1, dz * 2 + 0.5, dz == 0 ? -90f : -45f, 0f);
                Bot bot = new Bot("Bridge" + tech.ordinal() + dz + i, skill());
                bot.spawn(in, start);
                bot.entity().teleport(start).join();
                bot.entity().setItemInHand(net.minestom.server.entity.PlayerHand.MAIN, ItemStack.of(Material.WHITE_WOOL, 64));
                bot.controller().selectHotbar(0);
                BridgeBrain brain = new BridgeBrain(1, dz, GAP, tech);
                bot.setBrain(brain);
                Bridger bridger = brain.context().nav.bridger();
                int t = 0;
                boolean started = false, held = false;
                int seen = 0;
                placedAt.clear();
                Pos last = start;
                for (; t < 1600; t++) {
                    bot.tickBrain();
                    Pos p = bot.entity().getPosition();
                    if (!started && bridger.placed() > 0) { started = true; first += t; }
                    if (bridger.active() && bridger.walking()) {
                        walked++;
                        if (held && (p.yaw() != last.yaw() || p.pitch() != last.pitch())) moved++;
                        if (!held) turns++;
                        held = true;
                        if (bot.entity().isSneaking()) crouched++;
                        if (brain.context().motor.strafe() != 0) strafed++;
                    } else held = false;
                    if (i == 0 && Boolean.getBoolean("lattice.bridges.log")) System.out.println(String.format(Locale.ROOT,
                            "[bridge] %s%d t=%d at %.2f,%.2f yaw %.2f pitch %.2f keys %.0f/%.0f%s%s blocks %d%s", tech, dz, t, p.x(), p.z(),
                            p.yaw(), p.pitch(), brain.context().motor.forward(), brain.context().motor.strafe(),
                            bot.entity().isSneaking() ? " shift" : "", held ? "" : " (aiming)", bridger.placed(), bridger.placed() > seen ? " <-" : ""));
                    while (seen < bridger.placed()) { placedAt.add(t); seen++; }
                    last = p;
                    if (p.y() < Y - 3) { fell++; break; }
                    if (p.x() > 2 + GAP + 0.6 && bot.controller().onGround()) { crossed++; ticks += t; break; }
                }
                skill += brain.context().persona.skill.overall / runs;
                for (int k = 3; k < placedAt.size(); k += 2) {
                    within += placedAt.get(k) - placedAt.get(k - 1);
                    between += placedAt.get(k) - placedAt.get(k - 2);
                    pairs++;
                }
                for (int x = 3; x <= GAP + 2; x++) for (int z = 0; z <= dz * (GAP + 4); z++) if (in.getBlock(x, Y, z).compare(Block.WHITE_WOOL)) blocks++;
                bot.remove();
            }
            System.out.println(String.format(Locale.ROOT, "[bridges] %s %s: crossed %d/%d, fell %d, %.2f cells/s, %.1f blocks placed, "
                            + "first block after %.1f ticks, view moved in %d of %d walking ticks, aimed %.1f times a bridge%s%s",
                    dz == 0 ? "straight" : "diagonal", tech, crossed, runs, fell,
                    crossed == 0 ? 0 : GAP * 20.0 * crossed / ticks, blocks / (double) runs, first / (double) runs, moved, walked,
                    turns / (double) runs, side("standing", hits[0]), side("crouched", hits[1])));
            System.out.println(String.format(Locale.ROOT, "[bridges]    skill %.2f, crouched %.0f%%, strafe key %.0f%% of the walking ticks%s",
                    skill, 100.0 * crouched / walked, 100.0 * strafed / walked, dz == 0 ? "" : String.format(Locale.ROOT,
                    ", %.1f ticks between the two clicks of a corner, %.1f from corner to corner, %.2f blocks/s along the diagonal",
                    within / pairs, between / pairs, Math.sqrt(2) * 20 / (between / pairs))));
        }
        MinecraftServer.getGlobalEventHandler().removeChild(clicks);
        return true;
    }

    /** An average bot, or one of {@code -Dlattice.bridges.skill} (0..1). */
    private static BotSkill skill() {
        BotSkill s = BotSkill.average();
        double of = Double.parseDouble(System.getProperty("lattice.bridges.skill", String.valueOf(s.overall)));
        return new BotSkill(of, s.aim, s.reactionMs, s.cps, s.sensitivity, s.bridgeStyle, s.aggression, s.awareness, s.chattiness);
    }

    private static String side(String how, double[] h) {
        return h[0] == 0 ? "" : String.format(Locale.ROOT, ", %.0f clicks %s at %.2f..%.2f of the side", h[0], how, h[1], h[2]);
    }
}
