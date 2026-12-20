package net.h2020.minestom;

import net.h2020.minestom.ai.api.bot.AimIntent;
import net.h2020.minestom.ai.util.AIMath;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;

/**
 * A brain that walks the bot toward the nearest player in its instance, within range. Movement goes through the
 * controller's collided body step instead of teleporting, so walls and blocks stop it like any other bot.
 */
public final class FollowBrain implements BotBrain {

    private final double range;

    public FollowBrain(double range, double step) { this.range = range; }
    public FollowBrain() { this(16.0, 0.25); }

    @Override
    public void tick(Bot bot) {
        if (bot.entity().getInstance() == null) return;
        Player near = null;
        double best = range * range;
        for (Player p : bot.entity().getInstance().getPlayers()) {
            if (p == bot.entity()) continue;
            double d = p.getPosition().distanceSquared(bot.entity().getPosition());
            if (d < best) { best = d; near = p; }
        }
        if (near == null) { bot.controller().setMovement(0, 0); return; }
        Pos from = bot.entity().getPosition(), to = near.getPosition();
        double dx = to.x() - from.x(), dz = to.z() - from.z();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.2) { bot.controller().setMovement(0, 0); return; }
        bot.controller().aimRotation(AIMath.yawOf(dx, dz), 0f, AimIntent.NAVIGATE);
        bot.controller().setMovement(1, 0);
    }
}
