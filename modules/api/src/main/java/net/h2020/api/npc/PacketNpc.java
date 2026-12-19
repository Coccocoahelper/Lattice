package net.h2020.api.npc;

import net.h2020.api.core.LegacyIds;
import net.h2020.api.core.Messages;
import net.h2020.minestom.FakeConnection;
import net.kyori.adventure.text.Component;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EquipmentSlot;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerSkin;
import net.minestom.server.instance.Instance;
import net.minestom.server.network.player.GameProfile;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * A client-side-looking player NPC built on a real Minestom Player with a {@link FakeConnection}, shown only to
 * explicitly added viewers. It replaces the 1.8 packet-only EntityPlayer: same visible surface (show/hide, label,
 * equipment, invisibility, sneak, movement, animation), no AI and no tick cost beyond an idle entity.
 */
public final class PacketNpc {
    private final Player entity;
    private final String profileName;
    private final Instance instance;
    private Pos location;
    private boolean placed;

    public PacketNpc(Instance instance, String profileName, Pos loc, String skinValue, String skinSignature) {
        this.instance = instance;
        this.profileName = profileName.length() > 16 ? profileName.substring(0, 16) : profileName;
        this.location = loc;
        UUID id = UUID.nameUUIDFromBytes(("lattice-replay-npc:" + this.profileName + ":" + System.nanoTime())
                .getBytes(StandardCharsets.UTF_8));
        this.entity = new Player(new FakeConnection(), new GameProfile(id, this.profileName));
        if (skinValue != null && !skinValue.isEmpty()) {
            try { this.entity.setSkin(new PlayerSkin(skinValue, skinSignature)); } catch (Throwable ignored) { }
        }
        this.entity.setAutoViewable(false);
        this.entity.setNoGravity(true);
        this.entity.setHasPhysics(false);
    }

    private synchronized void ensurePlaced() {
        if (placed) return;
        entity.setInstance(instance, location).join();
        placed = true;
    }

    public int entityId() { return entity.getEntityId(); }
    public String profileName() { return profileName; }
    public Pos location() { return location; }
    public Entity entity() { return entity; }

    public synchronized void show(Player p) {
        if (p == null) return;
        ensurePlaced();
        entity.addViewer(p);
    }

    /** One equipment slot (0 held, 1 boots, 2 leggings, 3 chestplate, 4 helmet) with a packed item id. */
    public void setEquipment(Player p, int slot, int packed) {
        EquipmentSlot eq = switch (slot) {
            case 0 -> EquipmentSlot.MAIN_HAND;
            case 1 -> EquipmentSlot.BOOTS;
            case 2 -> EquipmentSlot.LEGGINGS;
            case 3 -> EquipmentSlot.CHESTPLATE;
            default -> EquipmentSlot.HELMET;
        };
        entity.setEquipment(eq, LegacyIds.itemFromPacked(packed, slot));
    }

    public void setLabel(Player p, String label) {
        boolean visible = label != null && !label.isEmpty();
        entity.setCustomName(visible ? Messages.component(label) : Component.empty());
        entity.setCustomNameVisible(visible);
    }

    public void setInvisible(Player p, boolean invisible) {
        entity.setInvisible(invisible);
    }

    /** 0 swing, 1 hurt, 3 eat: the animation table the recording uses. */
    public void animate(Player p, int type) {
        try {
            if (type == 0) entity.swingMainHand();
        } catch (Throwable ignored) { }
    }

    public void setSneaking(Player p, boolean sneaking) {
        entity.setSneaking(sneaking);
    }

    public void moveTo(Player p, double x, double y, double z, float yaw, float pitch) {
        location = new Pos(x, y, z, yaw, pitch);
        ensurePlaced();
        entity.teleport(location);
    }

    public void destroy(Player p) {
        if (p != null) entity.removeViewer(p);
    }

    public void removeFromTab(Player p) { }

    public void hide(Player p) {
        if (p != null) entity.removeViewer(p);
    }

    /** Remove the fiction entirely (replay stop). */
    public void remove() {
        entity.remove();
    }
}
