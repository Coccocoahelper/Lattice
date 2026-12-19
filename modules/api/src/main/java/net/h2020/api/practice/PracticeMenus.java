package net.h2020.api.practice;

import net.minestom.server.entity.Player;

/** The practice drill select menu, owned by the practice module. */
public final class PracticeMenus {

    public interface Opener { void open(Player p); }

    private static Opener opener;

    private PracticeMenus() { }

    public static void install(Opener o) { opener = o; }

    public static boolean available() { return opener != null; }

    public static void open(Player p) { if (opener != null) opener.open(p); }
}
