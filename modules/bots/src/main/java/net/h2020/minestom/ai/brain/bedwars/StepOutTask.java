package net.h2020.minestom.ai.brain.bedwars;

import net.h2020.minestom.ai.brain.BedwarsBrain;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.nav.NavOptions;

import java.util.ArrayList;
import java.util.List;

/**
 * Shut in and no route from here to where the bot wants to go: dig to any open place a few blocks away first. The way on
 * is looked for from there, which a search that begins in a hole often runs out of steps for.
 */
public final class StepOutTask extends BwTask {
    private Location to;
    private int tries;

    public StepOutTask(BedwarsBrain brain) { super(brain); }

    @Override public String name() { return "stepout"; }

    @Override
    public boolean tick() {
        if (!brain.shutIn() || age() > 20 * 20 || tries > 4) return false;
        if (to == null) {
            Location me = ctx.pos();
            int x = me.getBlockX(), y = (int) Math.floor(me.getY() + 0.01), z = me.getBlockZ();
            List<Location> open = new ArrayList<>();
            for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) for (int dy = 1; dy >= -1; dy--)
                if (Math.max(Math.abs(dx), Math.abs(dz)) >= 2 && ctx.world().standable(x + dx, y + dy, z + dz))
                    open.add(new Location(me.getWorld(), x + dx + 0.5, y + dy, z + dz + 0.5));
            if (open.isEmpty()) return false;
            to = open.get(ctx.rng.nextInt(open.size()));
        }
        ctx.nav.goTo(to, 0.8, digging(NavOptions.walk()));
        ctx.nav.tick();
        if (ctx.nav.failed()) { tries++; to = null; }
        return !ctx.nav.arrived();
    }
}
