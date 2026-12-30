package net.h2020.minestom.via;

import net.kyori.adventure.text.Component;
import net.minestom.server.coordinate.Point;

/**
 * 1.8 boss bar emulation using an invisible wither mob (same approach as ViaRewind's WitherBossBar).
 */
final class LegacyBossBar {

    private final LegacySession session;
    private final int entityId;
    private Component title = Component.empty();
    private float health = 1.0f;
    private boolean visible;
    private double x, y, z;

    LegacyBossBar(LegacySession session, int entityId) {
        this.session = session;
        this.entityId = entityId;
    }

    void setTitle(Component title) {
        this.title = title == null ? Component.empty() : title;
        if (visible) update();
    }

    void setHealth(float health) {
        this.health = Math.max(0.0001f, Math.min(1f, health));
        if (visible) update();
    }

    void show() {
        if (visible) return;
        visible = true;
        try {
            Point p = aroundPlayer();
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(entityId);
            w.writeByte(64); // wither
            w.writeFixedPosition(p.x(), p.y(), p.z());
            w.writeByte(0);
            w.writeByte(0);
            w.writeByte(0);
            w.writeShort(0);
            w.writeShort(0);
            w.writeShort(0);
            w.writeByte((0 << 5) | 0);
            w.writeByte(0x20); // invisible
            w.writeByte((4 << 5) | 2);
            w.writeString(LegacyComponents.legacy(title));
            w.writeByte((0 << 5) | 3);
            w.writeByte(1);
            w.writeByte((3 << 5) | 6);
            w.writeFloat(health * 300f);
            w.writeByte((2 << 5) | 20);
            w.writeInt(880);
            w.writeByte(0x7F);
            session.sendLegacy(0x0F, w.toByteArray());
        } catch (Throwable ignored) {
        }
    }

    private void update() {
        try {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(entityId);
            w.writeByte((4 << 5) | 2);
            w.writeString(LegacyComponents.legacy(title));
            w.writeByte((3 << 5) | 6);
            w.writeFloat(health * 300f);
            w.writeByte(0x7F);
            session.sendLegacy(0x1C, w.toByteArray());
        } catch (Throwable ignored) {
        }
    }

    void remove() {
        if (!visible) return;
        visible = false;
        try {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(1);
            w.writeVarInt(entityId);
            session.sendLegacy(0x13, w.toByteArray());
        } catch (Throwable ignored) {
        }
    }

    private Point aroundPlayer() {
        // Place the wither far in front of the player so it does not interfere with gameplay.
        double yawRad = Math.toRadians(session.playerYaw);
        double pitchRad = Math.toRadians(session.playerPitch);
        x = session.playerX - Math.cos(pitchRad) * Math.sin(yawRad) * 48.0;
        y = session.playerY - Math.sin(pitchRad) * 48.0;
        z = session.playerZ + Math.cos(pitchRad) * Math.cos(yawRad) * 48.0;
        return new net.minestom.server.coordinate.Vec(x, y, z);
    }
}
