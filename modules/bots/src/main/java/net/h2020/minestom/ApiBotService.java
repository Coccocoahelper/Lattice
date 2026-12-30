package net.h2020.minestom;

import net.h2020.api.H2020;
import net.h2020.api.bot.BotProfile;
import net.h2020.api.bot.BotService;
import net.h2020.api.bot.BotSkill;
import net.h2020.api.bot.CheatProfile;
import net.h2020.api.core.Rank;
import net.h2020.minestom.ai.brain.ArenaBrain;
import net.h2020.minestom.ai.brain.BlockInBrain;
import net.h2020.minestom.ai.brain.BridgeBrain;
import net.h2020.minestom.ai.brain.ClutchBrain;
import net.h2020.minestom.ai.brain.DefenceBrain;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.World;
import net.h2020.minestom.ai.motor.Bridger;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;

/**
 * Registers the shared {@link BotService} on Minestom so the practice drills (and other API consumers) can spawn
 * bots with per-drill brains through the same interface the Bukkit port used.
 */
public final class ApiBotService {

    private static final Random RND = new Random();
    private static boolean installed;

    private ApiBotService() { }

    public static synchronized void install() {
        if (installed) return;
        installed = true;
        H2020.register(BotService.class, new Impl());
    }

    private static net.h2020.minestom.Bot raw(net.h2020.api.bot.Bot b) {
        if (b instanceof ApiBot ab) return ab.raw;
        if (b == null || b.player() == null) return null;
        for (net.h2020.minestom.Bot rb : BotRegistry.all())
            if (rb.entity() == b.player()) return rb;
        return null;
    }

    private static net.h2020.minestom.ai.api.bot.BotSkill convert(BotSkill s) {
        if (s == null) return net.h2020.minestom.ai.api.bot.BotSkill.average();
        net.h2020.minestom.ai.api.bot.BotSkill.BridgeStyle style;
        try {
            style = net.h2020.minestom.ai.api.bot.BotSkill.BridgeStyle.valueOf(
                    s.bridgeStyle == null ? "SHIFT" : s.bridgeStyle.name().toUpperCase(Locale.ROOT));
        } catch (Throwable t) { style = net.h2020.minestom.ai.api.bot.BotSkill.BridgeStyle.SHIFT; }
        return new net.h2020.minestom.ai.api.bot.BotSkill(s.overall, s.aim, s.reactionMs, s.cps, s.sensitivity,
                style, s.aggression, s.awareness, s.chattiness);
    }

    private static BotProfile convert(net.h2020.minestom.ai.api.bot.BotProfile p) {
        BotSkill.BridgeStyle style;
        try {
            style = BotSkill.BridgeStyle.valueOf(p.skill.bridgeStyle.name());
        } catch (Throwable t) { style = BotSkill.BridgeStyle.SHIFT; }
        BotSkill skill = new BotSkill(p.skill.overall, p.skill.aim, p.skill.reactionMs, p.skill.cps,
                p.skill.sensitivity, style, p.skill.aggression, p.skill.awareness, p.skill.chattiness);
        return new BotProfile(p.name, p.uuid, "", "", Rank.NONE, "RED", 1, p.pingMs, skill, CheatProfile.NONE);
    }

    private static final class ApiBot implements net.h2020.api.bot.Bot {
        final net.h2020.minestom.Bot raw;
        final BotProfile profile;
        ApiBot(net.h2020.minestom.Bot raw, BotProfile profile) { this.raw = raw; this.profile = profile; }

        @Override public Player player() { return raw.entity(); }
        @Override public BotProfile profile() { return profile; }
        @Override public net.h2020.api.bot.BotController controller() { return null; }
        @Override public net.h2020.api.bot.BotBrain brain() { return null; }
        @Override public void setBrain(net.h2020.api.bot.BotBrain brain) {
            if (brain == null) { raw.setBrain(null); return; }
            if (brain instanceof ApiBrainAdapter aba) { raw.setBrain(aba.build(raw)); return; }
            raw.setBrain(new net.h2020.minestom.BotBrain() {
                @Override public void start(net.h2020.minestom.Bot b) { brain.start(ApiBot.this); }
                @Override public void tick(net.h2020.minestom.Bot b) { brain.tick(ApiBot.this); }
                @Override public void stop(net.h2020.minestom.Bot b) { brain.stop(ApiBot.this); }
            });
        }
        @Override public boolean isRemoved() { return raw.isRemoved(); }
        @Override public void remove() { BotRegistry.remove(raw); }
    }

    /** Adapter that builds the Minestom brain on start and delegates its ticks. */
    private interface BrainFactory { net.h2020.minestom.BotBrain build(net.h2020.minestom.Bot raw); }

    private static final class ApiBrainAdapter implements net.h2020.api.bot.BotBrain {
        private final BrainFactory factory;
        private net.h2020.minestom.BotBrain inner;
        private net.h2020.minestom.Bot rawBot;
        ApiBrainAdapter(BrainFactory factory) { this.factory = factory; }
        net.h2020.minestom.BotBrain build(net.h2020.minestom.Bot raw) {
            this.rawBot = raw;
            this.inner = factory.build(raw);
            return inner;
        }
        @Override public void start(net.h2020.api.bot.Bot bot) {
            net.h2020.minestom.Bot raw = raw(bot);
            if (raw == null) return;
            net.h2020.minestom.BotBrain b = build(raw);
            if (b != null) b.start(raw);
        }
        @Override public void tick(net.h2020.api.bot.Bot bot) {
            if (inner != null && rawBot != null) inner.tick(rawBot);
        }
        @Override public void stop(net.h2020.api.bot.Bot bot) {
            if (inner != null && rawBot != null) inner.stop(rawBot);
            inner = null;
        }
    }

    private static net.h2020.api.bot.BotBrain brain(BrainFactory f) {
        return new ApiBrainAdapter(f);
    }

    private static Bridger.Tech tech(String s) {
        return Bridger.Tech.of(s);
    }

    private static final class Impl implements BotService {
        @Override public BotProfile randomProfile() { return randomProfile(CheatProfile.NONE); }

        @Override public BotProfile randomProfile(CheatProfile cheat) {
            net.h2020.minestom.ai.api.bot.BotSkill rolled =
                    net.h2020.minestom.ai.api.bot.BotSkill.roll(-1, RND);
            NameGenerator names = new NameGenerator(RND);
            String name = names.next();
            for (int i = 0; i < 50 && net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayerByUsername(name) != null; i++)
                name = names.next();
            UUID uuid = UUID.nameUUIDFromBytes(("lattice-bot:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            BotSkill.BridgeStyle style;
            try { style = BotSkill.BridgeStyle.valueOf(rolled.bridgeStyle.name()); }
            catch (Throwable t) { style = BotSkill.BridgeStyle.SHIFT; }
            BotSkill skill = new BotSkill(rolled.overall, rolled.aim, rolled.reactionMs, rolled.cps,
                    rolled.sensitivity, style, rolled.aggression, rolled.awareness, rolled.chattiness);
            return new BotProfile(name, uuid, "", "", Rank.NONE, "RED", 1, 20 + RND.nextInt(90), skill,
                    cheat == null ? CheatProfile.NONE : cheat);
        }

        @Override public net.h2020.api.bot.Bot spawn(BotProfile profile, Pos at) {
            return spawnAt(profile, Lobby.instance(), at);
        }

        @Override public net.h2020.api.bot.Bot spawnAt(BotProfile profile, Instance instance, Pos at) {
            if (profile == null || instance == null || at == null) return null;
            net.h2020.minestom.Bot b = new net.h2020.minestom.Bot(profile.name, convert(profile.skill));
            b.spawn(instance, at);
            b.setBrain(new net.h2020.minestom.ai.brain.LobbyBrain());
            BotRegistry.adopt(b);
            return new ApiBot(b, profile);
        }

        @Override public Collection<net.h2020.api.bot.Bot> bots() {
            List<net.h2020.api.bot.Bot> out = new ArrayList<net.h2020.api.bot.Bot>();
            for (net.h2020.minestom.Bot b : BotRegistry.all()) out.add(new ApiBot(b, convert(b.profile())));
            return out;
        }

        @Override public boolean isBot(Player p) { return p != null && p.isOnline() && Lobby.isBot(p); }

        @Override public net.h2020.api.bot.Bot bot(Player p) {
            if (p == null) return null;
            for (net.h2020.minestom.Bot b : BotRegistry.all())
                if (b.entity() == p) return new ApiBot(b, convert(b.profile()));
            return null;
        }

        @Override public net.h2020.api.bot.BotBrain bridgeBrain(int dx, int dz, int maxBlocks, String technique) {
            return brain(raw -> new BridgeBrain(dx, dz, Math.max(2, maxBlocks), tech(technique)));
        }

        @Override public net.h2020.api.bot.BotBrain bedDefenceBrain(int[][] cells, int bedX, int bedY, int bedZ,
                                                                    boolean indoor) {
            return brain(raw -> new DefenceBrain(cells, bedX, bedY, bedZ, indoor));
        }

        @Override public net.h2020.api.bot.BotBrain blockInBrain(List<int[][]> holes) {
            return brain(raw -> new BlockInBrain(holes));
        }

        @Override public net.h2020.api.bot.BotBrain clutchBrain(Pos home) {
            return brain(raw -> {
                Location loc = null;
                if (home != null) {
                    loc = new Location(World.of(raw.entity().getInstance()),
                            home.x(), home.y(), home.z(), home.yaw(), home.pitch());
                }
                return new ClutchBrain(loc);
            });
        }

        @Override public net.h2020.api.bot.BotBrain arenaBrain() {
            return brain(raw -> new ArenaBrain());
        }

        @Override public net.h2020.api.bot.BotBrain rangedBrain() {
            return brain(raw -> new ArenaBrain().rangedOnly());
        }
    }
}
