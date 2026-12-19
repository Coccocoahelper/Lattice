# Porting Lattice to Minestom

Branch: `minestom`. The Bukkit server on `main` is untouched and still what runs in production — this branch is
additive: a new Gradle module `modules/minestom` that boots on Minestom, plus this document.

## What is on the branch so far

- **`modules/minestom`** — a Minestom server library build, independent of everything Spigot:
  - `MinestomBootstrap` — boots a Minestom server: creates a lobby instance, wires the join/spawn events, registers
    `/lattice`, listens on a port (`-PlatticePort`, default 25565).
  - `MapCatalog` / `MapInfo` — reads the *existing* `maps/<family>/<map>/map.yml` files (SnakeYAML). Same metadata
    the Bukkit server reads; no new format invented.
  - `GeneratorSpeed` — the Fast/Medium/Slow Iron rule ported to pure Java (3 / 2 / 1 ingots per drop, 20 / 30 / 40
    ticks at forge 0).
  - `LatticeCommand` — `/lattice maps <family>`, `/lattice genspeed <family>`: query what was loaded.
- **Build**: `./gradlew :minestom:runServer -PlatticePort=25580`. Compiles and boots; verified loading 641 maps and
  listening on the port. Runs with `-Xmx256m` on purpose — this is meant to sit beside other processes.
- **Toolchain**: Minestom 2026.12 (targets Minecraft 26.4.1) needs **Java 25**; the Bukkit modules still target
  Java 8. `JAVA_HOME` for a Minestom build must be a JDK 25.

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

The current server is 1.8.9. Minestom speaks a modern protocol (1.20+, this build targets 26.4.1). To let 1.8
clients keep connecting, the agreed approach is **ViaProxy** as a protocol-translation proxy in front of Minestom —
*not* a bespoke 1.8 shim or other workarounds. That belongs to deployment, not to the server code: Minestom stays on
its native protocol, ViaProxy adapts 1.8 clients onto it.

### Reference

[Swofty-Developments/HypixelRecreation](https://github.com/Swofty-Developments/HypixelRecreation) is a useful
**read-only** reference for how the Hypixel features are modelled. Use its code as inspiration; do **not** try to
run it — it is extremely heavy.

## Not yet ported (still on `main`, Bukkit)

Everything gameplay: Bed Wars / SkyWars / Duels loops, generators in-world, shops, NPCs, scoreboard, chat, the
replay system, the 1.8 packet-level tweaks. Those stay on `main` and are the next steps above.
