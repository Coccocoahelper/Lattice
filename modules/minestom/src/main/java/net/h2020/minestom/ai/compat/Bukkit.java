package net.h2020.minestom.ai.compat;

import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.scheduler.BukkitScheduler;
import net.minestom.server.MinecraftServer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.UUID;
import java.util.logging.Logger;

/** Static server services the AI calls (logger, scheduler, online player lookup). */
public final class Bukkit {

    private static final Logger LOGGER = Logger.getLogger("Lattice");
    private static final BukkitScheduler SCHEDULER = new BukkitScheduler();
    private static final PluginManager PLUGIN_MANAGER = new PluginManager();

    private Bukkit() {}

    public static Logger getLogger() { return LOGGER; }
    public static BukkitScheduler getScheduler() { return SCHEDULER; }
    public static PluginManager getPluginManager() { return PLUGIN_MANAGER; }

    public static Collection<Player> getOnlinePlayers() {
        Collection<Player> out = new ArrayList<>();
        for (net.minestom.server.entity.Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) {
            Player w = Player.of(p);
            if (w != null) out.add(w);
        }
        return out;
    }

    public static Player getPlayer(UUID id) {
        for (net.minestom.server.entity.Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) {
            if (p.getUuid().equals(id)) return Player.of(p);
        }
        return null;
    }

    public static Player getPlayerExact(String name) {
        for (net.minestom.server.entity.Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) {
            if (p.getUsername().equalsIgnoreCase(name)) return Player.of(p);
        }
        return null;
    }

    public static World getWorld(String name) { return null; }

    public static Collection<World> getWorlds() {
        Collection<World> out = new ArrayList<>();
        for (net.minestom.server.instance.Instance inst : MinecraftServer.getInstanceManager().getInstances()) {
            World w = World.of(inst);
            if (w != null) out.add(w);
        }
        return out;
    }

    public static final class PluginManager {
        public void registerEvents(Object listener, Object plugin) { }
    }
}
