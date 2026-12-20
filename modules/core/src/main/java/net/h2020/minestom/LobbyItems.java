package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/**
 * The 2020 lobby hotbar, ported from the Bukkit {@code LobbyItems}: game menu compass, profile head, family shop,
 * map selector, collectibles chest, visibility dye and the lobby selector star.
 */
public final class LobbyItems {

    public enum Kind { GAME_MENU, MAP_SELECTOR, PROFILE, SHOP, COLLECTIBLES, VISIBILITY, LOBBY_SELECTOR }

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    static final String RC = "\u00a77 (Right Click)";
    static final String GAME_MENU = "\u00a7aGame Menu" + RC;
    static final String PROFILE = "\u00a7aMy Profile" + RC;
    static final String SHOP = "\u00a7aShop" + RC;
    static final String COLLECTIBLES = "\u00a7aCollectibles" + RC;
    static final String VISIBLE = "\u00a7fPlayers: \u00a7aVisible" + RC;
    static final String HIDDEN = "\u00a7fPlayers: \u00a7cHidden" + RC;
    static final String LOBBY_SELECTOR = "\u00a7aLobby Selector" + RC;
    static final String MAP_SELECTOR = "\u00a7aMap Selector" + RC;

    private LobbyItems() { }

    private static ItemStack item(Material m, String name, String... lore) {
        ItemStack s = ItemStack.of(m).withCustomName(LEGACY.deserialize(name));
        if (lore.length > 0) {
            Component[] ls = new Component[lore.length];
            for (int i = 0; i < lore.length; i++) ls[i] = LEGACY.deserialize(lore[i]);
            s = s.withLore(ls);
        }
        return s;
    }

    public static ItemStack visibility(boolean hidden) {
        return item(Material.LIME_DYE, hidden ? HIDDEN : VISIBLE,
                "\u00a77Right-click to toggle player visibility!");
    }

    public static void give(Player p) {
        give(p, Lobby.familyOf(p), LobbyVisibility.isHidden(p.getUuid()));
    }

    public static void give(Player p, boolean hidden) {
        give(p, Lobby.familyOf(p), hidden);
    }

    /** The hotbar for a family lobby ("MAIN", "BEDWARS", "SKYWARS", "DUELS", "PRACTICE"). */
    public static void give(Player p, String family) {
        give(p, family, LobbyVisibility.isHidden(p.getUuid()));
    }

    public static void give(Player p, String family, boolean hidden) {
        String key = Lobby.familyKey(family);
        boolean main = Lobby.MAIN.equals(key);
        String label = switch (key) {
            case Lobby.BEDWARS -> "Bed Wars";
            case Lobby.SKYWARS -> "Sky Wars";
            case Lobby.DUELS -> "Duels";
            case Lobby.PRACTICE -> "Practice";
            default -> null;
        };
        PlayerInventory inv = p.getInventory();
        inv.clear();
        inv.setItemStack(0, item(Material.COMPASS, GAME_MENU,
                main ? "\u00a77Right Click to bring up the Game Menu!"
                        : "\u00a77Right Click to choose a " + label + " mode!"));
        inv.setItemStack(1, item(Material.PLAYER_HEAD, PROFILE,
                "\u00a77Right-click to browse quests, view",
                "\u00a77achievements, activate Network",
                "\u00a77Boosters and more!"));
        inv.setItemStack(2, item(Material.EMERALD, SHOP,
                main ? "\u00a77Right-click to open the Shop!"
                        : "\u00a77Right-click to open the " + label + " Shop!"));
        inv.setItemStack(3, item(Material.MAP, MAP_SELECTOR,
                "\u00a77Right-click to browse every map,",
                "\u00a77pick one, and queue straight onto it."));
        inv.setItemStack(4, item(Material.CHEST, COLLECTIBLES,
                "\u00a77Right-click to view and use your",
                "\u00a77Collectibles!"));
        inv.setItemStack(7, visibility(hidden));
        inv.setItemStack(8, item(Material.NETHER_STAR, LOBBY_SELECTOR,
                "\u00a77Right-click to switch between",
                "\u00a77different lobbies!",
                "\u00a77Use this to stay with your friends."));
        p.setHeldItemSlot((byte) 0);
        Cosmetics.applyLoadout(p);
    }

    public static Kind kind(ItemStack item) {
        if (item == null || item.isAir()) return null;
        Material m = item.material();
        if (m == Material.COMPASS) return Kind.GAME_MENU;
        if (m == Material.PLAYER_HEAD) return Kind.PROFILE;
        if (m == Material.EMERALD) return Kind.SHOP;
        if (m == Material.MAP) return Kind.MAP_SELECTOR;
        if (m == Material.CHEST) return Kind.COLLECTIBLES;
        if (m == Material.LIME_DYE || m == Material.GRAY_DYE) return Kind.VISIBILITY;
        if (m == Material.NETHER_STAR) return Kind.LOBBY_SELECTOR;
        return null;
    }
}
