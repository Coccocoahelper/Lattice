package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.event.GlobalEventHandler;
import net.minestom.server.event.player.AsyncPlayerConfigurationEvent;
import net.minestom.server.event.player.AsyncPlayerPreLoginEvent;
import net.minestom.server.network.player.GameProfile;
import net.minestom.server.event.player.PlayerSpawnEvent;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/**
 * Entry point for the Minestom server.
 *
 * <p>This module is the core: it boots Minestom, loads the map metadata and the lobby, registers the shared
 * commands and listeners, then discovers the feature modules (bedwars, skywars, duels, practice, bots, selftest)
 * through {@link ServiceLoader}. The run task puts every module on the classpath.
 *
 * <p>Run it with {@code ./gradlew :core:runServer}. Memory is pinned low in the run task on purpose: this is
 * meant to run beside other processes rather than take the machine.
 */
public final class MinestomBootstrap {

    private static final int DEFAULT_PORT = 25565;
    private static final double[] DEFAULT_SPAWN = {0.5, 64, 0.5, 0};
    /** The main hub's spawn, from the hub the server shipped with (swofty_lobby_main). */
    private static final double[] HUB_SPAWN = {-52.5, 97, 0.5, -90};

    public static void main(String[] args) {
        MinecraftServer server = MinecraftServer.init();
        LatticeConfig.init();
        GameModes.loadMenus();
        LatticeConfig.onReload(GameModes::loadMenus);

        Path mapsDir = Path.of(System.getProperty("lattice.maps", "maps"));
        MapCatalog catalog = new MapCatalog(mapsDir);
        System.out.println("[lattice] maps loaded: " + catalog.size() + " from " + mapsDir.toAbsolutePath()
                + (LatticeConfig.get().disabledTags.isEmpty() ? ""
                        : " (disabled tags: " + LatticeConfig.get().disabledTags + ")"));

        InstanceContainer lobby = MinecraftServer.getInstanceManager().createInstanceContainer();
        java.nio.file.Path slimeRoot = java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds"));
        Profiles.init(java.nio.file.Path.of(System.getProperty("lattice.profiles",
                "run/plugins/Lattice/profiles.yml")));
        ManagementState.init(java.nio.file.Path.of(System.getProperty("lattice.management",
                "run/plugins/Lattice/management.yml")));

        // The main lobby is the real hub world when its slime capture is present; a flat floor is the fallback.
        boolean lobbyWorld = false;
        java.nio.file.Path lobbyFile = slimeRoot.resolve(LatticeConfig.get().mainLobbyWorld + ".swofty");
        if (java.nio.file.Files.isRegularFile(lobbyFile)) {
            try {
                List<SlimeReader.Section> sections = SlimeReader.read(lobbyFile);
                // the whole hub is 38x38 chunks (61 MB); the join view is what matters, so load around the spawn
                SlimeWorldBuilder.Stats st = SlimeWorldBuilder.placeWithin(lobby, sections,
                        Math.floorDiv(-53, 16), Math.floorDiv(1, 16), 3);
                System.out.println("[lattice] main lobby: " + st.sections() + " of " + sections.size()
                        + " sections around spawn, " + st.blocks() + " blocks");
                lobbyWorld = true;
            } catch (Exception e) {
                System.out.println("[lattice] main lobby load failed: " + e);
            }
        }
        if (!lobbyWorld) {
            for (int x = -8; x <= 8; x++)
                for (int z = -8; z <= 8; z++)
                    lobby.setBlock(x, 63, z, Block.STONE);
        }

        Pos savedSpawn = Lobby.savedSpawn();
        double[] sp = spawnPoint(lobbyWorld);
        if (savedSpawn == null && lobbyWorld) {
            // the hub's authored spawn floats a few blocks above the floor it was written for; stand on the floor
            int bx = (int) Math.floor(sp[0]), bz = (int) Math.floor(sp[2]);
            for (int yy = (int) Math.floor(sp[1]); yy > (int) Math.floor(sp[1]) - 12; yy--) {
                if (!lobby.getBlock(bx, yy - 1, bz).air()) { sp[1] = yy; break; }
            }
        }
        Pos spawn = savedSpawn != null ? savedSpawn : new Pos(sp[0], sp[1], sp[2], (float) sp[3], 0f);
        LobbySidebar.applyConfig();
        LatticeConfig.onReload(() -> {
            LobbySidebar.applyConfig();
            PingSimulator.setEnabled(LatticeConfig.get().simulatedPing);
        });
        if (lobbyWorld)
            System.out.println("[lattice] lobby spawn " + spawn.blockX() + "," + spawn.blockY() + "," + spawn.blockZ()
                    + " standing on " + lobby.getBlock(spawn.blockX(), spawn.blockY() - 1, spawn.blockZ()).name());

        GlobalEventHandler events = MinecraftServer.getGlobalEventHandler();
        Games games = new Games(java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds")));
        Lobby.init(lobby, spawn, games);
        Lobby.setCatalog(catalog);
        // per-game lobbies: real hub captures for Bed Wars / SkyWars / Duels, a generated hub for Practice
        for (String family : Lobby.GAME_FAMILIES) {
            LobbyWorlds.Loaded loaded = LobbyWorlds.load(family, catalog, slimeRoot);
            System.out.println("[lattice] lobby " + family + ": " + loaded.report() + ", spawn "
                    + loaded.spawn().blockX() + "," + loaded.spawn().blockY() + "," + loaded.spawn().blockZ());
        }
        MapSelectorMenu.init(catalog, games);
        MapEditService editor = new MapEditService(catalog, games, slimeRoot);
        PingSimulator.install(events, LatticeConfig.get().simulatedPing);
        SettingsMenu.install(events);
        // server list MOTD from network.yml brand.motd
        events.addListener(net.minestom.server.event.server.ServerListPingEvent.class, event -> {
            try {
                event.setStatus(net.minestom.server.ping.Status.builder(event.getStatus())
                        .description(LatticeConfig.component(LatticeConfig.motdLegacy())).build());
            } catch (Throwable ignored) { }
        });

        LobbyProtection.install(events, games);
        // item pickup: Minestom fires PickupItemEvent but never puts the stack into the inventory
        ItemPickup.install(events, games);
        // item drops: Minestom fires ItemDropEvent and clears the hand but never spawns an ItemEntity
        ItemDrop.install(events, games);

        // Polyp (Swofty's vendored pvp): legacy (1.8) combat - weapons, armour, bows, projectiles, knockback,
        // attack cooldown, blocking, hunger, fall damage. Polyp's fall producer owns fall damage now; the lobby
        // instance disables it below (the hub's void guard owns lobby falls), and game ghosts are cancelled.
        io.github.term4.polyp.Polyp polyp = io.github.term4.polyp.Polyp.getInstance();
        // Polyp 0.3.0 was built against Minestom 26_3-SNAPSHOT; 26.4.1 changed ConnectionManager.getOnlinePlayers'
        // return type (Collection -> Set), which PlayerConfigApplier.applyAll calls. Keep the plain Minestom Player
        // provider (as before) so that path is not installed; mechanics/events still work through plain players.
        polyp.installPlayerProvider = false;
        polyp.metaFix = false;
        // Polyp 0.3.0 world sounds call Block.blockSoundType(), removed in Minestom 26.4.1; not used here
        polyp.installWorldSounds = false;
        polyp.init();
        // HypixelRecreation's BedWars Polyp wiring: HYPIXEL_BEDWARS preset + Compat18/Fixes18, TNT placed unprimed
        // (ignition is ours via TntIgnite), then the profile's explosion config, which we narrow to game blocks.
        io.github.term4.polyp.MechanicsProfile pvpProfile =
                io.github.term4.polyp.presets.Preset.HYPIXEL_BEDWARS.profile().toBuilder()
                        .set(io.github.term4.polyp.MechanicsKeys.COMPAT,
                                io.github.term4.polyp.platform.compatibility.Compat18.config())
                        .set(io.github.term4.polyp.MechanicsKeys.FIXES,
                                io.github.term4.polyp.platform.fixes.Fixes18.config())
                        .set(io.github.term4.polyp.MechanicsKeys.TNT,
                                io.github.term4.polyp.presets.hypixel.Tnt.config().toBuilder()
                                        .igniteOnPlace(false).build())
                        .build();
        polyp.profiles().setGlobal(pvpProfile);
        // lobby falls are free (the hub's void guard owns them); game falls use Polyp's fall damage
        polyp.profiles().setInstance(lobby, io.github.term4.polyp.MechanicsKeys.DAMAGE, pvpDamageWithoutFall());
        io.github.term4.polyp.mechanics.attack.AttackSystem.install(polyp);
        io.github.term4.polyp.mechanics.damage.DamageSystem.install(polyp);
        io.github.term4.polyp.mechanics.knockback.KnockbackSystem.install(polyp);
        io.github.term4.polyp.mechanics.projectile.ProjectileSystem.install(polyp);
        io.github.term4.polyp.mechanics.attribute.AttributeSystem.install(polyp);
        io.github.term4.polyp.mechanics.consumable.ConsumableSystem.install(polyp);
        io.github.term4.polyp.mechanics.blocking.BlockingSystem.install(polyp);
        io.github.term4.polyp.mechanics.hunger.HungerSystem.install(polyp);
        io.github.term4.polyp.platform.fixes.FixesSystem.install(polyp);
        io.github.term4.polyp.vri.Vri.install(polyp, io.github.term4.polyp.vri.VriConfig.builder()
                .tntIgnite(true).build());
        io.github.term4.polyp.mechanics.explosion.ExplosionConfig explosionConfig =
                polyp.profiles().resolve(null, io.github.term4.polyp.MechanicsKeys.EXPLOSION).toBuilder()
                        .blockBreaking(io.github.term4.polyp.presets.vanilla18.Explosion.blockBreaking()
                                .toBuilder()
                                .interaction(io.github.term4.polyp.mechanics.explosion.BlockBreaking.Interaction
                                        .DESTROY_NO_DROPS)
                                .breakRule((block, position, ctx) -> {
                                    Games g = Games.current();
                                    Object game = g == null ? null : g.gameAt(ctx.instance());
                                    return game instanceof LatticeGame rule
                                            && rule.canExplosionBreak(position, block);
                                })
                                .build())
                        .build();
        polyp.profiles().setGlobal(io.github.term4.polyp.MechanicsKeys.EXPLOSION, explosionConfig);
        io.github.term4.polyp.mechanics.explosion.ExplosionSystem explosions =
                io.github.term4.polyp.mechanics.explosion.ExplosionSystem.install(polyp, explosionConfig);
        // TNT only primes inside a running game; hand ignition respects the game's build rules
        events.addListener(io.github.term4.polyp.api.event.explosion.TntPrimeEvent.class, event -> {
            Object runningTnt = games.gameAt(event.world().instance());
            if (!(runningTnt instanceof LatticeGame game)) { event.setCancelled(true); return; }
            if (event.cause() == io.github.term4.polyp.api.event.explosion.TntPrimeEvent.Cause.PLACEMENT
                    && event.igniter() instanceof Player placer && event.blockPos() != null) {
                net.minestom.server.coordinate.Point bp = event.blockPos();
                String deny = game.placeDenial(placer,
                        new net.minestom.server.coordinate.BlockVec(bp.blockX(), bp.blockY(), bp.blockZ()),
                        Block.TNT);
                if (deny != null) {
                    event.setCancelled(true);
                    placer.sendMessage(Component.text(deny));
                }
            }
        });
        // Lattice game ghosts (Bed Wars respawn/eliminated, game spectators) take no fall damage; Polyp's fall
        // producer exempts spectator/flying/creative, this also covers any ghost state that isn't flying.
        events.addListener(io.github.term4.polyp.api.event.damage.DamageEvent.class, event -> {
            if (!(event.target() instanceof Player p)) return;
            if (!io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.KEY.equals(event.type().key())) return;
            Object running = games.gameAt(p.getInstance());
            if (running instanceof LatticeGame game && game.isGhost(p)) event.setCancelled(true);
        });

        // offline/ViaProxy logins can arrive with an all-zero UUID; Minestom passes event.getGameProfile() to
        // createPlayer and LoginSuccess, so replace it with the vanilla offline UUID before configuration
        events.addListener(AsyncPlayerPreLoginEvent.class, event -> {
            GameProfile current = event.getGameProfile();
            GameProfile fixed = ManagementCommands.normalizeGameProfile(current);
            if (fixed != null && fixed != current) event.setGameProfile(fixed);
        });
        events.addListener(AsyncPlayerConfigurationEvent.class, event -> {
            if (ManagementCommands.blockJoin(event.getPlayer())) return;
            event.setSpawningInstance(lobby);
        });
        events.addListener(PlayerSpawnEvent.class, event -> {
            if (!event.isFirstSpawn()) return;
            net.minestom.server.entity.Player p = event.getPlayer();
            p.teleport(spawn);
            p.setGameMode(net.minestom.server.entity.GameMode.ADVENTURE);
            if (!Lobby.isBot(p)) {
                ManagementCommands.onSpawn(p);
                Profiles.get(p);
                Lobby.send(p);
                LobbyVisibility.sync(p);
                p.sendMessage(Component.text(
                        "Lattice (Minestom port). " + catalog.size() + " maps loaded. Try /lattice maps bedwars"));
            }
        });

        events.addListener(net.minestom.server.event.player.PlayerDisconnectEvent.class, event -> {
            Profiles.save();
        });

        // the hubs' NPCs (lobby-npcs.yml, with built-in defaults): a click on a main-lobby portal moves to that
        // family's lobby; a click on a family-lobby mode NPC launches the mode
        java.nio.file.Path npcFile = Lobby.npcFile();
        java.util.Map<String, String> skinNames = new java.util.LinkedHashMap<String, String>(
                LatticeConfig.get().npcSkins);
        int npcTotal = 0;
        StringBuilder npcCounts = new StringBuilder();
        for (String family : Lobby.GAME_FAMILIES) {
            LobbyNpcs familyNpcs = LobbyNpcs.spawn(Lobby.instanceFor(family), family, npcFile, skinNames);
            Lobby.registerNpcs(family, familyNpcs);
            npcTotal += familyNpcs.count();
            if (npcCounts.length() > 0) npcCounts.append(" ");
            npcCounts.append(family.toLowerCase(java.util.Locale.ROOT)).append("=").append(familyNpcs.count());
        }
        LobbyNpcs mainNpcs = LobbyNpcs.spawn(lobby, Lobby.MAIN, npcFile, skinNames);
        Lobby.registerNpcs(Lobby.MAIN, mainNpcs);
        npcTotal += mainNpcs.count();
        // map editor hub hooks: the hub spawn and NPC pads live in the lobby and NPC systems, not maps/
        MapEditService.installHubHooks(new MapEditService.HubHooks(
                new MapEditService.HubSpawn() {
                    @Override public Pos spawn(InstanceContainer w) {
                        String fam = Lobby.familyOf(w);
                        return fam == null || Lobby.MAIN.equals(fam) ? Lobby.spawn() : Lobby.spawnFor(fam);
                    }
                    @Override public void setSpawn(InstanceContainer w, Pos at) {
                        String fam = Lobby.familyOf(w);
                        Lobby.persistSpawn(fam == null ? Lobby.MAIN : fam, at);
                    }
                    @Override public InstanceContainer mainLobby() { return Lobby.instance(); }
                    @Override public InstanceContainer familyLobby(String f) { return Lobby.instanceFor(f); }
                    @Override public String familyOf(InstanceContainer w) { return Lobby.familyOf(w); }
                    @Override public boolean isMainLobby(InstanceContainer w) { return Lobby.isMainLobby(w); }
                },
                new MapEditService.HubNpcs() {
                    @Override public java.util.Map<String, Pos> positions(InstanceContainer w) {
                        String fam = Lobby.familyOf(w);
                        LobbyNpcs npcs = fam == null ? null : Lobby.npcsFor(fam);
                        return npcs == null ? new java.util.LinkedHashMap<String, Pos>() : npcs.positions();
                    }
                    @Override public boolean move(String id, Pos at, InstanceContainer w) {
                        String fam = Lobby.familyOf(w);
                        LobbyNpcs npcs = fam == null ? null : Lobby.npcsFor(fam);
                        return npcs != null && npcs.move(id, at);
                    }
                    @Override public java.util.List<String> ids() { return LobbyNpcs.ids(); }
                }));
        editor.install(events);
        System.out.println("[lattice] lobby NPCs: " + npcTotal + " (main=" + mainNpcs.count() + " " + npcCounts + ")");
        events.addListener(net.minestom.server.event.player.PlayerEntityInteractEvent.class, event -> {
            LobbyNpcs npcs = LobbyNpcs.forEntity(event.getTarget());
            if (npcs == null) return;
            String portal = npcs.portalOf(event.getTarget());
            if (portal == null) return;
            Player ep = event.getPlayer();
            if (!LobbyNpcs.clickAllowed(ep)) return;
            String fam = npcs.family();
            if (Lobby.MAIN.equals(fam)) {
                String dest = switch (portal.toLowerCase(java.util.Locale.ROOT)) {
                    case "bedwars" -> Lobby.BEDWARS;
                    case "skywars" -> Lobby.SKYWARS;
                    case "duels" -> Lobby.DUELS;
                    case "practice" -> Lobby.PRACTICE;
                    default -> null;
                };
                if (dest != null) Lobby.send(ep, dest);
                return;
            }
            if (Lobby.PRACTICE.equals(fam) || portal.equalsIgnoreCase("practice")) {
                ModeMenu.open(ep, "PRACTICE");
                return;
            }
            GameModes.Mode mode = GameModes.byId(portal);
            if (mode != null && mode.family().equalsIgnoreCase(fam)) {
                Lobby.enterGame(ep);
                ep.sendMessage(Component.text(GameStart.byMode(games, catalog, ep, mode)));
            } else {
                ModeMenu.open(ep, fam);
            }
        });

        LatticeCommand command = new LatticeCommand(catalog, games, lobby, spawn, editor);
        MinecraftServer.getCommandManager().register(command);
        ManagementCommands.register();
        TabFilter.start();
        PlaytimeAwarder.start(games);
        MinecraftServer.getSchedulerManager().buildTask(LobbyWorldSettings::applyAll)
                .delay(net.minestom.server.timer.TaskSchedule.seconds(1))
                .repeat(net.minestom.server.timer.TaskSchedule.seconds(30)).schedule();

        // spark profiler (HypixelRecreation's spark-minestom integration): /spark, /spark health, /spark profiler,
        // /spark tickmonitor, ...; the platform hooks Minestom's scheduler for ticks and global events for tick timing
        if (LatticeConfig.get().spark) {
            try {
                net.h2020.spark.Spark.enable(java.nio.file.Files.createTempDirectory("spark"));
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    try {
                        if (net.h2020.spark.Spark.isEnabled()) net.h2020.spark.Spark.disable();
                    } catch (Throwable ignored) { }
                }, "lattice-spark-shutdown"));
                System.out.println("[lattice] spark profiler enabled: /spark");
            } catch (Throwable t) {
                System.out.println("[lattice] spark profiler failed to start: " + t);
            }
        }

        MenuStyle.install(events);
        // a mode picked from a hub NPC's menu starts a game on a fitting arena; lobby menus route their clicks
        events.addListener(net.minestom.server.event.inventory.InventoryClickEvent.class, event -> {
            if (!(event.getInventory() instanceof net.minestom.server.inventory.Inventory inv)) return;
            if (ModeMenu.isMenu(inv)) {
                if (event.getSlot() == ModeMenu.MAIN_LOBBY_SLOT) {
                    event.getPlayer().closeInventory();
                    Lobby.send(event.getPlayer());
                    return;
                }
                GameModes.Mode mode = ModeMenu.modeAt(inv, event.getSlot());
                if (mode == null) return;
                event.getPlayer().closeInventory();
                Lobby.enterGame(event.getPlayer());
                event.getPlayer().sendMessage(Component.text(
                        GameStart.byMode(games, catalog, event.getPlayer(), mode)));
                return;
            }
            if (MapSelectorMenu.isMenu(inv)) { MapSelectorMenu.click(event.getPlayer(), inv, event.getSlot()); return; }
            if (SettingsMenu.isMenu(inv)) { SettingsMenu.click(event.getPlayer(), inv, event.getSlot(), event.getClickType()); return; }
            if (BedwarsStatsMenu.isMenu(inv)) { BedwarsStatsMenu.click(event.getPlayer(), inv, event.getSlot()); return; }
            if (DreamMenu.isMenu(inv)) { DreamMenu.click(event.getPlayer(), inv, event.getSlot()); return; }
            if (LobbyMenus.isMenu(inv)) LobbyMenus.click(event.getPlayer(), inv, event.getSlot());
        });

        // lobby hotbar: a right-click on one of the Bukkit lobby items opens its menu / toggles visibility
        events.addListener(net.minestom.server.event.player.PlayerUseItemEvent.class, event -> {
            Player lp = event.getPlayer();
            if (!Lobby.isInLobby(lp) || Lobby.isBot(lp)) return;
            if (Cosmetics.isCosmeticItem(event.getItemStack())) {
                event.setCancelled(true);
                Cosmetics.useItem(lp, event.getItemStack());
                return;
            }
            if (LobbyItems.runCommands(lp, event.getItemStack())) {
                event.setCancelled(true);
                return;
            }
            LobbyItems.Kind kind = LobbyItems.kind(event.getItemStack());
            if (kind == null) return;
            event.setCancelled(true);
            String fam = Lobby.familyOf(lp.getInstance());
            boolean mainLobby = fam == null || Lobby.MAIN.equals(fam);
            switch (kind) {
                case GAME_MENU -> {
                    if (mainLobby) LobbyMenus.openGameMenu(lp);
                    else ModeMenu.open(lp, fam);
                }
                case PROFILE -> LobbyMenus.openProfile(lp);
                case SHOP -> LobbyMenus.openShop(lp,
                        Lobby.SKYWARS.equals(fam) ? "SKYWARS" : "BEDWARS");
                case MAP_SELECTOR -> {
                    if (Lobby.BEDWARS.equals(fam)) MapSelectorMenu.open(lp, "bedwars_eight_one");
                    else if (Lobby.SKYWARS.equals(fam)) MapSelectorMenu.open(lp, "solo_normal");
                    else if (!mainLobby) ModeMenu.open(lp, fam);
                    else LobbyMenus.openMapSelector(lp);
                }
                case COLLECTIBLES -> LobbyMenus.openCollectibles(lp);
                case LOBBY_SELECTOR -> LobbyMenus.openLobbySelector(lp);
                case VISIBILITY -> {
                    boolean hidden = LobbyVisibility.toggle(lp);
                    LobbyItems.showVisibility(lp, hidden);
                    lp.sendMessage(Component.text(hidden
                            ? "\u00a7cPlayers are now hidden from you."
                            : "\u00a7aPlayers are now visible to you."));
                    LobbyVisibility.apply(lp);
                }
            }
        });

        LobbyCommands.register(catalog, games);

        // buckets: Minestom does not place water or lava from a bucket, so the clicked face's neighbour is filled;
        // an empty bucket on a liquid source fills it back (the PlayerBucketFillEvent workaround)
        events.addListener(net.minestom.server.event.player.PlayerUseItemOnBlockEvent.class, event -> {
            net.minestom.server.item.Material m = event.getItemStack().material();
            Object runningBucket = games.gameAt(event.getPlayer().getInstance());
            if (runningBucket == null) return;
            if (m == net.minestom.server.item.Material.BUCKET) {
                net.minestom.server.coordinate.Point click = event.getPosition();
                int x = click.blockX(), y = click.blockY(), z = click.blockZ();
                net.minestom.server.instance.block.Block src =
                        event.getPlayer().getInstance().getBlock(x, y, z);
                String key = src == null ? "" : src.name();
                String filled = key.startsWith("minecraft:water") || key.equals("water") ? "WATER_BUCKET"
                        : key.startsWith("minecraft:lava") || key.equals("lava") ? "LAVA_BUCKET" : null;
                if (filled == null) return;
                event.getPlayer().getInstance().setBlock(x, y, z, net.minestom.server.instance.block.Block.AIR);
                event.getPlayer().getInventory().setItemStack(event.getPlayer().getHeldSlot(),
                        net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.fromKey(
                                filled.equals("WATER_BUCKET") ? "minecraft:water_bucket" : "minecraft:lava_bucket")));
                return;
            }
            if (m == net.minestom.server.item.Material.FLINT_AND_STEEL) {
                net.minestom.server.utils.Direction d = event.getBlockFace().toDirection();
                net.minestom.server.coordinate.Point pos = event.getPosition()
                        .add(d.normalX(), d.normalY(), d.normalZ());
                net.minestom.server.coordinate.BlockVec bpos = new net.minestom.server.coordinate.BlockVec(
                        (int) Math.floor(pos.x()), (int) Math.floor(pos.y()), (int) Math.floor(pos.z()));
                net.minestom.server.instance.Instance inst = event.getPlayer().getInstance();
                if (!inst.getBlock(bpos).air()) return;
                net.minestom.server.instance.block.Block fire =
                        net.minestom.server.instance.block.Block.fromKey("minecraft:fire");
                if (runningBucket instanceof LatticeGame rule) {
                    String deny = rule.placeDenial(event.getPlayer(), bpos, fire);
                    if (deny != null) { event.getPlayer().sendMessage(Component.text(deny)); return; }
                }
                inst.setBlock(bpos, fire);
                if (runningBucket instanceof LatticeGame rule) rule.onBlockPlaced(event.getPlayer(), bpos, fire);
                return;
            }
            String fluid;
            if (m == net.minestom.server.item.Material.WATER_BUCKET) fluid = "minecraft:water";
            else if (m == net.minestom.server.item.Material.LAVA_BUCKET) fluid = "minecraft:lava";
            else return;
            net.minestom.server.utils.Direction d = event.getBlockFace().toDirection();
            net.minestom.server.coordinate.Point pos = event.getPosition()
                    .add(d.normalX(), d.normalY(), d.normalZ());
            net.minestom.server.coordinate.BlockVec bpos = new net.minestom.server.coordinate.BlockVec(
                    (int) Math.floor(pos.x()), (int) Math.floor(pos.y()), (int) Math.floor(pos.z()));
            net.minestom.server.instance.block.Block fblock =
                    net.minestom.server.instance.block.Block.fromKey(fluid);
            if (runningBucket instanceof LatticeGame rule) {
                String deny = rule.placeDenial(event.getPlayer(), bpos, fblock);
                if (deny != null) {
                    event.getPlayer().sendMessage(net.kyori.adventure.text.Component.text(deny));
                    return;
                }
            }
            event.getPlayer().getInstance().setBlock(bpos, fblock);
            if (runningBucket instanceof LatticeGame rule) rule.onBlockPlaced(event.getPlayer(), bpos, fblock);
            // Hypixel uses the bucket up: no empty bucket is given back
            event.getPlayer().getInventory().setItemStack(event.getPlayer().getHeldSlot(),
                    net.minestom.server.item.ItemStack.AIR);
        });

        // block placing: Minestom does not place the block for us, so a game instance gets it set here; the lobby
        // has no building. Lower priority than Polyp's root node so its compat fixes run before ours.
        net.minestom.server.event.EventNode<net.minestom.server.event.Event> placeNode =
                net.minestom.server.event.EventNode.all("lattice:block-place").setPriority(100);
        events.addChild(placeNode);
        placeNode.addListener(net.minestom.server.event.player.PlayerBlockPlaceEvent.class, event -> {
            if (event.isCancelled()) return;
            Object running = games.gameAt(event.getInstance());
            if (running == null) { event.setCancelled(true); return; }
            Block block = event.getBlock();
            if (block == null || block.air()) { event.setCancelled(true); return; }
            if (running instanceof LatticeGame ruleGame) {
                String deny = ruleGame.placeDenial(event.getPlayer(), event.getBlockPosition(), block);
                if (deny != null) {
                    event.setCancelled(true);
                    event.getPlayer().sendMessage(Component.text(deny));
                    return;
                }
            }
            if (block.compare(Block.TNT)) {
                event.setCancelled(true);
                if (explosions.primeTnt(event.getInstance(), event.getBlockPosition(), event.getPlayer(),
                        io.github.term4.polyp.api.event.explosion.TntPrimeEvent.Cause.PLACEMENT) != null) {
                    io.github.term4.polyp.util.HeldItems.consumeOne(event.getPlayer(), event.getHand());
                }
                return;
            }
            // completing a double slab replaces the clicked slab instead of adding a block above it
            net.minestom.server.coordinate.BlockVec mergePos = BlockPlacement.slabMerge(
                    event.getInstance(), block, event.getBlockPosition(), event.getBlockFace());
            if (mergePos != null) {
                event.setCancelled(true);
                Block existing = event.getInstance().getBlock(mergePos);
                event.getInstance().setBlock(mergePos, existing.withProperty("type", "double"));
                if (event.doesConsumeBlock()) {
                    int slot = event.getPlayer().getHeldSlot() & 0xFF;
                    net.minestom.server.item.ItemStack held = event.getPlayer().getInventory().getItemStack(slot);
                    if (held != null && !held.isAir() && held.amount() > 0)
                        event.getPlayer().getInventory().setItemStack(slot, held.amount() > 1
                                ? held.withAmount(held.amount() - 1) : net.minestom.server.item.ItemStack.AIR);
                }
                return;
            }
            // vanilla orientation: stairs/slabs/logs/torches/chests etc derive state from face, player yaw and cursor
            Block placed = BlockPlacement.place(event.getInstance(), block, event.getBlockPosition(),
                    event.getBlockFace(), event.getCursorPosition().y(), event.getPlayer().getPosition());
            event.setBlock(placed);
            event.getInstance().setBlock(event.getBlockPosition(), placed);
            event.setDoBlockUpdates(true);
            if (running instanceof LatticeGame ruleGame)
                ruleGame.onBlockPlaced(event.getPlayer(), event.getBlockPosition(), placed);
        });

        // consumables: potions and the golden apple apply their effect when used
        events.addListener(net.minestom.server.event.player.PlayerUseItemEvent.class, event ->
                ItemEffects.use(event.getPlayer(), event.getItemStack()));
        // ender pearl: launch the projectile and consume the stack (the landing handler teleports the thrower)
        events.addListener(net.minestom.server.event.player.PlayerUseItemEvent.class, event -> {
            if (event.getItemStack().material() != net.minestom.server.item.Material.ENDER_PEARL) return;
            if (games.gameAt(event.getPlayer().getInstance()) == null) return;
            if (EnderPearlGadget.launch(event.getPlayer()) == null) return;
            int held = event.getPlayer().getHeldSlot() & 0xFF;
            net.minestom.server.item.ItemStack raw = event.getPlayer().getInventory().getItemStack(held);
            if (raw == null || raw.isAir()) return;
            event.getPlayer().getInventory().setItemStack(held, raw.amount() > 1
                    ? raw.withAmount(raw.amount() - 1) : net.minestom.server.item.ItemStack.AIR);
        });

        // block breaking outside a game (all lobby instances) is denied, and the client gets the block back
        events.addListener(net.minestom.server.event.player.PlayerBlockBreakEvent.class, event -> {
            if (games.gameAt(event.getInstance()) == null) BlockResync.deny(event);
        });

        // feature modules: bedwars, skywars, duels, practice, bots, selftest
        List<LatticeModule> modules = new ArrayList<LatticeModule>();
        for (LatticeModule m : ServiceLoader.load(LatticeModule.class)) modules.add(m);
        LatticeContext ctx = new LatticeContext(catalog, games, lobby, spawn, events, command);
        for (LatticeModule m : modules) m.install(ctx);
        System.out.println("[lattice] modules: " + modules.size());

        int port = port();
        String bind = System.getProperty("lattice.bind", "0.0.0.0");
        if (Boolean.getBoolean("lattice.manualticks")) {
            // no tick thread: a headless check drives the ticks itself, as fast as they run
            MinecraftServer.process().start(new java.net.InetSocketAddress(bind, port));
            MinecraftServer.process().dispatcher().start();
        } else {
            server.start(bind, port);
        }
        System.out.println("[lattice] Minestom server listening on " + bind + ":" + port);

        // self-hosted nicety: shut the server down after 10 minutes with nobody online
        final long[] idleSince = { System.currentTimeMillis() };
        MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (MinecraftServerPlayers.realOnline() > 0) {
                idleSince[0] = System.currentTimeMillis();
                return;
            }
            if (System.currentTimeMillis() - idleSince[0] >= 10L * 60L * 1000L && !MinecraftServer.isStopping()) {
                System.out.println("[lattice] no players for 10 minutes, shutting down");
                MinecraftServer.stopCleanly();
            }
        }).delay(net.minestom.server.timer.TaskSchedule.seconds(15))
          .repeat(net.minestom.server.timer.TaskSchedule.seconds(15)).schedule();

        // headless check of the ported loop: tick a game a fixed number of times and print what the forges made
        for (LatticeModule m : modules) m.selfTest(catalog);
    }

    /**
     * Vanilla 1.8 damage config with Polyp's minecraft:fall producer switched off, for the lobby instance
     * (the hub's void guard owns lobby falls; game instances keep Polyp's fall damage enabled).
     */
    private static io.github.term4.polyp.mechanics.damage.DamageConfig pvpDamageWithoutFall() {
        io.github.term4.polyp.mechanics.damage.DamageConfig base =
                io.github.term4.polyp.Polyp.getInstance().profiles().resolve(null,
                        io.github.term4.polyp.MechanicsKeys.DAMAGE);
        if (base == null) base = io.github.term4.polyp.presets.vanilla18.Vanilla18.damage();
        return io.github.term4.polyp.mechanics.damage.DamageConfig.builder(base)
                .typeConfig(io.github.term4.polyp.mechanics.damage.types.fall.FallDamageConfig.builder()
                        .enabled(false).build())
                .build();
    }

    /** Port from -Dlattice.port, or 25565. */
    private static int port() {
        try { return Integer.parseInt(System.getProperty("lattice.port", String.valueOf(DEFAULT_PORT))); }
        catch (NumberFormatException e) { return DEFAULT_PORT; }
    }

    /** Spawn from -Dlattice.spawn="x,y,z,yaw", the hub's own spawn when its world is loaded, or the default. */
    private static double[] spawnPoint(boolean lobbyWorld) {
        String raw = System.getProperty("lattice.spawn");
        if (raw == null || raw.isBlank()) return lobbyWorld ? HUB_SPAWN : DEFAULT_SPAWN;
        String[] parts = raw.split(",");
        double[] out = DEFAULT_SPAWN.clone();
        for (int i = 0; i < Math.min(parts.length, 4); i++) {
            try { out[i] = Double.parseDouble(parts[i].trim()); } catch (NumberFormatException ignored) { }
        }
        return out;
    }

    /** 1.8 melee damage for the item in hand: swords 4-7, axes 3-6, fist 1. */
    static float meleeDamage(net.minestom.server.item.ItemStack held) {
        if (held == null) return 1f;
        net.minestom.server.item.Material m = held.material();
        if (m == net.minestom.server.item.Material.WOODEN_SWORD
                || m == net.minestom.server.item.Material.GOLDEN_SWORD) return 4f;
        if (m == net.minestom.server.item.Material.STONE_SWORD) return 5f;
        if (m == net.minestom.server.item.Material.IRON_SWORD) return 6f;
        if (m == net.minestom.server.item.Material.DIAMOND_SWORD) return 7f;
        if (m == net.minestom.server.item.Material.WOODEN_AXE
                || m == net.minestom.server.item.Material.GOLDEN_AXE) return 3f;
        if (m == net.minestom.server.item.Material.STONE_AXE) return 4f;
        if (m == net.minestom.server.item.Material.IRON_AXE) return 5f;
        if (m == net.minestom.server.item.Material.DIAMOND_AXE) return 6f;
        return 1f;
    }
}
