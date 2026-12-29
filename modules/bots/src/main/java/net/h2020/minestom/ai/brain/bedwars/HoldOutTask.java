package net.h2020.minestom.ai.brain.bedwars;

import net.h2020.minestom.ai.brain.BedwarsBrain;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.nav.NavOptions;
import net.h2020.minestom.ai.world.Ground;

import java.util.ArrayList;
import java.util.List;

/**
 * Cut off on the last life with nothing to build with: keep to this spot and on the move, a few steps here and there,
 * until somebody comes or a while has passed and the ways off it are worth another look.
 */
public final class HoldOutTask extends BwTask {
    private static final int WHILE = 20 * 8;
    private static final double RANGE = 5;

    private final Location around;
    private long nextStep;

    public HoldOutTask(BedwarsBrain brain, Location around) {
        super(brain);
        this.around = around;
    }

    @Override public String name() { return "holdout"; }

    @Override
    public boolean tick() {
        if (age() > WHILE || ctx.nav.missingBlocks() <= brain.blocks()) return false;
        if (ctx.tick >= nextStep) {
            List<Ground.Cell> spots = new ArrayList<>();
            for (Ground.Cell c : Ground.around(ctx.world(), ctx.pos(), 120))
                if (c.from() != null && c.center(around).distance(around) < RANGE) spots.add(c);
            if (spots.isEmpty()) return true;          // one block: there is only looking around
            ctx.nav.goTo(spots.get(ctx.rng.nextInt(spots.size())).center(around), 0.7, NavOptions.strollOpts());
            nextStep = ctx.tick + 20 + ctx.rng.nextInt(40);
        }
        ctx.nav.tick();
        return true;
    }
}
