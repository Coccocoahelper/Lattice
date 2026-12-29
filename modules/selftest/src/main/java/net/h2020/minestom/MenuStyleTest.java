package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.component.DataComponents;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.listener.WindowListener;
import net.minestom.server.network.packet.client.play.ClientClickWindowPacket;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** What menus.yml and shops/bedwars.yml change, checked on menus opened and clicked the way a client does it. */
final class MenuStyleTest {

    private static boolean ok;

    private MenuStyleTest() { }

    static void run() {
        ok = true;
        String before = System.getProperty("lattice.config");
        Bot bot = new Bot("MenuStyle");
        try {
            bot.spawn(Lobby.instance(), Lobby.spawn());
            Path dir = Files.createTempDirectory("lattice-menus");
            check(false, bot.entity());
            Files.writeString(dir.resolve("config.yml"), "core: {}\n");
            Files.writeString(dir.resolve("menus.yml"), """
                    menus:
                      game-menu:
                        title: "&4Games - %title%"
                        filler: black_stained_glass_pane
                        items:
                          "Bed Wars": {icon: white_bed, name: "&6%name%", lore: ["&7First", "%lore%"], slot: 40}
                          "SkyBlock": {hidden: true}
                          13: {icon: not_an_item}
                        add:
                          mine: {slot: 20, icon: clock, name: "&aMine", command: "/lobby"}
                          nowhere: {slot: 99, icon: clock}
                    hotbar:
                      game-menu: {icon: clock, slot: 5}
                      map-selector: {hidden: true}
                      add:
                        rules: {slot: 0, icon: book, name: "&eRules", command: help}
                    bedwars_eight_one: {icon: diamond, subtitle: "Alone", description: "Eight islands"}
                    """);
            System.setProperty("lattice.config", dir.resolve("config.yml").toString());
            LatticeConfig.reload();
            check(true, bot.entity());
        } catch (Throwable t) {
            ok = false;
            t.printStackTrace(System.out);
        } finally {
            if (before == null) System.clearProperty("lattice.config");
            else System.setProperty("lattice.config", before);
            LatticeConfig.reload();
            bot.remove();
        }
        shop();
        System.out.println("[selftest] menus.yml: ok=" + ok);
    }

    private static void check(boolean styled, Player p) {
        LobbyMenus.openGameMenu(p);
        Inventory inv = (Inventory) p.getOpenInventory();
        is("title", LegacyComponentSerializer.legacySection().serialize(inv.getTitle()),
                styled ? "\u00a74Games - \u00a78Game Menu" : "\u00a78Game Menu");
        ItemStack bed = inv.getItemStack(styled ? 40 : 11);
        is("icon", bed.material(), styled ? Material.WHITE_BED : Material.RED_BED);
        is("name", plain(bed.get(DataComponents.CUSTOM_NAME)), "Bed Wars");
        is("lore", plain(bed.get(DataComponents.LORE).getFirst()), styled ? "First" : "Team Survival");
        is("vacated slot", inv.getItemStack(11).material(), styled ? Material.BLACK_STAINED_GLASS_PANE : Material.RED_BED);
        is("hidden item", inv.getItemStack(15).material(),
                styled ? Material.BLACK_STAINED_GLASS_PANE : Material.OAK_SAPLING);
        is("unknown icon keeps the item", inv.getItemStack(13).material(), Material.ENDER_EYE);

        click(p, inv, 0);
        is("filler stays put", p.getOpenInventory() == inv && p.getInventory().getCursorItem().isAir(), true);
        if (styled) {
            click(p, inv, 11);
            is("a vacated slot does nothing", p.getOpenInventory(), inv);
            click(p, inv, 20);
            is("an added item closes the menu", p.getOpenInventory(), null);
            LobbyMenus.openGameMenu(p);
            inv = (Inventory) p.getOpenInventory();
        }
        click(p, inv, styled ? 40 : 11);
        is("Bed Wars leads to its lobby", waitFor(() -> Lobby.BEDWARS.equals(Lobby.familyOf(p.getInstance()))), true);
        is("nothing taken out", p.getInventory().getCursorItem().isAir(), true);

        LobbyItems.give(p, Lobby.MAIN);
        ItemStack[] bar = new ItemStack[9];
        for (int i = 0; i < 9; i++) bar[i] = p.getInventory().getItemStack(i);
        is("hotbar menu", LobbyItems.kind(bar[styled ? 5 : 0]), LobbyItems.Kind.GAME_MENU);
        is("hotbar menu icon", bar[styled ? 5 : 0].material(), styled ? Material.CLOCK : Material.COMPASS);
        is("hotbar maps", bar[3].material(), styled ? Material.AIR : Material.MAP);
        if (styled) is("hotbar item of one's own", bar[0].material(), Material.BOOK);

        ItemStack solo = ModeMenu.build("BEDWARS").getItemStack(11);
        for (int slot = 10; slot < 17; slot++) {
            GameModes.Mode mode = null;
            Inventory modes = ModeMenu.build("BEDWARS");
            mode = ModeMenu.modeAt(modes, slot);
            if (mode != null && mode.id().equals("bedwars_eight_one")) solo = modes.getItemStack(slot);
        }
        is("mode icon", solo.material(), styled ? Material.DIAMOND : Material.RED_BED);
        if (styled) is("mode lore", solo.get(DataComponents.LORE).stream().map(MenuStyleTest::plain)
                .collect(Collectors.joining("|")), "Alone||Eight islands");
        Lobby.send(p);
    }

    private static void shop() {
        try {
            Path dir = Files.createTempDirectory("lattice-shop");
            Files.writeString(dir.resolve("bedwars.yml"),
                    "tnt: {name: \"&cBoom\", category: BLOCKS, icon: red_wool, description: Loud, price: 9}\n");
            ShopConfig.setDirForTest(dir);
            ShopConfig.load();
            is("shop name", ShopItem.TNT.shownName(), "\u00a7cBoom");
            is("shop category", ShopMenu.itemsOf(ShopCategory.BLOCKS).contains(ShopItem.TNT), true);
            is("shop icon", ShopItem.TNT.iconOverride(), Material.RED_WOOL);
            is("shop price", ShopItem.TNT.price(true), 9);
        } catch (Throwable t) {
            ok = false;
            t.printStackTrace(System.out);
        } finally {
            ShopConfig.setDirForTest(null);
            ShopConfig.load();
        }
        is("shop name again", ShopItem.TNT.shownName(), "TNT");
    }

    private static void click(Player p, Inventory inv, int slot) {
        WindowListener.clickWindowListener(new ClientClickWindowPacket(inv.getWindowId(), 0, (short) slot, (byte) 0,
                ClientClickWindowPacket.ClickType.PICKUP, Map.of(), ItemStack.Hash.of(ItemStack.AIR)), p);
    }

    private static boolean waitFor(java.util.function.BooleanSupplier what) {
        for (int i = 0; i < 40 && !what.getAsBoolean(); i++) {
            try { Thread.sleep(50); } catch (InterruptedException e) { return false; }
        }
        return what.getAsBoolean();
    }

    private static String plain(Component c) {
        return LegacyComponentSerializer.legacySection().serialize(c).replaceAll("\u00a7.", "");
    }

    private static void is(String what, Object found, Object expected) {
        if (java.util.Objects.equals(found, expected)) return;
        ok = false;
        System.out.println("[selftest] menus.yml " + what + ": " + found + " instead of " + expected);
    }
}
