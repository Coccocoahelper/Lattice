package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.event.inventory.InventoryClickEvent;
import net.minestom.server.event.player.PlayerBlockBreakEvent;
import net.minestom.server.event.player.PlayerChatEvent;
import net.minestom.server.event.player.PlayerDeathEvent;
import net.minestom.server.event.player.PlayerRespawnEvent;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/** SkyWars: launcher, events, kit menu, spectator items and rules. */
public final class SkywarsModule implements LatticeModule {

    @Override
    public void install(LatticeContext ctx) {
        final Games games = ctx.games();

        GameStart.register("SKYWARS", new GameStart.Launcher() {
            @Override public String start(Games g, Player player, MapInfo map, boolean insane) {
                InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
                SkywarsGame game = new SkywarsGame(new Arena(map, instance, g.slimeRoot()), insane);
                g.add(instance, game);
                game.start();
                int i = game.join(player.getUuid());
                if (i < 0) return map.name() + " has no free island spawn.";
                player.setInstance(game.arena().instance(), game.spawnFor(player.getUuid()));
                game.forceStart();
                SkywarsScoreboard board = new SkywarsScoreboard(game);
                board.show(player);
                game.onSecond(board::update);
                return "Playing " + map.family() + "/" + map.name() + " on island " + i + ".";
            }
            @Override public Object createGame(Games g, MapInfo map, GameModes.Mode mode) {
                InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
                SkywarsGame game = new SkywarsGame(new Arena(map, instance, g.slimeRoot()),
                        mode != null && mode.id().contains("insane"));
                if (mode != null) game.setModeId(mode.id());
                g.add(instance, game);
                game.start();
                return game;
            }
        });

        ctx.events().addListener(PlayerDeathEvent.class, event -> {
            Object game = games.gameAt(event.getPlayer().getInstance());
            if (game instanceof SkywarsGame sw) {
                event.setChatMessage(Component.empty());
                sw.handleDeath(event.getPlayer());
            }
        });
        ctx.events().addListener(net.minestom.server.event.entity.EntityDamageEvent.class, event -> {
            if (!(event.getEntity() instanceof Player victim)) return;
            Object game = games.gameAt(victim.getInstance());
            if (!(game instanceof SkywarsGame sw)) return;
            sw.recordDamage(victim, event.getDamage().getAttacker());
        });
        ctx.events().addListener(net.minestom.server.event.player.PlayerDisconnectEvent.class, event -> {
            Object game = games.gameAt(event.getPlayer().getInstance());
            if (game instanceof SkywarsGame sw) sw.leave(event.getPlayer().getUuid());
        });
        ctx.events().addListener(PlayerRespawnEvent.class, event -> {
            Object any = games.gameAt(event.getPlayer().getInstance());
            Player p = event.getPlayer();
            if (any instanceof SkywarsGame sw) {
                if (sw.alive().contains(p.getUuid()) && sw.spawnFor(p.getUuid()) != null) {
                    event.setRespawnPosition(sw.spawnFor(p.getUuid()));
                } else {
                    p.setGameMode(GameMode.SPECTATOR);
                    p.teleport(sw.spectatorSpawn());
                    giveSpectatorItems(p);
                }
            }
        });

        // only player-placed blocks can be broken in SkyWars
        ctx.events().addListener(PlayerBlockBreakEvent.class, event -> {
            Object g = games.gameAt(event.getPlayer().getInstance());
            if (!(g instanceof SkywarsGame sw)) return;
            Player p = event.getPlayer();
            if (sw.state() != SkywarsGame.State.PLAYING || !sw.alive().contains(p.getUuid())) {
                BlockResync.deny(event);
                return;
            }
            if (!sw.canBreak(p, event.getBlockPosition(), event.getBlock())) {
                BlockResync.deny(event);
                p.sendMessage(Component.text("\u00a7cYou can only break blocks placed by players!"));
                return;
            }
            sw.onBlockBroken(p, event.getBlockPosition(), event.getBlock());
        });

        ctx.events().addListener(InventoryClickEvent.class, event -> {
            if (!(event.getInventory() instanceof Inventory inv)) return;
            Player p = event.getPlayer();
            Object g = games.gameAt(p.getInstance());
            boolean insane = g instanceof SkywarsGame sw && sw.insane();
            if (KitMenu.isMenu(inv)) { KitMenu.click(p, inv, event.getSlot(), insane); return; }
            if (SkywarsTeleporterMenu.isMenu(inv)) SkywarsTeleporterMenu.click(p, inv, event.getSlot());
        });

        // spectator hotbar (compass teleporter, play again paper, return lobby bed)
        ctx.events().addListener(PlayerUseItemEvent.class, event -> {
            Player p = event.getPlayer();
            Material m = event.getItemStack().material();
            Object g = games.gameAt(p.getInstance());
            if (g instanceof SkywarsGame sw && sw.contains(p.getUuid()) && !sw.alive().contains(p.getUuid())) {
                if (m == Material.COMPASS) {
                    p.openInventory(SkywarsTeleporterMenu.build(sw));
                    event.setCancelled(true);
                    return;
                }
                if (m == Material.PAPER) {
                    GameModes.Mode mode = LastMode.of(p);
                    if (mode == null) mode = GameModes.byId(sw.insane() ? "solo_insane" : "solo_normal");
                    p.closeInventory();
                    Lobby.enterGame(p);
                    p.sendMessage(Component.text(GameStart.byMode(games, ctx.catalog(), p, mode)));
                    return;
                }
                if (m == Material.RED_BED) {
                    Lobby.send(p);
                    return;
                }
            }
        });

        // spectator chat channel
        ctx.events().addListener(PlayerChatEvent.class, event -> {
            Player p = event.getPlayer();
            Object og = games.gameAt(p.getInstance());
            if (!(og instanceof SkywarsGame sw)) return;
            if (sw.state() != SkywarsGame.State.PLAYING || sw.alive().contains(p.getUuid())) return;
            event.setFormattedMessage(Component.text("\u00a77[SPECTATOR] " + p.getUsername() + ": "
                    + event.getRawMessage()));
            event.getRecipients().removeIf(r -> games.gameAt(r.getInstance()) != sw
                    || sw.alive().contains(r.getUuid()));
        });

        // /kit - open the SkyWars kit selector or pick a kit by name
        Command kit = new Command("kit");
        kit.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            Object g = games.gameAt(p.getInstance());
            boolean insane = g instanceof SkywarsGame sw && sw.insane();
            p.openInventory(KitMenu.build(p.getUuid(), insane));
        });
        kit.addSyntax((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            String name = context.get("name");
            SkywarsKits k = SkywarsKits.byName(name);
            if (k == null) { sender.sendMessage("\u00a7cNo SkyWars kit called " + name + "."); return; }
            SkywarsKits.select(p.getUuid(), k);
            p.sendMessage(Component.text("\u00a7aSelected SkyWars kit: \u00a7e" + k.displayName));
        }, ArgumentType.Word("name"));
        MinecraftServer.getCommandManager().register(kit);
        ctx.command().addSyntax((sender, context) -> sender.sendMessage(
                "Use /kit to open the SkyWars kit selector or /kit <name>."), ArgumentType.Literal("kit"));
    }

    private static void giveSpectatorItems(Player p) {
        p.getInventory().clear();
        p.getInventory().setItemStack(0, ItemStack.of(Material.COMPASS)
                .withCustomName(Component.text("\u00a7a\u00a7lTeleporter \u00a77(Right Click)"))
                .withLore(Component.text("\u00a77Right-click to spectate players!")));
        p.getInventory().setItemStack(7, ItemStack.of(Material.PAPER)
                .withCustomName(Component.text("\u00a7b\u00a7lPlay Again \u00a77(Right Click)"))
                .withLore(Component.text("\u00a77Right-click to play another game!")));
        p.getInventory().setItemStack(8, ItemStack.of(Material.RED_BED)
                .withCustomName(Component.text("\u00a7c\u00a7lReturn to Lobby \u00a77(Right Click)"))
                .withLore(Component.text("\u00a77Right-click to leave to the lobby!")));
    }
}
