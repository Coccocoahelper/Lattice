package net.h2020.minestom.ai;

import net.h2020.minestom.Bot;
import net.h2020.minestom.ai.api.bot.BotController;
import net.h2020.minestom.ai.chat.Chatter;
import net.h2020.minestom.ai.combat.Combat;
import net.h2020.minestom.ai.motor.Motor;
import net.h2020.minestom.ai.nav.Navigator;
import net.h2020.minestom.ai.perception.Gaze;
import net.h2020.minestom.ai.perception.LagView;
import net.h2020.minestom.ai.perception.Perception;
import net.h2020.minestom.ai.world.WorldView;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.World;
import net.h2020.minestom.ai.compat.block.Block;
import net.h2020.minestom.ai.compat.entity.Player;

import java.util.Random;

/** Everything one bot's AI components share: body handles, personality, and the component instances. */
public final class BotContext {
    public final Bot bot;
    public final Player player;
    public final BotController c;
    public final Persona persona;
    public final Random rng;
    public final Motor motor;
    public final Perception perception;
    public final Navigator nav;
    public final Combat combat;
    public final Chatter chat;
    public final Gaze gaze;
    private WorldView wv;
    private World wvWorld;
    /** Brain-local tick counter. */
    public long tick;

    public BotContext(Bot bot) {
        this.bot = bot;
        this.player = bot.player();
        this.c = bot.controller();
        this.persona = BotAI.persona(bot);
        this.rng = new Random(persona.seed ^ System.nanoTime());
        this.motor = new Motor(c, this::world);
        this.perception = new Perception(this);
        this.nav = new Navigator(this);
        this.combat = new Combat(this);
        this.chat = new Chatter(this);
        this.gaze = new Gaze(this);
    }

    /** Non-caching live world view of the bot's current world. */
    public WorldView world() {
        World w = player.getWorld();
        if (wv == null || wvWorld != w) { wv = new WorldView(w, false); wvWorld = w; }
        return wv;
    }

    public Location pos() { return c.position(); }

    public Location eye() {
        Location p = c.position();
        return p.clone().add(0, player.isSneaking() ? 1.54 : 1.62, 0);
    }

    public double health() { return player.getHealth(); }

    /** The bot's simulated ping in ms. */
    public int pingMs() { return bot.profile().pingMs; }

    /** Where another player is as far as this client can tell (delayed by ping). */
    public Location posOf(Player p) { return LagView.at(p, pingMs()); }

    /** The client's own water/lava state: the block its feet are in. */
    public boolean inLiquid() {
        Location at = c.position();
        if (at == null || at.getWorld() == null) return false;
        Block b = at.getWorld().getBlockAt(at.getBlockX(), at.getBlockY(), at.getBlockZ());
        net.h2020.minestom.ai.compat.Material m = b.getType();
        return m == net.h2020.minestom.ai.compat.Material.WATER || m == net.h2020.minestom.ai.compat.Material.STATIONARY_WATER
                || m == net.h2020.minestom.ai.compat.Material.LAVA || m == net.h2020.minestom.ai.compat.Material.STATIONARY_LAVA;
    }

    /** Server tick time in ms of this context (tick * 50). */
    public long nowMs() { return tick * 50L; }
}
