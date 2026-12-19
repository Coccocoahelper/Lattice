package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.instance.Instance;
import net.minestom.server.timer.TaskSchedule;

/**
 * The Bed Wars mob gadgets: the Bedbug (a silverfish, 15 seconds) and the Dream Defender (an iron golem, 240
 * seconds). Both carry their label above them and go away when their time is up.
 *
 * <p>The Bukkit version also makes them chase enemy players; Minestom has no built-in mob AI, so the chase is not
 * ported - they stand where they were spawned.
 */
public final class MobGadgets {

    public static final int BEDBUG_TICKS = 15 * 20;
    public static final int DEFENDER_TICKS = 240 * 20;

    private MobGadgets() { }

    public static Entity spawnBedbug(Instance instance, Pos at) {
        return spawn(instance, EntityType.SILVERFISH, at, "Bedbug", BEDBUG_TICKS);
    }

    public static Entity spawnDreamDefender(Instance instance, Pos at) {
        return spawn(instance, EntityType.IRON_GOLEM, at, "Dream Defender", DEFENDER_TICKS);
    }

    static Entity spawn(Instance instance, EntityType type, Pos at, String label, int ticks) {
        Entity e = new Entity(type);
        e.setCustomName(Component.text(label));
        e.setCustomNameVisible(true);
        e.setInstance(instance, at);
        MinecraftServer.getSchedulerManager().buildTask(e::remove).delay(TaskSchedule.tick(ticks)).schedule();
        return e;
    }
}
