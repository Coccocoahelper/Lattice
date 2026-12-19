package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;

/**
 * A brain that walks the bot toward the nearest player in its instance, within range, in 0.25-block teleport
 * steps - the simple chase every bot brain needs and a first test for the brain loop.
 */
public final class FollowBrain implements BotBrain {

    private final double range;
    private final double step;

    public FollowBrain(double range, double step) { this.range = range; this.step = step; }
    public FollowBrain() { this(16.0, 0.25); }

    @Override
    public void tick(Bot bot) {
        Player near = null;
        double best = range * range;
        for (Player p : bot.entity().getInstance().getPlayers()) {
            if (p == bot.entity()) continue;
            double d = p.getPosition().distanceSquared(bot.entity().getPosition());
            if (d < best) { best = d; near = p; }
        }
        if (near == null) return;
        Pos from = bot.entity().getPosition(), to = near.getPosition();
        double dx = to.x() - from.x(), dz = to.z() - from.z();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.2) return;
        Vec stepV = new Vec(dx / len * step, 0, dz / len * step);
        bot.entity().teleport(new Pos(from.x() + stepV.x(), from.y(), from.z() + stepV.z(), from.yaw(), from.pitch()));
    }
}
