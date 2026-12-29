# Lattice

Lattice is a lightweight, self-hostable server that uses bots to fill queues. It is based on [discursion's Hypixel2020 setup](https://github.com/discursion/hypixel2020), but has many significant improvements. Currently, it has the following game modes:

- Sky Wars: Game types (Normal & Insane), team types (Solo & Teams)
- Bed Wars: Team types (1v1, Solo, Doubles, 3v3v3v3, 4v4v4v4)
- Duels: Sumo, Boxing, Classic
- Technique Practice: Fireball deflecting, bridging, block-ins, bed defense building

It aims to be as lightweight as possible (at the very least self-hostable in a lower-end laptop), and uses many tricks to achieve higher performance. The ultimate goal is having this run well on 1 GB of RAM and 1 CPU core.

Note: this is primarily coded using an LLM. I will not take any responsibility for failures of any kind caused by the usage of this software.

## Running (Minestom branch)

Needs JDK 25+. `./start-server.sh --build` builds `LatticeMinestom.jar` and starts Lattice on 25577. The built-in via module (its own translation layer, no Via* jars) listens on 25566 and translates 1.8 clients onto Lattice; no external ViaProxy process is needed. Configure it from the `via:` section of `run/plugins/Lattice/config.yml`; `--no-viaproxy` skips the 1.8 listener and `--selftest bedwars/Lighthouse` runs one selftest (including a raw 1.8 status ping and offline login through the translation listener). `start-server.bat` takes the same options.

### Adding an arena

Copy a Minecraft world folder of any version since 1.2 (the one with `region` in it) into `run/plugins/Lattice/imports` and run

```
/lattice import bedwars my_world "My Map"
```

(or `skywars` / `duels`). The command finds the islands, beds, forges, shopkeepers, generators, cages and chests from the blocks, writes the arena to `slime_worlds` and its `map.yml` to `maps`, and says what it found and what to check. The map can be played at once with the `/h2020 create` line it prints; `/lattice edit "My Map"` adjusts it. For a world that is larger than the arena add `at <x> <z> [radius]`, and `replace` to overwrite a map that exists.

What the importer looks for in Bed Wars: 2, 4 or 8 beds, and diamond and emerald blocks under those generators. SkyWars islands are found from their chests. Blocks newer than 1.8 become the nearest 1.8 block.

### Changing menus

`run/plugins/Lattice/menus.yml` changes the title, filler, icons, names, lore, places and commands of every menu and of the lobby hotbar, and `shops/bedwars.yml` the names, icons and categories of the Bed Wars shop. The file itself lists every menu id and has examples; `/h2020 reload` applies it.

## Standout Features

These are the features that stand out, compared to [the original](https://github.com/discursion/hypixel2020):

- Minestom as the server software, instead of CraftBukkit; Java 8 is also no longer used, in favour of Java 21+. This makes the server much, much faster & lighter.
- World loading based on Continued Slime World Manager instead of the original Slime World Manager or even Minecraft's world manager, as the arena manager. Compared to the original, it can have multiple games in the same map, and is much faster (maps have 1/3 less footprint on CSWM than on the original).
- Replays with most features you'd expect, bots included.
- More realistic bot behaviour (including some ML components).
- Map importing done in-game with Java, instead of being a Python component.
- An in-game, easy-to-use map editor.

## TO-DO list

Structural improvements:
- Customization for more than menus, the lobby hotbar and the shop

Game modes:

- Make all the Hypixel Bed Wars map locations accurate to the server
- Recreate more servers than Hypixel alone; this includes 2019 CubeCraft, 2020 HiveMC, and current Minemen Club (long-term goal)

## License

This is licensed under the Expat license. For more information, check [`LICENSE`](LICENSE)
