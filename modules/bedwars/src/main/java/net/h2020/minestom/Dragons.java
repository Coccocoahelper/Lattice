package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Sudden Death ender dragons, one per surviving team (two with Dragon Buff), ported from the Bukkit
 * {@code Dragons}. Minestom has no dragon AI, so this steers them itself: every 10 ticks a dragon steps toward
 * the nearest enemy in range, or orbits mid when nobody is near.
 */
final class Dragons {

    private static final class Dragon {
        final Entity entity;
        final String team;
        final double phase;
        Dragon(Entity entity, String team, double phase) {
            this.entity = entity;
            this.team = team;
            this.phase = phase;
        }
    }

    private final BedwarsGame g;
    private final Map<Entity, Dragon> dragons = new LinkedHashMap<Entity, Dragon>();
    private final Random random = new Random();

    Dragons(BedwarsGame g) { this.g = g; }

    void spawnAll() {
        for (String team : g.aliveTeams()) {
            int n = g.upgradeLevel(team, Upgrades.DRAGON_BUFF) > 0 ? 2 : 1;
            for (int i = 0; i < n; i++) spawn(team);
        }
    }

    private void spawn(String team) {
        Pos mid = g.midPoint();
        Pos at = new Pos(mid.x() + random.nextInt(41) - 20, mid.y() + 30 + random.nextInt(10),
                mid.z() + random.nextInt(41) - 20);
        Entity d = new Entity(EntityType.ENDER_DRAGON);
        d.setNoGravity(true);
        d.setTag(net.minestom.server.tag.Tag.String("bw_label"), TeamColors.coloredName(team) + " Dragon");
        d.setCustomName(Component.text(TeamColors.coloredName(team) + " Dragon"));
        d.setCustomNameVisible(false);
        d.setInstance(g.arena().instance(), at);
        dragons.put(d, new Dragon(d, team, random.nextDouble() * Math.PI * 2));
    }

    int count() { return dragons.size(); }

    void tick() {
        if (dragons.isEmpty() || g.ticks() % 10 != 0) return;
        Pos mid = g.midPoint();
        for (Dragon d : new ArrayList<Dragon>(dragons.values())) {
            if (d.entity.isRemoved()) { dragons.remove(d.entity); continue; }
            Player best = null;
            double bestD = 90 * 90;
            for (Map.Entry<String, List<UUID>> e : g.teams().entrySet()) {
                if (e.getKey().equals(d.team)) continue;
                for (UUID id : e.getValue()) {
                    Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
                    if (p == null || p.getInstance() != g.arena().instance()) continue;
                    double dist = p.getPosition().distance(d.entity.getPosition());
                    if (dist < bestD) { bestD = dist; best = p; }
                }
            }
            Pos cur = d.entity.getPosition();
            // vanilla dragons damage players they fly into; Minestom has no dragon AI, so apply the contact bite
            if (best != null && bestD <= 9.0 && g.ticks() % 20 == 0) {
                try {
                    best.damage(new net.minestom.server.entity.damage.Damage(
                            net.minestom.server.registry.RegistryKey.of("minecraft:mob_attack"),
                            d.entity, d.entity, cur, 2.5f));
                } catch (Throwable ignored) { }
            }
            Pos next;
            if (best != null && bestD <= 60 * 60 && random.nextInt(3) != 0) {
                double dx = best.getPosition().x() - cur.x();
                double dy = best.getPosition().y() + 2 - cur.y();
                double dz = best.getPosition().z() - cur.z();
                double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (len < 1e-4) continue;
                next = new Pos(cur.x() + dx / len, cur.y() + dy / len, cur.z() + dz / len, cur.yaw(), cur.pitch());
            } else {
                double angle = g.ticks() / 40.0 + d.phase;
                next = new Pos(mid.x() + Math.cos(angle) * 25, mid.y() + 20 + Math.sin(angle * 1.7) * 6,
                        mid.z() + Math.sin(angle) * 25, cur.yaw(), cur.pitch());
            }
            d.entity.teleport(next);
        }
    }

    void clear() {
        for (Entity e : dragons.keySet()) if (!e.isRemoved()) e.remove();
        dragons.clear();
    }
}
