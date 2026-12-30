package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.minestom.server.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** Challenges to a duel that wait for an answer. Nobody is taken out of what they are doing without saying yes. */
final class DuelRequests {

    static final long SECONDS = 60;

    private record Request(DuelsModes.Mode mode, long until) {
        boolean open() { return System.nanoTime() - until < 0; }
    }

    /** By the one who is asked, then by the one who asks. */
    private static final Map<UUID, Map<UUID, Request>> OPEN = new ConcurrentHashMap<>();

    private DuelRequests() { }

    static void ask(Player from, Player to, DuelsModes.Mode mode) {
        Map<UUID, Request> mine = OPEN.computeIfAbsent(to.getUuid(), id -> new ConcurrentHashMap<>());
        mine.values().removeIf(r -> !r.open());
        Request before = mine.get(from.getUuid());
        if (before != null && before.mode() == mode) {
            from.sendMessage(Component.text("\u00a7cYou have already challenged " + to.getUsername() + "."));
            return;
        }
        mine.put(from.getUuid(), new Request(mode, System.nanoTime() + TimeUnit.SECONDS.toNanos(SECONDS)));
        from.sendMessage(Component.text("\u00a7eYou challenged \u00a7f" + to.getUsername() + "\u00a7e to a \u00a7b" + mode.display()
                + "\u00a7e duel. They have " + SECONDS + " seconds to accept."));
        to.sendMessage(Component.text("\u00a7f" + from.getUsername() + "\u00a7e challenged you to a \u00a7b" + mode.display() + "\u00a7e duel! ")
                .append(button("\u00a7a\u00a7l[ACCEPT]", "/duel accept " + from.getUsername()))
                .append(Component.text(" "))
                .append(button("\u00a7c\u00a7l[DENY]", "/duel deny " + from.getUsername())));
        Sounds.play(to, Sounds.NOTE_PLING);
    }

    /** The mode {@code from} asked {@code to} for, or null when there is no open challenge. */
    static DuelsModes.Mode open(UUID from, UUID to) {
        Request r = OPEN.getOrDefault(to, Map.of()).get(from);
        return r != null && r.open() ? r.mode() : null;
    }

    static void close(UUID from, UUID to) {
        Map<UUID, Request> all = OPEN.get(to);
        if (all != null) all.remove(from);
    }

    private static Component button(String text, String command) {
        return Component.text(text).clickEvent(ClickEvent.runCommand(command)).hoverEvent(HoverEvent.showText(Component.text(command)));
    }
}
