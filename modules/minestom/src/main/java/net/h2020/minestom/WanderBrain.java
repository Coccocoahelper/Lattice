package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;

import java.util.Random;

/**
 * The first ported brain: the bot wanders. Every few seconds it picks a random direction and walks a few blocks
 * that way (teleport steps, since a bot has no client to send movement). Good enough to make lobby bots look
 * alive until the real brains come across.
 */
public final class WanderBrain implements BotBrain {

    private final Random rnd;
    private final double step;
    private final int every;
    private int clock;
    private Vec heading = new Vec(0, 0, 0);

    public WanderBrain(Random rnd, double step, int everyTicks) {
        this.rnd = rnd; this.step = step; this.every = everyTicks;
    }

    public WanderBrain() { this(new Random(), 0.25, 20); }

    @Override
    public void tick(Bot bot) {
        if (++clock % every == 0 || heading.length() < 1.0E-6) {
            double a = rnd.nextDouble() * Math.PI * 2;
            heading = new Vec(Math.cos(a) * step, 0, Math.sin(a) * step);
        }
        Pos p = bot.entity().getPosition();
        bot.entity().teleport(new Pos(p.x() + heading.x(), p.y(), p.z() + heading.z(), p.yaw(), p.pitch()));
    }
}
