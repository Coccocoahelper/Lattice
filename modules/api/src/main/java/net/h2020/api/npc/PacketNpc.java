package net.h2020.api.npc;

import net.h2020.api.core.LegacyIds;
import net.h2020.api.core.Messages;
import net.h2020.minestom.NpcPlayer;
import net.kyori.adventure.text.Component;
import net.minestom.server.color.TeamColor;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EquipmentSlot;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerSkin;
import net.minestom.server.instance.Instance;
import net.minestom.server.network.packet.server.play.EntityHeadLookPacket;
import net.minestom.server.network.packet.server.play.HitAnimationPacket;
import net.minestom.server.network.packet.server.play.TeamsPacket;
import net.minestom.server.network.player.GameProfile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * A client-side-looking player NPC built on an {@link NpcPlayer}, shown only to explicitly added viewers. It
 * replaces the 1.8 packet-only EntityPlayer: same visible surface (show/hide, label,
 * equipment, invisibility, sneak, movement, animation), no AI and no tick cost beyond an idle entity.
 */
public final class PacketNpc {
    private final Player entity;
    private final String profileName;
    private final Instance instance;
    private Pos location;
    private boolean placed;
    private boolean labelled;

    public PacketNpc(Instance instance, String profileName, Pos loc, String skinValue, String skinSignature) {
        this.instance = instance;
        this.profileName = profileName.length() > 16 ? profileName.substring(0, 16) : profileName;
        this.location = loc;
        UUID id = UUID.nameUUIDFromBytes(("lattice-replay-npc:" + this.profileName + ":" + System.nanoTime())
                .getBytes(StandardCharsets.UTF_8));
        this.entity = new NpcPlayer(new GameProfile(id, this.profileName), true);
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

    /**
     * The name tag: clients ignore a custom name on a player, so the colour and the text after the name go through a
     * scoreboard team of one, as they do for real players.
     */
    public void setLabel(Player p, TeamColor color, String suffix) {
        TeamsPacket.Settings look = new TeamsPacket.Settings(Component.empty(), Component.empty(),
                Messages.component(suffix), TeamsPacket.NameTagVisibility.ALWAYS, TeamsPacket.CollisionRule.NEVER,
                color, (byte) 0);
        p.sendPacket(new TeamsPacket("npc" + entity.getEntityId(), labelled
                ? new TeamsPacket.UpdateTeamAction(look)
                : new TeamsPacket.CreateTeamAction(look, List.of(profileName))));
        labelled = true;
    }

    private void clearLabel(Player p) {
        if (labelled) p.sendPacket(new TeamsPacket("npc" + entity.getEntityId(), new TeamsPacket.RemoveTeamAction()));
        labelled = false;
    }

    public void setInvisible(Player p, boolean invisible) {
        entity.setInvisible(invisible);
    }

    /** 0 swing, 1 hurt: the animation table the recording uses. */
    public void animate(Player p, int type) {
        if (type == 0) entity.swingMainHand();
        else if (type == 1) p.sendPacket(new HitAnimationPacket(entity.getEntityId(), location.yaw()));
    }

    public void setSneaking(Player p, boolean sneaking) {
        entity.setSneaking(sneaking);
    }

    public void moveTo(Player p, double x, double y, double z, float yaw, float pitch) {
        location = new Pos(x, y, z, yaw, pitch);
        ensurePlaced();
        entity.teleport(location);
        // a teleport turns the body only
        entity.sendPacketToViewers(new EntityHeadLookPacket(entity.getEntityId(), yaw));
    }

    public void hide(Player p) {
        if (p == null) return;
        clearLabel(p);
        entity.removeViewer(p);
    }

    /** Remove the fiction entirely (replay stop). */
    public void remove() {
        entity.remove();
    }
}
