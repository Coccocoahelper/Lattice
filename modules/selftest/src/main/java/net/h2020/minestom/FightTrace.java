package net.h2020.minestom;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;


import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.entity.EntityDamageEvent;
import net.minestom.server.event.player.PlayerHandAnimationEvent;

/**
 * With {@code -Dlattice.botgame.fights=<file>}: one line per tick for every bot with an enemy within eight blocks, with
 * where it stands and looks and whether it swung or was hurt.
 */
final class FightTrace {

    private final PrintWriter out;
    private final int game;
    private final Map<UUID, Integer> marks = new HashMap<>();
    private final EventNode<Event> node = EventNode.all("fight-trace");

    FightTrace(int game) {
        this.game = game;
        String file = System.getProperty("lattice.botgame.fights");
        PrintWriter w = null;
        if (file != null) try {
            w = new PrintWriter(Files.newBufferedWriter(Path.of(file), StandardOpenOption.CREATE, StandardOpenOption.APPEND));
        } catch (IOException e) {
            System.out.println("[botgame] fight trace: " + e);
        }
        out = w;
        if (out == null) return;
        node.addListener(PlayerHandAnimationEvent.class, e -> marks.merge(e.getPlayer().getUuid(), 1, (a, b) -> a | b));
        node.addListener(EntityDamageEvent.class, e -> marks.merge(e.getEntity().getUuid(), 2, (a, b) -> a | b));
        MinecraftServer.getGlobalEventHandler().addChild(node);
    }

    void tick(List<Bot> bots, int t, Function<Bot, String> team, Predicate<Bot> in) {
        if (out == null) return;
        for (Bot b : bots) {
            Player p = b.entity();
            if (!in.test(b) || p.isDead()) continue;
            Bot enemy = null;
            double best = 64;
            for (Bot o : bots) {
                if (o == b || !in.test(o) || o.entity().isDead() || team.apply(o).equals(team.apply(b))) continue;
                double d = o.entity().getPosition().distanceSquared(p.getPosition());
                if (d < best) { best = d; enemy = o; }
            }
            if (enemy == null) continue;
            Pos a = p.getPosition(), e = enemy.entity().getPosition();
            out.println(String.format(Locale.ROOT, "%d,%d,%s,%s,%.3f,%.3f,%.3f,%.2f,%.2f,%.3f,%.3f,%.3f,%d,%d,%d,%d,%s,%s", game, t, b.name(),
                    enemy.name(), a.x(), a.y(), a.z(), a.yaw(), a.pitch(), e.x(), e.y(), e.z(), marks.getOrDefault(p.getUuid(), 0),
                    p.isOnGround() ? 1 : 0, p.isSprinting() ? 1 : 0, p.isUsingItem() ? 1 : 0, p.getItemInMainHand().material().key().value(), doing(b)));
        }
        marks.clear();
    }

    private static String doing(Bot b) {
        if (!(b.brain() instanceof net.h2020.minestom.ai.brain.BaseBrain brain) || brain.context() == null) return "-";
        var ctx = brain.context();
        return (ctx.combat.engaged() ? ctx.combat.doing() : "no fight") + "/" + ctx.nav.describe().replace(',', ' ');
    }

    void close() {
        if (out == null) return;
        MinecraftServer.getGlobalEventHandler().removeChild(node);
        out.close();
    }
}
