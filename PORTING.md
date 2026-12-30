# Porting Lattice to Minestom

Branch: `minestom`. The Bukkit server on `main` is untouched and still what runs in production. This branch is
the Minestom port, split into Gradle modules mirroring `main`'s layout, plus this document.

## Module layout (Minestom)

- **`modules/core`** (`:core`) - the core server only: boot, map catalogue, slime loading, arenas, shared commands
  and listeners, shared mechanics. Depends on nothing but Minestom and its build dependencies.
  Boots the whole server with `./gradlew :core:runServer`. Feature modules are discovered with `ServiceLoader`
  (`LatticeModule`) and are on the run task's classpath.
- **`modules/bedwars`** (`:bedwars`) - Bed Wars game, kits, forge, shop, upgrades, traps, gadgets, menus and events.
- **`modules/skywars`** (`:skywars`) - SkyWars game, kits, loot, chest filler, cages, scoreboard and events.
- **`modules/duels`** (`:duels`) - Duels game, kits, modes, scoreboard and events.
- **`modules/practice`** (`:practice`) - practice sessions and the nine drills.
- **`modules/bots`** (`:bots`) - bots, the ported bot AI (`net.h2020.minestom.ai`), AI game adapters and the
  `/lattice bot` commands.
- **`modules/api`** (`:api`) - the shared library ported off Bukkit onto Minestom types (service locator, messages
  and sidebar parsing, menus/items, map/world hooks, NPC/hologram entities, stats/replay streams). No `org.bukkit`
  imports; Java 25.
- **`modules/replay`** (`:replay`) - replay recording and playback plus the self-play training harness, installed as a
  `LatticeModule` (`ReplayModule`) with `/lattice replay ...` and `/lattice train ...`. Records games from the core
  `Games` registry into the same JSONL format and plays them back on a fresh Minestom instance with fake-player
  puppets; depends on core, api, bots and the game modules.
- **`modules/selftest`** (`:selftest`) - the headless SelfTest, depending on every feature module.

## What is on the branch so far

- **`modules/core`** — a Minestom server library build, independent of everything Spigot:
  - `MinestomBootstrap` — boots a Minestom server: creates a lobby instance, wires the join/spawn events, registers
    `/lattice`, listens on a port (`-PlatticePort`, default 25565).
  - `MapCatalog` / `MapInfo` — reads the *existing* `maps/<family>/<map>/map.yml` files (SnakeYAML), keyed by
    `family/name` (7 names are shared across families — Lighthouse, Mirage, Rooftop, Grave, Horizon, Frost,
    Agni Temple — so name alone is not an identity).
  - `GeneratorSpeed` — the Fast/Medium/Slow Iron rule ported to pure Java (3 / 2 / 1 ingots per drop, 20 / 30 / 40
    ticks at forge 0).
  - `SlimeReader` / `SlimeWorldBuilder` / `LegacyBlocks` — reads the slime store (`slime_worlds/<family>/<id>.swofty`,
    Slime World Manager format 10: zstd chunk blob, then per-section 1.8 block ids), translates the 1.8 ids to modern
    block names and places them into a Minestom instance.
  - `Arena` — an arena: the map's real blocks when a slime capture exists, otherwise a platform at every team spawn
    it declares, at the map's own coordinates and yaw.
  - `TeamForge` / `BedwarsGame` — the forge loop and the phases: one forge per team, ticked every server tick,
    dropping iron (and gold at 6× the interval) at the map's authored speed; waiting → countdown (300 ticks) →
    playing; balanced team assignment onto the emptiest team; beds from map.yml (both halves tracked and cleared
    on break) with break → elimination → winner; game end sets ENDING for 10 s then returns players to the lobby;
    the 2020 event timeline (Diamond II 6m, Emerald II 12m, Diamond III 18m, Emerald III 24m, Bed gone 30m,
    Sudden Death 40m, Game End 50m) with tiered mid diamond/emerald generators (30/23/12 s and 65/50/30 s,
    caps 4/8 and 2/5, real dropped items), all-beds-gone, ender dragons one per alive team (two with Dragon
    Buff) steered toward enemies/orbiting mid, and void deaths below y=0. `Games` owns the running games;
    `/lattice play <map>` starts one and puts you on a team spawn; breaking a bed block fires the bed logic.
  - `SelfTest` — headless check: ticks a game a fixed number of times and prints what the forges made
    (`-Dlattice.selftest=<map|family/name> -Dlattice.selftest.ticks=<n>`).
  - `ToolTiers` — the Bed Wars tiered pickaxes and axes (tiers, prices, efficiency/sharpness), built as items.
  - `BedwarsKits` — the Bed Wars spawn kit (wooden sword, leather armour) with the team's Sharpness and Protection
    tiers applied; handed out on `forceStart`.
  - `UpgradeMenu` — the team-upgrades chest menu (`/lattice upgrades`): one item per upgrade with its tier and next
    price, a click buys the next tier and re-opens.
  - `TrapMenu` — the trap menu (`/lattice traps`): one item per trap with its description and current price, a click
    queues it and re-opens.
  - `Traps` — the four base traps with their 1/2/4 diamond pricing; `BedwarsGame` keeps a queue of up to three per
    team and pops the first-bought on trigger.
  - `Upgrades` — the six Bed Wars team upgrades (Sharpened Swords, Reinforced Armor, Maniac Miner, Forge, Heal
    Pool, Dragon Buff) with their tiers and small/big diamond costs; `BedwarsGame` tracks per-team levels and a
    Forge tier raises that team's forge.
  - `DuelsKits` — the eight Duels kit inventories (hotbar order and armour slots), on Minestom equipment/inventory.
  - `SkywarsKits` — the 2020 starter kits (11 of them) with their normal/insane contents, on Minestom items.
  - `LootTable` / `ChestFiller` / `SkywarsLoot` — the SkyWars 2020 chest loot, ported table for table (44 normal
    island / 27 normal mid entries; insane tables too), with the island guarantees and distinct-roll logic of the
    Bukkit filler. Wired into `SkywarsGame.start()`: island chests are filled from the map's `island.N.chests`
    and `mid.chests` points and made openable by a `ChestHandler` block handler. Potions carry their base type only
    (amplifier not applied).
  - `Cage` — the glass spawn cage built around each island on join and removed when play starts.
  - `SkywarsGame` — SkyWars: timed events (refill at 180 s and 360 s, Doom ender dragon at 900 s, end at 1200 s),
    island spawns (cage point, or island bounds centre when the cage data is out of
    range), join → countdown → playing, death → out, last alive wins; 10 s end screen then back to the lobby;
    kill credit from a 10 s damage tag, death broadcasts, per-player kills, spectator hotbar (compass teleporter
    menu, Play Again paper, Return to Lobby bed), spectator chat channel, player-placed block tracking/build
    rules, cages removed at start and the selected kit applied at cage open. `KitMenu` (45-slot selector, 11
    kits) behind `/kit` and `/kit <name>`, remembered per player.
  - `DuelsGame` / `DuelsModes` — Duels: two slots on `duel.spawn.a` / `duel.spawn.b`, countdown, a death decides
    it; the eight modes' rules as data (win type, Boxing hit targets, border time, round length, UHC, ranged-only,
    sumo), the round timer (a round that runs out is a draw) and Boxing hit counting (target, mercy lead);
    `/duel` (`<player> [mode]`, `<mode>`, or the mode menu), the selected mode id reaching the game from the mode
    menu, Boxing Speed II (`DuelsKits.applyEffects`), Boxing/Sumo hunger pin and hit-health restore, Bow melee
    cancellation, Sumo fall-damage cancellation, hit-credit rules and a 5 s end screen back to the lobby.
  - `LobbyNpcs` — the hub's game portals from `lobby-npcs.yml` (bedwars, skywars), spawned as named entities.
  - `ModeMenu` + `GameStart` — a click on a portal opens that family's mode picker (one item per mode); picking
    one starts a game on a random arena that fits the mode. `/lattice play <map>` goes through `GameStart` too.
  - `BedwarsScoreboard` — the Bed Wars sidebar: `lines(game)` builds it as plain text (testable without a client),
    the Minestom Sidebar renders it; shown to a player on `/lattice play` and refreshed once a second.
  - `GameModes` — the BedWars, SkyWars and Duels queue modes with ids, display names, team size and team count (ported
    from the Bukkit `GameType`; Duels modes not yet).
  - `ShopItem` / `Shop` / `ShopMenu` / `ShopCategory` — the Bed Wars shop: the 2020 catalogue (ported from the
    Bukkit enum), the purchase rule (pay the currency, get the item; an unaffordable buy changes nothing) and the
    Bukkit chest layout: 8 category tabs on row 0, the separator row 9..17 with the selected tab highlighted, and
    the 21 item slots (19..25/28..34/37..43). Deliveries match Bukkit `ShopCatalog.give`: team-coloured wool,
    hardened clay and blast-proof glass, unbreakable enchanted bows and swords, the Knockback I stick, custom
    potion effects/names/lore, named utility items, permanent armour tiers and shears. Quick Buy is the player's
    persisted 21-slot layout (namespace `bedwars.quickbuy` in the profile), shift-click on a category item opens
    the "Adding to Quick Buy..." picker and shift-click on a Quick Buy slot clears it.
  - `ItemEffects` — consumables: potions map their type to an effect/amplifier/duration (Swiftness -> Speed 3:00,
    Strong Swiftness -> Speed II 1:30), the golden apple gives Regeneration + Absorption. In a
    game Polyp's ConsumableSystem applies them when the item is eaten up; `-Dlattice.eattest=true` checks it.
  - `MobGadgets` — Bedbug (silverfish, 15 s) and Dream Defender (iron golem, 240 s), with their labels and a
    lifetime task. Using a snowball in a game throws a SNOWBALL projectile that hatches into a Bedbug where it
    stops; using the golem spawn egg spawns a Dream Defender at the player. Both chase: every 10 ticks they step
    0.25 blocks toward the nearest enemy player in range (12 Bedbug, 20 Dream Defender) - a simple walk step,
    not the Bukkit pathfinding. The shop's Dream Defender was a snowball and is now an iron golem spawn egg,
    like the Bukkit catalogue's spawn egg.
  - `TeamChest` — the deposit rules: swords/tools/shears/compass/armour are kept, everything else deposits into the
    chest, and Hypixel's deposit line is reproduced exactly. Right-click opens the team's shared 27-slot chest (or
    the player's ender chest), even with a stack held; punch (left click, `PlayerStartDiggingEvent`) deposits the
    held stack, opens on an empty hand, refuses another team's chest (inBase), and the first-tier wooden
    sword/pickaxe/axe cannot be put into an ender chest. BedwarsGame.teamChest(team) / teamAtBlock(x,y,z) back it.
  - `PopUpTowerGadget` — the Compact Pop-up Tower: a 3x3 wool box (team colour) with a ladder shaft and the roof
    left open on the player's side, built two blocks per tick from where they stand; a chest item in a game
    triggers it.
  - `SpongeGadget` — a placed sponge soaks water in a cube of radius min(4, run+1) for six runs every 10 ticks,
    then pops.
  - `BridgeEggGadget` / `TeamColors` — the bridge egg: a thrown egg lays the team's wool (team name -> wool colour)
    two blocks under its path, only between 2.2 and 32 blocks from the throw and for at most 40 ticks.
  - `FireballGadget` — using a fire charge in a game launches a FIREBALL projectile along the look direction at
    the Bukkit constant 26.872/20 blocks per tick, held every tick (vanilla would accelerate). A sword swing
    (`PlayerHandAnimationEvent`) deflects the closest fireball within 3.4 blocks and inside the 0.55 dot cone,
    sending it along the hitter's look and nudging it 0.6 blocks out. When the ball stops moving (it hits
    something) it goes off with the fireball's 3.5-block knockback; that path needs a live client to exercise.
  - `ExplosionKnockback` — the TNT/fireball knockback: radius 4.5 (TNT) or 3.5 (fireball), falls off with
    distance; TNT placed in a game is primed instead of placed and goes off after the 52-tick fuse.
  - `FallDamage` — Minestom keeps no fall distance, so a move listener tracks the peak y while airborne and
    damages on landing: no damage to 3 blocks, then one point per block.
  - PvP knockback — owned by Polyp's `KnockbackSystem` (the 1.8 0.4 horizontal / 0.4 vertical base, Hypixel's
    `extraVertical` 0.07); bots are real Minestom `Player`s on a `FakeConnection`, so the same system hits them.
  - PvP damage — Minestom's attack listener applies no damage, so a `EntityAttackEvent` listener damages the
    victim in a running game by the held weapon's 1.8 value (swords 4-7, axes 3-6, fist 1); Boxing is exempt.
  - Block placing — `PlayerBlockPlaceEvent` listener: in a game instance the block is placed (`setBlock` on the
    event's position, since Minestom does not place it for us); in the lobby the event is cancelled.
  - `LatticeCommand` — `/lattice maps <family>`, `/lattice genspeed <family>`, `/lattice play <map>`,
    `/lattice games`.
  - Lobby experience — `LobbyItems` (the 2020 hotbar: game menu compass, profile head, shop emerald, map
    selector, collectibles chest, visibility dye, lobby selector star) with `LobbyMenus` chest GUIs (Game Menu
    routes to the family mode pickers; profile now shows the session `Profiles` stats; collectibles, lobby
    selector), `MapSelectorMenu` (8-mode top row,
    28-map paginated grid, select + Play/prev/next/close, 115 Solo Bed Wars maps over 5 pages), `LobbySidebar`
    (main lobby board, per-player, refreshed every second), `Profiles` (network level/XP with the Hypixel 10k +
    2.5k curve, Bed Wars star/XP rollover and coins/kills/finals/wins/beds, SkyWars level table/kills/wins/coins/
    tokens, fed from game kills, bed breaks and wins), `LobbyVisibility` toggle, `Lobby` void guard (below spawn-25
    teleports back and clears fall distance), Adventure mode + hotbar on join, per-world chat format
    `Name: msg`, and the `/lobby` (`/l`, `/hub`), `/play <id>` (Bukkit aliases), `/spectate [player]`,
    `/playagain` commands. `Lobby.enterGame` clears the hotbar and lobby board when a game starts; `/lattice
    leave` uses the same return path. Disconnects leave the running Bed Wars/SkyWars/Duels/Practice game.
  - **Bots** (`modules/bots`) — the `BotSettings` (`config.yml` `bots` section), the `/lattice bot settings` chest
    GUI (skill, perceived latency, combat block play, fireball play, bed raid, diagonal stance, learn-from-bots,
    classical checks, reset), and the `BotCommand` surface on `/lattice bot`: `spawn [name|#count|random] [cheat]`,
    `remove`, `clear`, `list`, `skill`, `look`/`preview`, `self`, `why`, `counters`, `ml`, `diag`, `resist`,
    `defspeed`, `cheat`, `tp`, `goto`, `say`, `walk`, `stop`, `jump`, `sneak`, `aim`, `attack`, `aimpos`, `left`,
    `right`, `slot`, `click`, `open`, `close`, `navstats`, `swstats`, `deaths`,
    `bridgetech`, `help`. `BotRegistry` rolls new bots around the chosen average skill (`BotSkill.roll`); the
    profile menu opens the settings GUI through `LobbyMenus.setBotSettingsOpener`.
  - **Settings / ping simulator** (`SettingsMenu`, `PingSimulator`): `/settings` and the My Profile "Settings &
    Visibility" button open the 3-row Settings GUI: connection summary, ping +/-5 ms on left/right click,
    variability on shift-click and on the comparator item, Close, Lobbies hub picker and Import Quick Buy layout
    (Bordic/Hypixel username, `default`, or `shops/quick-buy-presets.yml` names such as `rusher`). `PingSimulator`
    delays real connections' packets (half the configured latency each way, fresh jitter per packet, keepalives
    exempt, bots untouched) and persists `simulated-ping`/`simulated-jitter` in the profile; core reads
    `core.simulated-ping` at boot. The hub picker lists Bed Wars / Sky Wars / Duels hubs from the `lobby`-tagged
    maps plus the configured default and stores the per-family choice in the profile (`Profiles.setLobbyChoice`).
  - **Cosmetics** (`Cosmetics`): collectibles and lobby-shop cosmetics with real effects, persisted under profile
    data `cosmetics.<slot>` and `cosmetics.unlocked`. Collectibles: hats/clothing worn in the lobby (banners are
    stored but not worn as helmets), pets that follow the player and mounts that are ridden, particle packs, a
    usable hotbar gadget, emote titles/particles, morph scale and Mystery Vault boxes that unlock shop items or
    give coins. Bed Wars/SkyWars shop pages sell and equip shopkeeper skins (NPC entity type), projectile trails
    (bow arrow trail), kill effects/glyphs, kill messages, bed-destroy lines, victory dances, sprays, SkyWars
    kits/perks and cage blocks. Category pages show owned, selected and price status; items are bought with Bed
    Wars or SkyWars coins. `Profiles` also persists the same `profiles.yml` shape as main (rank/plus-color, levels,
    stats, lobby choices, plugin data) at `run/plugins/Lattice/profiles.yml` (`-Dlattice.profiles`), with
    `/lattice rank <player> <rank> [pluscolor]` and `/lattice level <player> <n>`; bots stay memory-only.
  - **Replay** (`modules/replay`):
    - `Recorder` — records every game in the core `Games` registry at 20 Hz into the same JSONL format (header with
      map/type/NPCs, frames with position/look/health/sneak/equipment delta flags, block place/break events, crash
      dig events, chat and shout lines, projectile launches, item drops). Actions come from Minestom events; the
      recording gate keeps the old rule (games with a bot, or practice drills with a player).
    - `ReplayViewer` — parses a recording, builds a fresh world for the map (or a generated practice arena), spawns
      one fake-player puppet per recorded player via `api.npc.PacketNpc` (a Minestom Player on `FakeConnection`
      with viewer-only spawning), moves them with the timeline, applies block changes (with original-block revert on
      stop/rewind), dropped items/projectiles, chat timeline, seek with equipment-state folding, speed/pause controls,
      the replay sidebar and action bar, the hotbar controls, the player picker, and `/lattice replay
      list|start|pause|resume|seek|stop|verify|chatdump|menudump|menu|board`. `ReplayMenu` is the chest GUI browser
      (filters, paging, sort).
    - Training harness — `Replay` training stream (`train-*.jsonl` + holdout), `Ledger`, `League` snapshots,
      `Gate` promotion, `OffPolicy` SNIPS, `Hindsight`, `HumanReplay`, the self-play `Arena` loop, the `Trainer`
      concurrency governor (sprint Bed Wars games and flat-pad duel recycling), and `TrainCommand` behind
      `/lattice train ...`. Model scoring uses the ported `net.h2020.minestom.ai.ml` classes.
    - Selftest — `ReplaySelfTest` checks legacy block/item id round-trips, recording JSONL parse/verify, menu
      description, chat timeline and a real playback tick on a fake viewer (block applied then reverted).
    - Players in a replay, bots included, are `PacketNpc`s: the profile goes out before the spawn (a client draws no
      player it has no profile for), with the recorded skin, team-coloured name and health, held item, armour,
      crouching, swings, damage, death and respawn. Skins are one `{"s":[name,texture,signature]}` line per player.
      Block cracks, projectiles, explosions and particles are replayed too. `ReplayWatchTest`
      (`-Dlattice.replaytest=<map>`, `.mode`, `.seconds`, with the via module on) records a bot game of any family (the mode
      decides) and checks what a 1.8 client is sent when it is played back. At normal speed every recorded frame is shown: a
      server that ticks unevenly shows the frame it missed on the next tick, and one that stalls holds the playback clock.
    - Limits (Minestom): entity interaction cancel is not available for replay shop scenery; training model restore files are
      written to the league folder while the bots runtime keeps its live models under `build/bot-ai`.
- **Build**: `./gradlew :core:runServer -PlatticePort=25580`. Compiles and boots; loads 648 maps. The main
  lobby is the real hub world from `slime_worlds/swofty_lobby_main.swofty`, loaded around the spawn only (3-chunk
  radius: 425 of 5883 sections, 1.19M blocks) because the whole hub is 38×38 chunks / 61 MB and does not fit a
  small heap; the spawn snaps to the floor (y=95, on a smooth stone slab). Falls back to a flat platform when the
  capture is missing. Heap for the run task is 512m (256m OOMs once the lobby plus an arena are both loaded).
- **Toolchain**: Minestom 2026.12 (targets Minecraft 26.4.1) needs **Java 25**; the Bukkit modules still target
  Java 8. `JAVA_HOME` for a Minestom build must be a JDK 25.

### Verified so far

- **Forge loop, all three categories**, ticked deterministically over 800 ticks: Slow (Airshow) 20 ingots a forge,
  Medium (bedwars/Lighthouse) 52, Fast (Hollow) 120 — i.e. 800/40×1, 800/30×2, 800/20×3 exactly.
- **Scheduler**: the task ticked 20 times in one second on the server clock.
- **Arena spawns**: Airshow's 8 team spawns come straight from its map.yml and produce 8 forges.
- **Map keying**: Lighthouse resolves to `BEDWARS/Lighthouse` (Medium Iron, 8 teams) rather than being shadowed by
  the Duels map of the same name.
- **Phases**: three test joins landed on aqua, blue and gray (emptiest team each time), the countdown of 300 ticks
  ran down to PLAYING exactly on tick 300, and the following 300 playing ticks produced 20 ingots a forge
  (300/30×2) — the forges only tick while a game is playing.
- **Lobby NPCs**: 2 portals spawn at the hub's own points (bedwars, skywars); a click opens the mode menu (27 slots,
  5 BedWars modes mapped, first `bedwars_duel`) and a pick starts a game.
- **Lobby**: the hub loads 425 sections around spawn, 1.19M blocks; the spawn stands on smooth_stone_slab.
  Lobby hotbar kinds resolve (visibility/compass/star), the main board renders 11 lines with the live player
  line (`Players: §a5`), the Game Menu routes through the family mode pickers, and chat/join is per world.
  Map selector describes `bedwars_eight_one`: 115 maps, 5 pages, 28 grid slots, first Acropolis. Collectibles
  menu maps all 10 categories (Pets, Mounts, Gadgets, Particle Packs, Hats, Clothing, Banners, Morphs, Emotes,
  Mystery Vault) with unlocked counts and the unavailable line; the lobby Shop menu has the 8 Bed Wars/SkyWars
  shop categories and total coins.
- **Bot command extras**: `/lattice bot spawn <count>` (1-20), `/lattice bot remove <name>` and
  `/lattice bot list` alongside spawn/clear.
- **Scoreboard**: `lines(game)` gives 15 lines (`Map: Lighthouse`, state, `Next: ... in m:ss`, teams with bed status,
  `Beds left: n/8`) and the Minestom sidebar builds the same 15 lines from them.
- **Mid generators + timeline**: Lighthouse has 4 diamond and 4 emerald generators; after 6 min diamond is tier II,
  next event Emerald II with 360 s left; at 40 min all 8 beds are gone and 8 dragons are alive, next event Game End.
  A standalone diamond generator on a pad caps at 4 items and tier III clamps its countdown to 12 s.
- **Bed Wars build rules + NPCs**: height/floor/bounds/protected-region denials work (`high/low/protected` denied,
  open spot allowed), only player-placed blocks can be broken, the table is cleared on break; Lighthouse spawns
  16 shopkeeper NPCs (shop + upgrades per team) that open the shop/upgrade menus on right-click; players out get
  the spectator compass (Teleporter head menu), Play Again paper and Return to Lobby bed; respawn re-applies the
  team kit and Haste.
- **Bed Wars combat/chat**: damage attribution (10 s tag) -> kill/final-kill credit, death/final-kill broadcasts,
  per-player kill/final-kill/bed/death stats (`bedwars death stats: respawn=false killerFinalKills=1 ...`); team
  chat in Doubles/3s/4s, `!` shout with 60 s cooldown, spectator chat channel; mode id now reaches the game from
  the mode menu (`GameStart.Launcher.startWithMode`). Profile stats after one final kill + one bed break:
  `bwFinalKills=1 bwBeds=1 bwCoins=40 bwExp=25`; lobby board profile line uses the online count.
- **Trap menu**: 27 slots with all 4 traps mapped.
- **Traps**: costs 1 then 2 by queue depth, a fourth rejected at the 3-queue cap, popping returns the first bought.
- **Upgrade menu**: 27 slots with all 6 upgrades mapped; the upgrade and trap menus charge diamonds through
  `Shop.count`/`Shop.remove` (10 diamonds -> 6 after a 4-diamond purchase).
- **Bed Wars tool tiers**: buying two pickaxe tiers puts an Iron Pickaxe in kit slot 1 (axe slot empty). Buying
  PICKAXE/AXE in the shop walks that ladder for the buyer instead of handing over a flat item (refuses at the top
  tier, charges the iron, gives the tiered tool with the team's Sharpness).
- **Tool tiers**: Golden Pickaxe carries Efficiency 3 and Sharpness 2 (its own + the team's).
- **Bed Wars spawn kit**: wooden sword, leather chestplate with Protection 2 from the team's Reinforced Armor tier.
- **Bed Wars upgrades**: two Reinforced Armor tiers → level 2, next cost 8 (small pricing); Forge tier 1 cuts the
  forge interval 30.0 → 20.0 ticks.
- **Duels kit**: classic gives an iron sword in slot 0, rod in 1, iron helmet worn; all 8 kits apply
  (stacks: classic 8, sumo 0, boxing 2, nodebuff 10, combo 9, uhc 15, op 12, bow 7). `forceStart` hands the kit
  to both players.
- **Duels border**: NoDebuff's border is 12.0 when it starts closing at 120 s and 9.5 halfway through.
- **Duels Sumo**: a fall ends the duel with the opponent as winner (`fell()`; the tick checks real players below
  y=0).
- **Duels Boxing**: 50 hits without reply ends it (mercy); 99-99 then one more ends it at the 100-hit target.
- **Duels rules**: 8 modes with Boxing 100 hits / 50 mercy, Sumo KNOCKBACK, UHC true; a Sumo round ticked to 120 s
  ends ENDING with no winner (draw).
- **Duels**: two joins land on slots 0 and 1, a death ends it and the other player is the winner. Mode lookup by
  display name works (`Sumo -> duels_sumo`), Boxing adds Speed II (amp 1), hunger pin is on for Boxing and off
  for Classic.
- **SkyWars**: Mountain Top (corrupt cage data) yields 14 spawns all from bounds; three joins, two deaths →
  `winner=true state=ENDING`. Kit selector holds 11 kits, selection persists (`selected=KNIGHT`); at 900 s the
  Doom dragon is alive, an enemy hit then death gives 1 kill, ends the game, `alive=1 state=ENDING`.
- **Sidebars**: SkyWars lines `[Map: Mountain Top, State: PLAYING, , Alive: 3/14, Refills: 1]`, Duels
  `[Map: Abstract, Mode: Sumo, State: ENDING]`; both shown on start and refreshed each second.
- **Magic Milk**: using a milk bucket in a Bed Wars game gives 30 s (600 ticks) of trap immunity and consumes one;
  immunity is `true` immediately and `false` after 601 ticks.
- **Traps fire**: the entry gate (not already inside, queue non-empty, 5 s cooldown) is checked headless
  (enter=true, already-inside/empty/cooldown=false); the effects need a live player.
- **Heal Pool**: `inBase` is true at the team's bed and false 40 blocks away; the tick gives Regeneration to
  players in base once a second. Note the team spawn is ~14.5 blocks from the bed, outside the 12-block
  `island-radius` (the same in the Bukkit fallback), so the base circle is around the bed.
- **Maniac Miner**: tier 2 -> haste amp 1 with infinite duration when `forceStart` hands out the kit; tier 0 -> none.
- **Block in scoring**: break a defence cell at tick 100, seal it at tick 160 -> 1 hole open after the break,
  sealed in 3000 ms, completed=1, best=3000.
- **Block in**: sandstone platform, white wool defence cell at (0,67,0), red bed, kit white wool x32 / oak planks /
  iron pickaxe.
- **Block clutch scoring**: a fresh HUD reads "Block clutch | 0 saves, 0 misses | best - | streak 0".
- **Block clutch**: sandstone at y 71 and 70, edge block at (-8,71,4), kit white wool x64 + sandstone.
- **Bed defence clock**: first block at tick 100, finish at tick 160 -> 3000 ms, done=1, best=3000.
- **Bed defence levels**: incomplete at the start, complete once the nine level-1 wool cells are placed,
  advancing to level 2 redraws the model (cell at -13,65,0 red wool).
- **Bed defence**: red bed (foot and head), glass shelf at x -14, red wool model at (-12,65,0), kit red wool x64 /
  end stone / oak planks / wooden pickaxe.
- **Game sense quiz**: 10 scenarios; a fresh score reads right 0 / wrong 0 / streak 0.
- **Game sense**: sandstone pad, stone-brick rim at height 2, book in slot 4.
- **Fireball drill loop**: ticking with no players launches nothing and the HUD starts at zeros.
- **Fireball drill**: sandstone pad, obsidian launcher pad at z -26, stone-brick rim, iron sword Unbreaking 10.
- **Bot command**: `/lattice bot spawn` puts a randomly named bot at your feet and `/lattice bot clear` removes
  the roster (selftest: count 1 after spawn, 0 after clear).
- **Bot names**: the Bukkit NameGenerator is ported as-is; seed 7 gives JoshReaper, Bot.random(11) gives
  xMegaSamuraix.
- **NPC skin**: the cached Mojang fetch returns a 408-char texture and is applied to the NPC bots.
- **Bots**: a Bot is a real Minestom Player on a FakeConnection; spawn() places it in the instance (selftest:
  inInstance=true, alive=true). Lobby NPCs are now player-type NPCs, and the bow drill spawns 4 bot targets.
  Polyp sees bots as real players, so its AttackSystem/DamageSystem/KnockbackSystem apply without a bot branch.
- **Bow scoring**: two shots and one hit on the 26-block target gives "hits 1/2 (50%) | longest 26 | bands
  0/0/1/0".
- **Bow drill**: obsidian plinth at 10,64,0, sandstone pad, stone-brick rim, bow with Infinity 1 / Power 1, 1 arrow.
- **Fireball jump scoring**: throw at tick 100, landing at tick 160 gives one crossing worth 3000 ms, one
  boost, and a second tick standing on the landing does not score again.
- **Fireball jump**: far platform sandstone at (0,64,-13), rim stone_bricks at (3,65,-13), the landing point is
  on the far side and the spawn is not, kit is fire_charge x16 (slot 0) and sandstone x16 (slot 8).
- **Bridge crossing**: leaving the start at tick 110 and reaching the far platform at tick 160 after 11
  placed blocks gives ms=2500, blocks=11, gap=10, HUD "Gap 10 | Crossed 1 | Best 2500ms | Falls 0".
- **Bridge practice session**: a `practice_bridge` session has `bridging=true`, sandstone at its far platform
  and the kit (sandstone x128, wooden pickaxe).
- **Bridging drill**: at length 10 the far platform is at x=11 (sandstone, glowstone on top), the gap needs 11
  blocks, a point on the far platform is near-finish and the spawn is not, and one grow takes the length to 12.
- **Practice session**: a started `practice_bow` session has a stone platform at 0,64,0, state WAITING, and the
  tick counter runs.
- **Practice modes**: 26 modes in total (bedwars 5, skywars 4, duels 8, practice 9); the practice menu maps all
  9. Starting one launches its drill and says how to leave; every drill shows its action-bar HUD every 5 ticks,
  falling to y<0 resets the player to spawn with a fresh kit/health/hunger, bow arrows count as shots and target
  hits, fireballs reaching a player count as hits, and bed-defence level advance clears the old defence cells
  (`clearedCell=true`, HUD `Defence | done 0 | best - | Level 2`).
- **Item effects**: Swiftness -> speed amp 0 3600 ticks; Strong Swiftness -> speed amp 1 1800 ticks.
- **Fall damage**: 3 blocks -> 0.0, 4 -> 1.0, 10 -> 7.0; the move tracker remembers the peak (64->74->64 =
  7.0, a repeated ground move does not hit again). Wired to `PlayerMoveEvent` in game instances; lobby falls
  are reset and cost nothing.
- **Bot knockback**: Polyp hits a bot through its normal `AttackSystem` + `KnockbackSystem`; the applied
  velocity is 0.400 b/t horizontal (8.000 b/s), the fake client integrates it as 0.400 blocks in the first
  tick, and `KnockbackAppliedEvent` sets `tookKnockback=true`. A grounded victim's first tick uses 1.8 ground
  friction (0.6*0.91) then air drag, so 10-tick horizontal travel is 1.788 blocks (sprint hit 0.900 b/t,
  4.024 blocks; airborne hit 0.400 b/t, 2.714 blocks), matching a real 1.8 client instead of the 2.714/6.106
  air-drag totals bots had before.
- **Bot vertical knockback**: Polyp's melee config adds 0.4 vertical to half the victim's tracked `motY`; a
  grounded 1.8 victim's tracked `motY` is the -0.0784 gravity step, so the wire value is 0.36075 b/t (7.215 b/s),
  not a naive 0.4. The bot's tick-by-tick rise matches the analytic 1.8 arc for that impulse exactly: peak
  0.964552 blocks over 10 ticks (holding jump does not replace it with 0.42; an airborne hit from y=101 peaks
  +0.964552 and lands 13 ticks later; a 2-block ceiling clamps the peak to 0.200000 and lands in 3 ticks).
  Hypixel sprint adds 0.07 vertical (0.430750 b/t, peak 1.313563, 12 ticks). The 1.8 momentum threshold is
  0.005 b/t on all axes after drag/gravity (not 0.003 on ground only), so a 0.42 jump peaks at 1.249187.
- **Bot big knockback**: a 2 b/t (40 b/s) open-air impulse is not decayed by `Entity.tick` (`BotPlayer` skips
  Minestom's movementTick drag) and travels 11.772 blocks over 8 ticks with vanilla 0.91 drag; holding walk
  input directly against a 0.6 b/t airborne impulse still travels 3.220 blocks vs 4.071 free (air input is
  acceleration, not direct displacement), and a body embedded 0.001 in the floor jumps out (max y 101.25) and
  lands at y=100.0.
- **Melee damage**: diamond sword 7.0, iron axe 5.0, fist 1.0.
- **Team chest inventory**: deposit into a team's shared chest leaves iron=16 there; `teamAtBlock` at the bed is
  that team (aqua).
- **Team chest**: a 64 wool stack deposits fully (leftover air, 64 in the chest), an iron sword is kept, and the
  line reads "Deposited x16 Iron Ingots into Team Chest! (64 Total)".
- **Pop-up tower**: 35 cells, the roof cell on the player's side is left open.
- **Mob chase**: a 3-4 offset gives a 0.25 step of 0.15 in x and 0.2 in z.
- **Mobs**: a spawned Bedbug is a `minecraft:silverfish` named "Bedbug" with 300 ticks of life.
- **Sponge**: soak radius 1 on the first run, capped at 4 by the fourth.
- **Bridge egg**: aqua -> light_blue_wool; the trail gate is false at 2.0 blocks, true at 2.5, false after 40 ticks.
- **Fireball deflect**: front and diag points in the cone true, behind and 5 blocks false.
- **Fireball speed**: direction (3,4,0) -> 0.806, 1.075, speed 1.344 blocks/tick.
- **Explosion knockback**: a point 2,0.6 from centre in a 4.5 radius gets 0.693/0.719; 5 blocks out is null.
- **Emerald forge**: a level-3 forge (Molten Forge) ticked 2000 times drops 1 emerald (every 60 iron intervals,
  not multiplied by the forge multiplier - the Bukkit rule).
- **Leave**: `/lattice leave` exists; a duels leave gives the opponent the duel and frees the slot
  (winnerIsOpponent=true, slot0=null).
- **Buckets**: a water/lava bucket use in a game fills the face's neighbour block (Block.fromKey) and leaves an
  empty bucket in hand, except in Bed Wars, which uses it up. `Liquids` lets what was poured flow with the 1.8 rules
  (levels, nearest drop, drying up, two sources make a third, stone where water and lava meet); liquids of the map stay
  as they are. An empty bucket takes a source up again, found by the server along the player's view.
- **Block placing**: listener added (needs a live client to exercise; compile + full selftest pass).
- **Profile YAML + ranks**: a profile with rank MVP_PLUS / plus BLUE, level 42, all Bed Wars/SkyWars stats, lobby
  choice `Summer Bedwars Lobby 2025`, pick timestamp 1700000000000 and plugin data `bedwars.quickbuy` round-trips
  through `saveTo`/`readProfile` (`saved=true`); display `§bMVP§9+`, prefix `§b[MVP§9+§b] `, sidebar line
  `Rank: §bMVP§9+`; rank parsing handles `MVP++`, `vip+`, `default` and rejects unknown.
- **Cosmetics**: selftest applies every effect path: hat gold helmet equipped, banner selected without replacing
  the helmet, wolf pet companion spawned, horse mount ridden (`getVehicle` + passenger), particle
  pack sends, tiny morph scale 0.5, gadget/emote/spray hotbar items usable, mystery box unlocks, zombie shopkeeper
  selected, custom kill message, kill effect, bow trail, bed-destroy line, victory dance, SkyWars arrow perk adds
  `ARROW`, Knight kit selection, golden cage block; 21 menu categories with 4 hats / 3 pets / 5 kits.
- **Settings GUI**: 27-slot Settings menu opens; ping left-click 0 -> 5, right-click back to 0; shift-click and
  the comparator item step variability 5 -> 10; the lobby picker lists 30 Bed Wars hubs, picking one stores it and
  choosing server default clears it; Quick Buy import restores `default` (WOOL first) and the `rusher` preset
  (WOOL first); packet delay 100/0 -> 50 ms, 100 +/- 20 -> 40..60 ms, clamps 1000/500 ms; profile ping/jitter
  fields update.
- **Bot settings + preview commands**: settings defaults/load/save/apply/reset all pass; the GUI opens, toggling
  Combat block play and Reset work; `BotSkill.roll` and average-skill spawn work; named spawn + cheat profile
  work; command dispatch succeeds for `look`, `preview`, `help`, `why`, `skill 0.66`, `self`, `settings`, `cheat`.
- **Other parity**: `/shout` command (team modes, 60 s cooldown), Bed Wars death clears inventory/effects, moves
  resources to the killer and downgrades bought tools, and game-end VICTORY/GAME OVER titles show in Bed Wars and
  SkyWars.
- **Shop menu**: 6-row Bukkit layout: 54 slots, 8 tabs (Quick Buy first), 20 default Quick Buy items mapped,
  Blocks page 7 items, display slot restored. Quick Buy shift-click opens the add picker, setting slot 43 persists
  `WOOL` under `bedwars.quickbuy`, shift-click clears it, unknown names rejected and `fromStored` round-trips.
- **Bed Wars respawn**: a death with a bed alive enters ghost (adventure, flying, invisible at spectator spawn),
  shows `YOU DIED!` / `You will respawn in 5 seconds!`, counts down to 1 s, then respawns on the team spawn with a
  fresh kit and the `RESPAWNED!` title; a bedless death is a spectator with `YOU DIED!` / `You are now a spectator!`.
- **Bed Wars holograms**: chest labels `PUNCH TO` / `DEPOSIT` over the island chests (selftest: 1 label / 26 total
  lines on Lighthouse), and three mid-generator lines `Tier I/II/III`, `Diamond`/`Emerald`, `Spawns in N seconds!`
  that update as the tier/timer change (cap test shows `Tier III` and `Spawns in 12 seconds!`).
- **Shop**: an inventory with 10 iron buying WOOL ends with 6 iron and 16 wool; a DIAMOND_SWORD with no emeralds is
  refused; the menu is 54 slots with all 35 catalogue items mapped and a taken display slot is put back.
- **Shop delivery**: aqua WOOL -> `light_blue_wool` x16, HARDENED_CLAY -> `light_blue_terracotta` x16, red
  BLAST_PROOF_GLASS -> `red_stained_glass` x4; POWER_BOW/PUNCH_BOW unbreakable with Power I/Punch I; KNOCKBACK_STICK
  Knockback I; sharpness carried onto bought swords; SPEED/JUMP/INVISIBILITY potions carry Speed II 900t,
  Jump Boost V 900t and Invisibility 600t custom effects, custom names and lore; the bot shop click buys the
  team's coloured wool (aqua, 16).
- **Death / respawn**: canRespawn true with a bed, false once the bed is gone; a bedless player who dies is out and
  their team is eliminated.
- **Beds / winner**: breaking 7 of Acropolis's 8 beds and taking their players off the field leaves
  `alive=[yellow] winner=yellow`; a bedless team with no players left is out.
- **Replay**: legacy id mapping red_wool -> 35:14 -> red_wool, diamond_sword -> 27600 -> diamond_sword; a synthetic
  JSONL recording verifies as 2 frames / 1 block event / 5s, the menu describes it as practice_bridge with 1 player,
  chat parses 1 line; playback on a fake viewer creates 1 puppet, applies 1 block (`red_wool`) and stop reverts it
  cleanly. `:core:runServer -PlatticePort=25581 -PlatticeSelftest=bedwars/Lighthouse -PlatticeSelftestTicks=10`
  passes with all existing selftest lines plus the replay lines.
- **World loading**: Acropolis loads from its slime capture — 328 sections, 140,238 blocks, no unmapped legacy ids
  and no unknown modern names. The first team spawn sits on sandstone with stone below it, i.e. the blocks line up
  with the map's own spawn coordinates. 641 of 648 maps have a capture (the 7 missing are the duplicate names).

- **Bed Wars parity pass (minestom branch)**: diffed `modules/bedwars` against `main`'s `net.h2020.bedwars`
  module and closed the player-visible gaps:
  - settings: `BedwarsSettings` reads the `bedwars:` config section (`min-players`, `countdown` 20 s,
    `full-countdown` 10 s when full, `respawn-seconds`, `end-seconds`, `timeline-scale`, `island-radius`, sprint),
    plus `core.date` for the fake scoreboard date; the event timeline and respawn/end timings honour them.
  - phases and messages: waiting lobby point and generated glass waiting box, join/quit/countdown broadcasts with
    sounds and titles, countdown cancel when players drop below the minimum, start banner, empty-team beds removed
    at start (headless raw-UUID fixtures keep all map teams), duel mode assigns RED/AQUA, death messages by cause
    (void/fall/bow/explosion/mob/melee) with team colours and FINAL KILL, alive-only kill feed, bed destruction
    broadcasts/titles/sounds, TEAM ELIMINATED, all-beds-destroyed and sudden-death titles/sounds, coloured team
    dragon lines, VICTORY/GAME OVER titles, end summary (winner + top 3 killers), reward lines (coins/XP), Play
    Again item and prompt, end-screen fireworks.
  - scoreboard: Bukkit playing and waiting boards (date/id, event clock, team check/remaining/cross marks, YOU,
    Kills/Final Kills/Beds on 4-team maps, hypixel.net footer), per-viewer sidebars, tab header/footer stats, and
    BelowNameHealth (packet objective under every name tag).
  - shop: full 2020 catalogue names/descriptions, 3s/4s price overrides (TNT 8 gold, water 6 gold, sponge 6 gold,
    bridge egg 1 emerald, diamond sword 3 emerald, tiered pickaxe/axe ladder prices and currencies), cost/owned/
    maxed/afford/tier icons, purchase and refusal messages/sounds. Upgrades and traps share the Bukkit 5-row
    "Upgrades & Traps" menu (slots 10..12/19..21, 14..16/23, separator, 3-slot trap queue display) with tiered
    icons, big-mode pricing, team purchase broadcasts, immediate effect application and sounds; the 3-row
    UpgradeMenu/TrapMenu remain for the selftest fixtures and /lattice upgrades/traps.
  - chests: team chest gets the exact Hypixel deposit line with colours/plural/real totals, partial/full/refused
    cases and chest/portal sounds; ender chests are now per-player 27-slot inventories.
  - gadgets/combat: trap trigger titles/messages/sounds and the Alarm intruder line, invisibility hides armour
    from other viewers, forge items carry a team tag and split to teammates standing on the forge, mid generators
    show a spinning/bobbing block display, bridge egg places centre + side neighbours under the build rules with
    placed tracking and sound, pop-up tower builds on the clicked block face, fireball has the 500 ms cooldown and
    deflect sound/smoke, TNT/fireballs now break player-placed blocks except beds and blast-proof blocks, buckets
    are consumed without returning an empty bucket, spectators cannot pick items up, friendly fire and
    non-playing damage are cancelled, own/enemy explosion damage is scaled/capped, bow hits report target HP and
    mob kills resolve their owner; Bedbug/Dream Defender labels carry team colour and a countdown bar.
  - NPCs/admin: NPC names match ("ITEM SHOP", "SOLO/TEAM UPGRADES"), two hologram lines ("RIGHT CLICK") above each,
    look-at-nearest-player and anchor refresh; BedwarsTools service methods (teamChest, testDeposit, generators,
    tower, reload, applySprint) implemented.
- **Bed Wars remaining Minestom limits** (documented, not closed):
  - Item drops are implemented in core (`ItemDrop` + `DroppedItemEntity`, mirroring HypixelRecreation's VRI
    `ItemDrop`/`ItemDropPhysics` and Bed Wars `ActionGamePlayerEvent` list): Q/drop packet (single/stack), bot
    `dropHeld`, container-close cursor drops and the player's own-screen cursor close spawn real item entities
    with 1.8 throw velocity, 40-tick pickup delay, 6000-tick despawn and 0.5-block merging; lobby menu items and
    Bed Wars tools cannot be dropped ("You cannot drop your tools!"), and non-playing Bed Wars players cannot
    drop at all. Selftest checks single/stack/bot drops, pickup, lobby menu protection and the tool guard.
  - Bed Wars food stays at 20 and saturation at the default 5 (exhaustion disabled per arena, floor restored to
    5, never forced to max 20); selftest checks default, stable over ticks and no exhaustion accumulation.
  - TNT/fireball explosions deal no direct explosion damage through Bukkit's damage pipeline; they apply the Hypixel knockback and break placed blocks, but only players hit later by knockback/fall/other causes take damage.
  - Bedbug/Dream Defender use a 10-tick step toward the nearest enemy instead of pathfinding/target AI.
  - Team chests are real position-bound containers (`BedwarsChestHandler` attached to each map/placed chest block): right-click opens the inventory bound to that chest block position, punch deposits/opens on empty hand, ownership is the registered island chest then the team base, a broken placed chest clears its inventory/drops its contents, and selftest covers the block handler, per-position separation, persistence and both interaction events. Live client inventory behaviour is not exercised headless.
  - `/h2020` is ported with the feasible surface: help, games, create/addmode/start/end/watch/join, bots/fill (via bots-module hooks), replay/train hooks, teamchest/gens/testdeposit/placecheck/tower, reload, date, messages, sidebar, modes, maplist, genspeed/forgespeed, statsprobe, quickbuy, lobbychoose/lobbyprobe, rank/level, setspawn (persisted in core.lobby-spawns.<hubKey> and loaded at boot), ping/pingselftest, cheaters/fillspeed/background, reload. Not ported because the Minestom server has no Bukkit map/editor/NMS layer: `edit`, `islandcolors`, `setpoi`, `teamshift`, `mapimportdir`, `maptag`/`tags`, `slimeimport`, `convert`, `waitingbox`, `blockat`, `slimeprobe`, `npcprobe`, `arena`, `spar`, `menuprobe`, `settingsprobe`, `fastboard`, `playagainprobe`; `npc` placement (no hub NPC manager), `build` (no lobby build mode) and `private`/`joincode` (no queue filler or private codes) also report not ported. `setspawn` persists the main lobby spawn under `core.lobby-spawns.<maps.main-lobby-world>` and updates the live spawn.
  - BelowNameHealth raw scoreboard packets compile and pass headless the same way as sidebars, but live client rendering was not exercised (no client in selftest).
- **Bed Wars parity pass 2 (minestom branch)**:
  - API game events: `GameEvents` dispatches the shared `GameKillEvent`/`GameBedBreakEvent`/`GameStateChangeEvent` from `BedwarsGame`; `StatsListener` (api module `CoreApiModule`) applies kills/final kills/bed breaks/wins/coins/XP and diamond/emerald pickup XP to `Profiles` instead of direct writes in the game. `GameStateChangeEvent` fires null->WAITING, WAITING->STARTING, STARTING->PLAYING, PLAYING->ENDING and countdown cancel STARTING->WAITING.
  - Deflected fireball credit: fireballs carry a `bw_fireball_owner` UUID tag set at launch and reassigned on deflect; damage resolution (`BedwarsGame.creditedAttacker`, used by the damage listener and `recordDamageEvent`) credits the current owner/deflector (selftest: launch owner=thrower, deflect owner=deflector, credited=deflector).
  - Per-player ghost/spectator visibility: `BedwarsGame` applies a persistent per-player viewable rule (`Entity.updateViewableRule`/`updateViewerRule`) plus viewer reconciliation, hiding ghosts/spectators from living players while spectators see each other and restoring visibility on respawn (selftest: visible before, hidden as ghost, shown on respawn, hidden as spectator).
  - NPC look-at now sends per-viewer `EntityRotationPacket` + `EntityHeadLookPacket` for every player in the instance; `BedwarsGame.npcLookAngles` is selftested with two viewers at opposite sides (yaw 0 and -90) and the 10-block fallback.

- **Bed Wars parity pass 3 (minestom branch)**:
  - `/h2020 setspawn` now persists under `core.lobby-spawns.<hubKey>` (x/y/z rounded to 2 decimals, yaw rounded,
    pitch 0) in `lattice.config`, and `MinestomBootstrap` loads that saved spawn at boot instead of the hub/default
    floor-snap; selftest runs the command against an isolated config and reads it back (`setspawn persisted: true`).
  - Team chest: right-click opens the shared/ender chest even with a held stack (Bukkit vanilla chest open);
    left-click punch (`PlayerStartDiggingEvent`) deposits a held stack, opens on an empty hand and cancels digging;
    selftest covers right-click open with a held stack and the punch open/deposit.
  - Bot AI event bridge: `BotEvents` subscribes to shared `GameEvents` kill and state-change events and translates
    them into the AI's event copy; `AiGames` caches one adapter per running game so `GameBrain.game()` identity
    matches; selftest checks `bot ai event bridge: killDelta=1 sameGame=true` and bridged state events.
  - Menu/chest click parity: all Bed Wars menus (shop, upgrades/traps, legacy upgrade/trap, spectator teleporter)
    cancel clicks on the cancellable `InventoryPreClickEvent` before any window item move (post-click
    `InventoryClickEvent` cannot cancel), and enqueue the menu action for the next tick; the ender chest blocks
    putting the wooden sword/pickaxe/axe in ("The first-tier tool stays in your inventory."). Selftest verifies
    `enderBlocked=true menuCancelled=true`.
  - Spectators now use flying invisible adventure like Bukkit (`makeSpectator`) instead of GameMode.SPECTATOR, so
    the Teleporter compass / Play Again paper / Return to Lobby bed hotbar works; `checkVoid` uses the same path.
    Selftest checks `spectator mode: adventureFlying=true`.
  - End screen uses `PlayAgain.giveItem`/`PlayAgain.sendPrompt` (clickable `/playagain`) and records the actual
    `modeId` (falling back to 4-team 4v4v4v4 / 8-team solo) for `/playagain`; upgrade icons show the Bukkit glint
    when owned; dragon names use the team colour.
  - Remaining Minestom limits found in the final diff (not closable in this stack): dragons and Bedbug/Dream Defender mobs have
    steering/chase only, no vanilla attack/breath damage; fire/lava block spread/burn/ignite/decay events are not
    simulated; team chests use position-bound block-handler inventories (no Spigot chest tile-entity NBT); live client menu/chest and
    BelowNameHealth rendering remain unexercised headless.
- **Waiting lobby, per-game lobbies and break resync (minestom branch)**:
  - Bed Wars joins from `/play`, the Game Menu, the mode menu, the map selector or a Bed Wars lobby NPC now enter
    the map's waiting lobby (`waiting.lobby` / `WaitingBox`) with the waiting sidebar, join/quit broadcasts, minimum-player
    countdown, red-bed leave item back to the Bed Wars lobby, and start placement onto team spawns only when the
    countdown finishes or `forceStart` runs; queueing the same map/mode joins the existing waiting game.
  - The waiting state machine now mirrors Bukkit `BedwarsGame.waitingSecond`/`addPlayer`/`removePlayer`:
    join only while WAITING/COUNTDOWN and below the cap (idempotent duplicate join returns the existing slot, a
    PLAYING/full game refuses it); the countdown starts on the next 20-tick second tick at `minPlayers` (2 or half
    the mode cap), is 20 s normally and `min(countdown, full-countdown)` = 10 s when full, snaps a running countdown
    to `full-countdown` when the lobby fills, cancels below the minimum with the exact Bukkit chat line, red
    `Waiting for more players...` title (0/40/10) and NOTE_STICKS sound, and announces 20/15/10/5..1 with the same
    colours, subtitle countdown title (0/25/5) and note sound. `forceStart`/countdown finish sets PLAYING with
    `countdown=-1` and assigns teams at start (shuffle, only as many teams as needed, mode team size, RED/AQUA duel
    order), matching Bukkit `assignTeams`; waiting players have no team until then. The waiting lobby point uses
    Bukkit's block-centre (+0.5) rule; waiting respawns and the 10-tick void guard return to it. Join/quit lines use
    Bukkit's exact `"<rank><name> has joined (<n>/<cap>)!"` / `"<rank><name> has quit!"` text, the sidebar matches
    the shipped `bedwars-waiting` layout line for line (`Waiting...` / `Starting in Xs`, map, players/max, mode,
    `v1.6`), updates immediately on join/leave and every second, and the tab player-list header/footer is only set
    when the game starts (as in Bukkit). The leave bed sends to the Bed Wars family lobby instead of the main lobby,
    and bot queue filling now uses Bukkit's 2-tick period, per-game 20-60 s target, exponential gaps, 18% 2-4 bursts
    and instant duel opponent fill; `GameStart.byMode` joins the fullest existing waiting game of that mode first
    (`GameStart.findJoinable`).
  - Remaining waiting-lobby differences that cannot match 1:1 on Minestom: the in-game `BedwarsScoreboard` writes
    the waiting lines directly, so a custom `bedwars-waiting` override in `sidebar.yml` is not read (the shipped
    default is identical); waiting-state chat/sideboard broadcasts still skip fake-connection bots (Bukkit sent
    to every player object); waiting players can still click map chests/items because Minestom has no Bukkit
    `PlayerInteractEvent` blanket cancel (block place/break and team chest deposits are already denied); sounds use
    the modern key equivalents (`block.note_block.hat` for `NOTE_STICKS`).
  - Separate lobby instances were added for Bed Wars, SkyWars, Duels and Practice (real `swofty_lobby_bedwars`,
    `swofty_lobby_skywars` and `Duels Lobby 2021` captures, generated Practice hub), each with its own spawn, NPCs
    (main portals, Bed Wars/SkyWars/Duels mode NPCs, Practice NPC) and family-aware hotbar/menus. The Game Menu
    Bed Wars / SkyWars / Duels / Practice items teleport to the matching lobby instead of opening a submenu; hub
    NPCs do the same, family-lobby NPCs launch their mode, and the family Game Menu opens that family's mode list
    (with a Main Lobby return item).
  - Denied block breaks (Bed Wars waiting/out/own-bed/unplaced, SkyWars waiting/cage, and every lobby or
    non-game instance via the core listener) now cancel and send a `BlockChangePacket` with the server's block
    state at the broken position so the client's break prediction is reverted.
  - Selftest covers it: `[selftest] per-game lobbies: ...`, `[selftest] waiting lobby: ...`,
    `[selftest] block resync: ...`.

### Not yet (the next steps, in order)

1. **The 7 maps with no capture** — seven names exist in two families (Lighthouse, Mirage, Rooftop, Grave, Horizon,
   Frost, Agni Temple), but there is one world for each. Six of those worlds were filed under the wrong family: the
   Bed Wars points stand on their ground, so they are in `slime_worlds/bedwars` now. The Duels copies of Lighthouse,
   Mirage, Rooftop and Grave and the SkyWars copies of Frost, Horizon and Agni Temple have no world and are left out
   of the rotation; they need captures of their own.
2. **Signs on maps**: the loader keeps no block entities, so every sign is empty and skulls have no owner.
3. **Admin commands**: `npc`, `build` and the Bukkit map probes answer that they are not ported. Private games: `/private [players] [mode] [map]` and `/joincode <code>`.
4. **Delete the Bukkit modules** as each is replaced.

## How the port is being approached

The Bukkit server is 381 Java files, 312 of them touching `org.bukkit`. It is not a rewrite in one branch-step, so
the work is ordered so that each step is small, builds, and is verifiable:

1. **Boot a Minestom server** — done.
2. **Reuse the metadata** — `map.yml` is platform-neutral, shared unchanged — done.
3. **Move the pure rules across** — anything with no Bukkit types in it (generator timing, progression maths, shop
   pricing, mode definitions).
4. **World loading** — a map broken out of the slime store into chunks Minestom can hold (Anvil region files are the
   natural interchange), so an arena can actually be stood in.
5. **Players, worlds, game loop** — spawn/respawn, the Bed Wars / SkyWars / Duels game state machines, the shops.
6. **Remove the Bukkit modules** once their replacement is in.

**No Bukkit compatibility on this branch.** Bukkit is being removed in favour of Minestom, so there is no need to
keep the two platforms able to run the same code, no compatibility shims, and no dual-support abstractions. Code is
ported by replacing it, not by wrapping it. `main` stays the working Bukkit server until the branch is ready; on the
branch itself the Bukkit modules are tourism and can be deleted as each piece moves.

### Known big seams (where the Bukkit API maps to Minestom)

| Bukkit (1.8.9)                 | Minestom                                   | Notes                                        |
|--------------------------------|--------------------------------------------|----------------------------------------------|
| `JavaPlugin` + lifecycle       | `MinecraftServer.init()` / `start()`        | no plugin manager; a `main` + wiring         |
| `Listener` + `@EventHandler`   | `EventNode` / `GlobalEventHandler`          | `addListener(EventClass, consumer)`          |
| `Bukkit.getScheduler()`        | `Scheduler` (tick/task managers)            | tick-based, same idea                        |
| `World` / `Chunk`              | `Instance` / `InstanceContainer`            | an instance is a world                       |
| `Player`                       | `Player` (Minestom), Adventure `Component`  | messages are `Component`, not colour codes   |
| `ItemStack` (legacy ids+data)  | `ItemStack` (1.21 item ids, components)     | the biggest mechanical translation           |
| `Inventory` / `InventoryView`  | `AbstractInventory` / `Inventory`           | GUI code (`MapSelector`, shops) moves over   |
| `PlayerInteractEntityEvent`    | `PlayerEntityInteractEvent`                 | NPC right-click                              |
| Packet NPCs (`PacketNpc`)      | `Entity` with a `EntityMeta`/skin            | Minestom has first-class fake entities       |
| `v1_8_R3` NMS calls (no NoAI)  | direct API (entity `setNoGravity`, AI goals) | no reflection needed in Minestom             |

### Client version note (1.8)

The current server is 1.8.9. Minestom speaks a modern protocol (26.4.1, protocol 779). To let 1.8 clients keep
connecting, `modules/via` is our own 1.8-only compatibility layer (between 1.8 protocol 47 and Minestom's protocol
779), inspired by ViaVersion/ViaBackwards/ViaRewind's 1.8 code and GPL-3.0 mapping tables but with no Via* jars,
no ViaProxy jar, and no Netty/Guava/log4j copies embedded. Minestom stays on its native protocol; the module adapts
raw 1.8 clients onto it. Only protocol 47 is accepted.

### 1.8 compatibility layer (`modules/via`)

- **Architecture.** `ViaRuntime` is a plain socket listener on `via.bind-address` (default `0.0.0.0:25566`). Each
  accepted client gets a `LegacySession` with two virtual threads: one decodes protocol-47 frames and turns them
  into Minestom `ClientPacket` objects (`LegacyPlayC2S`), the other reads 779 frames from the backend, decodes them
  with Minestom's own packet registries (`ModernConnection`) and encodes 1.8 packets (`LegacyPlayS2C`). There is no
  external process, no ViaProxy jar extraction, no launcher agent (`ViaAgent` removed), and no changes to
  Minestom's protocol version.
- **Login/config/status flow.** 1.8 handshake (protocol 47) is rewritten to 779; status request/ping are relayed
  with the backend JSON (protocol 779 / 26.4.1) and pong intact. Login start computes the offline UUID and sends a
  779 login start; backend compression and Login Success are consumed on the modern side, the proxy sends
  Login Acknowledged, answers known-packs, completes the configuration phase (select known packs / finish
  configuration), and only then sends the 1.8 Set Compression + Login Success followed by the translated Join Game.
  Auth is configurable (`auth-method: NONE | ONLINE | MOJANG`, with `online-mode: true` equivalent to ONLINE and
  `account` accepted as an ONLINE alias). NONE keeps the offline UUID path. ONLINE/MOJANG run the genuine 1.8
  server-side encryption handshake at the protocol-47 edge (RSA-1024 key pair, 4-byte verify token, shared secret
  -> AES/CFB8 on both streams, Minecraft signed-hex SHA-1 server hash) and verify the client with Mojang
  `hasJoined` (override the session server with `-Dlattice.via.sessionServer=...` for tests), forwarding the
  authenticated UUID/name on the modern login start. Minestom's own online mode (Auth.Online) uses a modern
  X25519 exchange on its listener; Lattice keeps the Minestom backend offline and the via layer authenticates
  1.8 clients at its edge (a backend EncryptionRequest is rejected with a clear message).
- **Clientbound (779 -> 1.8) coverage.** Join game, respawn, spawn position, chunk data (modern paletted sections
  decoded through Minestom's palette serializer and flattened to 1.8 block ids/metadata + block/sky light + biome
  array), unload chunk, block changes, multi-block changes (expanded to block changes), block action, block break
  animation, world events, explosion (visual/zero player motion), world border init/size/lerp/center/warnings,
  time, difficulty, game state, chat / system chat / disguised chat / signed player chat / action bar, titles
  (title, subtitle, times, clear/reset), tab list header/footer, player info add/update/remove, teams, scoreboard
  objectives/scores/display, boss bars (invisible wither emulation per ViaRewind), open/close window, window items,
  set slot, cursor item, window property, keep-alive, health, experience, abilities, held item change, spawn
  entity/player/mob/object/xp orb/painting, destroy entities, entity teleport/relative moves (emitted as absolute
  1.8 teleports), entity look/head look, metadata (base flags/name/air, living health/arrows, player skin parts,
  item entity stacks), equipment, velocity, status, animation/swing/hit, collect item, attach entity, entity
  effects add/remove, sounds (modern -> 1.8 sound-name table), particles (modern -> 1.8 particle ids + replacement
  fallback), tab complete responses, resource pack push. Chunk-batch finished packets are acknowledged with a
  synthetic modern `ClientChunkBatchReceived` so Minestom keeps streaming chunks to 1.8 clients.
- **Serverbound (1.8 -> 779) coverage.** Keep-alive (echoing the original backend long id), chat and `/command`
  (including `/offhand` swap when enabled), interact/attack/interact-at, movement status/position/look/position+look
  (tracking yaw/pitch for Use Item), digging statuses, use item on block / use item (air or face 255), held item
  change, swing arm, entity actions (sneak through the input packet, leave bed, sprint start/stop, horse actions), close window,
  click window (modes 0..6 mapped to modern pickup/quick-move/swap/clone/throw/quick-craft/pickup-all; 1.8
  slot numbering matches modern raw window slots for window 0 and chest menus), creative inventory action,
  enchant/button click, player abilities, tab complete, client settings (locale/view distance/chat mode/skin
  parts), client status/respawn, plugin messages (`MC|Brand` -> `minecraft:brand`, generic `MC|...` namespaced),
  spectate/teleport-to-entity, resource pack status. A teleport is confirmed to the backend once the client answers
  it with that very place, so moves sent before it from the old place do not count.
- **Config and flags.** The `via:` config surface is unchanged: `enabled`, `bind-address`, `backend-address`,
  `auth-method`, `online-mode`, `compression-threshold`, `enable-via-*`, `via.rewind` options, and
  `via.viaversion`/`via.viabackwards` overrides. Since there is no Via* runtime, `enable-via-*`, `viaversion`
  and `viabackwards` are accepted for compatibility but have no effect. `--no-viaproxy` and
  `-Dlattice.via.enabled=false` still disable the listener. `auth-method` supports NONE (offline UUID),
  ONLINE and MOJANG (1.8 encryption + Mojang hasJoined; `online-mode: true` forces ONLINE, `account` aliases
  ONLINE); `-Dlattice.via.sessionServer` overrides the session endpoint for tests. `rewind` options implemented:
  `enable-offhand` /
  `offhand-command` (chat command maps to a hand swap), `replace-particles` (unknown modern particles fall back to
  smoke or are dropped). `replace-adventure` is not needed for 1.8 (1.8 supports Adventure mode). Book limits,
  levitation emulation, combat packet and cooldown-indicator titles are parsed but not enforced (gaps below).
- **Selftest.** The module's `selfTest` sends a raw protocol-47 status+pong request, then an offline login
  (`ViaSelfTest`), sends 1.8 client settings/brand, responds to Player Position And Look, validates and counts 1.8
  chunk packets, right-clicks the lobby compass (1.8 Use Item On special target) to open a menu, clicks slot 0
  (1.8 Click Window) and checks the lobby player. It then runs an online-auth selftest: RSA/AES key exchange,
  bad-token rejection, auth-mode parsing (NONE/ONLINE/MOJANG/account + online-mode) and a full encrypted login
  through an isolated auth-ONLINE listener pointed at a loopback `hasJoined` stub (checking the session hash and
  the authenticated UUID reaching the backend player). Verified output on the alternate ports:
  `[selftest] via: loaded=true bind=127.0.0.1:25569 backend=127.0.0.1:25581 error=none`,
  `[selftest] via status: ok=true ... validJson=true pong=true protocol=779 version=26.4.1 ...`,
  `[selftest] via login: ok=true player=ViaSelfTest inLobby=true sawJoin=true positions=1 chunks=9 menus=1 clicks=1 x=-52.50 y=95.00 z=0.50`,
  `[selftest] via auth: ok=true crypto=true handshake=true login=true uuidMatch=true sessionHash=true ...`.
- **Build/size/memory.** The fat jar is 47 MB after removing ViaProxy (down from 94 MB) and contains no
  ViaProxy/ViaVersion/ViaRewind/ViaBackwards classes. Nine module services are still merged. With the fat jar on
  `-Xmx512m`, combined Lattice + 1.8 layer RSS peaked ~625 MB during the Bed Wars Lighthouse selftest (one
  process, no second ViaProxy JVM).
- **Known gaps (not covered yet).**
  - Live light updates (`UpdateLightPacket` is ignored; chunk-load light is embedded in initial chunk data).
  - World border particles / 1.7 border emulation, book page limits, levitation velocity emulation, combat
    packet translation, cooldown-indicator TITLE/BOSS_BAR rendering (SetCooldown only logs/handles ACTION_BAR
    trivially; Lattice/Polyp does not currently emit modern cooldown packets).
  - Explosion knockback fields are sent as zero (block changes/sounds still arrive separately), sign and command
    block texts are not translated (skulls and banners are), no map data, no advancements/recipes/book UI, no server
    transfer/resource-pack prompts beyond push URL/hash, no 1.8 offhand rendering (hand swap only), and blocks above
    y=255 or below y=0 are dropped.
  - A block display is an invisible armor stand with the block on its head; other displays except text are not shown.
- **Checking against 1.8.** A test client written next to the server shares its mistakes. `-Dlattice.play=<parts>` plays
  whole games through this layer, and with `-Dlattice.play.dump=<directory>` it writes down every packet each client
  got (four bytes length, then the packet), so that a decoder that was not written here can read them.

### Reference

[Swofty-Developments/HypixelRecreation](https://github.com/Swofty-Developments/HypixelRecreation) is a useful
**read-only** reference for how the Hypixel features are modelled. Use its code as inspiration; do **not** try to
run it — it is extremely heavy.

## PvP library

`io.github.term4:polyp:0.3.0` (Swofty's vendored HypixelRecreation pvp) is the combat dependency. The wiring mirrors
HypixelRecreation's `TypeBedWarsGameLoader.initializePolyp()`: the `HYPIXEL_BEDWARS` preset with `Compat18` and
`Fixes18`, TNT with `igniteOnPlace(false)`, and the attack/damage/knockback/projectile/attribute/consumable/blocking/
hunger/fixes systems plus VRI (tntIgnite) and `ExplosionSystem` installed from the profile-resolved explosion config.
Fireballs are Polyp's BedWars fireball projectile; TNT blocks are placed normally and primed by the placement handler
(50-tick Hypixel fuse), with flint and steel / fire charge ignition from VRI. Fall damage is Polyp's `minecraft:fall`
producer for game instances; the lobby instance disables it (the hub void guard owns lobby falls), and Lattice game
ghosts are cancelled on Polyp's `DamageEvent`. Polyp 0.3.0 targets Minestom 26_3-SNAPSHOT; against 26.4.1 the
player-provider path is left off (`ConnectionManager.getOnlinePlayers` return type changed), world sounds are off
(`Block.blockSoundType` removed), and compatibility shadows cover `VanillaBlocking`/`CompatState` (`BlocksAttacks`
constructor), `BlockContact` (`Block.blocksMotion` -> `solid`), `ExplosionSystem` (`ExplosionPacket` knockback
argument) and `PrimedTnt` (`EntityPositionSyncPacket`). Explosion block breaking uses the Hypixel profile config with
the vanilla-1.8 ray policy narrowed to Bed Wars' rule hook: only player-placed, non-bed, non-blast-proof blocks, no
item drops (`ExplosionEvent` also filters and clears the placed-block tracking). Lattice's old hand-rolled
`ExplosionKnockback`/TNT scheduler is removed. HR's `MechanicsWorld.TAG`/`BedWarsMechanicsWorld` wrapper only records
Polyp particles/sounds into the replay manager, which Lattice's replay does not hook, so the default world wrapper is
kept.

## Ported to Minestom so far (branch `minestom`)

Boot, map catalogue and `map.yml` reuse, slime world loading, arenas, generator speeds and team forges, the Bed
Wars loop (beds, elimination, respawn, shop with categories, team upgrades and their effects, traps and their
triggers, gadgets: TNT, fireball launch/deflect/impact, bridge egg, sponge, pop-up tower, Bedbug, Dream
Defender), SkyWars (loot, kits, cages, refills, sidebars, win), Duels (modes, kits, Boxing hits, Sumo, border,
round timer), the hub NPC mode menu, sidebars, PvP damage and knockback, fall damage, block placing, buckets,
consumables (potions, golden apple, milk), team chest, tool tiers, leave command, and the nine practice drills
(arenas, kits and their scoring loops: bridging, fireball jump, bow arena, fireball deflect, block in, bed
defence levels + clock, block clutch, game sense quiz).

## Bot AI port

The Bukkit bot AI under `modules/bots/src/main/java/net/h2020/bots/ai` is ported to `net.h2020.minestom.ai` (131 files):
BotAI, BotContext, Persona, FightStats, perception, world view, inventory/items, motor/bridging, navigation,
combat, chat, the per-game brains (Lobby, Game, Bedwars, Skywars, Arena, Adversarial, BlockIn, Bridge, Clutch,
Defence, Emergency, IdleBehavior), the Bed Wars task classes and the ML policy stack. BotAI installs on boot, its
tick scheduler runs through the compat scheduler, and `/lattice bot spawn` now gives a bot LobbyBrain.

Adapters added for this port:

- `net.h2020.minestom.ai.compat` holds the 1.8-shaped types the AI was written against (Location, Vector,
  Material, ItemStack, PlayerInventory, Block, Chest, World, Player/Entity, enchantments, potions, events,
  YAML config, plugin handle and tick scheduler), each backed by Minestom instances, players and inventories.
  It is an adapter layer for the AI code, not a Bukkit implementation and not loadable on Bukkit.
- `net.h2020.minestom.ai.api` mirrors the small API surface the AI uses (bot profile/skill, controller,
  CombatStats, Replay, game views, generator/placed registries, team colours).
- `net.h2020.minestom.ai.MinestomController` implements BotController on the real Minestom Player: per-tick
  teleport movement with ground/solid checks, smooth yaw/pitch aim, block raycast and placement, melee damage and
  knockback, hotbar switching, chat and commands. It replaces the packet-level virtual client.
- `AiGames` (in `net.h2020.minestom.AiGames`) adapts BedwarsGame, SkywarsGame, DuelsGame and PracticeGame to the AI's
  Game/BedwarsView/SkywarsView interfaces and registers the GameManager service, so BotAI.reconcile assigns
  BedwarsBrain, SkywarsBrain or ArenaBrain in a running game.
- `BotEvents` bridges Minestom block place/break, entity attack/damage, chat, hand swing, respawn, disconnect and
  first spawn into the ported AIListener.

Stubs and limits:

- Movement is a teleport step, not client physics: no collision boxes beyond full/solid block checks, no sprint
  multipliers beyond a fixed speed, basic jump/gravity only.
- Containers: `openContainer` opens a persistent compat view backed by the real inventory (team chest,
  ChestHandler/generic chests, ShopMenu page) and `clickWindow` writes shift-click, hotbar swap, pick/place
  and shop purchase back to it; the selftest covers chest in/out and a shop WOOL buy.
- WorldView drops the 1.8 NMS section cache and exact collision-box reader; block classification uses the material
  table and compat blocks. Block data returns 0 except the slab top bit.
- BedwarsView.isPlaced returns true, so placement protection is not enforced; SkywarsView.chestLooted returns false;
  the shared API game events emitted by BedWars on `GameEvents` are bridged into the bots module's AI event copy
  (kill and state-change listeners, with stable per-game adapters so `GameBrain.game()` matches event games).
- AIListener handlers all receive bridged Minestom events now: pickup, inventory open, fishing (`FishingBridge`
  casts a FISHING_BOBBER projectile, reports CAUGHT_ENTITY on a living hit with the 1.8 rod pull and IN_GROUND on
  a block hit, and reels/expires hooks), projectile launch, explosion, item consume, bow shoot, changed world and
  teleport; selftest checks all bridges (`batch3 ai bridges`, `batch3 fishing bridge`).
- Compat ItemStack enchantments are read as level lookups but not written back to Minestom items; potions decode
  from a small 1.8 durability table. The compat material bridge maps modern item names (`wooden_sword`,
  `golden_pickaxe`, `ladder`, ...) to the 1.8 names; unknown items become AIR rather than STONE, because a STONE
  fallback made kit tools/compass read as build blocks and bots placed stone with them. Bot block placement and
  stack decrement work on the raw held Minestom stack (so team wool keeps its colour instead of turning white),
  and `Inv.equip` ranks matching blocks by `Items.bridgePreference` (wool over clay/end stone/stone).
- The ML models install and persist under `build/bot-ai`, but training/adaptation paths remain the ported Bukkit
  logic running against the adapters.
- Verified headless with `:core:runServer -PlatticePort=25581 -PlatticeSelftest=bedwars/Lighthouse
  -PlatticeSelftestTicks=10`; selftest passes, including the wander brain and roster checks.

## Configuration surface (ported from `main`)

`modules/core/src/main/java/net/h2020/minestom/LatticeConfig.java` loads the Spigot YAML files and copies bundled
defaults from `modules/core/src/main/resources/net/h2020/minestom/defaults/` into `run/plugins/Lattice` on first
run (existing files are never overwritten). `/h2020 reload` and `/lattice reload` re-read all five files and run
the reload listeners; modules register listeners to re-apply settings live.

- `config.yml`: `maps.disabled-tags` filters the map catalogue live; `maps.*-lobby-world` drives the hub loads.
  `core.date`, `default-rank`, `default-plus-color`, `default-level` (first real profile), `tab.header/footer`
  (lobby tab list and Bed Wars tab footer), `lobby-number`/`lobby-count` (profile default and lobby selector),
  `lobby-bots` (LobbyBots target, 0 = none, the default), `fake-player-counts` (drifting Hypixel-sized counts), `background-games` /
  `background-types`, `bot-fill.*` (enabled, seconds, speed, cheater percent/types; bots fill
  every waiting game a real player is in, see `BotSeats`; an `amount` line of an earlier version is ignored), `bot-churn.*` (what a bot does when its
  game is over), `npc-skins`, `npc-positions`, `op-local-players`
  (loopback joins are op'd), `simulated-ping`.
  `bots.*` (average skill, perceived latency, combat/fireball/bed-raid/diagonal switches) drives `BotSettings`.
  `bedwars.*` drives `BedwarsSettings` (min players, countdown, full countdown, respawn, end, timeline, island
  radius). `skywars.min-players` (scalar or per-mode map) drives `SkywarsGame` start threshold. `watchdog:` is
  parsed as a raw map; the port has no watchdog module. `via.*` drives the via module (its own 1.8 translation, no Via* jars,
  on 25566; see the Via 1.8 module section).
- `network.yml`: `brand.name`, `tab-header`, `tab-footer`, `motd` (server-list ping description),
  `fake-player-counts`, `lobby-number` override the core values; `families.*` feeds the shared API `Families`
  loader, and `families.*.rules` feeds `GameRules`.
- `messages.yml`: loaded from the plugin data folder and used by the ported message paths (`PlayAgain`, replay),
  reloaded with `/h2020 reload`.
- `sidebar.yml`: custom boards override the legacy layouts for the main lobby, Bed Wars waiting/playing and
  SkyWars waiting/playing (line `when` flags, `%teams%`, placeholder substitution, title). The bundled defaults
  leave the existing hard-coded layouts untouched until an operator edits a board.
- `menus.yml`: custom per-mode `name`, `subtitle`, `description`/`lore` and `order` apply to the hub mode menu
  and the API mode presentation; default entries leave code presentation intact. `menus:` changes any menu by id
  (title, filler, and per item icon, name, lore, amount, slot, hidden or added with a command) and `hotbar:` the
  lobby items. `MenuStyle` applies both where a menu opens and hands clicks on moved items to the code that owns
  them. `shops/bedwars.yml` takes `name`, `description`, `icon` and `category` per item. `MenuStyleTest` checks it.
- Selftest: the `config overrides` / `config restore` checks write a temporary data folder, reload, assert every
  section and its applied subsystem (profiles, sidebar, messages, menus, families, maps, bots, bedwars, ping,
  lobby selector, tab packet, reload commands) and restore the operator files.

## Map editor and map-admin commands (ported from `main`)

The Spigot branch's in-game map editor (`MapEditService` / `MapEditor`) and the map-admin subcommands are ported
to core and exposed on `/lattice` (and forwarded from `/h2020` in the api module). Files stay schema-compatible with
`main`: points are stored under `points.<key>` as `{x, y, z, yaw}` with yaw rounded to 15 degrees, two-point keys
(beds, base boxes) are lists, bounds are `bounds.min`/`bounds.max`, and `maptag` rewrites only the `tags:` line
(including replacing a block-list form dumped by YAML). `MapCatalog` reads both flat dotted keys and nested point
sections/string points, reloads live after writes, and resolves map folders for admin lookups ignoring disabled tags.

- `/lattice edit <map> [leave|selftest]` (also `/lattice edit`, `wizard`, `opentest`, `picktest`, `/h2020 edit`):
  opens a private copy of the map (`Arena` loader/synthetic fallback) in creative flight with the setup book, wand,
  Save-and-leave paper and exit compass; `leave` returns to the main lobby in survival. Arena menus cover overview,
  teams, a team's spawn/bed/generator/shop/upgrades/bounds, diamond/emerald generators (add/arm/delete), waiting
  lobby/spectator/mid/build-limit, bounds, Duels pads, SkyWars islands and lobby spawn/NPC pads, with arm/shift-set,
  two-block pair pick, bed block facing/head handling, fast-setup/arena wizard, typed build-height chat step and
  the headless `selftest` menu/action check.
- `/lattice edit main` (or any `*lobby*` name) opens the hub editor on the live lobby: `spawn` goes through
  `Lobby.persistSpawn(family, Pos)` (`core.lobby-spawns.<hubKey>`), and `npc.<id>` goes through the hub NPC manager
  (`LobbyNpcs.move`) which teleports the live NPC and persists `core.npc-positions.<id>.worlds.<hubKey>`.
- `/lattice setlobby <spawn|npc> [npc-id]`: same hub spawn/NPC writes from the caller's standing position.
- `/lattice setpoi <map> <key> [head]`: uses the player's feet position and head yaw (or console x y z) and writes
  through `MapEditor.setPoint`, then reloads the catalogue.
- `/lattice teamshift <map> swap <a> <b> | rotate <1-7> | offset <colour> <dx> <dy> <dz>`: moves all six team point
  sets per team (spawn, bed, generator, shop, upgrades, base) with yaw preserved and refuses while the editor for
  that map is open.
- `/lattice maptag <map> <tag,tag|->`, `/lattice tags` (counts and DISABLED state from `maps.disabled-tags`),
  `/lattice maplist <mode-id>` (selector view plus excluded lobbies), `/lattice modes`.
- `/lattice gens` and `/lattice teamchest` call the Bed Wars module's `BedwarsTools`; `/lattice fill <mode> [n]`
  goes through the bots module's fill hook; `/lattice spar [off]` toggles the demo flags in both api and bots
  modules; `/lattice arena [join|bot|fill|status|probe|die|reset]` is a Minestom `PvpArena` (flat pad, diamond kit,
  Resistance/Saturation kept up, idle bots moved in, `/h2020 arena` too).
- Permissions: all new map-admin subcommands require `ManagementCommands.isOperator` (console, vanilla op level 2+,
  op list or ADMIN rank), matching `/h2020`.

Verified by the headless selftest (map `bedwars/Lighthouse` in the isolated run):
`map editor open/leave`, `map editor schema` (point/scalar/bounds/pair/bed/generator remove/tags + MapCatalog
round-trip), `map editor menu` (arena and hub pages, zero dead items/orphan actions), `map admin teamshift`
(swap/rotate/offset on a temp copy), and `map admin commands` (setpoi from a standing player with yaw 90,
setlobby spawn/npc against a temp config, arena/spar/gens/teamchest/fill/maplist/tags/modes plus `/h2020`
forwarding). The map.yml backup is restored and the catalogue reloaded after tests.

Gaps/limits:
- `/lattice import` (`/h2020 mapimport`) brings in one world. `AnvilWorld` reads the region files (ids up to 1.12,
  palettes after), `ModernBlocks` turns newer states into 1.8 ids, `MapImporter` is the Bukkit importer's derivation,
  `SlimeWriter` writes the `.swofty` file; signs' text, chest contents and entities are not taken over, and chunks
  compressed with LZ4 are refused. `MapImportTest` writes a shipped map as a 1.8, a 1.13 and a 1.18 world and imports
  each. `-Dlattice.mapaudit=<regex>` compares map.yml files with their worlds.
  Reference for the derivation are the generator, team and spawn points of Arcade, Gelato, Nebuc and Slumber, which the
  importer is measured against: the spawn is halfway between the chests and the forge (which `map.yml` follows on 137 more maps
  whose bases are laid out the same way), and the shopkeepers stand in the booths the
  blocks mark (three slabs under three barriers), the item shop on the right looking at the forge. The keepers of 39 more
  maps were moved into their booths. Spawns of the other maps still are the old importer's, next to the chests.
  A forge is a square of nine to sixteen bottom slabs in the floor that every team has at the same distance from its bed
  (`MapImporter.forges`); 58 maps had theirs 2 to 15 blocks beside it and have their bases from it now. The shared
  generators are the ore pads that lie evenly around the middle with ground around them; 73 maps had none, too many or
  some inside blocks. `-Dlattice.mapcheck="BEDWARS/.*"` checks ground under everybody, whole beds, open ways from the
  spawn to bed, forge and shops, shared generators and equal distances for all teams: 215 of 226 maps pass. The rest:
  no diamond generator on Crypt, Fort Doon, Ironclad, Lucky Rush, Scorched Sands and Varyth, no emerald generator on
  Crogorm, Fruitbrawl, Mirage and Silver Birch (none of their ore blocks looks like a pad), One Block has neither and
  spawns over the void. Tuzi and Solace pass, but their forges are not in a square of slabs.
  A map whose team spawns all lack a direction has its players look at the middle (`BedwarsGame.facing`). `mapimportdir`, `slimeimport` and
  `convert` stay unported and say so.
- Editor floating point labels (marker holograms) are not spawned; the menu's Holograms toggle and flag exist but
  the world has no marker stands. Blocks placed in the editor copy are not saved (same as `main`), and the copy is
  loaded with the port's existing slime/arena loader rather than Bukkit world folders.
- `holotest` and the Bukkit-only probes (`islandcolors`, `waitingbox`, `blockat`, `slimeprobe`, `npcprobe`,
  `menuprobe`, `settingsprobe`, `fastboard`, `playagainprobe`, `forgespeedprobe`) remain unported; `/h2020 npc`
  still reports not ported (use `/lattice setlobby npc` or the hub editor instead).

## Batch 2 gameplay parity (SkyWars, Duels, Practice, Bed Wars)

- **SkyWars** (`SkywarsGame` / `SkywarsModule` / `DeathCause` / `SkywarsEventGame`): team modes
  `teams_normal` / `teams_insane` (2-player teams, partial-team-then-random-island `pickTeam`, 2x2 team cages,
  member spawn slots, team colour nametags, `sameTeam` friendly fire, team-aware `maxPlayers`); cage UX with
  Kit Selector bow / Leave bed, join/quit count broadcasts, 20/15/10/5 countdown broadcasts + titles + sounds,
  "Cages opened! FIGHT!" banner/title/sound and 5 s fall protection; cause-specific deaths (melee/bow/projectile/
  void/fall/fire/explosion/dragon/disconnect), no void drops, item drops, kill coins/souls/sounds, YOU DIED
  title, per-tick void elimination/spectator reset; full end flow (summary block with winner + top 3 killers,
  LastGame/PlayMode record, Play Again paper + clickable prompt, VICTORY/GAME OVER titles, sounds, winner
  fireworks during the end countdown); adventure-flying-invisible spectator path with hotbar and viewable-rule
  hiding from alive players; listener rule set (pre-game/ending/spectator damage and food cancel, friendly fire,
  spawn fall protection, non-alive drop/pickup/inventory cancel, cage block break, block/entity interaction
  cancel, spectator chat); `GameStateChangeEvent` and `GameKillEvent` dispatch so BotEvents sees SkyWars
  kills/states; shared waiting-game join for queue mode.
- **Duels** (`DuelsGame` / `DuelsModule` / `DuelsEventGame`): `/duel <mode>` joins the fullest fitting waiting
  duel of that mode through shared matchmaking (`joinWaitingGame`, also the launcher's `joinWaiting`);
  3 s countdown with titles/sounds, round start FIGHT! title/sound, end summary block (winner + hits), VICTORY/
  DEFEAT titles, sounds, Play Again paper + prompt + shared LastGame/cooldown, `GameStateChangeEvent` and
  `GameKillEvent`; Boxing per-hit action bars to both players + click sound; NoDebuff border warning message,
  wither sound, shrinking world border and explicit damage/knockback outside the radius.
- **Practice** (`PracticeModule` / `PracticeGame` / `RunLog` / `PracticeEventGame`): `/practice <drill>
  bots <n> [technique]` spawns bots with per-drill brains through the shared `BotService` (BridgeBrain with
  shift default and bridge limited to 1 bot, DefenceBrain with current template cells,
  BlockInBrain with default hole, ClutchBrain, ranged ArenaBrain for bow, null/standing for fireball/gamesense/
  fireballjump), spectator follow-bot mode for bridging, practice sidebar board (already rendered), Bed Defence
  template editor (`edit|save|cancel|list|use|delete`), RunLog JSONL records for BedDefence and Block-In runs
  (`bed-defence-runs.jsonl`, drill + kind fields), damage/death reset via Minestom EntityDamage/PlayerDeath
  events, drill select menu subtitles/descriptions/icons in ModeMenu.
- **Bed Wars** (`ShopConfig` / `ShopItem` / `ShopMenu` / `BedwarsGame` / `BedwarsModule`): editable
  `shops/bedwars.yml` exported from the code catalogue on enable and reloaded by `/h2020 reload` / `/lattice
  reload` with per-item price/currency/enabled overrides applied to icons, purchases and category listings;
  bundled `shops/quick-buy-presets.yml` (rusher/defensive/clutch) seeded on first use and read by SettingsMenu
  import; shared Play Again flow (LastGame record, cooldown requeue, end-screen paper/prompt) across Bed Wars,
  SkyWars, Duels and Practice via `PlayAgainFlow` and core `/playagain` hook; waiting-lobby parity: waiting
  broadcasts include fake-connection bots, blanket interact/use/inventory/digging cancel for waiting players,
  `bedwars-waiting` sidebar override read, private-game code + player cap (`makePrivate`, `/joincode`).
- **Selftest**: `BatchTwoSelfTest` covers every area above (skywars teams/friendly-fire/cage/end/events,
  duels flow/boxing/border/matchmaking, practice menu meta/bots/follow/damage reset/runlog, bedwars shop
  override/presets/private cap/PlayAgain). All batch-1 lines remain green.
- **Bot bridging** (`Bridger`, one class for all five techniques): the view is set before the first step and stays until
  the last block; speed comes from when the bot crouches and clicks, not from moving the aim. A technique that needs a
  moving view would override it there. Diagonals go corner to corner: only back held, 45 degrees off, two blocks per
  step. `-Dlattice.bridges=<runs>` measures all techniques, `.log=true` prints every tick.
- **Bot footing** (`Footing`): checked before each step, jump and landing, so a bot no longer walks off its own drop or
  jump; `-Dlattice.botgame=<map>` with `.falls=true` groups the falls of a bot game by what the bot was doing. A bot left on an island without blocks buys or collects
  some, or drops to its respawn, instead of asking for a route that needs them.
- **Bots that are cut off**: a search that looked at every cell in reach and found no way is remembered (`Navigator`), so goals
  beyond that floor are refused without another search for ten seconds. On the last life, or with diamonds or emeralds in the
  bag, the bot digs up loose ends of placed wool and planks and builds on with them (`SalvageTask`); with nothing to dig it keeps
  moving where it is (`HoldOutTask`).
- **Broken blocks drop** in Bed Wars, as with `doTileDrops` before the port: a placed block broken by hand drops itself, stone
  kinds only to a pickaxe, obsidian to a diamond one, glass never.
- **Player profiles**: `TabFilter` shows only players of the own world, and gives the profiles back at the moment somebody
  enters one, because a client draws no player it has no profile of.
- **SkyWars cages**: the captured worlds still hold the cages of the round they were taken from. `MapImporter.cages` finds
  them, and the islands, their chests and the middle follow from them; every map has 4, 12 or 20, nearly all 9 blocks over
  the ground. `Cage.removeOwn` takes that glass out of the world when a game is made. A world without cages falls back
  to the pieces of land with chests. `-Dlattice.mapcheck="SKYWARS/.*"` drops two players out of every cage of every
  map and walks them to a chest.
- **Everything that flies is thrown once, by Polyp**: snowballs, eggs, pearls, arrows, fireballs, splash potions and the rod's hook.
  Lattice only throws the Bed Wars bridge egg and bedbug itself (that game's profile leaves out Polyp's egg and snowball) and the
  practice fireballs. Before, both threw: a pearl, a fireball or a hook came out twice, and a bridge egg with a plain egg.
  Minestom's `setVelocity` counts blocks per second, so Lattice's own throws (written in blocks per tick) are multiplied by 20.
  `ProjectileEntity` and `FishingBobberEntity` are compatibility shadows: a landed snowball asked for the missing
  `Particle.ITEM_SNOWBALL`, threw on every tick and never vanished. `ProjectileLimits` takes away what falls out of the world, stops at
  the edge of the loaded chunks or flies for more than 15 seconds; arrows lie for a minute.
  Check: `-Dlattice.projectiletest=true -Dlattice.manualticks=true`.
- **Remaining gaps (documented platform/scope limits)**: `mapimportdir`, `slimeimport` and `convert`; no `PlayerBucketFillEvent` (bucket filling stays a gap);
  mob AI/pathfinding for Bedbug/Dream Defender remains chase-step only; no direct TNT/fireball explosion damage
  beyond Polyp knockback/block breaking; no fire/lava spread/burn/decay simulation; team chests use
  position-bound block-handler inventories (no chest tile-entity NBT); no live-client render verification; SkyWars potion amplifiers, 7 cross-family duplicate maps
  without slime capture remain as previously documented; `bots-ai.*`
  config keys remain ignored by the compat plugin config; bot cheat profiles are cosmetic.

## Batch 3 bot parity and remaining gameplay gaps

- **Bot motion tracker / knockback**: bots move with `refreshPosition` + a real `PlayerMoveEvent` carrying the
  controller's ground flag (and mirror `onGround` on `BotPlayer`) instead of `Entity.teleport`, so Polyp's
  MotionTracker no longer discards its `MOVE_PREV`/`VERT_SIM` tags every tick. The server now sees the bot's
  pre-hit velocity: vertical knockback applied is 0.360750 b/t for grounded, jump-held and airborne victims
  (peak 0.964552, 13 ticks airborne) and 0.430750 b/t for a sprint hit, matching the 1.8 arcs; the vertical
  knockback selftests are green. Swing packets are built directly and sent to every player in the instance
  (the raw selftest viewer was outside the tracker viewer bit set).
- **Bot event bridges** (`BotEvents`): added Minestom -> AIListener bridges for pickup (`PickupItemEvent` ->
  `PlayerPickupItemEvent`, gem pickups feed PlayerStats/BedwarsBrain), inventory open (`InventoryOpenEvent` for
  Shop/Upgrades menus -> `ShopWatch`), projectile launch (`EntitySpawnEvent` ENDER_PEARL -> `EnderPearl`
  `ProjectileLaunchEvent`), explosion (Polyp `ExplosionEvent` -> `EntityExplodeEvent`), item consume
  (`PlayerFinishItemUseEvent` and bot fast `PlayerUseItemEvent` -> `PlayerItemConsumeEvent`), bow shoot
  (`EntityShootEvent` -> `EntityShootBowEvent`), teleport (`EntityTeleportEvent` -> `PlayerTeleportEvent`) and
  world change (`AddEntityToInstanceEvent` -> `PlayerChangedWorldEvent`). `BotEvents.bridgeCount(key)` exposes
  counters; selftest checks all eight fire (`batch3 ai bridges: true`). SkyWars/Duels `GameKillEvent` /
  `GameStateChangeEvent` bridge remains covered by the existing bot event bridge line.
- **Bot parity details**: `WorldView.boxShape`/`entryTop` now read Minestom collision boxes (stair
  entered from the low side is 0.5, high side 1.0; selftest `batch3 worldview stairs`). `bots-ai.*`
  `path-budget-micros`/`raycasts-per-tick` are re-applied on `LatticeConfig.reload` (`BotAI.reloadConfig`, with
  getters on PathService/Raycast); `bots.fetchSkins`/`skinSources` are re-read by `BotSkins.reloadConfig` and
  exposed via `sources()`/`fetchEnabled()`. Bot subcommands now have behaviour checks beyond acceptance: pvp
  mode/debug, zest toggle/burstBefore, neo probe output, navtrace/navfix/navdebug state, fps frame rate, menu/
  pl/shop test outputs, ml placeoutcome/probe/checkpoint save-load-delete (`batch3 bot subcommands: true`).
  Diagonal stance defaults off and `BotSettings.apply` drives `BridgeTuning.diagonalStance`
  (`batch3 bot settings`). Bot churn: end-state roll (requeue/lobby/leave) and the final-kill elimination
  listener (gated by `leave-after-elimination`) share `churnAction`/`churnExecute`; selftest verifies the
  configured thresholds, a lobby send into the BedWars family lobby and a roster removal
  (`batch3 bots config/churn: true`). Ender pearl (Polyp launches it and teleports the thrower),
  flint & steel (fire block), lava/water bucket placement and the empty-bucket fill workaround are
  handled in core/controller; selftest `batch3 item use: true` covers fill, flint, lava bucket and pearl.
- **Bed Wars gameplay**: explosion direct damage is verified through Polyp's DamageSystem and the Bedwars
  damage listener caps (`batch3 explosion damage: hp=20.0->18.0`). Bedbug/Dream Defender now have own tick AI:
  steering with obstacle avoidance/step up/down and melee attacks (silverfish 1.0, iron golem 4.0, owner
  attribution via `bw_owner`); Ender Dragons also apply a contact bite (2.5). Selftest path-around-wall and
  attack damage (`batch3 mob AI`). Fire/lava/water simulation runs once a second in BedwarsGame: placed fire
  spreads to adjacent flammable blocks and decays, water douses adjacent fire, lava flows down/sideways up to
  3 cells, ignites flammables and burns nearby players (`batch3 element sim`). SkyWars potions keep their 1.8
  amplifier/duration via `SkywarsPotions` custom effects (Speed II amp 1 1800t, etc.), kits and loot both use
  it (`batch3 skywars potions`). Waiting-lobby start reset (inventory/effects/flight/food/kit and leave bed)
  and team-chest interact/punch inventory behaviour remain covered by the existing selftested paths.
- **Selftest fixes**: waiting-lobby `joinMsg` was a stale fixture (the first join carried the default MVP+
  rank colour §b while the fixture expected §7) and now pins the fixture rank to NONE; `block resync bedwars`
  was a fixture routing bug (the raw test player's first spawn was sent to the lobby by the core spawn
  listener, so it was not in the arena instance and the game listener never saw it) and now marks the fixture
  as a bot connection; rejoin was a real regression (a pending `/rejoin` slot let `checkWin` end the game
  while the disconnected team was kept alive) and now skips end-of-game while a rejoin slot is open; the swing
  broadcast test's raw viewer was routed to the lobby, and is now tracked/kept in the arena.
- **Remaining limits**: bot cheat profiles remain cosmetic (no CheatEngine semantics; `cheat-types`/
  `cheater-percent` only label/select bots) - explicitly out of scope for this batch; bots still use the
  teleport-step controller rather than a packet-level 1.8 client (now reported via move events); fishing rods
  are Polyp's, without loot, and some
  WorldView 1.8 section/collision cache shortcuts remain (collision boxes now used for realism); fire/lava
  simulation is a lightweight per-second model (no full vanilla block-update ticks, lava capped at 3 cells/80
  blocks; poured water flows through `Liquids`); team chests are real position-bound block-handler inventories
  (open/deposit tested headless, no Spigot chest tile-entity NBT); live-client rendering and the 7 duplicate
  maps / remaining Via 1.8 layer gaps remain as documented above.

## Batch 4: 1.8 auth, real team chests and fishing bridge

- **1.8 online-mode auth (`modules/via`)**: `LegacyAuth` implements the protocol-47 encryption handshake
  (RSA-1024 key pair, 4-byte verify token, PKCS#1 secret/token decryption, AES/CFB8 ciphers for both streams,
  Minecraft signed-hex SHA-1 server hash) and Mojang `hasJoined` session verification with UUID/name/texture
  properties. `LegacySession` holds the backend login until auth succeeds, then forwards the authenticated
  UUID/name on the Minestom login start (offline mode still trusts the `profileId`, so no Minestom change is
  needed; the backend stays offline because Minestom's own online mode is a modern X25519 listener handshake).
  `auth-method` accepts NONE/ONLINE/MOJANG (plus account alias and `online-mode: true` -> ONLINE); NONE keeps the
  previous offline path. Selftest: `[selftest] via auth: ok=true crypto=true handshake=true login=true
  uuidMatch=true sessionHash=true (secret=true hash=true aes=true badToken=true modes=true; ...)`.
- **Bed Wars team chests**: `BedwarsChestHandler` (a Minestom `BlockHandler`) binds a real inventory to every
  chest/trapped-chest block position in the arena and to chest blocks players place during the game.
  `BedwarsGame.chestInventory` is the position-keyed lookup, `chestOwnerAt` mirrors Spigot's registered team
  chest then island-base ownership, `BedwarsModule` opens that position inventory for right-click/punch deposits,
  and breaking a placed chest removes/drops its contents. `teamChest(team)` resolves to the island chest block's
  inventory (fallback shared inventory only when a map has no chest block); bot `ContainerLookup` uses the same
  position-bound inventories and per-player ender chests. No chest tile-entity NBT is sent (documented via gap).
- **Bot AI fishing bridge**: `FishingBridge` follows the hook Polyp casts: a living-entity collision dispatches the compat
  `PlayerFishEvent.State.CAUGHT_ENTITY` (the event `AIListener.onFish` listens for),
  a block collision reports `IN_GROUND`, a second use reels in, and abandoned hooks expire. Selftest:
  `[selftest] batch3 fishing bridge: true (bobber=true caught=1 bobberGone=true hookCleared=true ground=1
  reeled=true)`.
- **Dropped from this batch on request**: the remaining Via 1.8 packet gaps (UpdateLight, block-entity NBT,
  maps/advancements/recipes/books, passengers, explosion fields, attributes, offhand rendering, extra-data
  particles, world border, levitation, combat packet, cooldown indicator, view distance/inventory slot/resource
  pack/transfer, chunk sections above 255) stay documented as known gaps above.

## Still on `main` (Bukkit)

Player-skin NPCs (packet-level; Minestom NPCs are player-skin entities on fake connections), the practice
fidelity bits (bed-defence level-start clear, fireball-drill hit-taking, block-clutch arrow knockback) are now
closed in the Minestom practice module. Replay and telemetry are ported in the Minestom module (the shared
`modules/api` library is ported too); bot AI is ported in the Minestom module with the adapter gaps listed above.
The 1.8 client path is the in-process via module on 25566. The remaining
"still on main" items are the documented platform/scope gaps: `mapimportdir`/`slimeimport`/`convert`, full virtual-client bot
physics/cheats, and the Bed Wars/Practice limits listed above. The Bukkit modules go once each has a replacement.
- `-Dlattice.botgame=<map>` plays SkyWars modes too (`-Dlattice.botgame.mode=solo_normal`) and counts what a body cannot
  do: hanging in the air, faster than a sprint jump, turned over 90 degrees in a tick. `-Dlattice.loadtest=<games>` runs
  that many full games in one server and prints the tick times. Both need `-Dlattice.manualticks=true`.
- SkyWars: every block but the cages can be broken, as on `main`; `BlockDrops` has the 1.8 drops for both games.
