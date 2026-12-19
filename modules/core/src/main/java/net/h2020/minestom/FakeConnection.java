package net.h2020.minestom;

import net.minestom.server.network.packet.server.SendablePacket;
import net.minestom.server.network.player.PlayerConnection;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

/**
 * A PlayerConnection that goes nowhere. It is what turns a Minestom Player into a bot with no client behind it:
 * everything the server sends the player is dropped, and nothing ever arrives from the other side.
 */
public final class FakeConnection extends PlayerConnection {

    private final SocketAddress address = new InetSocketAddress("127.0.0.1", 0);

    @Override public void sendPacket(SendablePacket packet) { }

    @Override public SocketAddress getRemoteAddress() { return address; }
}
