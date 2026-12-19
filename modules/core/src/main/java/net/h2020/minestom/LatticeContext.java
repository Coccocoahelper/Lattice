package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.event.GlobalEventHandler;
import net.minestom.server.instance.InstanceContainer;

import java.nio.file.Path;

/** What the core hands a {@link LatticeModule} during boot. */
public final class LatticeContext {

    private final MapCatalog catalog;
    private final Games games;
    private final InstanceContainer lobby;
    private final Pos lobbySpawn;
    private final GlobalEventHandler events;
    private final LatticeCommand command;

    public LatticeContext(MapCatalog catalog, Games games, InstanceContainer lobby, Pos lobbySpawn,
                          GlobalEventHandler events, LatticeCommand command) {
        this.catalog = catalog;
        this.games = games;
        this.lobby = lobby;
        this.lobbySpawn = lobbySpawn;
        this.events = events;
        this.command = command;
    }

    public MapCatalog catalog() { return catalog; }
    public Games games() { return games; }
    public Path slimeRoot() { return games.slimeRoot(); }
    public InstanceContainer lobby() { return lobby; }
    public Pos lobbySpawn() { return lobbySpawn; }
    public GlobalEventHandler events() { return events; }
    public LatticeCommand command() { return command; }
}
