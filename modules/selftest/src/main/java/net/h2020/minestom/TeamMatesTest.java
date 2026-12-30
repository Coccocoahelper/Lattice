package net.h2020.minestom;

import io.github.term4.polyp.Polyp;
import io.github.term4.polyp.api.event.damage.DamageAppliedEvent;
import io.github.term4.polyp.api.event.explosion.TntPrimeEvent;
import io.github.term4.polyp.mechanics.explosion.ExplosionSystem;
import io.github.term4.polyp.world.MechanicsWorld;
import net.h2020.minestom.via.LegacyTestClient;
import net.minestom.server.MinecraftServer;
import net.minestom.server.component.DataComponents;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.Player;
import net.minestom.server.event.EventNode;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.enchant.Enchantment;
import net.minestom.server.potion.Potion;
import net.minestom.server.potion.PotionEffect;
import net.minestom.server.potion.PotionType;
import net.minestom.server.registry.RegistryKey;
import net.minestom.server.timer.TaskSchedule;

import static net.h2020.minestom.PlayTest.await;
import static net.h2020.minestom.PlayTest.check;
import static net.h2020.minestom.PlayTest.onTick;

/**
 * What one player of a team can do to the other with everything that hurts or pushes, and that the same still works on
 * an opponent. Three 1.8 connections on a platform high over a running game: two of one team and one of another.
 */
final class TeamMatesTest {

    private interface Act { void go() throws Exception; }

    private final String mode;
    private final LatticeGame game;
    private final LegacyTestClient[] clients;
    private final Player mate, victim, foe;
    private final Pos spot;

    /** Health the victim lost to its team mate, to the opponent and to everything else since the last reset. */
    private volatile float byMate, byFoe, byOther;
    private volatile int burning;
    private float health = 20f;

    private TeamMatesTest(String mode, LatticeGame game, LegacyTestClient[] clients, Player[] players) {
        this.mode = mode;
        this.game = game;
        this.clients = clients;
        this.mate = players[0];
        this.victim = players[1];
        this.foe = players[2];
        Pos at = mate.getPosition();
        this.spot = new Pos(at.blockX() + 0.5, Math.min(230, at.blockY() + 60), at.blockZ() + 0.5, 0, 0);
    }

    static void run(String mode) throws Exception {
        try (LegacyTestClient a = new LegacyTestClient("PlayOne"); LegacyTestClient b = new LegacyTestClient("PlayTwo");
             LegacyTestClient c = new LegacyTestClient("PlayFoe")) {
            LegacyTestClient[] clients = {a, b, c};
            Player[] players = {PlayTest.player("PlayOne"), PlayTest.player("PlayTwo"), PlayTest.player("PlayFoe")};
            LatticeGame game = null;
            for (int go = 0; go < 3; go++) {
                for (int i = 0; i < 3; i++) game = PlayTest.join(clients[i], players[i], mode);
                LatticeGame now = game;
                await(() -> now.gameState().equals("PLAYING"), 50);
                Thread.sleep(800);
                if (game instanceof BedwarsGame bw) apart(bw, players);
                if (sides(game, players)) break;
                for (LegacyTestClient x : clients) { x.say("/lobby"); Thread.sleep(300); x.say("/lobby"); }
                Thread.sleep(1000);
            }
            boolean fit = sides(game, players);
            check(fit, mode + ": two of one team and one of another, " + PlayTest.side(game, players[0]) + ", "
                    + PlayTest.side(game, players[1]) + ", " + PlayTest.side(game, players[2]));
            if (!fit) return;
            Thread.sleep(6000);
            new TeamMatesTest(mode, game, clients, players).all();
        }
    }

    /** In teams of three and four all come onto one team: the third changes places with somebody of another. */
    private static void apart(BedwarsGame g, Player[] p) {
        String all = g.teamOf(p[0].getUuid());
        if (all == null || !all.equals(g.teamOf(p[1].getUuid())) || !all.equals(g.teamOf(p[2].getUuid()))) return;
        onTick(() -> {
            for (var team : g.teams().entrySet()) {
                if (team.getKey().equals(all) || team.getValue().isEmpty()) continue;
                java.util.UUID other = team.getValue().set(0, p[2].getUuid());
                java.util.Collections.replaceAll(g.teams().get(all), p[2].getUuid(), other);
                return null;
            }
            return null;
        });
    }

    private static boolean sides(LatticeGame g, Player[] p) {
        String one = PlayTest.side(g, p[0]);
        return one != null && one.equals(PlayTest.side(g, p[1])) && PlayTest.side(g, p[2]) != null && !one.equals(PlayTest.side(g, p[2]));
    }

    private void all() throws Exception {
        onTick(() -> {
            for (int x = -4; x <= 4; x++) for (int z = -4; z <= 8; z++) for (int y = -3; y < 0; y++)
                game.instance().setBlock(spot.add(x, y, z), Block.OBSIDIAN);
            return null;
        });
        EventNode<net.minestom.server.event.Event> node = EventNode.all("team-mates-test");
        node.addListener(DamageAppliedEvent.class, e -> { if (e.target() == victim) lost(e.source()); });
        MinecraftServer.getGlobalEventHandler().addChild(node);
        var watch = MinecraftServer.getSchedulerManager().buildTask(() -> {
            lost(null);
            burning = Math.max(burning, victim.getFireTicks());
        }).repeat(TaskSchedule.tick(1)).schedule();
        try {
            whileHurting();
            window();
            ways();
        } finally {
            watch.cancel();
            MinecraftServer.getGlobalEventHandler().removeChild(node);
        }
        check(game.gameState().equals("PLAYING"), mode + ": the game was still on, " + game.gameState());
    }

    private void lost(Entity source) {
        float now = victim.getHealth(), gone = health - now;
        health = now;
        if (gone <= 0) return;
        if (source == mate) byMate += gone;
        else if (source == foe) byFoe += gone;
        else byOther += gone;
    }

    /** Everybody whole and in place: {@code by} where the blow comes from, the victim {@code apart} blocks south of it. */
    private void reset(Player by, double apart, float pitch, ItemStack item) throws Exception {
        Player idle = by == mate ? foe : mate;
        onTick(() -> {
            for (Entity e : new java.util.ArrayList<>(game.instance().getEntities()))
                if (!(e instanceof Player) && e.getPosition().distance(spot) < 14) e.remove();
            for (int x = -4; x <= 4; x++) for (int z = -4; z <= 8; z++) for (int y = 0; y < 8; y++)
                if (!game.instance().getBlock(spot.add(x, y, z)).air()) game.instance().setBlock(spot.add(x, y, z), Block.AIR);
            by.teleport(spot.withView(0, pitch));
            victim.teleport(spot.add(0, 0, apart).withView(180, 0));
            idle.teleport(spot.add(-3, 0, apart - 1).withView(-90, 0));
            return null;
        });
        Thread.sleep(900); // older than any time of not being hurt again
        onTick(() -> {
            for (Player p : new Player[]{mate, victim, foe}) {
                p.clearEffects();
                p.setFireTicks(0);
                p.setHealth(20f);
                p.setFood(10); // no healing by itself
                p.setFoodSaturation(0);
            }
            by.getInventory().setItemStack(4, item);
            by.getInventory().setItemStack(9, ItemStack.of(Material.ARROW, 16));
            health = 20f;
            byMate = byFoe = byOther = 0;
            burning = 0;
            return null;
        });
        client(by).hold(4);
        client(by).moveTo(spot.x(), spot.y(), spot.z(), 0, pitch, true);
        client(victim).moveTo(spot.x(), spot.y(), spot.z() + apart, 180, 0, true);
        Thread.sleep(150);
        client(victim).pushes = 0;
        client(victim).pushed = 0;
    }

    private LegacyTestClient client(Player p) { return clients[p == mate ? 0 : p == victim ? 1 : 2]; }

    private void hit(Player by) throws Exception { client(by).entity(victim.getEntityId(), 1); }

    private static ItemStack with(Material m, Object... enchants) {
        EnchantmentList list = EnchantmentList.EMPTY;
        for (int i = 0; i < enchants.length; i += 2) {
            @SuppressWarnings("unchecked") RegistryKey<Enchantment> key = (RegistryKey<Enchantment>) enchants[i];
            list = list.with(key, (Integer) enchants[i + 1]);
        }
        return ItemStack.of(m).with(DataComponents.ENCHANTMENTS, list);
    }

    /** A strong blow while something else is hurting the victim: right after each hurt, and once more a little later. */
    private void whileHurting() throws Exception {
        String[] states = {"nothing", "fire", "lava", "poison", "a fall", "hunger", "an opponent's fist"};
        for (String state : states) {
            if (state.equals("hunger") && game instanceof BedwarsGame) continue; // there is none
            reset(mate, 2, 10, ItemStack.of(Material.DIAMOND_SWORD));
            LegacyTestClient v = client(victim);
            double x = spot.x(), y = spot.y(), z = spot.z() + 2;
            switch (state) {
                case "fire" -> onTick(() -> { victim.setFireTicks(200); return null; });
                case "lava" -> onTick(() -> { game.instance().setBlock(spot.add(0, 0, 2), Block.LAVA); return null; });
                case "poison" -> onTick(() -> { victim.addEffect(new Potion(PotionEffect.POISON, 1, 200)); return null; });
                case "a fall" -> {
                    for (double up = 0; up <= 7; up += 0.5) { v.moveTo(x, y + up, z, 180, 0, false); Thread.sleep(50); }
                    for (double up = 7; up > 0; up -= 0.5) { v.moveTo(x, y + up, z, 180, 0, false); Thread.sleep(50); }
                    v.moveTo(x, y, z, 180, 0, true);
                }
                case "hunger" -> onTick(() -> { victim.setFood(0); return null; });
                case "an opponent's fist" -> {
                    onTick(() -> { foe.teleport(spot.add(2, 0, 2).withView(90, 10)); foe.getInventory().setItemStack(4, ItemStack.AIR); return null; });
                    Thread.sleep(300);
                    client(foe).hold(4);
                    Thread.sleep(100);
                    hit(foe);
                }
                default -> { }
            }
            int blows = 0;
            // poison is an effect that takes no health here
            boolean quiet = state.equals("nothing") || state.equals("poison"), seen = quiet;
            for (int i = 0; i < 3; i++) {
                float before = byOther + byFoe;
                if (!quiet && (i == 0 || !state.equals("a fall") && !state.equals("an opponent's fist") && !state.equals("hunger"))) {
                    if (i == 0) await(() -> byOther + byFoe > 0, 7);
                    else await(() -> byOther + byFoe > before, 2);
                    seen |= byOther + byFoe > 0;
                }
                hit(mate);
                blows++;
                Thread.sleep(quiet ? 600 : 250);
            }
            check(seen, mode + ": the victim is being hurt by " + state + ", " + (byOther + byFoe));
            check(byMate == 0, mode + ": " + blows + " blows of a team mate during " + state + " take " + byMate + " health");
        }
        reset(foe, 2, 10, ItemStack.of(Material.DIAMOND_SWORD));
        onTick(() -> { victim.setFireTicks(200); return null; });
        await(() -> byOther > 0, 3);
        hit(foe);
        Thread.sleep(300);
        check(byFoe > 0, mode + ": a blow of an opponent during fire takes " + byFoe + " health");
    }

    /** A blow that is refused must not keep the opponent's next one off either. */
    private void window() throws Exception {
        reset(mate, 2, 10, ItemStack.of(Material.DIAMOND_SWORD));
        onTick(() -> { foe.teleport(spot.add(2, 0, 2).withView(90, 10)); foe.getInventory().setItemStack(4, ItemStack.of(Material.WOODEN_SWORD)); return null; });
        Thread.sleep(300);
        client(foe).hold(4);
        Thread.sleep(100);
        hit(mate);
        Thread.sleep(100);
        hit(foe);
        Thread.sleep(300);
        check(byFoe > 0, mode + ": an opponent's blow right after a team mate's takes " + byFoe + " health");
    }

    private void ways() throws Exception {
        boolean bedwars = game instanceof BedwarsGame;
        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        for (Player by : new Player[]{mate, foe}) {
            LegacyTestClient c = client(by);
            way("sword", by, 2, 10, sword, 400, false, () -> hit(by));
            way("knockback stick", by, 2, 10, with(Material.STICK, Enchantment.KNOCKBACK, 2), 400, false, () -> hit(by));
            way("fire aspect", by, 2, 10, with(Material.DIAMOND_SWORD, Enchantment.FIRE_ASPECT, 1), 1500, false, () -> hit(by));
            Act shot = () -> { c.use(); Thread.sleep(1200); c.dig(5, 0, 0, 0, 0); };
            way("bow", by, 4, 5, ItemStack.of(Material.BOW), 900, false, shot);
            way("punch and flame bow", by, 4, 5, with(Material.BOW, Enchantment.PUNCH, 2, Enchantment.FLAME, 1), 1500, false, shot);
            way("fishing rod", by, 4, 5, ItemStack.of(Material.FISHING_ROD), 400, false, () -> { c.use(); Thread.sleep(700); c.use(); });
            // in Bed Wars a snowball lets a bedbug out and an egg builds
            way(bedwars ? "bedbug" : "snowball", by, 4, 5, ItemStack.of(Material.SNOWBALL), bedwars ? 3000 : 900, false, c::use);
            if (!bedwars) way("egg", by, 4, 5, ItemStack.of(Material.EGG), 900, false, c::use);
            way("splash of harming", by, 2.5, 50, SkywarsPotions.potion(PotionType.HARMING, 1, true), 1200, false, c::use);
            way("splash of poison", by, 2.5, 50, SkywarsPotions.potion(PotionType.POISON, 1, true), 2500, false, c::use);
            if (bedwars) way("fireball", by, 4, 15, ItemStack.of(Material.STICK), 1200, true, () -> onTick(() -> FireballGadget.launch(by)));
            way("tnt", by, 5, 0, ItemStack.of(Material.STICK), 4500, true, () -> onTick(() -> Polyp.getInstance().module(ExplosionSystem.class)
                    .primeTnt(MechanicsWorld.of(game.instance()), spot.add(0, 0, 3), by, TntPrimeEvent.Cause.API)));
        }
        // what helps still reaches a team mate
        reset(mate, 2.5, 50, SkywarsPotions.potion(PotionType.HEALING, 1, true));
        onTick(() -> { victim.setHealth(10f); return null; });
        client(mate).use();
        Thread.sleep(1200);
        check(victim.getHealth() > 10f, mode + ": a splash of healing brings a team mate from 10 to " + victim.getHealth());
    }

    private void way(String name, Player by, double apart, float pitch, ItemStack item, long wait, boolean pushes, Act act) throws Exception {
        reset(by, apart, pitch, item);
        act.go();
        Thread.sleep(wait);
        LegacyTestClient v = client(victim);
        float gone = byMate + byFoe + byOther;
        boolean poisoned = victim.getActiveEffects().stream().anyMatch(e -> e.potion().effect() == PotionEffect.POISON);
        String got = name + ": health " + gone + ", fire " + burning + (poisoned ? ", poisoned" : "") + ", pushed " + v.pushes + " times"
                + (v.pushes > 0 ? String.format(java.util.Locale.ROOT, " (%.2f)", v.pushed) : "");
        if (by == mate) check(gone == 0 && burning <= 0 && !poisoned && (pushes ? v.pushes > 0 : v.pushes == 0), mode + ": team mate's " + got);
        else check(gone > 0 || v.pushes > 0 || poisoned, mode + ": opponent's " + got);
    }
}
