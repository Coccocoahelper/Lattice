package net.h2020.minestom;

import io.github.term4.polyp.api.event.attack.PreAttackEvent;
import io.github.term4.polyp.api.event.damage.PreDamageEvent;
import io.github.term4.polyp.api.event.projectile.ProjectileHitEvent;
import io.github.term4.polyp.entity.PrimedTnt;
import io.github.term4.polyp.mechanics.attribute.catalog.VanillaPotions;
import io.github.term4.polyp.mechanics.projectile.entities.FishingBobberEntity;
import io.github.term4.polyp.mechanics.projectile.entities.ProjectileEntity;
import io.github.term4.polyp.mechanics.projectile.entities.SplashPotionEntity;
import io.github.term4.polyp.mechanics.projectile.entities.arrow.ArrowEntity;
import io.github.term4.polyp.mechanics.projectile.types.ProjectileTypeConfig;
import io.github.term4.polyp.world.MechanicsWorld;
import io.github.term4.polyp.world.WorldPolicy;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityProjectile;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.metadata.item.SplashPotionMeta;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventNode;
import net.minestom.server.potion.CustomPotionEffect;
import net.minestom.server.potion.PotionEffect;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * No friendly fire, decided before Polyp does anything with a blow. Its last step, Minestom's EntityDamageEvent, is
 * too late: a stronger blow in the half second after another hurt changes the health without that event, and where
 * the event is cancelled the push, the fire and the time of not being hurt again have their effect all the same.
 * Explosions still push team mates, they only do not hurt them.
 */
public final class TeamMates {

    private static final Set<PotionEffect> HARMFUL = Set.of(PotionEffect.INSTANT_DAMAGE, PotionEffect.POISON, PotionEffect.WITHER,
            PotionEffect.SLOWNESS, PotionEffect.WEAKNESS, PotionEffect.BLINDNESS, PotionEffect.HUNGER, PotionEffect.NAUSEA,
            PotionEffect.MINING_FATIGUE);

    private TeamMates() { }

    static void install(EventNode<Event> events, Games games) {
        events.addListener(PreAttackEvent.class, event -> {
            if (mates(games, event.attacker(), event.target())) event.cancel();
        });
        events.addListener(PreDamageEvent.class, event -> {
            if (mates(games, event.source(), event.target())) event.cancel();
        });
        // as in 1.8: an arrow bounces off, a hook goes on, everything else breaks without a push
        events.addListener(ProjectileHitEvent.class, event -> {
            if (!mates(games, event.shooter(), event.target())) return;
            if (event.projectile() instanceof FishingBobberEntity) event.setCancelled(true);
            else event.response(event.projectile() instanceof ArrowEntity ? ProjectileTypeConfig.HitResponse.DEFLECT
                        : ProjectileTypeConfig.HitResponse.DESTROY);
        });
        // a splash that only harms leaves out the thrower's team mates
        WorldPolicy before = WorldPolicy.get();
        WorldPolicy.set(new WorldPolicy() {
            @Override public boolean affects(@NotNull Entity actor, @NotNull Entity target) {
                return before.affects(actor, target) && !(actor instanceof SplashPotionEntity splash
                        && mates(games, splash.getShooter(), target) && harms(splash));
            }
            @Override public boolean sees(@NotNull Player viewer, @NotNull Entity subject) { return before.sees(viewer, subject); }
            @Override public boolean edits(@NotNull Player player, @NotNull MechanicsWorld viewed) { return before.edits(player, viewed); }
            @Override public boolean seesBlocksOf(@NotNull Player viewer, @NotNull MechanicsWorld world) { return before.seesBlocksOf(viewer, world); }
        });
    }

    private static boolean harms(SplashPotionEntity splash) {
        List<CustomPotionEffect> payload = VanillaPotions.payload(((SplashPotionMeta) splash.getEntityMeta()).getItem());
        return !payload.isEmpty() && payload.stream().allMatch(e -> HARMFUL.contains(e.id()));
    }

    private static boolean mates(Games games, Entity source, Entity target) {
        if (source == null || source == target || !(target instanceof Player victim)) return false;
        return games.gameAt(victim.getInstance()) instanceof LatticeGame game && game.sameTeam(owner(source), victim);
    }

    /** The player behind a blow: the attacker, who shot or threw it, who lit the TNT, or who sent the fireball back last. */
    private static Player owner(Entity source) {
        for (int i = 0; source != null && i < 4; i++) {
            if (source instanceof Player p) return p;
            UUID sent = FireballGadget.owner(source);
            if (sent != null) return MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(sent);
            if (source instanceof ProjectileEntity shot) source = shot.getShooter();
            else if (source instanceof PrimedTnt tnt) source = tnt.igniter();
            else if (source instanceof EntityProjectile shot) source = shot.getShooter();
            else return null;
        }
        return null;
    }
}
