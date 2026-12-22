package net.h2020.minestom;

import net.h2020.api.H2020;
import net.h2020.api.bot.Bot;
import net.h2020.api.bot.BotService;
import net.h2020.api.core.DemoFlags;
import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.CommandSender;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.EquipmentSlot;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.potion.Potion;
import net.minestom.server.potion.PotionEffect;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A flat arena for testing melee mechanics where nobody can die, ported from main's {@code PvpArena} onto Minestom.
 * Damage still applies, but Resistance 20 and Saturation 20 keep everyone alive. Joining brings idle bots along so
 * there is something to spar with.
 */
public final class PvpArena {

    public static final String WORLD = "pvp_arena";
    private static final int RADIUS = 22;
    private static final int FLOOR_Y = 64;
    public static volatile long buffRuns;
    private static volatile InstanceContainer instance;
    private static boolean scheduled;

    private PvpArena() { }

    public static synchronized InstanceContainer world() {
        if (instance != null) return instance;
        InstanceContainer w = MinecraftServer.getInstanceManager().createInstanceContainer();
        build(w);
        instance = w;
        if (!scheduled) {
            scheduled = true;
            MinecraftServer.getSchedulerManager().buildTask(PvpArena::keepBuff)
                    .delay(TaskSchedule.tick(20)).repeat(TaskSchedule.tick(20)).schedule();
        }
        return w;
    }

    private static void build(InstanceContainer w) {
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) {
                boolean edge = Math.abs(x) == RADIUS || Math.abs(z) == RADIUS;
                w.setBlock(x, FLOOR_Y, z, edge ? Block.BEDROCK : Block.STONE);
                for (int y = FLOOR_Y + 1; y <= FLOOR_Y + 7; y++) w.setBlock(x, y, z, Block.AIR);
                if (edge) for (int y = FLOOR_Y + 1; y <= FLOOR_Y + 4; y++) w.setBlock(x, y, z, Block.GLASS);
            }
        }
        try { w.setTime(6000); } catch (Throwable ignored) { }
    }

    public static boolean isArena(Instance w) { return w != null && w == instance; }

    public static Pos spawn() {
        return new Pos(0.5, FLOOR_Y + 1, 0.5, 0f, 0f);
    }

    private static void keepBuff() {
        buffRuns++;
        InstanceContainer w = instance;
        if (w == null) return;
        for (Player p : new ArrayList<Player>(w.getPlayers())) {
            if (p.isRemoved()) continue;
            if (p.getGameMode() != GameMode.SURVIVAL) p.setGameMode(GameMode.SURVIVAL);
            p.removeEffect(PotionEffect.INVISIBILITY);
            if (!DemoFlags.sparMode) {
                p.addEffect(new Potion(PotionEffect.RESISTANCE, 20, 60));
                p.addEffect(new Potion(PotionEffect.SATURATION, 20, 60));
            }
            if (p.getFood() != 20) p.setFood(20);
        }
    }

    /** The uniform: sword, blocks, gapples, rod, diamond armour. Bots get it too. */
    public static void giveKit(Player p) {
        p.getInventory().clear();
        p.getInventory().setItemStack(0, ItemStack.of(Material.DIAMOND_SWORD));
        p.getInventory().setItemStack(1, ItemStack.of(Material.WHITE_WOOL, 64));
        p.getInventory().setItemStack(2, ItemStack.of(Material.GOLDEN_APPLE, 64));
        p.getInventory().setItemStack(3, ItemStack.of(Material.FISHING_ROD));
        p.getInventory().setEquipment(EquipmentSlot.BOOTS, (byte) 0, ItemStack.of(Material.DIAMOND_BOOTS));
        p.getInventory().setEquipment(EquipmentSlot.LEGGINGS, (byte) 0, ItemStack.of(Material.DIAMOND_LEGGINGS));
        p.getInventory().setEquipment(EquipmentSlot.CHESTPLATE, (byte) 0, ItemStack.of(Material.DIAMOND_CHESTPLATE));
        p.getInventory().setEquipment(EquipmentSlot.HELMET, (byte) 0, ItemStack.of(Material.DIAMOND_HELMET));
    }

    /** Put a player on the pad in survival, fed and full, with what a melee test needs. */
    public static void join(Player p) {
        InstanceContainer w = world();
        p.setInstance(w, spawn()).join();
        p.setGameMode(GameMode.SURVIVAL);
        p.setHealth(20f);
        p.setFood(20);
        p.setFoodSaturation(20f);
        giveKit(p);
        if (!DemoFlags.sparMode) {
            p.addEffect(new Potion(PotionEffect.RESISTANCE, 20, 60));
            p.addEffect(new Potion(PotionEffect.SATURATION, 20, 60));
        }
        int bots = populate(3);
        p.sendMessage(Component.text("\u00a7aPvP arena: nobody dies here, damage still counts."
                + (bots > 0 ? " \u00a77" + bots + " bot(s) joined." : "")));
    }

    /** Bring idle bots along, up to n, so an arena with one player is not an empty room. */
    public static int populate(int n) {
        InstanceContainer w = world();
        BotService svc = H2020.find(BotService.class);
        if (svc == null) return 0;
        List<Bot> pool = new ArrayList<Bot>(svc.bots());
        Collections.shuffle(pool);
        int moved = 0;
        for (Bot b : pool) {
            if (moved >= n) break;
            Player p = b.player();
            if (p == null || p.isRemoved() || isArena(p.getInstance())) continue;
            double ang = moved * (Math.PI * 2.0 / 3.0) + 0.6;
            Pos at = spawn().add(Math.cos(ang) * 4, 0, Math.sin(ang) * 4);
            p.setInstance(w, at).join();
            p.setGameMode(GameMode.SURVIVAL);
            p.setHealth(20f);
            p.setFood(20);
            p.setFoodSaturation(20f);
            p.removeEffect(PotionEffect.INVISIBILITY);
            giveKit(p);
            moved++;
        }
        return moved;
    }

    // ------------------------------------------------------------------ /arena command

    public static void command(CommandSender s, String[] a) {
        String sub = a.length > 0 ? a[0].toLowerCase(java.util.Locale.ROOT) : "join";
        if (sub.equals("bot")) {
            if (a.length < 2) { s.sendMessage("\u00a7c/h2020 arena bot <name>"); return; }
            Player b = MapAdmin.findPlayer(a[1]);
            if (b == null) { s.sendMessage("\u00a7cNo player " + a[1]); return; }
            InstanceContainer aw = world();
            if (b.getInstance() == aw) b.teleport(spawn());
            else b.setInstance(aw, spawn()).join();
            b.setHealth(20f);
            b.setFood(20);
            b.setFoodSaturation(20f);
            DemoFlags.sparMode = true;
            DemoFlags.zestEnabled = true;
            s.sendMessage("\u00a7aSent " + b.getUsername() + " to the arena.");
            return;
        }
        if (sub.equals("fill")) {
            int n = a.length > 1 ? parseInt(a[1], 3) : 3;
            int moved = populate(n);
            s.sendMessage("\u00a7aMoved " + moved + " bots into the arena.");
            return;
        }
        if (sub.equals("probe")) {
            if (a.length < 2) { s.sendMessage("\u00a7c/h2020 arena probe <name>"); return; }
            Player pl = MapAdmin.findPlayer(a[1]);
            if (pl == null) { s.sendMessage("\u00a7cNo player " + a[1]); return; }
            pl.addEffect(new Potion(PotionEffect.RESISTANCE, 20, 200));
            net.minestom.server.potion.TimedPotion tp = pl.getEffect(PotionEffect.RESISTANCE);
            int amp = tp == null ? -1 : tp.potion().amplifier();
            s.sendMessage("\u00a7aprobe " + pl.getUsername() + ": resistanceAmp=" + amp
                    + " types=" + pl.getActiveEffects().size());
            return;
        }
        if (sub.equals("status")) {
            InstanceContainer w = instance;
            if (w == null) { s.sendMessage("\u00a7cArena world is not loaded."); return; }
            List<Player> in = new ArrayList<Player>(w.getPlayers());
            s.sendMessage("\u00a7a  arena players: " + in.size() + " (buff tick ran " + buffRuns + "x)");
            for (Player pl : in) {
                net.minestom.server.potion.TimedPotion resist = pl.getEffect(PotionEffect.RESISTANCE);
                net.minestom.server.potion.TimedPotion sat = pl.getEffect(PotionEffect.SATURATION);
                s.sendMessage("\u00a7a  " + pl.getUsername() + " hp=" + Math.round(pl.getHealth())
                        + " gm=" + pl.getGameMode()
                        + " inv=" + pl.hasEffect(PotionEffect.INVISIBILITY)
                        + " resist=" + (resist == null ? -1 : resist.potion().amplifier())
                        + " sat=" + (sat == null ? -1 : sat.potion().amplifier())
                        + " at " + Math.round(pl.getPosition().x()) + ","
                        + Math.round(pl.getPosition().y()) + "," + Math.round(pl.getPosition().z()));
            }
            return;
        }
        if (sub.equals("die")) {
            if (a.length < 2) { s.sendMessage("\u00a7c/h2020 arena die <name>"); return; }
            Player victim = MapAdmin.findPlayer(a[1]);
            if (victim == null) { s.sendMessage("\u00a7cNo player " + a[1]); return; }
            boolean inArena = isArena(victim.getInstance());
            victim.setHealth(0f);
            s.sendMessage("\u00a7aKilled " + victim.getUsername() + " in arena=" + inArena
                    + "; they should be back on the pad");
            return;
        }
        if (sub.equals("reset")) {
            InstanceContainer w = instance;
            if (w != null) for (Player pl : new ArrayList<Player>(w.getPlayers())) pl.teleport(spawn());
            s.sendMessage("\u00a7aArena reset.");
            return;
        }
        if (!(s instanceof Player p)) {
            s.sendMessage("\u00a7cA player must run this, or use /h2020 arena bot <name>.");
            return;
        }
        join(p);
        s.sendMessage("\u00a7aArena: " + WORLD + " at 0,65,0");
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return def; }
    }
}
