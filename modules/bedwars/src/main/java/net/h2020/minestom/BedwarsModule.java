package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.event.inventory.InventoryClickEvent;
import net.minestom.server.event.player.PlayerBlockBreakEvent;
import net.minestom.server.event.player.PlayerBlockInteractEvent;
import net.minestom.server.event.player.PlayerBlockPlaceEvent;
import net.minestom.server.event.player.PlayerDeathEvent;
import net.minestom.server.event.player.PlayerRespawnEvent;
import net.minestom.server.event.player.PlayerStartDiggingEvent;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.UUID;

/** Bed Wars: game launcher, events, menus and commands. */
public final class BedwarsModule implements LatticeModule {

    @Override
    public void install(LatticeContext ctx) {
        final Games games = ctx.games();
        BedwarsSettings.reload();
        ShopConfig.export();
        ShopConfig.load();
        ShopConfig.ensurePresets();
        LatticeConfig.onReload(() -> { BedwarsSettings.reload(); ShopConfig.load(); });
        // Bed Wars keeps hunger full and saturation at the default 5 (not the old forced max 20); re-applied in
        // BedwarsGame.tick. Polyp's exhaustion is disabled per Bed Wars arena in BedwarsGame's constructor.
        BedwarsToolsImpl bwTools = new BedwarsToolsImpl();
        net.h2020.api.H2020.register(net.h2020.api.game.BedwarsTools.class, bwTools);
        SettingsMenu.setQuickBuyImporter(new SettingsMenu.QuickBuyImporter() {
            @Override public java.util.List<String> namedLayout(String name) {
                return bwTools.namedQuickBuyLayout(name);
            }
            @Override public String applyLayout(Player p, java.util.List<String> layout) {
                return bwTools.setQuickBuyLayout(p, layout);
            }
        });

        for (BedwarsDreamRotation.DreamMode dm : BedwarsDreamRotation.modes())
            GameModes.register(new GameModes.Mode("BEDWARS_DREAM", dm.modeId(), dm.displayName(),
                    dm.teamSize(), dm.teams()));
        GameStart.register("BEDWARS", new GameStart.Launcher() {
            @Override public String start(Games g, Player player, MapInfo map, boolean insane) {
                return launch(g, player, map, null);
            }
            @Override public String startWithMode(Games g, Player player, MapInfo map, boolean insane,
                                                  GameModes.Mode mode) {
                return launch(g, player, map, mode);
            }
            @Override public String joinWaiting(Games g, Player player, GameModes.Mode mode) {
                BedwarsGame best = null;
                int bestCount = -1;
                for (Object o : g.all()) {
                    if (!(o instanceof BedwarsGame bg)) continue;
                    if (bg.state() != BedwarsGame.State.WAITING && bg.state() != BedwarsGame.State.COUNTDOWN)
                        continue;
                    if (bg.modeId() == null || !bg.modeId().equalsIgnoreCase(mode.id())) continue;
                    if (bg.privateCode() != null || bg.totalPlayers() >= bg.maxPlayers()) continue;
                    if (bg.totalPlayers() > bestCount) { best = bg; bestCount = bg.totalPlayers(); }
                }
                if (best == null) return null;
                String team = best.join(player);
                if (team == null) return null;
                if (team.isEmpty()) team = best.teamOf(player.getUuid());
                best.scoreboard().show(player);
                best.onSecond(best.scoreboard()::update);
                String where = best.state() == BedwarsGame.State.WAITING
                        ? "Waiting for players (" + best.totalPlayers() + "/" + best.minPlayers() + ")..."
                        : best.state() == BedwarsGame.State.COUNTDOWN
                        ? "Starting in " + Math.max(1, (int) Math.ceil(best.countdown() / 20.0)) + "s..."
                        : "Playing.";
                return "Joined " + best.arena().map().family() + "/" + best.arena().map().name()
                        + (team == null || team.isEmpty() ? "" : " as " + team) + ". " + where;
            }
            private String launch(Games g, Player player, MapInfo map, GameModes.Mode mode) {
                BedwarsGame game = null;
                for (Object o : g.all()) {
                    if (!(o instanceof BedwarsGame bg)) continue;
                    if (!bg.arena().map().name().equalsIgnoreCase(map.name())) continue;
                    if (!bg.arena().map().family().equalsIgnoreCase(map.family())) continue;
                    if (bg.state() != BedwarsGame.State.WAITING && bg.state() != BedwarsGame.State.COUNTDOWN)
                        continue;
                    String wantMode = mode == null ? null : mode.id();
                    if (wantMode == null ? bg.modeId() != null : !wantMode.equalsIgnoreCase(bg.modeId()))
                        continue;
                    if (bg.privateCode() != null || bg.totalPlayers() >= bg.maxPlayers()) continue;
                    game = bg;
                    break;
                }
                if (game == null) {
                    InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
                    game = new BedwarsGame(new Arena(map, instance, g.slimeRoot()));
                    if (mode != null) game.setModeId(mode.id());
                    g.add(instance, game);
                    game.start();
                }
                String team = game.join(player);
                if (team == null) return "Could not join " + map.family() + "/" + map.name() + ".";
                if (team.isEmpty()) team = game.teamOf(player.getUuid());
                game.scoreboard().show(player);
                game.onSecond(game.scoreboard()::update);
                String where = game.state() == BedwarsGame.State.WAITING
                        ? "Waiting for players (" + game.totalPlayers() + "/" + game.minPlayers() + ")..."
                        : game.state() == BedwarsGame.State.COUNTDOWN
                        ? "Starting in " + Math.max(1, (int) Math.ceil(game.countdown() / 20.0)) + "s..."
                        : "Playing.";
                return "Joined " + map.family() + "/" + map.name()
                        + (team == null || team.isEmpty() ? "" : " as " + team) + ". " + where;
            }
            @Override public Object createGame(Games g, MapInfo map, GameModes.Mode mode) {
                InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
                BedwarsGame game = new BedwarsGame(new Arena(map, instance, g.slimeRoot()));
                if (mode != null) game.setModeId(mode.id());
                g.add(instance, game);
                game.start();
                return game;
            }
        });

        // death: record the kill/death, then a bed respawns after the 5 s delay (ghost in the meantime); without a
        // bed the player is out and becomes a spectator. No vanilla death screen, like Hypixel.
        ctx.events().addListener(PlayerDeathEvent.class, event -> {
            Object game = games.gameAt(event.getPlayer().getInstance());
            if (game instanceof BedwarsGame bw) {
                Player dead = event.getPlayer();
                event.setChatMessage(Component.empty());
                dead.setEnableRespawnScreen(false);
                bw.handleDeath(dead);
                // the body is only marked dead after this event, so respawning it here does nothing. A client asks
                // for the respawn itself; a bot has none and would stay dead for the rest of the game.
                MinecraftServer.getSchedulerManager().buildTask(() -> {
                    if (dead.isOnline() && games.gameAt(dead.getInstance()) == bw) dead.respawn();
                }).delay(net.minestom.server.timer.TaskSchedule.tick(1)).schedule();
            }
        });
        // explosions: Polyp selects blocks, Bed Wars filters to player-placed non-bed blocks before destruction
        ctx.events().addListener(io.github.term4.polyp.api.event.explosion.ExplosionEvent.class, event -> {
            java.util.List<net.minestom.server.coordinate.Point> blocks = event.blocks();
            if (blocks.isEmpty()) return;
            Object g = games.gameAt(event.instance());
            if (!(g instanceof LatticeGame rule)) { blocks.clear(); return; }
            blocks.removeIf(pos -> !rule.canExplosionBreak(pos, event.instance().getBlock(pos)));
            rule.onExplosion(event.instance(), blocks);
        });

        // damage rules: no friendly fire, own-explosion scaling, explosion caps, armoured death handling and
        // last-hit attribution for kill credit (Bukkit Combat)
        ctx.events().addListener(net.minestom.server.event.entity.EntityDamageEvent.class, event -> {
            if (!(event.getEntity() instanceof net.minestom.server.entity.LivingEntity le)) return;
            if (!(le instanceof Player victim)) return;
            Object game = games.gameAt(victim.getInstance());
            if (!(game instanceof BedwarsGame bw)) return;
            if (bw.state() != BedwarsGame.State.PLAYING || bw.teamOf(victim.getUuid()) == null
                    || bw.isOut(victim.getUuid()) || bw.respawning(victim.getUuid())) {
                event.setCancelled(true);
                return;
            }
            net.minestom.server.entity.damage.Damage dmg = event.getDamage();
            String type = dmg.getType() == null || dmg.getType().key() == null ? ""
                    : dmg.getType().key().value();
            net.minestom.server.entity.Entity attacker = dmg.getAttacker();
            if (!(attacker instanceof Player)) {
                net.minestom.server.entity.Entity src = dmg.getSource();
                if (src instanceof Player) attacker = src;
            }
            net.minestom.server.entity.Entity sourceEntity = attacker;
            if (!(attacker instanceof Player) && attacker != null) {
                Player credited = bw.creditedAttacker(attacker);
                if (credited != null) attacker = credited;
            }
            if (attacker instanceof Player a) {
                String vt = bw.teamOf(victim.getUuid()), at = bw.teamOf(a.getUuid());
                if (a != victim && vt != null && vt.equals(at)) {
                    event.setCancelled(true);
                    return;
                }
            }
            float amount = dmg.getAmount();
            boolean fireball = type.equals("fireball") || type.equals("unattributed_fireball")
                    || (type.equals("explosion") && sourceEntity != null
                            && (sourceEntity.getEntityType() == net.minestom.server.entity.EntityType.FIREBALL
                                    || FireballGadget.owner(sourceEntity) != null));
            boolean explosion = fireball || type.equals("explosion") || type.equals("player_explosion");
            if (explosion) {
                if (attacker == victim && victim != null) {
                    if (fireball) dmg.setAmount(Math.min(amount * 0.25f, 2.5f));
                    else dmg.setAmount(Math.min(amount * 0.4f, 6.0f));
                } else if (fireball) {
                    dmg.setAmount(Math.min(amount, 6.0f));
                } else {
                    dmg.setAmount(Math.min(amount, 10.0f));
                }
            }
            bw.recordDamageEvent(victim, dmg);
            if (type.equals("arrow") && attacker instanceof Player shooter && shooter != victim
                    && victim.getHealth() > dmg.getAmount()) {
                ArrowDamage.tell(shooter, victim, bw.feedName(victim.getUuid()));
            }
        });

        // in-game chat: spectator channel, team chat, "!" shout with a 60 s cooldown (Bukkit BedwarsGame.chat)
        final java.util.Map<UUID, Long> shoutCooldown = new java.util.concurrent.ConcurrentHashMap<UUID, Long>();
        // the Pop-up Tower stands where the chest would go; items that are blocks only ever come as a block being placed
        ctx.events().addListener(PlayerBlockPlaceEvent.class, event -> {
            Player p = event.getPlayer();
            if (!event.getBlock().compare(Block.CHEST) || !(games.gameAt(p.getInstance()) instanceof BedwarsGame tbw)) return;
            event.setCancelled(true);
            if (tbw.state() != BedwarsGame.State.PLAYING || tbw.teamOf(p.getUuid()) == null || tbw.isOut(p.getUuid())) return;
            net.minestom.server.coordinate.BlockVec at = event.getBlockPosition();
            String deny = tbw.placeDenial(p, at, Block.LADDER);
            if (deny != null) { p.sendMessage(Component.text(deny)); return; }
            PopUpTowerGadget.build(p, tbw, at.blockX(), at.blockY(), at.blockZ(), tbw.teamOf(p.getUuid()), p.getPosition().yaw());
            consume(p);
        });
        // the Dream Defender is set down on a block
        ctx.events().addListener(net.minestom.server.event.player.PlayerUseItemOnBlockEvent.class, event -> {
            Player p = event.getPlayer();
            if (event.getItemStack().material() != Material.IRON_GOLEM_SPAWN_EGG) return;
            if (!(games.gameAt(p.getInstance()) instanceof BedwarsGame gbw) || gbw.state() != BedwarsGame.State.PLAYING
                    || gbw.teamOf(p.getUuid()) == null || gbw.isOut(p.getUuid())) return;
            net.minestom.server.utils.Direction d = event.getBlockFace().toDirection();
            net.minestom.server.coordinate.Point at = event.getPosition().add(d.normalX(), d.normalY(), d.normalZ());
            MobGadgets.spawnDreamDefender(p.getInstance(), new Pos(at.blockX() + 0.5, at.blockY(), at.blockZ() + 0.5, p.getPosition().yaw(), 0),
                    gbw, gbw.teamOf(p.getUuid()), p.getUuid());
            consume(p);
        });
        ctx.events().addListener(net.minestom.server.event.player.PlayerChatEvent.class, event -> {
            Player p = event.getPlayer();
            Object og = games.gameAt(p.getInstance());
            if (!(og instanceof BedwarsGame bw)) return;
            if (bw.state() != BedwarsGame.State.PLAYING && bw.state() != BedwarsGame.State.ENDING) return;
            String msg = event.getRawMessage();
            if (msg == null || msg.trim().isEmpty()) return;
            String name = BedwarsGame.rankName(p);
            boolean ranked = false;
            try { ranked = Profiles.get(p).rank != Rank.NONE; } catch (Throwable ignored) { }
            String sep = (ranked ? "\u00a7f" : "\u00a77") + ": ";
            String team = bw.teamOf(p.getUuid());
            if (bw.state() == BedwarsGame.State.PLAYING && (bw.isOut(p.getUuid()) || team == null)) {
                event.setFormattedMessage(Component.text("\u00a77[SPECTATOR] " + name + sep + msg));
                event.getRecipients().removeIf(r -> games.gameAt(r.getInstance()) != bw
                        || (!bw.isOut(r.getUuid()) && bw.teamOf(r.getUuid()) != null));
                return;
            }
            if (bw.state() == BedwarsGame.State.PLAYING && !bw.soloMode()) {
                if (msg.startsWith("!") && msg.length() > 1) {
                    long now = System.currentTimeMillis();
                    Long last = shoutCooldown.get(p.getUuid());
                    if (last != null && now - last < 60000L) {
                        event.setCancelled(true);
                        p.sendMessage(Component.text("\u00a7cYou must wait \u00a7e"
                                + ((60000L - (now - last) + 999L) / 1000L)
                                + "\u00a7c seconds until you can use /shout again!"));
                        return;
                    }
                    shoutCooldown.put(p.getUuid(), now);
                    event.setFormattedMessage(Component.text("\u00a76[SHOUT] " + teamTag(team)
                            + name + sep + msg.substring(1).trim()));
                    event.getRecipients().removeIf(r -> games.gameAt(r.getInstance()) != bw);
                    return;
                }
                event.setFormattedMessage(Component.text("\u00a79[TEAM] " + name + sep + msg));
                event.getRecipients().removeIf(r -> games.gameAt(r.getInstance()) != bw
                        || team == null || !team.equals(bw.teamOf(r.getUuid())));
                return;
            }
            event.setFormattedMessage(Component.text(teamTag(team) + name + sep + msg));
            event.getRecipients().removeIf(r -> games.gameAt(r.getInstance()) != bw);
        });
        // a disconnecting player leaves their team, so elimination/win checks still run
        ctx.events().addListener(net.minestom.server.event.player.PlayerDisconnectEvent.class, event -> {
            Object game = games.gameAt(event.getPlayer().getInstance());
            if (game instanceof BedwarsGame bw) bw.onDisconnect(event.getPlayer().getUuid());
        });
        // login rejoin prompt: a player with a saved rejoin game id gets a clickable line on spawn
        ctx.events().addListener(net.minestom.server.event.player.PlayerSpawnEvent.class, event -> {
            if (!event.isFirstSpawn()) return;
            Player p = event.getPlayer();
            String gid = Profiles.playerData(p, "bedwars.rejoin");
            if (gid == null) return;
            BedwarsGame rg = BedwarsGame.byId(gid);
            if (rg == null || !rg.canRejoin(p.getUuid())) return;
            net.kyori.adventure.text.Component line = Component.text("\u00a7cYou have a game currently ongoing! ")
                    .append(Component.text("\u00a7aClick here to rejoin.")
                            .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/rejoin")));
            p.sendMessage(line);
        });
        ctx.events().addListener(PlayerRespawnEvent.class, event -> {
            Object any = games.gameAt(event.getPlayer().getInstance());
            Player p = event.getPlayer();
            if (any instanceof BedwarsGame game) {
                String team = game.teamOf(p.getUuid());
                if (game.state() == BedwarsGame.State.WAITING || game.state() == BedwarsGame.State.COUNTDOWN) {
                    // Bukkit onRespawn: every waiting/starting respawn lands back in the waiting lobby
                    event.setRespawnPosition(game.waitingLobbyPos());
                    return;
                }
                if (game.respawning(p.getUuid())) {
                    event.setRespawnPosition(game.spectatorSpawn());
                    game.enterGhost(p);
                } else if (game.isOut(p.getUuid()) || team == null) {
                    game.makeSpectator(p);
                    String[] title = Titles.spectator();
                    Titles.show(p, title[0], title[1], 0, 60, 20);
                } else {
                    event.setRespawnPosition(game.teamSpawn(team));
                    p.getInventory().clear();
                    BedwarsKits.apply(game, team, p.getUuid(), p.getInventory());
                    game.applyTeamEffects(p);
                    String[] title = Titles.respawned();
                    Titles.show(p, title[0], title[1], 0, 30, 10);
                }
            }
        });

        // shopkeepers: right-click the team's Item Shop or Team Upgrades villager (playing players only)
        ctx.events().addListener(net.minestom.server.event.player.PlayerEntityInteractEvent.class, event -> {
            Object g = games.gameAt(event.getTarget().getInstance());
            if (!(g instanceof BedwarsGame bw)) return;
            if (bw.state() == BedwarsGame.State.WAITING || bw.state() == BedwarsGame.State.COUNTDOWN) return;
            BedwarsGame.NpcInfo info = bw.npcInfo(event.getTarget());
            if (info == null) return;
            Player p = event.getPlayer();
            String pteam = bw.teamOf(p.getUuid());
            if (bw.state() != BedwarsGame.State.PLAYING || pteam == null || bw.isOut(p.getUuid())) return;
            if (info.kind() == BedwarsGame.NpcKind.ITEM_SHOP) {
                MenuStyle.open(p, "bedwars-shop", ShopMenu.home(p));
            } else {
                MenuStyle.open(p, "bedwars-upgrades", UpgradeShopMenu.build(bw, pteam,
                        Shop.count(p.getInventory(), Material.DIAMOND)));
            }
        });

        // Bed Wars menus cancel every click before the window moves items; the post-click InventoryClickEvent
        // cannot cancel in Minestom. Also enforces the ender chest's first-tier tool rule (Bukkit onClick).
        ctx.events().addListener(net.minestom.server.event.inventory.InventoryPreClickEvent.class, event -> {
            Player p = event.getPlayer();
            if (p == null) return;
            Object wg0 = Games.gameAtInstance(p.getInstance());
            if (wg0 instanceof BedwarsGame wbw0 && (wbw0.state() == BedwarsGame.State.WAITING
                    || wbw0.state() == BedwarsGame.State.COUNTDOWN)) {
                event.setCancelled(true);
                return;
            }
            net.minestom.server.inventory.AbstractInventory clicked = event.getInventory();
            net.minestom.server.inventory.AbstractInventory open = p.getOpenInventory();
            boolean clickedMenu = clicked instanceof Inventory ci && isBedwarsMenu(ci);
            Inventory top = open instanceof Inventory oi ? oi : null;
            boolean topMenu = top != null && isBedwarsMenu(top);
            if (clickedMenu || topMenu) {
                event.setCancelled(true);
                if (clickedMenu) {
                    Inventory inv = (Inventory) clicked;
                    int slot = event.getSlot();
                    net.minestom.server.inventory.click.ClickType clickType = clickType(event.getClick());
                    if (slot >= 0 && slot < inv.getSize()) {
                        MinecraftServer.getSchedulerManager().buildTask(() -> {
                            if (p.isRemoved()) return;
                            if (p.getOpenInventory() != inv) return;
                            handleBedwarsMenuClick(p, inv, slot, clickType);
                        }).delay(net.minestom.server.timer.TaskSchedule.tick(1)).schedule();
                    }
                }
                return;
            }
            Object g = Games.gameAtInstance(p.getInstance());
            if (!(g instanceof BedwarsGame bw)) return;
            Inventory ender = top;
            if (!bw.isEnderChest(p.getUuid(), ender)) return;
            if (bw.state() != BedwarsGame.State.PLAYING || bw.teamOf(p.getUuid()) == null
                    || bw.isOut(p.getUuid())) {
                event.setCancelled(true);
                return;
            }
            boolean clickedTop = clicked == ender;
            net.minestom.server.inventory.click.Click c = unwrapClick(event.getClick());
            boolean shift = c instanceof net.minestom.server.inventory.click.Click.LeftShift
                    || c instanceof net.minestom.server.inventory.click.Click.RightShift;
            ItemStack moving = null;
            if (shift && !clickedTop) moving = event.getClickedItem();
            else if (clickedTop) moving = p.getInventory().getCursorItem();
            if (isTierOneTool(moving)) {
                event.setCancelled(true);
                p.sendMessage(Component.text("\u00a7cThe first-tier tool stays in your inventory."));
            }
        });

        // no empty bottle is left of a potion
        ctx.events().addListener(net.minestom.server.event.item.PlayerFinishItemUseEvent.class, event -> {
            Player p = event.getPlayer();
            if (event.getItemStack().material() == Material.POTION && games.gameAt(p.getInstance()) instanceof BedwarsGame)
                p.scheduleNextTick(e -> {
                    for (int i = 0; i < p.getInventory().getSize(); i++)
                        if (p.getInventory().getItemStack(i).material() == Material.GLASS_BOTTLE) p.getInventory().setItemStack(i, net.minestom.server.item.ItemStack.AIR);
                });
        });

        // consumables and Bed Wars gadgets
        ctx.events().addListener(PlayerUseItemEvent.class, event -> {
            Player p = event.getPlayer();
            Material material = event.getItemStack().material();
            Object g = games.gameAt(p.getInstance());
            if (g instanceof BedwarsGame wbw
                    && (wbw.state() == BedwarsGame.State.WAITING || wbw.state() == BedwarsGame.State.COUNTDOWN)) {
                event.setCancelled(true);
                if (material == Material.RED_BED) Lobby.send(p, Lobby.BEDWARS);
                return;
            }
            if (g instanceof BedwarsGame sp && sp.isOut(p.getUuid())) {
                if (material == Material.COMPASS) {
                    MenuStyle.open(p, "spectator-teleporter", SpectatorMenu.build(sp));
                    event.setCancelled(true);
                    return;
                }
                if (material == Material.RED_BED) {
                    Lobby.send(p, Lobby.BEDWARS);
                    return;
                }
                if (material == Material.BOOK) {
                    MenuStyle.open(p, "spectator-settings", SpectatorSettingsMenu.build(p));
                    event.setCancelled(true);
                    return;
                }
            }
            if (material == Material.COMPASS && g instanceof BedwarsGame cbw
                    && cbw.state() == BedwarsGame.State.PLAYING
                    && cbw.teamOf(p.getUuid()) != null) {
                MenuStyle.open(p, "bedwars-tracker", TrackerMenu.build(cbw, p));
                event.setCancelled(true);
                return;
            }
            if (material == Material.PAPER && g instanceof BedwarsGame) {
                event.setCancelled(true);
                String reply = net.h2020.api.core.PlayAgainFlow.requeue(p, ctx.catalog(), games);
                if (reply != null && !reply.isEmpty()) p.sendMessage(Component.text(reply));
                return;
            }
            if (LuckyBlocks.isLuckyBlock(event.getItemStack()) && g instanceof BedwarsGame lbw
                    && lbw.state() == BedwarsGame.State.PLAYING
                    && lbw.teamOf(p.getUuid()) != null && !lbw.isOut(p.getUuid())) {
                consume(p);
                LuckyBlocks.open(p, lbw, lbw.teamOf(p.getUuid()));
                return;
            }
            if (material == Material.MILK_BUCKET) {
                if (g instanceof BedwarsGame bw) {
                    bw.giveTrapImmunity(p.getUuid(), 20 * 30);
                    consume(p);
                    BedwarsSounds.play(p, BedwarsSounds.BURP);
                    p.sendMessage(Component.text("Magic Milk: traps ignore you for 30 seconds."));
                }
                return;
            }
            if (material == Material.EGG && g instanceof BedwarsGame ebw && ebw.teamOf(p.getUuid()) != null) {
                BridgeEggGadget.launch(p, ebw.teamOf(p.getUuid()), ebw);
                consume(p);
                return;
            }
            if (material == Material.SNOWBALL && g instanceof BedwarsGame sbw && sbw.teamOf(p.getUuid()) != null) {
                Pos spp = p.getPosition();
                Pos seye = new Pos(spp.x(), spp.y() + p.getEyeHeight(), spp.z(), spp.yaw(), spp.pitch());
                MobGadgets.throwBedbug(p.getInstance(), seye, spp.direction(), p, sbw, sbw.teamOf(p.getUuid()));
                consume(p);
                return;
            }
        });

        // team chest: empty hand opens the team's chest, a held stack deposits, another team's chest refuses.
        // Bukkit drives this from a punch (LEFT_CLICK_BLOCK), so the left-click digging start is handled too.
        ctx.events().addListener(PlayerBlockInteractEvent.class, event -> {
            Object wg = games.gameAt(event.getPlayer().getInstance());
            if (wg instanceof BedwarsGame wbw && (wbw.state() == BedwarsGame.State.WAITING
                    || wbw.state() == BedwarsGame.State.COUNTDOWN)) {
                event.setCancelled(true);
                return;
            }
            handleTeamChest(event.getPlayer(), event.getBlock(), event.getBlockPosition(), false,
                    () -> event.setCancelled(true));
        });
        ctx.events().addListener(PlayerStartDiggingEvent.class, event -> {
            Object wg = games.gameAt(event.getPlayer().getInstance());
            if (wg instanceof BedwarsGame wbw && (wbw.state() == BedwarsGame.State.WAITING
                    || wbw.state() == BedwarsGame.State.COUNTDOWN)) {
                event.setCancelled(true);
                return;
            }
            handleTeamChest(event.getPlayer(), event.getBlock(), event.getBlockPosition(), true,
                    () -> event.setCancelled(true));
        });

        // a placed sponge soaks up nearby water, then pops
        ctx.events().addListener(PlayerBlockPlaceEvent.class, event -> {
            if (games.gameAt(event.getInstance()) == null) return;
            Block block = event.getBlock();
            if (block != null && "minecraft:sponge".equals(block.name()))
                SpongeGadget.start(event.getInstance(), event.getBlockPosition());
        });

        // breaking a team's bed takes that team's bed out of the game; only player-placed blocks can be broken
        ctx.events().addListener(PlayerBlockBreakEvent.class, event -> {
            Object g = games.gameAt(event.getPlayer().getInstance());
            if (!(g instanceof BedwarsGame game)) return;
            Player p = event.getPlayer();
            String own = game.teamOf(p.getUuid());
            if (game.state() != BedwarsGame.State.PLAYING || own == null || game.isOut(p.getUuid())) {
                BlockResync.deny(event);
                return;
            }
            net.minestom.server.coordinate.BlockVec pos = event.getBlockPosition();
            String team = game.bedOwnerAt(pos.blockX(), pos.blockY(), pos.blockZ());
            if (team != null) {
                event.setCancelled(true);
                if (team.equals(own)) {
                    BlockResync.send(p, event.getInstance(), pos, event.getBlock());
                    p.sendMessage(Component.text("\u00a7cYou can't destroy your own bed!"));
                    return;
                }
                game.breakBed(team, p);
                return;
            }
            if (!game.canBreak(p, pos, event.getBlock())) {
                BlockResync.deny(event);
                p.sendMessage(Component.text("\u00a7cYou can only break blocks placed by players!"));
                return;
            }
            game.onBlockBroken(p, pos, event.getBlock());
        });

        // /lattice upgrades - the team-upgrade menu for the Bed Wars game you are in
        ctx.command().addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            Object g = games.gameAt(player.getInstance());
            if (!(g instanceof BedwarsGame bw)) { sender.sendMessage("Not in a Bed Wars game."); return; }
            String team = bw.teamOf(player.getUuid());
            if (team == null) { sender.sendMessage("You are not on a team."); return; }
            MenuStyle.open(player, "bedwars-upgrades", UpgradeShopMenu.build(bw, team,
                    Shop.count(player.getInventory(), Material.DIAMOND)));
        }, ArgumentType.Literal("upgrades"));

        // /lattice traps - the combined Upgrades & Traps menu for the Bed Wars game you are in
        ctx.command().addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            Object g = games.gameAt(player.getInstance());
            if (!(g instanceof BedwarsGame bw)) { sender.sendMessage("Not in a Bed Wars game."); return; }
            String team = bw.teamOf(player.getUuid());
            if (team == null) { sender.sendMessage("You are not on a team."); return; }
            MenuStyle.open(player, "bedwars-upgrades", UpgradeShopMenu.build(bw, team,
                    Shop.count(player.getInventory(), Material.DIAMOND)));
        }, ArgumentType.Literal("traps"));

        // /shout <message> - team-mode shout with the same 60 s cooldown as the ! chat prefix
        net.minestom.server.command.builder.Command shoutCmd = new net.minestom.server.command.builder.Command("shout");
        shoutCmd.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            String input = context.getInput() == null ? "" : context.getInput().trim();
            String msg = input.length() > 5 ? input.substring(5).trim() : "";
            shout(games, p, msg, shoutCooldown);
        });
        shoutCmd.addSyntax((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            String[] parts = context.get("msg");
            shout(games, p, String.join(" ", parts), shoutCooldown);
        }, ArgumentType.StringArray("msg"));
        MinecraftServer.getCommandManager().register(shoutCmd);

        // /rejoin - return to the Bed Wars game you disconnected from while still running
        net.minestom.server.command.builder.Command rejoinCmd =
                new net.minestom.server.command.builder.Command("rejoin");
        rejoinCmd.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            String gid = Profiles.playerData(p, "bedwars.rejoin");
            BedwarsGame rg = BedwarsGame.byId(gid);
            if (rg == null || !rg.canRejoin(p.getUuid())) {
                p.sendMessage(Component.text("\u00a7cYou don't have an active game to rejoin!"));
                return;
            }
            Lobby.enterGame(p);
            if (rg.rejoin(p)) {
                rg.scoreboard().show(p);
                rg.onSecond(rg.scoreboard()::update);
            } else {
                p.sendMessage(Component.text("\u00a7cYou don't have an active game to rejoin!"));
            }
        });
        MinecraftServer.getCommandManager().register(rejoinCmd);

        // /lattice shop - open the shop menu
        ctx.command().addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            MenuStyle.open(player, "bedwars-shop", ShopMenu.home(player));
        }, ArgumentType.Literal("shop"));

        // /joincode <code> - join a private Bed Wars game by its code
        net.minestom.server.command.builder.Command joinCode =
                new net.minestom.server.command.builder.Command("joincode");
        joinCode.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            String[] args = rawArgs(context.getInput(), "joincode");
            if (args.length < 1) { player.sendMessage(Component.text("\u00a7cUsage: /joincode <code>")); return; }
            for (Object o : games.all()) {
                if (!(o instanceof BedwarsGame bg) || bg.privateCode() == null) continue;
                if (!bg.privateCode().equalsIgnoreCase(args[0])) continue;
                if (bg == games.gameAt(player.getInstance())) { player.sendMessage(Component.text("\u00a7cYou are already in that game.")); return; }
                if (bg.state() != BedwarsGame.State.WAITING && bg.state() != BedwarsGame.State.COUNTDOWN) {
                    player.sendMessage(Component.text("\u00a7cThat game has already begun."));
                    return;
                }
                if (bg.totalPlayers() >= bg.maxPlayers()) { player.sendMessage(Component.text("\u00a7cThat game is full.")); return; }
                player.sendMessage(Component.text(enterPrivate(bg, player)
                        ? "\u00a7aJoined the private game on \u00a7f" + bg.arena().map().name() + "\u00a7a."
                        : "\u00a7cCould not join that private game."));
                return;
            }
            player.sendMessage(Component.text("\u00a7cNo private game with code " + args[0] + "."));
        });
        MinecraftServer.getCommandManager().register(joinCode);

        // /private [players] [mode] [map] - a game only for those who have its code: no strangers, no bots
        net.minestom.server.command.builder.Command own = new net.minestom.server.command.builder.Command("private");
        own.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            String[] args = rawArgs(context.getInput(), "private");
            int players = 0;
            GameModes.Mode mode = GameModes.byId("bedwars_eight_one");
            if (args.length > 0) try { players = Integer.parseInt(args[0]); } catch (NumberFormatException e) { players = -1; }
            if (args.length > 1) mode = GameModes.byId(args[1].toLowerCase(java.util.Locale.ROOT));
            if (players != 0 && (players < 2 || players > 16) || mode == null || !mode.family().equals("BEDWARS")) {
                player.sendMessage(Component.text("\u00a7cUsage: /private [players 2-16] [mode] [map], for example /private 2 bedwars_eight_one"));
                return;
            }
            java.util.List<MapInfo> maps = ctx.catalog().arenas(mode);
            if (args.length > 2) {
                String name = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
                maps = maps.stream().filter(m -> m.name().equalsIgnoreCase(name)).toList();
            }
            if (maps.isEmpty()) { player.sendMessage(Component.text("\u00a7cNo such map for that mode.")); return; }
            MapInfo map = maps.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(maps.size()));
            if (!(GameStart.create(games, map, mode) instanceof BedwarsGame game)) return;
            String code = code(games);
            game.makePrivate(code, players);
            if (!enterPrivate(game, player)) { game.shutdown(); return; }
            player.sendMessage(Component.text("\u00a7aPrivate game on \u00a7f" + map.name() + "\u00a7a for up to \u00a7f" + game.maxPlayers()
                    + "\u00a7a players, it starts with \u00a7f" + game.minPlayers() + "\u00a7a. Others join with ")
                    .append(Component.text("\u00a7e/joincode " + code)
                            .clickEvent(net.kyori.adventure.text.event.ClickEvent.suggestCommand("/joincode " + code))));
        });
        MinecraftServer.getCommandManager().register(own);
    }

    private static boolean enterPrivate(BedwarsGame game, Player player) {
        Lobby.enterGame(player);
        if (game.joinWithCode(player, game.privateCode()) == null) { Lobby.send(player); return false; }
        game.scoreboard().show(player);
        game.onSecond(game.scoreboard()::update);
        return true;
    }

    /** Five signs that cannot be taken for one another and make no words, in use by no other game. */
    private static String code(Games games) {
        String signs = "BCDFGHJKLMNPQRSTVWXZ23456789";
        while (true) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 5; i++) b.append(signs.charAt(java.util.concurrent.ThreadLocalRandom.current().nextInt(signs.length())));
            String code = b.toString();
            if (games.all().stream().noneMatch(o -> o instanceof LatticeGame g && code.equalsIgnoreCase(g.privateCode()))) return code;
        }
    }

    private static String[] rawArgs(String input, String root) {
        String raw = input == null ? "" : input.trim();
        if (raw.startsWith("/")) raw = raw.substring(1);
        if (raw.isEmpty()) return new String[0];
        String[] all = raw.split("\\s+");
        if (all.length > 0 && all[0].equalsIgnoreCase(root))
            return java.util.Arrays.copyOfRange(all, 1, all.length);
        return all;
    }

    private static void shout(Games games, Player p, String msg, java.util.Map<UUID, Long> cooldown) {
        Object g = games.gameAt(p.getInstance());
        if (!(g instanceof BedwarsGame bw)) { p.sendMessage(Component.text("\u00a7cYou can only use /shout in a Bed Wars game!")); return; }
        if (bw.state() != BedwarsGame.State.PLAYING) {
            p.sendMessage(Component.text("\u00a7cYou can only use /shout during a game!"));
            return;
        }
        if (bw.soloMode()) {
            p.sendMessage(Component.text("\u00a7cYou can't use /shout in Solo mode!"));
            return;
        }
        String team = bw.teamOf(p.getUuid());
        if (team == null || bw.isOut(p.getUuid())) {
            p.sendMessage(Component.text("\u00a7cYou can't use /shout while spectating!"));
            return;
        }
        if (msg == null || msg.isBlank()) {
            p.sendMessage(Component.text("\u00a7cUsage: /shout <message>"));
            return;
        }
        long now = System.currentTimeMillis();
        Long last = cooldown.get(p.getUuid());
        long left = last == null ? 0 : 60000L - (now - last);
        if (left > 0) {
            p.sendMessage(Component.text("\u00a7cYou must wait \u00a7e" + ((left + 999) / 1000)
                    + "\u00a7c seconds until you can use /shout again!"));
            return;
        }
        cooldown.put(p.getUuid(), now);
        boolean ranked = false;
        try { ranked = Profiles.get(p).rank != Rank.NONE; } catch (Throwable ignored) { }
        String sep = (ranked ? "\u00a7f" : "\u00a77") + ": ";
        String line = "\u00a76[SHOUT] " + teamTag(team) + BedwarsGame.rankName(p) + sep + msg.trim();
        for (Player o : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (o.getInstance() == bw.arena().instance() && !Lobby.isBot(o))
                o.sendMessage(Component.text(line));
    }

    private static boolean isBedwarsMenu(Inventory inv) {
        return inv != null && (ShopMenu.pageOf(inv) != null || UpgradeShopMenu.isMenu(inv)
                || TrapMenu.isMenu(inv) || UpgradeMenu.isMenu(inv) || SpectatorMenu.isMenu(inv)
                || TrackerMenu.isMenu(inv) || SpectatorSettingsMenu.isMenu(inv));
    }

    private static net.minestom.server.inventory.click.Click unwrapClick(
            net.minestom.server.inventory.click.Click c) {
        return c;
    }

    private static net.minestom.server.inventory.click.ClickType clickType(
            net.minestom.server.inventory.click.Click c) {
        c = unwrapClick(c);
        if (c instanceof net.minestom.server.inventory.click.Click.LeftShift
                || c instanceof net.minestom.server.inventory.click.Click.RightShift)
            return net.minestom.server.inventory.click.ClickType.SHIFT_CLICK;
        if (c instanceof net.minestom.server.inventory.click.Click.Right
                || c instanceof net.minestom.server.inventory.click.Click.RightDrag)
            return net.minestom.server.inventory.click.ClickType.RIGHT_CLICK;
        if (c instanceof net.minestom.server.inventory.click.Click.Double)
            return net.minestom.server.inventory.click.ClickType.DOUBLE_CLICK;
        return net.minestom.server.inventory.click.ClickType.LEFT_CLICK;
    }

    private static boolean isTierOneTool(ItemStack i) {
        if (i == null || i.isAir()) return false;
        Material m = i.material();
        return m == Material.WOODEN_SWORD || m == Material.WOODEN_PICKAXE || m == Material.WOODEN_AXE;
    }

    /** Handle a click on one of the Bed Wars menus after the pre-click event cancelled the window move. */
    private static void handleBedwarsMenuClick(Player p, Inventory inv, int slot,
                                               net.minestom.server.inventory.click.ClickType clickType) {
        ShopMenu.Page page = ShopMenu.pageOf(inv);
        if (page != null) {
            Inventory next = ShopMenu.click(p.getInstance(), p.getUuid(), p.getInventory(),
                    page, slot, clickType, msg -> p.sendMessage(Component.text(msg)));
            if (next != null) MenuStyle.open(p, "bedwars-shop", next);
            return;
        }
        if (SpectatorMenu.isMenu(inv)) { SpectatorMenu.click(p, inv, slot); return; }
        if (TrackerMenu.isMenu(inv)) { TrackerMenu.click(p, inv, slot); return; }
        if (SpectatorSettingsMenu.isMenu(inv)) { SpectatorSettingsMenu.click(p, inv, slot); return; }
        UpgradeShopMenu.Entry ue = UpgradeShopMenu.entryAt(inv, slot);
        if (ue != null) {
            BedwarsGame game = ue.game();
            String team = ue.team();
            p.closeInventory();
            int diamonds = Shop.count(p.getInventory(), Material.DIAMOND);
            if (ue.upgrade() != null) {
                Upgrades u = ue.upgrade();
                int lvl = game.upgradeLevel(team, u);
                if (lvl >= u.maxLevel()) {
                    p.sendMessage(Component.text("\u00a7cYou already unlocked this upgrade!"));
                    BedwarsSounds.play(p, BedwarsSounds.ENDERMAN_TELEPORT);
                    return;
                }
                int cost = u.cost(lvl + 1, game.bigMode());
                if (diamonds < cost) {
                    p.sendMessage(Component.text("\u00a7cYou don't have enough Diamonds! Need "
                            + (cost - diamonds) + " more!"));
                    BedwarsSounds.play(p, BedwarsSounds.ENDERMAN_TELEPORT);
                    return;
                }
                Shop.remove(p.getInventory(), Material.DIAMOND, cost);
                game.buyUpgrade(team, u);
                game.onUpgrade(team, u, p);
                BedwarsSounds.play(p, BedwarsSounds.NOTE_PLING);
                MenuStyle.open(p, "bedwars-upgrades", UpgradeShopMenu.build(game, team,
                        Shop.count(p.getInventory(), Material.DIAMOND)));
                return;
            }
            Traps t = ue.trap();
            if (t == null) return;
            int queued = game.queuedTraps(team);
            if (queued >= Traps.MAX_QUEUE) {
                p.sendMessage(Component.text("\u00a7cTrap queue full!"));
                BedwarsSounds.play(p, BedwarsSounds.ENDERMAN_TELEPORT);
                return;
            }
            int cost = Traps.cost(queued);
            if (diamonds < cost) {
                p.sendMessage(Component.text("\u00a7cYou don't have enough Diamonds! Need "
                        + (cost - diamonds) + " more!"));
                BedwarsSounds.play(p, BedwarsSounds.ENDERMAN_TELEPORT);
                return;
            }
            Shop.remove(p.getInventory(), Material.DIAMOND, cost);
            game.queueTrap(team, t);
            game.broadcastTeam(team, "\u00a7a" + p.getUsername() + " purchased \u00a76" + t.displayName);
            BedwarsSounds.play(p, BedwarsSounds.NOTE_PLING);
            MenuStyle.open(p, "bedwars-upgrades", UpgradeShopMenu.build(game, team,
                    Shop.count(p.getInventory(), Material.DIAMOND)));
            return;
        }
        TrapMenu.Entry te = TrapMenu.entryAt(inv, slot);
        if (te != null) {
            BedwarsGame game = te.game();
            String team = te.team();
            int trapCost = game.trapCost(team);
            p.closeInventory();
            if (game.queuedTraps(team) >= Traps.MAX_QUEUE) {
                p.sendMessage(Component.text("\u00a7cTrap queue full!"));
                BedwarsSounds.play(p, BedwarsSounds.ENDERMAN_TELEPORT);
                return;
            }
            if (Shop.count(p.getInventory(), Material.DIAMOND) < trapCost) {
                p.sendMessage(Component.text("\u00a7cYou don't have enough Diamonds! Need "
                        + (trapCost - Shop.count(p.getInventory(), Material.DIAMOND)) + " more!"));
                BedwarsSounds.play(p, BedwarsSounds.ENDERMAN_TELEPORT);
                return;
            }
            Shop.remove(p.getInventory(), Material.DIAMOND, trapCost);
            game.queueTrap(team, te.trap());
            game.broadcastTeam(team, "\u00a7a" + p.getUsername() + " purchased \u00a76"
                    + te.trap().displayName);
            BedwarsSounds.play(p, BedwarsSounds.NOTE_PLING);
            MenuStyle.open(p, "bedwars-upgrades", TrapMenu.build(game, team,
                    Shop.count(p.getInventory(), Material.DIAMOND)));
            return;
        }
        UpgradeMenu.Entry me = UpgradeMenu.entryAt(inv, slot);
        if (me == null) return;
        BedwarsGame game = me.game();
        String team = me.team();
        int cost = me.upgrade().cost(game.upgradeLevel(team, me.upgrade()) + 1, game.bigMode());
        p.closeInventory();
        if (game.nextUpgradeCost(team, me.upgrade(), game.bigMode()) < 0) {
            p.sendMessage(Component.text("\u00a7cYou already unlocked this upgrade!"));
            BedwarsSounds.play(p, BedwarsSounds.ENDERMAN_TELEPORT);
            return;
        }
        if (Shop.count(p.getInventory(), Material.DIAMOND) < cost) {
            p.sendMessage(Component.text("\u00a7cYou don't have enough Diamonds! Need "
                    + (cost - Shop.count(p.getInventory(), Material.DIAMOND)) + " more!"));
            BedwarsSounds.play(p, BedwarsSounds.ENDERMAN_TELEPORT);
            return;
        }
        Shop.remove(p.getInventory(), Material.DIAMOND, cost);
        game.buyUpgrade(team, me.upgrade());
        game.onUpgrade(team, me.upgrade(), p);
        BedwarsSounds.play(p, BedwarsSounds.NOTE_PLING);
        MenuStyle.open(p, "bedwars-upgrades", UpgradeMenu.build(game, team,
                Shop.count(p.getInventory(), Material.DIAMOND)));
    }

    /** Use one of the held item stack. */
    private static void consume(Player p) {
        int slot = p.getHeldSlot();
        ItemStack st = p.getInventory().getItemStack(slot);
        p.getInventory().setItemStack(slot, st.amount() > 1
                ? st.withAmount(st.amount() - 1) : ItemStack.AIR);
    }

    /** Team chest rules shared by right-click interaction and the Bukkit-style punch (left click). */
    private static void handleTeamChest(Player cp, Block cb, net.minestom.server.coordinate.BlockVec cpos,
                                        boolean punch, Runnable cancel) {
        if (cb == null) return;
        String bn = cb.name();
        if (!"minecraft:chest".equals(bn) && !"minecraft:trapped_chest".equals(bn)
                && !"minecraft:ender_chest".equals(bn)) return;
        Object cg = Games.gameAtInstance(cp.getInstance());
        if (!(cg instanceof BedwarsGame cbw)) return;
        String cteam = cbw.teamOf(cp.getUuid());
        if (cteam == null) return;
        boolean ender = "minecraft:ender_chest".equals(bn);
        cpos = cpos == null ? new net.minestom.server.coordinate.BlockVec(
                (int) Math.floor(cp.getPosition().x()), (int) Math.floor(cp.getPosition().y()),
                (int) Math.floor(cp.getPosition().z())) : cpos;
        String owner = cbw.chestOwnerAt(cpos.blockX(), cpos.blockY(), cpos.blockZ());
        if (!ender && owner != null && !owner.equals(cteam)) {
            cp.sendMessage(Component.text("\u00a7cThat chest belongs to "
                    + TeamColors.coloredName(owner) + " Team\u00a7c."));
            cancel.run();
            return;
        }
        // real per-block chest inventory (the block position is the container); ender chests stay per-player
        Inventory chest = ender ? cbw.enderChest(cp.getUuid())
                : cbw.chestInventory(cpos.blockX(), cpos.blockY(), cpos.blockZ());
        if (!punch) { cp.openInventory(chest); cancel.run(); return; }
        ItemStack held = cp.getInventory().getItemStack(cp.getHeldSlot());
        if (held == null || held.isAir()) { cp.openInventory(chest); cancel.run(); return; }
        if (TeamChest.keep(held.material())) {
            cp.sendMessage(Component.text("\u00a7cYou keep your tools and armour."));
            cancel.run();
            return;
        }
        int had = held.amount();
        ItemStack left = TeamChest.deposit(chest, held);
        int leftAmount = left == null || left.isAir() ? 0 : left.amount();
        int moved = had - leftAmount;
        if (moved <= 0) {
            cp.sendMessage(Component.text("\u00a7cNo room in the "
                    + (ender ? "ender chest" : "team chest") + "."));
        } else {
            cp.getInventory().setItemStack(cp.getHeldSlot(), leftAmount == 0 ? ItemStack.AIR : left);
            String line = TeamChest.line(held.material(), moved,
                    Shop.count(chest, held.material()), ender);
            if (leftAmount == 0) {
                cp.sendMessage(Component.text(line));
                BedwarsSounds.play(cp, ender ? BedwarsSounds.PORTAL_TRAVEL : BedwarsSounds.CHEST_OPEN);
            } else {
                cp.sendMessage(Component.text(line + "\u00a77 (" + leftAmount + " left in hand)"));
            }
        }
        cancel.run();
    }

    /** The chat tag for a team colour, matching Bukkit's coloured [BLUE] prefix. */
    private static String teamTag(String team) {
        if (team == null) return "";
        return switch (team.toLowerCase(java.util.Locale.ROOT)) {
            case "red" -> "\u00a7c[RED] ";
            case "blue" -> "\u00a79[BLUE] ";
            case "green" -> "\u00a7a[GREEN] ";
            case "yellow" -> "\u00a7e[YELLOW] ";
            case "aqua" -> "\u00a7b[AQUA] ";
            case "white" -> "\u00a7f[WHITE] ";
            case "pink" -> "\u00a7d[PINK] ";
            case "gray", "grey" -> "\u00a77[GRAY] ";
            default -> "\u00a7f[" + team.toUpperCase(java.util.Locale.ROOT) + "] ";
        };
    }

    /** The spectator hotbar: Teleporter compass, Play Again paper and Return to Lobby bed. */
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
