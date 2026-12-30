package net.h2020.minestom;

import io.github.term4.polyp.mechanics.attribute.defense.ProtectionCategory;
import io.github.term4.polyp.mechanics.damage.types.DamageType;
import io.github.term4.polyp.mechanics.damage.types.DamageTypeConfig;
import io.github.term4.polyp.mechanics.projectile.ProjectileConfig;
import io.github.term4.polyp.mechanics.projectile.types.Arrow;
import io.github.term4.polyp.mechanics.projectile.types.ProjectileTypeConfig;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.timer.TaskSchedule;

import java.util.Locale;
import java.util.Set;

/**
 * What an arrow does to somebody. Polyp gives everything that flies the type {@code generic}, and then a death by an
 * arrow cannot be told from any other; here an arrow has its own type, as in vanilla.
 */
public final class ArrowDamage extends DamageType {

    public static final Key KEY = Key.key("minecraft:arrow");
    public static final ArrowDamage INSTANCE = new ArrowDamage();

    private ArrowDamage() {
        super(KEY, "Arrow", net.minestom.server.entity.damage.DamageType.ARROW,
                ((DamageTypeConfig.Builder) DamageTypeConfig.builder(KEY).baseAmount(0d)).build());
    }

    @Override
    public Set<ProtectionCategory> protectionCategories() { return Set.of(ProtectionCategory.PROJECTILE); }

    /** The same projectiles, with arrows that say what they are. */
    public static ProjectileConfig in(ProjectileConfig base) {
        ProjectileTypeConfig arrow = base.typeConfig(Arrow.KEY);
        if (arrow == null) return base;
        return base.toBuilder().typeConfigs(((ProjectileTypeConfig.Builder) arrow.toBuilder().damageType(INSTANCE)).build()).build();
    }

    /** Tells the shooter how much health is left, one tick later when the damage is done. {@code name} with its colour. */
    public static void tell(Player shooter, Player victim, String name) {
        MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (!victim.isOnline() || victim.isDead() || victim.getHealth() <= 0) return;
            shooter.sendMessage(Component.text(name + "\u00a77 is on \u00a7c"
                    + String.format(Locale.ROOT, "%.1f", victim.getHealth()) + "\u00a77 HP!"));
        }).delay(TaskSchedule.tick(1)).schedule();
    }
}
