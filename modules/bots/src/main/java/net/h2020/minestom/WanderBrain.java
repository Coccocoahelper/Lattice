package net.h2020.minestom;

import net.h2020.minestom.ai.api.bot.AimIntent;

import java.util.Random;

/**
 * The first ported brain: the bot wanders. Every few seconds it picks a random direction and walks that way
 * through the controller (which owns block collision, gravity and step-up) rather than teleporting through walls.
 */
public final class WanderBrain implements BotBrain {

    private final Random rnd;
    private final int every;
    private int clock;
    private float headingYaw;
    private boolean hasHeading;

    public WanderBrain(Random rnd, double step, int everyTicks) {
        this.rnd = rnd; this.every = Math.max(1, everyTicks);
    }

    public WanderBrain() { this(new Random(), 0.25, 20); }

    @Override
    public void tick(Bot bot) {
        if (++clock % every == 0 || !hasHeading) {
            headingYaw = rnd.nextFloat() * 360f - 180f;
            hasHeading = true;
        }
        bot.controller().aimRotation(headingYaw, 0f, AimIntent.NAVIGATE);
        bot.controller().setMovement(1, 0);
    }
}
