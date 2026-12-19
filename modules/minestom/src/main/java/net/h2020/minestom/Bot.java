package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.network.player.GameProfile;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * A bot: a real Minestom Player with a dead connection (FakeConnection) instead of a client, so it is in the
 * world, in the player list and in the tick like any other player - which is what makes it a target, a body and
 * a name that every other system already understands.
 */
public final class Bot {

    private final UUID uuid;
    private final String name;
    private final Player player;

    public Bot(String name) {
        this.name = name;
        this.uuid = UUID.nameUUIDFromBytes(("lattice-bot:" + name).getBytes(StandardCharsets.UTF_8));
        this.player = new Player(new FakeConnection(), new GameProfile(uuid, name));
    }

    /** A bot with a randomly generated 2020-style username (the Bukkit NameGenerator's roster). */
    public static Bot random(java.util.Random rnd) {
        return new Bot(new NameGenerator(rnd).next());
    }

    public UUID uuid() { return uuid; }
    public String name() { return name; }
    public Player player() { return player; }

    /** Put the bot in a world at a position (waits for the instance switch to complete). */
    public void spawn(Instance instance, Pos at) { player.setInstance(instance, at).join(); }

    public boolean removed() { return player.isRemoved(); }

    public void remove() { player.remove(); }
}
