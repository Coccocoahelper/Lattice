package net.h2020.api.core;

import net.h2020.api.H2020;
import net.h2020.api.game.GameManager;
import net.h2020.api.stats.CombatStats;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.entity.Player;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/** "/playagain" and the end-screen item: queue for the mode that just finished. */
public final class PlayAgain {
    private PlayAgain() {}

    public static void giveItem(Player p) {
        if (p == null) return;
        p.getInventory().setItemStack(8, ItemStack.of(Material.PAPER)
                .withCustomName(Messages.component("\u00a7aPlay Again"))
                .withLore(Messages.component("\u00a77Click to queue for another game")));
    }

    /** The end-of-game prompt as one Adventure component with a clickable /playagain. */
    public static Component prompt(boolean win, boolean bedWars) {
        String first = win ? Messages.raw("end.won") : Messages.raw(bedWars ? "end.lost" : "end.died");
        Component result = Component.text(first, win ? NamedTextColor.GREEN : NamedTextColor.RED);
        Component ask = Component.text(" " + Messages.raw("end.play-again") + " ", NamedTextColor.YELLOW);
        Component click = Component.text(Messages.raw("end.click-here"), NamedTextColor.AQUA)
                .decorate(net.kyori.adventure.text.format.TextDecoration.BOLD)
                .clickEvent(ClickEvent.runCommand("/playagain"))
                .hoverEvent(HoverEvent.showText(Component.text(Messages.raw("end.click-hover"), NamedTextColor.YELLOW)));
        return result.append(ask).append(click);
    }

    public static String legacyPrompt(boolean win, boolean bedWars) {
        String first = win ? Messages.raw("end.won") : Messages.raw(bedWars ? "end.lost" : "end.died");
        return "\u00a7" + (win ? "a" : "c") + first + " \u00a7e" + Messages.raw("end.play-again") + " \u00a7b\u00a7l"
                + Messages.raw("end.click-here");
    }

    public static void sendPrompt(Player p, boolean win, boolean bedWars) {
        if (p == null) return;
        p.sendMessage(prompt(win, bedWars));
        CombatStats.inc("playagain.prompt");
        if (win) CombatStats.inc("playagain.prompt.win"); else CombatStats.inc("playagain.prompt.loss");
    }

    public static void requeue(Player p) {
        LastGame.Entry e = LastGame.of(p);
        if (e == null) { Messages.send(p, "api.playagain.you-have-not-finished"); return; }
        int cd = LastGame.cooldown(p);
        if (cd > 0) { p.sendMessage(Messages.component("\u00a7c" + Messages.raw("end.requeue-wait", "seconds", cd))); return; }
        GameManager gm = H2020.find(GameManager.class);
        if (gm == null) return;
        if (gm.gameOf(p) != null) { Messages.send(p, "api.playagain.you-are-already-in"); return; }
        LastGame.stamp(p);
        gm.queue(p, e.mode);
        p.sendMessage(Messages.component("\u00a7a" + Messages.raw("end.playing-again", "mode", e.mode.displayName())));
    }
}
