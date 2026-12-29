package net.h2020.minestom;

import java.util.ArrayList;
import java.util.List;

/**
 * The queue modes, ported from the Bukkit {@code GameType} enum.
 *
 * <p>Same ids (they match Hypixel's {@code /play} ids), display names, team sizes and team counts. The only Bukkit
 * part of the original was the menu icon, which is presentation and is not carried across.
 *
 * <p>Duels are 1v1 with two teams; their per-mode rules (hits, border, sumo, UHC) are not carried across yet.
 */
public final class GameModes {

    public record Mode(String family, String id, String displayName, int teamSize, int teams) {
        public int maxPlayers() { return teamSize * teams; }
    }

    private static final List<Mode> MODES = new java.util.ArrayList<Mode>(List.of(
            new Mode("BEDWARS", "bedwars_duel", "Duel (1v1)", 1, 8),
            new Mode("BEDWARS", "bedwars_eight_one", "Solo", 1, 8),
            new Mode("BEDWARS", "bedwars_eight_two", "Doubles", 2, 8),
            new Mode("BEDWARS", "bedwars_four_three", "3v3v3v3", 3, 4),
            new Mode("BEDWARS", "bedwars_four_four", "4v4v4v4", 4, 4),
            new Mode("SKYWARS", "solo_normal", "Solo Normal", 1, 12),
            new Mode("SKYWARS", "solo_insane", "Solo Insane", 1, 12),
            new Mode("SKYWARS", "teams_normal", "Teams Normal", 2, 8),
            new Mode("SKYWARS", "teams_insane", "Teams Insane", 2, 8),
            new Mode("DUELS", "duels_classic", "Classic", 1, 2),
            new Mode("DUELS", "duels_sumo", "Sumo", 1, 2),
            new Mode("DUELS", "duels_boxing", "Boxing", 1, 2),
            new Mode("DUELS", "duels_nodebuff", "NoDebuff", 1, 2),
            new Mode("DUELS", "duels_combo", "Combo", 1, 2),
            new Mode("DUELS", "duels_uhc", "UHC", 1, 2),
            new Mode("DUELS", "duels_op", "OP", 1, 2),
            new Mode("DUELS", "duels_bow", "Bow", 1, 2),
            // the nine practice drills (solo, one "team"), ported from the Bukkit PracticeMode enum
            new Mode("PRACTICE", "practice_fireball", "Fireball Deflecting", 1, 1),
            new Mode("PRACTICE", "practice_fireballjump", "Fireball Jumping", 1, 1),
            new Mode("PRACTICE", "practice_bow", "Bow Aiming", 1, 1),
            new Mode("PRACTICE", "practice_gamesense", "Game Sense", 1, 1),
            new Mode("PRACTICE", "practice_bridge", "Bridging", 1, 1),
            new Mode("PRACTICE", "practice_bridge_diagonal", "Bridging (Diagonal)", 1, 1),
            new Mode("PRACTICE", "practice_beddefence", "Bed Defence", 1, 1),
            new Mode("PRACTICE", "practice_blockin", "Block In", 1, 1),
            new Mode("PRACTICE", "practice_blockclutch", "Block Clutching", 1, 1)
    ));

    private static volatile java.util.Map<String, java.util.Map<String, Object>> MENUS =
            new java.util.LinkedHashMap<String, java.util.Map<String, Object>>();

    private GameModes() { }

    /** Re-read menus.yml overrides (only entries the operator changed from the bundled default). */
    public static void loadMenus() {
        MENUS = new java.util.LinkedHashMap<String, java.util.Map<String, Object>>(LatticeConfig.customMenus());
    }

    private static java.util.Map<String, Object> override(Mode m) {
        return m == null ? null : MENUS.get(m.id().toLowerCase(java.util.Locale.ROOT));
    }

    public static String menuName(Mode m) {
        java.util.Map<String, Object> o = override(m);
        return o != null && o.get("name") instanceof String s ? s : null;
    }

    public static String menuSubtitle(Mode m) {
        java.util.Map<String, Object> o = override(m);
        return o != null && o.get("subtitle") instanceof String s ? s : null;
    }

    public static String menuDescription(Mode m) {
        java.util.Map<String, Object> o = override(m);
        if (o == null) return null;
        if (o.get("description") instanceof String s) return s;
        if (o.get("lore") instanceof List<?> list) {
            StringBuilder sb = new StringBuilder();
            for (Object line : list) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(line);
            }
            return sb.toString();
        }
        return null;
    }

    /** The icon from menus.yml, or null. */
    public static net.minestom.server.item.Material menuIcon(Mode m) {
        java.util.Map<String, Object> o = override(m);
        return o == null || o.get("icon") == null ? null : MenuStyle.material(o.get("icon"), m.id() + ".icon");
    }

    public static Integer menuOrder(Mode m) {
        java.util.Map<String, Object> o = override(m);
        return o != null && o.get("order") instanceof Number n ? n.intValue() : null;
    }

    /** Register a runtime mode (the /h2020 addmode command). */
    public static void register(Mode mode) {
        if (mode == null || mode.id() == null) return;
        MODES.removeIf(m -> m.id().equalsIgnoreCase(mode.id()));
        MODES.add(mode);
    }

    public static List<Mode> all() { return new ArrayList<Mode>(MODES); }

    public static List<Mode> of(String family) {
        List<Mode> out = new ArrayList<Mode>();
        for (Mode m : MODES) if (m.family().equalsIgnoreCase(family)) out.add(m);
        return out;
    }

    public static Mode byId(String id) {
        for (Mode m : MODES) if (m.id().equalsIgnoreCase(id)) return m;
        return null;
    }

    /** Practice drill subtitles, matching the Bukkit PracticeMode enum. */
    public static String defaultSubtitle(Mode m) {
        if (m == null) return null;
        return switch (m.id()) {
            case "practice_fireball" -> "Deflect";
            case "practice_bow" -> "Aim";
            case "practice_gamesense" -> "Decisions";
            case "practice_bridge" -> "Straight";
            case "practice_bridge_diagonal" -> "Diagonal";
            case "practice_beddefence" -> "Build";
            case "practice_blockin" -> "Seal";
            case "practice_fireballjump" -> "Movement";
            case "practice_blockclutch" -> "Survival";
            default -> null;
        };
    }

    /** Practice drill descriptions, matching the Bukkit PracticeMode enum. */
    public static String defaultDescription(Mode m) {
        if (m == null) return null;
        return switch (m.id()) {
            case "practice_fireball" -> "Incoming fireballs, a sword, and nothing else. Knock them back before they reach you.";
            case "practice_bow" -> "Four targets from 10 to 34 blocks. Scores every shot, not just the hits.";
            case "practice_gamesense" -> "Bed trades, 2v1s, height fights and resource calls, graded with the reason.";
            case "practice_bridge" -> "A gap that grows every crossing, timed, with the blocks you used counted.";
            case "practice_bridge_diagonal" -> "The same gap on the diagonal, where the stair-step is what keeps you on the line.";
            case "practice_beddefence" -> "You get the blocks and a model of the defence on your left. Build it as fast as you can.";
            case "practice_blockin" -> "Break into the defence, then seal the hole you made. The first hole a player closes becomes the drill.";
            case "practice_fireballjump" -> "A gap, a fireball and your own feet. Ride the blast across before it rides you off the map.";
            case "practice_blockclutch" -> "Get knocked off the platform and save yourself: place blocks under your feet mid-fall and land on one. A hit that would have killed you counts the same as a save over the void.";
            default -> null;
        };
    }
}
