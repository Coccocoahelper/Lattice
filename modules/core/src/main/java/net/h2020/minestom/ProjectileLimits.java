package net.h2020.minestom;

import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.entity.EntitySpawnEvent;
import net.minestom.server.instance.Instance;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.timer.TaskSchedule;

import java.util.Set;

/**
 * Takes away what was thrown or shot and will never hit anything: under the world, stopped at the edge of the loaded
 * chunks (nothing moves there, so it would hang in the air), or in flight for longer than any throw takes.
 */
final class ProjectileLimits {

    private static final Set<EntityType> FLYING = Set.of(EntityType.SNOWBALL, EntityType.EGG, EntityType.ENDER_PEARL,
            EntityType.ARROW, EntityType.FIREBALL, EntityType.SMALL_FIREBALL, EntityType.SPLASH_POTION,
            EntityType.EXPERIENCE_BOTTLE, EntityType.FISHING_BOBBER);
    /** Ticks between two looks at one projectile. */
    private static final int EVERY = 10;
    /** An arrow lies for a minute, as in 1.8; nothing else flies for longer than a quarter of one. */
    private static final int ARROW_TICKS = 1200, TICKS = 300;

    private ProjectileLimits() { }

    static void install(EventNode<Event> events) {
        events.addListener(EntitySpawnEvent.class, event -> {
            Entity e = event.getEntity();
            if (!FLYING.contains(e.getEntityType())) return;
            Pos[] last = {null};
            int[] ticks = {0};
            // the world's scheduler: an arrow in the ground does not run its own
            event.getInstance().scheduler().submitTask(() -> {
                if (e.isRemoved()) return TaskSchedule.stop();
                if (over(e, last[0], ticks[0])) { e.remove(); return TaskSchedule.stop(); }
                last[0] = e.getPosition();
                ticks[0] += EVERY;
                return TaskSchedule.tick(EVERY);
            });
        });
    }

    private static boolean over(Entity e, Pos last, int ticks) {
        Instance in = e.getInstance();
        if (in == null) return false;
        Pos at = e.getPosition();
        if (at.y() < in.getCachedDimensionType().minY()) return true;
        if (ticks > (e.getEntityType() == EntityType.ARROW ? ARROW_TICKS : TICKS)
                && e.getEntityType() != EntityType.FISHING_BOBBER) return true;
        // still at speed but not moving: the next chunk is not loaded
        Pos next = at.add(e.getVelocity().div(20));
        return last != null && last.samePoint(at) && !in.isChunkLoaded(next);
    }
}
