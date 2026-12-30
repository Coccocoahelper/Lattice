package net.h2020.minestom;

import net.h2020.api.core.PlayAgainFlow;
import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.entity.Player;
import net.minestom.server.event.entity.EntityDamageEvent;
import net.minestom.server.event.inventory.InventoryPreClickEvent;
import net.minestom.server.event.player.PlayerBlockBreakEvent;
import net.minestom.server.event.player.PlayerBlockInteractEvent;
import net.minestom.server.event.player.PlayerChatEvent;
import net.minestom.server.event.player.PlayerDeathEvent;
import net.minestom.server.event.player.PlayerDisconnectEvent;
import net.minestom.server.event.player.PlayerEntityInteractEvent;
import net.minestom.server.event.player.PlayerRespawnEvent;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.event.player.PlayerUseItemOnBlockEvent;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.click.Click;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.timer.TaskSchedule;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** SkyWars: launcher, events, kit menu, spectator items and the SkywarsListener rule set. */
public final class SkywarsModule implements LatticeModule {

    private static String customName(ItemStack s) {
        if (s == null) return "";
        try {
            net.kyori.adventure.text.Component c = s.get(net.minestom.server.component.DataComponents.CUSTOM_NAME);
            return c == null ? "" : net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                    .legacySection().serialize(c);
        } catch (Throwable t) { return ""; }
    }

    private static boolean isKit(ItemStack s) {
        return s != null && s.material() == Material.BOW && customName(s).contains("Kit Selector");
    }

    private static boolean isLeave(ItemStack s) {
        return s != null && s.material() == Material.RED_BED && customName(s).contains("Leave");
    }

    /** {@link SkywarsGame#join} moves an online player itself, and moving them into the same world twice is an error. */
    private static void enter(Player player, SkywarsGame game) {
        if (player.getInstance() != game.arena().instance())
            player.setInstance(game.arena().instance(), game.spawnFor(player.getUuid()));
    }

    @Override
    public void install(LatticeContext ctx) {
        final Games games = ctx.games();
        final Map<UUID, DeathCause> lastCause = new HashMap<UUID, DeathCause>();
        final Map<UUID, UUID> lastDamager = new HashMap<UUID, UUID>();

        GameStart.register("SKYWARS", new GameStart.Launcher() {
            @Override public String start(Games g, Player player, MapInfo map, boolean insane) {
                InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
                SkywarsGame game = new SkywarsGame(new Arena(map, instance, g.slimeRoot()), insane);
                g.add(instance, game);
                game.start();
                int i = game.join(player.getUuid());
                if (i < 0) return map.name() + " has no free island spawn.";
                enter(player, game);
                game.forceStart();
                SkywarsScoreboard board = new SkywarsScoreboard(game);
                board.show(player);
                game.onSecond(board::update);
                return "Playing " + map.family() + "/" + map.name() + " on island " + i + ".";
            }
            @Override public String startWithMode(Games g, Player player, MapInfo map, boolean insane,
                                                  GameModes.Mode mode) {
                InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
                SkywarsGame game = new SkywarsGame(new Arena(map, instance, g.slimeRoot()),
                        insane || (mode != null && mode.id().contains("insane")), mode == null ? null : mode.id());
                g.add(instance, game);
                game.start();
                int i = game.join(player.getUuid());
                if (i < 0) return map.name() + " has no free island spawn.";
                enter(player, game);
                SkywarsScoreboard board = new SkywarsScoreboard(game);
                board.show(player);
                game.onSecond(board::update);
                return "Joined " + map.family() + "/" + map.name() + " (" + (mode == null ? "Solo" : mode.displayName())
                        + ") on island " + i + ".";
            }
            @Override public String joinWaiting(Games g, Player player, GameModes.Mode mode) {
                SkywarsGame best = null;
                int bestCount = -1;
                for (Object o : g.all()) {
                    if (!(o instanceof SkywarsGame sw)) continue;
                    if (sw.state() != SkywarsGame.State.WAITING && sw.state() != SkywarsGame.State.COUNTDOWN)
                        continue;
                    if (sw.modeId() == null || mode == null || !sw.modeId().equalsIgnoreCase(mode.id())) continue;
                    if (sw.playerCount() >= sw.maxPlayers()) continue;
                    if (sw.playerCount() > bestCount) { best = sw; bestCount = sw.playerCount(); }
                }
                if (best == null) return null;
                int island = best.join(player.getUuid());
                if (island < 0) return null;
                enter(player, best);
                SkywarsScoreboard board = new SkywarsScoreboard(best);
                board.show(player);
                best.onSecond(board::update);
                return "Joined " + best.arena().map().family() + "/" + best.arena().map().name()
                        + " (" + best.playerCount() + "/" + best.maxPlayers() + ") on island " + island + ".";
            }
            @Override public Object createGame(Games g, MapInfo map, GameModes.Mode mode) {
                InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
                SkywarsGame game = new SkywarsGame(new Arena(map, instance, g.slimeRoot()),
                        mode != null && mode.id().contains("insane"), mode == null ? null : mode.id());
                if (mode != null) game.setModeId(mode.id());
                g.add(instance, game);
                game.start();
                return game;
            }
        });

        // death fallback (e.g. /kill): delegate to eliminate with the cause tracked from damage
        ctx.events().addListener(PlayerDeathEvent.class, event -> {
            Player p = event.getPlayer();
            Object game = games.gameAt(p.getInstance());
            if (game instanceof SkywarsGame sw) {
                event.setChatMessage(Component.empty());
                DeathCause cause = lastCause.remove(p.getUuid());
                UUID killer = lastDamager.remove(p.getUuid());
                if (sw.state() == SkywarsGame.State.PLAYING && sw.isAlive(p.getUuid())) {
                    sw.eliminate(p.getUuid(), cause == null ? DeathCause.OTHER : cause, killer,
                            cause != DeathCause.VOID, true);
                }
                MinecraftServer.getSchedulerManager().buildTask(() -> {
                    if (p.isOnline() && games.gameAt(p.getInstance()) == sw) p.respawn();
                }).delay(TaskSchedule.tick(1)).schedule();
            }
        });

        ctx.events().addListener(EntityDamageEvent.class, event -> {
            if (!(event.getEntity() instanceof Player victim)) return;
            Object game = games.gameAt(victim.getInstance());
            if (!(game instanceof SkywarsGame sw)) return;
            net.minestom.server.entity.damage.Damage dmg = event.getDamage();
            net.minestom.server.entity.Entity attackerE = dmg.getAttacker();
            if (!(attackerE instanceof Player)) {
                net.minestom.server.entity.Entity src = dmg.getSource();
                if (src instanceof Player) attackerE = src;
            }
            Player attacker = attackerE instanceof Player ap ? ap : null;
            String typeKey = dmg.getType() == null || dmg.getType().key() == null ? ""
                    : dmg.getType().key().value();
            boolean projectile = typeKey.contains("arrow") || typeKey.contains("projectile");

            if (attacker != null && attacker != victim) {
                SkywarsGame ag = games.gameAt(attacker.getInstance()) instanceof SkywarsGame g2 ? g2 : null;
                if (ag == sw && (sw.preGame() || sw.state() == SkywarsGame.State.ENDING
                        || !sw.isAlive(attacker.getUuid()))) {
                    event.setCancelled(true);
                    return;
                }
            }
            if (sw.state() != SkywarsGame.State.PLAYING || !sw.isAlive(victim.getUuid())) {
                event.setCancelled(true);
                if (typeKey.contains("fire")) victim.setFireTicks(0);
                return;
            }
            boolean fall = typeKey.contains("fall");
            if (fall && sw.fallProtected(victim)) { event.setCancelled(true); return; }
            if (attacker != null && attacker != victim) {
                if (!sw.contains(attacker.getUuid()) || sw.sameTeam(victim, attacker)) {
                    event.setCancelled(true);
                    return;
                }
                sw.recordDamage(victim.getUuid(), attacker.getUuid(), projectile);
            }
            DeathCause cause = causeOf(typeKey, attacker, victim, sw);
            UUID killerId = attacker != null && attacker != victim ? attacker.getUuid() : null;
            lastCause.put(victim.getUuid(), cause);
            if (killerId != null) lastDamager.put(victim.getUuid(), killerId);
            float hp = victim.getHealth();
            if (!typeKey.contains("void") && hp - dmg.getAmount() > 0) {
                if (cause == DeathCause.BOW && killerId != null) ArrowDamage.tell(attacker, victim, sw.coloredName(victim.getUuid()));
                return;
            }
            event.setCancelled(true);
            UUID credit = killerId != null ? killerId : sw.recentAttacker(victim.getUuid());
            if (cause == DeathCause.DRAGON) credit = null;
            sw.eliminate(victim.getUuid(), cause, credit, cause != DeathCause.VOID, false);
        });

        ctx.events().addListener(PlayerDisconnectEvent.class, event -> {
            Object game = games.gameAt(event.getPlayer().getInstance());
            if (game instanceof SkywarsGame sw) sw.leave(event.getPlayer().getUuid());
        });
        ctx.events().addListener(PlayerRespawnEvent.class, event -> {
            Player p = event.getPlayer();
            Object any = games.gameAt(p.getInstance());
            if (any instanceof SkywarsGame sw) {
                if (sw.isAlive(p.getUuid()) && sw.spawnFor(p.getUuid()) != null && sw.preGame()) {
                    event.setRespawnPosition(sw.spawnFor(p.getUuid()));
                } else if (sw.isAlive(p.getUuid()) && sw.state() == SkywarsGame.State.PLAYING
                        && sw.spawnFor(p.getUuid()) != null) {
                    event.setRespawnPosition(sw.spawnFor(p.getUuid()));
                } else {
                    sw.afterRespawn(p);
                }
            }
        });

        // block rules: the whole map can be dug, cage blocks never break, pre-game/spectator denied
        ctx.events().addListener(PlayerBlockBreakEvent.class, event -> {
            Object g = games.gameAt(event.getPlayer().getInstance());
            if (!(g instanceof SkywarsGame sw)) return;
            Player p = event.getPlayer();
            var pos = event.getBlockPosition();
            if (sw.isCageBlock(pos.blockX(), pos.blockY(), pos.blockZ())) {
                BlockResync.deny(event);
                return;
            }
            if (sw.state() != SkywarsGame.State.PLAYING || !sw.alive().contains(p.getUuid())) {
                BlockResync.deny(event);
                return;
            }
            if (!sw.canBreak(p, pos, event.getBlock())) {
                BlockResync.deny(event);
                return;
            }
            sw.onBlockBroken(p, pos, event.getBlock());
        });
        ctx.events().addListener(PlayerBlockInteractEvent.class, event -> {
            Object g = games.gameAt(event.getPlayer().getInstance());
            if (!(g instanceof SkywarsGame sw)) return;
            Player p = event.getPlayer();
            if (sw.preGame() || sw.state() == SkywarsGame.State.ENDING || !sw.alive().contains(p.getUuid()))
                event.setCancelled(true);
        });
        ctx.events().addListener(PlayerEntityInteractEvent.class, event -> {
            Object g = games.gameAt(event.getPlayer().getInstance());
            if (!(g instanceof SkywarsGame sw)) return;
            Player p = event.getPlayer();
            if (sw.preGame() || sw.state() == SkywarsGame.State.ENDING || !sw.alive().contains(p.getUuid())) {
                // no cancellable entity-interact event on this Minestom build; ensure no item/menu opens
                p.closeInventory();
            }
        });

        ctx.events().addListener(net.minestom.server.event.inventory.InventoryOpenEvent.class, event -> {
            if (games.gameAt(event.getPlayer().getInstance()) instanceof SkywarsGame sw) sw.chestOpened(event.getInventory());
        });

        ctx.events().addListener(InventoryPreClickEvent.class, event -> {
            Player p = event.getPlayer();
            if (p == null) return;
            Object g = games.gameAt(p.getInstance());
            if (!(g instanceof SkywarsGame sw)) return;
            if (sw.preGame() || sw.state() == SkywarsGame.State.ENDING || !sw.alive().contains(p.getUuid())) {
                event.setCancelled(true);
            }
        });

        ctx.events().addListener(net.minestom.server.event.inventory.InventoryClickEvent.class, event -> {
            if (!(event.getInventory() instanceof Inventory inv)) return;
            Player p = event.getPlayer();
            Object g = games.gameAt(p.getInstance());
            boolean insane = g instanceof SkywarsGame sw && sw.insane();
            if (KitMenu.isMenu(inv)) { KitMenu.click(p, inv, event.getSlot(), insane); return; }
            if (SkywarsTeleporterMenu.isMenu(inv)) SkywarsTeleporterMenu.click(p, inv, event.getSlot());
        });

        Enchanting.install(ctx.events(), games);

        // cage items (Kit Selector bow, Leave bed) and spectator hotbar (compass, play again, return lobby)
        ctx.events().addListener(PlayerUseItemEvent.class, event -> {
            Player p = event.getPlayer();
            Material m = event.getItemStack().material();
            Object g = games.gameAt(p.getInstance());
            if (!(g instanceof SkywarsGame sw)) return;
            if (sw.preGame()) {
                event.setCancelled(true);
                if (isKit(event.getItemStack())) {
                    MenuStyle.open(p, "skywars-kits", KitMenu.build(p.getUuid(), sw.insane()));
                } else if (isLeave(event.getItemStack())) {
                    sw.leave(p.getUuid());
                    Lobby.send(p, Lobby.SKYWARS);
                }
                return;
            }
            if (sw.state() == SkywarsGame.State.ENDING) { event.setCancelled(true); return; }
            if (sw.contains(p.getUuid()) && !sw.alive().contains(p.getUuid())) {
                event.setCancelled(true);
                if (m == Material.COMPASS) {
                    MenuStyle.open(p, "spectator-teleporter", SkywarsTeleporterMenu.build(sw));
                    return;
                }
                if (m == Material.PAPER) {
                    String reply = PlayAgainFlow.requeue(p, ctx.catalog(), games);
                    if (reply != null && !reply.isEmpty()) p.sendMessage(Component.text(reply));
                    return;
                }
                if (m == Material.RED_BED) {
                    sw.leave(p.getUuid());
                    Lobby.send(p, Lobby.SKYWARS);
                }
                return;
            }
            if (sw.state() == SkywarsGame.State.PLAYING && sw.alive().contains(p.getUuid())) {
                if (m == Material.COMPASS || (m == Material.PAPER
                        && customName(event.getItemStack()).contains("Play Again"))) {
                    event.setCancelled(true);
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
            MenuStyle.open(p, "skywars-kits", KitMenu.build(p.getUuid(), insane));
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

    private static DeathCause causeOf(String typeKey, Player attacker, Player victim, SkywarsGame sw) {
        if (victim.getPosition().y() < 0 || typeKey.contains("void")) return DeathCause.VOID;
        if (typeKey.contains("fall")) return DeathCause.FALL;
        if (typeKey.contains("fire") || typeKey.contains("lava") || typeKey.contains("burn")) return DeathCause.FIRE;
        if (typeKey.contains("explosion")) return DeathCause.EXPLOSION;
        if (typeKey.contains("dragon")) return DeathCause.DRAGON;
        if (typeKey.contains("arrow")) return DeathCause.BOW;
        if (typeKey.contains("projectile")) return DeathCause.PROJECTILE;
        if (typeKey.contains("attack") || typeKey.contains("player") || attacker != null) return DeathCause.MELEE;
        return DeathCause.OTHER;
    }
}
