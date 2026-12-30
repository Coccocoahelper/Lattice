package net.h2020.minestom;

import net.h2020.minestom.ai.MinestomController;
import net.h2020.minestom.ai.api.bot.BotProfile;
import net.h2020.minestom.ai.api.bot.BotSkill;
import net.h2020.minestom.ai.compat.entity.Player;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.PlayerSkin;
import net.minestom.server.instance.Instance;
import net.minestom.server.network.player.GameProfile;
import net.minestom.server.network.packet.server.play.PlayerInfoUpdatePacket;
import net.minestom.server.utils.PacketSendingUtils;

import java.util.EnumSet;
import java.util.List;

import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.UUID;

/**
 * A bot: a real Minestom Player with a dead connection (FakeConnection) instead of a client, so it is in the
 * world, in the player list and in the tick like any other player - which is what makes it a target, a body and
 * a name that every other system already understands.
 */
public final class Bot {

    private final UUID uuid;
    private final String name;
    private final net.minestom.server.entity.Player entity;
    private final Player player;
    private final BotProfile profile;
    private final BotSkill skill;
    private final MinestomController controller;
    private final PlayerSkin skin;

    public Bot(String name) {
        this(name, BotSkill.average());
    }

    public Bot(String name, BotSkill skill) {
        this.name = name;
        this.uuid = UUID.nameUUIDFromBytes(("lattice-bot:" + name).getBytes(StandardCharsets.UTF_8));
        this.skill = skill == null ? BotSkill.average() : skill;
        long seed = uuid.getMostSignificantBits() ^ uuid.getLeastSignificantBits();
        int ping = 20 + new Random(seed ^ 0x5a5aL).nextInt(90);
        this.profile = new BotProfile(name, uuid, ping, this.skill);
        this.skin = BotSkins.pick();
        this.entity = new BotPlayer(new FakeConnection(), new GameProfile(uuid, name));
        // The bot is a real Minestom Player, so Polyp's attack/damage/knockback systems treat it like any
        // player. Minestom does not move players server-side (clients do), so the controller is its fake client:
        // it consumes the entity velocity Polyp writes (blocks/second) as per-tick motion. Keep Minestom's own
        // player physics off so it does not also drag/gravity the same velocity field.
        this.entity.setHasPhysics(false);
        this.entity.setNoGravity(true);
        if (this.skin != null) this.entity.setSkin(this.skin);
        this.entity.refreshLatency(ping);
        this.player = Player.of(entity).bindBot(this);
        this.controller = new MinestomController(this);
    }

    /** A bot with a randomly generated 2020-style username (the Bukkit NameGenerator's roster). */
    public static Bot random(java.util.Random rnd) {
        return random(rnd, null);
    }

    public static Bot random(java.util.Random rnd, BotSkill skill) {
        // the id comes from the name, so two bots of one name would be one player
        NameGenerator names = new NameGenerator(rnd);
        String name = names.next();
        for (int i = 0; i < 50 && net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayerByUsername(name) != null; i++)
            name = names.next();
        return new Bot(name, skill);
    }

    public UUID uuid() { return uuid; }
    public String name() { return name; }

    /** The compat view of the player (what the AI code sees). */
    public Player player() { return player; }

    /** The raw Minestom player entity. */
    public net.minestom.server.entity.Player entity() { return entity; }

    public BotProfile profile() { return profile; }
    public MinestomController controller() { return controller; }

    /** Put the bot in a world at a position (waits for the instance switch to complete). */
    public void spawn(Instance instance, Pos at) {
        if (instance == null || at == null) return;
        if (entity.getInstance() != null) { entity.teleport(at); return; }
        entity.setInstance(instance, at).join();
        MinecraftServerPlayers.trackBot(entity);
        if (skin != null) {
            // after the instance exists this also broadcasts the tab-list add with the textures to real viewers
            entity.setSkin(skin);
        } else {
            broadcastAdd();
        }
    }

    /** Player-info add for real viewers when no skin is available (setSkin would not broadcast). */
    private void broadcastAdd() {
        PlayerInfoUpdatePacket.Entry entry = new PlayerInfoUpdatePacket.Entry(
                uuid, name, List.of(), true, profile.pingMs, entity.getGameMode(), null, null, 0, true);
        PacketSendingUtils.broadcastPlayPacket(
                new PlayerInfoUpdatePacket(EnumSet.allOf(PlayerInfoUpdatePacket.Action.class), List.of(entry)));
    }

    public PlayerSkin skin() { return skin; }

    private BotBrain brain;
    public void mirrorGroundForTracker(boolean ground) {
        if (entity instanceof BotPlayer bp) bp.setGroundFlag(ground);
    }

    private String cheat = "NONE";

    public BotBrain brain() { return brain; }
    public String cheat() { return cheat; }
    public void setCheat(String cheat) { this.cheat = cheat == null ? "NONE" : cheat.toUpperCase(java.util.Locale.ROOT); }

    /** Set the bot's brain (stops the old one); null makes it stand still. */
    public void setBrain(BotBrain b) {
        if (brain != null) brain.stop(this);
        brain = b;
        if (brain != null) brain.start(this);
    }

    /** One tick of the bot's brain, if it has one. */
    public void tickBrain() {
        if (brain != null) brain.tick(this);
        controller.tickBody();
    }

    public boolean removed() { return entity.isRemoved(); }
    public boolean isRemoved() { return entity.isRemoved(); }

    public void remove() {
        if (brain != null) {
            BotBrain b = brain;
            brain = null;
            try { b.stop(this); } catch (Throwable ignored) { }
        }
        if (!entity.isRemoved()) entity.remove();
        MinecraftServerPlayers.untrackBot(entity);
        net.h2020.minestom.ai.BotEvents.left(entity);
    }
}
