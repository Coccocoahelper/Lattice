package net.h2020.minestom.via;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.MainHand;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.instance.block.BlockFace;
import net.minestom.server.item.ItemStack;
import net.minestom.server.message.ChatMessageType;
import net.minestom.server.network.packet.client.play.ClientAttackPacket;
import net.minestom.server.network.packet.client.play.ClientChatMessagePacket;
import net.minestom.server.network.packet.client.play.ClientClickWindowButtonPacket;
import net.minestom.server.network.packet.client.play.ClientClickWindowPacket;
import net.minestom.server.network.packet.client.play.ClientCloseWindowPacket;
import net.minestom.server.network.packet.client.play.ClientCommandChatPacket;
import net.minestom.server.network.packet.client.play.ClientCreativeInventoryActionPacket;
import net.minestom.server.network.packet.client.play.ClientEntityActionPacket;
import net.minestom.server.network.packet.client.play.ClientHeldItemChangePacket;
import net.minestom.server.network.packet.client.play.ClientInteractEntityPacket;
import net.minestom.server.network.packet.client.play.ClientPlayerAbilitiesPacket;
import net.minestom.server.network.packet.client.play.ClientPlayerActionPacket;
import net.minestom.server.network.packet.client.play.ClientPlayerBlockPlacementPacket;
import net.minestom.server.network.packet.client.play.ClientPlayerPositionAndRotationPacket;
import net.minestom.server.network.packet.client.play.ClientPlayerPositionPacket;
import net.minestom.server.network.packet.client.play.ClientPlayerPositionStatusPacket;
import net.minestom.server.network.packet.client.play.ClientPlayerRotationPacket;
import net.minestom.server.network.packet.client.play.ClientPunchPacket;
import net.minestom.server.network.packet.client.play.ClientStatusPacket;
import net.minestom.server.network.packet.client.play.ClientTabCompletePacket;
import net.minestom.server.network.packet.client.play.ClientTeleportToEntityPacket;
import net.minestom.server.network.packet.client.play.ClientUseItemPacket;
import net.minestom.server.network.packet.client.common.ClientKeepAlivePacket;
import net.minestom.server.network.packet.client.common.ClientPluginMessagePacket;
import net.minestom.server.network.packet.client.common.ClientSettingsPacket;
import net.minestom.server.network.ConnectionState;
import net.minestom.server.network.player.ClientSettings;

import java.time.Instant;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Protocol 47 serverbound play packets -> modern (779) client packets.
 * 1.8 packet ids and field layouts follow ViaVersion's ServerboundPackets1_8 (GPL-3.0).
 */
final class LegacyPlayC2S {

    private LegacyPlayC2S() { }

    static void handle(LegacySession s, int id, Wire.Reader r) throws Exception {
        switch (id) {
            case 0x00 -> { // Keep Alive (VarInt)
                int kaId = r.readVarInt();
                if (Boolean.getBoolean("lattice.via.debug")) {
                    System.out.println("[lattice] via: C2S keepalive echo=" + kaId + " mapped=" + s.lastKeepAliveId);
                }
                s.modern().writeClient(ConnectionState.PLAY, new ClientKeepAlivePacket(s.lastKeepAliveId));
            }
            case 0x01 -> { // Chat
                String message = r.readString();
                if (message.startsWith("/")) {
                    String command = message.substring(1);
                    if (s.settings().isOffhandCommand(message)) {
                        s.modern().writeClient(ConnectionState.PLAY, new ClientPlayerActionPacket(
                                ClientPlayerActionPacket.Status.SWAP_ITEM_HAND, new Vec(0, 0, 0), BlockFace.BOTTOM, s.nextSequence()));
                    } else {
                        s.modern().writeClient(ConnectionState.PLAY, new ClientCommandChatPacket(command));
                    }
                } else {
                    s.modern().writeClient(ConnectionState.PLAY, new ClientChatMessagePacket(
                            message, Instant.now().toEpochMilli(), 0L, null, 0, new BitSet(20), (byte) 0));
                }
            }
            case 0x02 -> { // Interact
                int target = r.readVarInt();
                int type = r.readVarInt();
                if (type == 1) {
                    s.modern().writeClient(ConnectionState.PLAY, new ClientAttackPacket(target));
                } else {
                    float x = 0, y = 0, z = 0;
                    if (type == 2) {
                        x = r.readFloat();
                        y = r.readFloat();
                        z = r.readFloat();
                    }
                    s.modern().writeClient(ConnectionState.PLAY, new ClientInteractEntityPacket(
                            target, PlayerHand.MAIN, new Vec(x, y, z), type == 2));
                }
            }
            case 0x03 -> { // Player (onGround)
                boolean onGround = r.readBoolean();
                s.onGround = onGround;
                s.modern().writeClient(ConnectionState.PLAY, new ClientPlayerPositionStatusPacket(onGround, false));
            }
            case 0x04 -> { // Player Position
                double x = r.readDouble();
                double y = r.readDouble();
                double z = r.readDouble();
                boolean onGround = r.readBoolean();
                s.playerX = x;
                s.playerY = y;
                s.playerZ = z;
                s.onGround = onGround;
                s.modern().writeClient(ConnectionState.PLAY, new ClientPlayerPositionPacket(new Vec(x, y, z), onGround, false));
            }
            case 0x05 -> { // Player Look
                float yaw = r.readFloat();
                float pitch = r.readFloat();
                boolean onGround = r.readBoolean();
                s.playerYaw = yaw;
                s.playerPitch = pitch;
                s.onGround = onGround;
                s.modern().writeClient(ConnectionState.PLAY, new ClientPlayerRotationPacket(yaw, pitch, onGround, false));
            }
            case 0x06 -> { // Player Position and Look
                double x = r.readDouble();
                double y = r.readDouble();
                double z = r.readDouble();
                float yaw = r.readFloat();
                float pitch = r.readFloat();
                boolean onGround = r.readBoolean();
                s.playerX = x;
                s.playerY = y;
                s.playerZ = z;
                s.playerYaw = yaw;
                s.playerPitch = pitch;
                s.onGround = onGround;
                if (s.awaitsTeleport() && s.answersTeleport(x, y, z)) s.confirmTeleport(x, y, z, yaw, pitch);
                s.modern().writeClient(ConnectionState.PLAY, new ClientPlayerPositionAndRotationPacket(
                        new Pos(x, y, z, yaw, pitch), onGround, false));
            }
            case 0x07 -> { // Digging
                int status = r.readVarInt();
                long pos = r.readPosition();
                int face = r.readUnsignedByte();
                ClientPlayerActionPacket.Status modern = switch (status) {
                    case 0 -> ClientPlayerActionPacket.Status.STARTED_DIGGING;
                    case 1 -> ClientPlayerActionPacket.Status.CANCELLED_DIGGING;
                    case 2 -> ClientPlayerActionPacket.Status.FINISHED_DIGGING;
                    case 3 -> ClientPlayerActionPacket.Status.DROP_ITEM_STACK;
                    case 4 -> ClientPlayerActionPacket.Status.DROP_ITEM;
                    case 5 -> ClientPlayerActionPacket.Status.UPDATE_ITEM_STATE;
                    case 6 -> ClientPlayerActionPacket.Status.SWAP_ITEM_HAND;
                    default -> null;
                };
                if (modern != null) {
                    BlockFace bf = face >= 0 && face < BlockFace.values().length ? BlockFace.values()[face] : BlockFace.BOTTOM;
                    s.modern().writeClient(ConnectionState.PLAY, new ClientPlayerActionPacket(
                            modern, new Vec(Wire.unpackX(pos), Wire.unpackY(pos), Wire.unpackZ(pos)), bf, s.nextSequence()));
                }
            }
            case 0x08 -> { // Use Item On / block placement
                long pos = r.readPosition();
                int face = r.readUnsignedByte();
                LegacyItems.readSlot(r); // held item stack (server uses its own copy)
                int cx = r.readUnsignedByte();
                int cy = r.readUnsignedByte();
                int cz = r.readUnsignedByte();
                int x = Wire.unpackX(pos);
                int y = Wire.unpackY(pos);
                int z = Wire.unpackZ(pos);
                int seq = s.nextSequence();
                boolean noTarget = y < 0 || face == 255 || face > 5;
                if (noTarget) {
                    s.modern().writeClient(ConnectionState.PLAY, new ClientUseItemPacket(
                            PlayerHand.MAIN, seq, s.playerYaw, s.playerPitch));
                } else {
                    s.modern().writeClient(ConnectionState.PLAY, new ClientPlayerBlockPlacementPacket(
                            PlayerHand.MAIN, new Vec(x, y, z), BlockFace.values()[face],
                            Math.min(1f, cx / 16f), Math.min(1f, cy / 16f), Math.min(1f, cz / 16f),
                            false, false, seq));
                }
            }
            case 0x09 -> { // Held Item Change
                short slot = r.readShort();
                s.heldSlot = slot;
                s.modern().writeClient(ConnectionState.PLAY, new ClientHeldItemChangePacket(slot));
            }
            case 0x0A -> // Swing arm
                    s.modern().writeClient(ConnectionState.PLAY, new ClientPunchPacket());
            case 0x0B -> { // Entity Action
                int entityId = r.readVarInt();
                int action = r.readVarInt();
                int jump = r.readVarInt();
                if (action == 0 || action == 1) { // sneaking is a key now
                    s.sneaking = action == 0;
                    s.sendInput();
                }
                ClientEntityActionPacket.Action modern = switch (action) {
                    case 2 -> ClientEntityActionPacket.Action.LEAVE_BED;
                    case 3 -> ClientEntityActionPacket.Action.START_SPRINTING;
                    case 4 -> ClientEntityActionPacket.Action.STOP_SPRINTING;
                    case 5 -> ClientEntityActionPacket.Action.START_JUMP_HORSE;
                    case 6 -> ClientEntityActionPacket.Action.OPEN_HORSE_INVENTORY;
                    default -> null;
                };
                if (modern != null) {
                    s.modern().writeClient(ConnectionState.PLAY, new ClientEntityActionPacket(entityId, modern, jump));
                }
            }
            case 0x0C -> { // Steer vehicle: 3 floats/byte
                float side = r.readFloat();
                float ahead = r.readFloat();
                int keys = r.readUnsignedByte();
                s.steer(side, ahead, (keys & 1) != 0, (keys & 2) != 0);
            }
            case 0x0D -> { // Close window
                int windowId = r.readUnsignedByte();
                s.openWindowId = 0;
                s.modern().writeClient(ConnectionState.PLAY, new ClientCloseWindowPacket(windowId));
            }
            case 0x0E -> { // Click window
                int windowId = r.readUnsignedByte();
                short slot = r.readShort();
                byte button = r.readByte();
                r.readShort(); // action number
                int mode = r.readUnsignedByte();
                ItemStack clicked = LegacyItems.readSlot(r);
                ClientClickWindowPacket.ClickType type;
                byte modernButton = button;
                switch (mode) {
                    case 0 -> type = ClientClickWindowPacket.ClickType.PICKUP;
                    case 1 -> type = ClientClickWindowPacket.ClickType.QUICK_MOVE;
                    case 2 -> {
                        type = ClientClickWindowPacket.ClickType.SWAP;
                        modernButton = button;
                    }
                    case 3 -> type = ClientClickWindowPacket.ClickType.CLONE;
                    case 4 -> type = ClientClickWindowPacket.ClickType.THROW;
                    case 5 -> type = ClientClickWindowPacket.ClickType.QUICK_CRAFT;
                    case 6 -> type = ClientClickWindowPacket.ClickType.PICKUP_ALL;
                    default -> type = ClientClickWindowPacket.ClickType.PICKUP;
                }
                ItemStack.Hash hash;
                try {
                    hash = clicked == null || clicked.isAir() ? ItemStack.Hash.AIR
                            : ItemStack.Hash.of(clicked, MinecraftServer.getRegistries());
                } catch (Throwable t) {
                    hash = ItemStack.Hash.AIR;
                }
                s.modern().writeClient(ConnectionState.PLAY, new ClientClickWindowPacket(
                        windowId, s.stateId, slot, modernButton, type, Map.of(), hash));
            }
            case 0x0F -> { // Confirm transaction (no modern equivalent)
            }
            case 0x10 -> { // Creative inventory action
                short slot = r.readShort();
                ItemStack item = LegacyItems.readSlot(r);
                s.modern().writeClient(ConnectionState.PLAY, new ClientCreativeInventoryActionPacket(slot, item));
            }
            case 0x11 -> { // Enchant item / button click
                int windowId = r.readUnsignedByte();
                int button = r.readUnsignedByte();
                s.modern().writeClient(ConnectionState.PLAY, new ClientClickWindowButtonPacket(windowId, button));
            }
            case 0x12 -> { // Update sign
                r.readPosition();
                for (int i = 0; i < 4; i++) r.readString();
            }
            case 0x13 -> { // Player abilities
                byte flags = r.readByte();
                s.modern().writeClient(ConnectionState.PLAY, new ClientPlayerAbilitiesPacket(flags));
            }
            case 0x14 -> { // Tab complete
                String text = r.readString();
                if (r.readBoolean()) r.readPosition(); // the block looked at
                s.completing = text;
                s.modern().writeClient(ConnectionState.PLAY, new ClientTabCompletePacket(s.nextSequence(), text));
            }
            case 0x15 -> { // Client settings
                String locale = r.readString();
                byte viewDistance = r.readByte();
                int chatMode = r.readUnsignedByte();
                boolean chatColors = r.readBoolean();
                byte skinParts = r.readByte();
                ChatMessageType chatType = switch (chatMode) {
                    case 1 -> ChatMessageType.SYSTEM;
                    case 2 -> ChatMessageType.NONE;
                    default -> ChatMessageType.FULL;
                };
                Locale loc;
                try {
                    loc = Locale.forLanguageTag(locale.replace('_', '-'));
                } catch (Throwable t) {
                    loc = Locale.US;
                }
                if (loc.getLanguage().isEmpty()) loc = Locale.US;
                ClientSettings cs = new ClientSettings(loc, viewDistance, chatType, chatColors, skinParts,
                        MainHand.RIGHT, false, true, ClientSettings.ParticleSetting.ALL);
                s.modern().writeClient(ConnectionState.PLAY, new ClientSettingsPacket(cs));
            }
            case 0x16 -> { // Client status / command
                int action = r.readVarInt();
                ClientStatusPacket.Action modern = switch (action) {
                    case 0 -> ClientStatusPacket.Action.PERFORM_RESPAWN;
                    case 1 -> ClientStatusPacket.Action.REQUEST_STATS;
                    default -> ClientStatusPacket.Action.REQUEST_GAMERULE_VALUES;
                };
                s.modern().writeClient(ConnectionState.PLAY, new ClientStatusPacket(modern));
            }
            case 0x17 -> { // Plugin message
                String channel = r.readString();
                byte[] data = r.readRemaining();
                String modernChannel = switch (channel) {
                    case "MC|Brand" -> "minecraft:brand";
                    case "MC|BEdit" -> "minecraft:book_edit";
                    case "MC|BSign" -> "minecraft:book_sign";
                    case "MC|TrSel" -> "minecraft:select_trade";
                    case "MC|Beacon" -> "minecraft:set_beacon";
                    case "MC|AdvCdm" -> "minecraft:advancement_command";
                    default -> channel.startsWith("MC|")
                            ? "minecraft:" + channel.substring(3).toLowerCase(Locale.ROOT)
                            : channel;
                };
                if (!modernChannel.contains(":")) modernChannel = "minecraft:" + modernChannel.toLowerCase(Locale.ROOT);
                s.modern().writeClient(ConnectionState.PLAY, new ClientPluginMessagePacket(modernChannel, data));
            }
            case 0x18 -> { // Spectate / teleport to entity
                UUID target = r.readUuid();
                s.modern().writeClient(ConnectionState.PLAY, new ClientTeleportToEntityPacket(target));
            }
            case 0x19 -> { // Resource pack status
                r.readString(); // hash
                r.readVarInt(); // result
            }
            default -> {
                // Unknown 1.8 play packet: ignored.
            }
        }
    }
}
