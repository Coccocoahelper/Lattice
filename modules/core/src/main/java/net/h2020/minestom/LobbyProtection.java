package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.item.ItemDropEvent;
import net.minestom.server.event.item.PickupItemEvent;
import net.minestom.server.event.player.PlayerBlockInteractEvent;
import net.minestom.server.event.player.PlayerStartFlyingEvent;
import net.minestom.server.event.entity.EntityDamageEvent;
import net.minestom.server.event.Event;

import java.util.Locale;

/** Lobby protection rules ported from main's LobbyManager: no damage/food/drops/pickups/containers/flight. */
public final class LobbyProtection {

    private LobbyProtection() { }

    public static void install(EventNode<Event> events, Games games) {
        events.addListener(EntityDamageEvent.class, event -> {
            if (!(event.getEntity() instanceof Player p)) {
                if (Lobby.isLobbyInstance(event.getEntity().getInstance())
                        && games.gameAt(event.getEntity().getInstance()) == null)
                    event.setCancelled(true);
                return;
            }
            if (!inLobby(p, games)) return;
            event.setCancelled(true);
            String type = event.getDamage().getType() == null ? "" : event.getDamage().getType().key().asString();
            String fam = Lobby.familyOf(p.getInstance());
            Pos spawn = Lobby.spawnFor(fam);
            double floor = spawn == null ? 0 : spawn.y() - 50;
            if (type.contains("void") || p.getPosition().y() < floor) {
                if (spawn != null) p.teleport(spawn);
            }
            p.setFireTicks(0);
        });
        // who is out of a game, or only watches it, hits nobody
        events.addListener(io.github.term4.polyp.api.event.attack.PreAttackEvent.class, event -> {
            if (!(event.attacker() instanceof Player p)) return;
            LatticeGame game = Lobby.gameOf(p);
            if (game != null && (p.getGameMode() == net.minestom.server.entity.GameMode.SPECTATOR || game.isGhost(p)))
                event.cancel();
        });
        events.addListener(ItemDropEvent.class, event -> {
            if (inLobby(event.getPlayer(), games)) event.setCancelled(true);
        });
        events.addListener(PickupItemEvent.class, event -> {
            if (event.getLivingEntity() instanceof Player p && inLobby(p, games)) event.setCancelled(true);
        });
        events.addListener(PlayerBlockInteractEvent.class, event -> {
            if (!inLobby(event.getPlayer(), games)) return;
            if (isProtectedContainer(event.getBlock().name())) event.setCancelled(true);
        });
        events.addListener(PlayerStartFlyingEvent.class, event -> {
            Player p = event.getPlayer();
            if (!inLobby(p, games)) return;
            if (p.getGameMode() == net.minestom.server.entity.GameMode.CREATIVE
                    || p.getGameMode() == net.minestom.server.entity.GameMode.SPECTATOR) return;
            p.setFlying(false);
            p.setAllowFlying(false);
        });
    }

    static boolean inLobby(Player p, Games games) {
        if (p == null || Lobby.isBot(p) || !Lobby.isLobbyInstance(p.getInstance())) return false;
        return games == null || games.gameAt(p.getInstance()) == null;
    }

    private static boolean isProtectedContainer(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        for (String key : new String[]{"chest", "furnace", "dispenser", "dropper", "hopper", "brewing_stand",
                "anvil", "beacon", "crafting_table", "enchanting_table", "trapdoor", "fence_gate", "bed",
                "jukebox", "note_block", "repeater", "comparator", "lever", "daylight_detector", "flower_pot",
                "cake", "barrel", "smoker", "lectern", "stonecutter", "loom", "cartography_table", "grindstone",
                "smithing_table", "composter", "bell", "button"}) {
            if (n.contains(key)) return true;
        }
        return false;
    }
}
