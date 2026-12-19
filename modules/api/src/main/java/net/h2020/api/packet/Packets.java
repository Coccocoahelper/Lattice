package net.h2020.api.packet;

import net.h2020.minestom.FakeConnection;
import net.minestom.server.entity.Player;
import net.minestom.server.network.packet.server.SendablePacket;

/** Small packet helper shared by the API (NPCs, holograms) and anything else that needs a raw send. */
public final class Packets {
    private Packets() {}

    public static void send(Player p, SendablePacket packet) {
        if (p == null || packet == null) return;
        if (p.getPlayerConnection() instanceof FakeConnection) return;
        p.sendPacket(packet);
    }
}
