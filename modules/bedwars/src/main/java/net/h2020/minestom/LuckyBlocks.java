package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.entity.Player;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.potion.Potion;
import net.minestom.server.potion.PotionEffect;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Lucky Blocks for the Lucky V2 Dream mode: right-click for random loot, upgrades, traps, mobs or effects. */
public final class LuckyBlocks {

    private LuckyBlocks() { }

    public static ItemStack item() {
        return ItemStack.of(Material.MAGMA_BLOCK)
                .withCustomName(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                        .legacySection().deserialize("\u00a76\u00a7lLucky Block"))
                .withLore(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                        .legacySection().deserialize("\u00a77Right-click to open for a random reward!"));
    }

    public static boolean isLuckyBlock(ItemStack stack) {
        if (stack == null || stack.material() != Material.MAGMA_BLOCK) return false;
        try {
            String name = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                    .serialize(stack.get(net.minestom.server.component.DataComponents.CUSTOM_NAME));
            return name != null && name.contains("Lucky Block");
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Open a Lucky Block: returns the outcome line (never null). */
    public static String open(Player p, BedwarsGame game, String team) {
        if (p == null || game == null) return "";
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        String outcome;
        switch (rnd.nextInt(7)) {
            case 0 -> {
                ShopItem[] all = ShopItem.values();
                ShopItem item = all[rnd.nextInt(all.length)];
                int sharp = team == null ? 0 : game.upgradeLevel(team, Upgrades.SHARPNESS);
                p.getInventory().addItemStack(Shop.deliver(item, team, sharp));
                outcome = "You got " + item.displayName + "!";
            }
            case 1 -> {
                List<Upgrades> pool = new ArrayList<Upgrades>();
                if (team != null)
                    for (Upgrades u : Upgrades.values())
                        if (game.upgradeLevel(team, u) < u.maxLevel()) pool.add(u);
                if (!pool.isEmpty() && team != null) {
                    Upgrades u = pool.get(rnd.nextInt(pool.size()));
                    game.buyUpgrade(team, u);
                    game.onUpgrade(team, u, null);
                    outcome = "Your team got " + u.displayName + "!";
                } else {
                    p.getInventory().addItemStack(ItemStack.of(Material.DIAMOND, 4));
                    outcome = "You got 4 Diamonds!";
                }
            }
            case 2 -> {
                if (team != null && game.queuedTraps(team) < Traps.MAX_QUEUE) {
                    Traps[] all = Traps.values();
                    Traps t = all[rnd.nextInt(all.length)];
                    game.queueTrap(team, t);
                    game.broadcastTeam(team, "\u00a7aLucky Block queued \u00a76" + t.displayName);
                    outcome = "A " + t.displayName + " was queued!";
                } else {
                    p.getInventory().addItemStack(ItemStack.of(Material.EMERALD, 2));
                    outcome = "You got 2 Emeralds!";
                }
            }
            case 3 -> {
                MobGadgets.spawnDreamDefender(p.getInstance(), p.getPosition(), game, team, p.getUuid());
                outcome = "A Dream Defender appeared!";
            }
            case 4 -> {
                PotionEffect[] effects = {PotionEffect.SPEED, PotionEffect.JUMP_BOOST, PotionEffect.REGENERATION,
                        PotionEffect.FIRE_RESISTANCE};
                PotionEffect eff = effects[rnd.nextInt(effects.length)];
                p.addEffect(new Potion(eff, eff == PotionEffect.JUMP_BOOST ? 1 : 0, 20 * 20));
                outcome = "You feel " + eff.key().value().replace('_', ' ') + "!";
            }
            case 5 -> {
                Material[] mats = {Material.IRON_INGOT, Material.GOLD_INGOT, Material.DIAMOND, Material.EMERALD,
                        Material.OBSIDIAN, Material.END_STONE};
                int[] amounts = {16, 8, 4, 2, 4, 12};
                int i = rnd.nextInt(mats.length);
                p.getInventory().addItemStack(ItemStack.of(mats[i], amounts[i]));
                outcome = "You got " + amounts[i] + " " + mats[i].name().replace("minecraft:", "") + "!";
            }
            default -> {
                p.getInventory().addItemStack(ItemStack.of(Material.GOLDEN_APPLE, 2));
                p.setHealth(Math.min(20f, p.getHealth() + 4f));
                outcome = "You got 2 Golden Apples and healed!";
            }
        }
        String line = "\u00a76\u00a7lLUCKY BLOCK! \u00a7r" + outcome;
        p.sendMessage(Component.text(line));
        return outcome;
    }
}
