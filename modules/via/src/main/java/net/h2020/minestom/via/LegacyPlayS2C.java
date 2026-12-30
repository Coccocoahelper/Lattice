package net.h2020.minestom.via;

import net.kyori.adventure.text.Component;
import net.minestom.server.coordinate.Point;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Metadata;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.network.packet.server.ServerPacket;
import net.minestom.server.network.packet.server.common.KeepAlivePacket;
import net.minestom.server.network.packet.server.play.ActionBarPacket;
import net.minestom.server.network.packet.server.play.AttachEntityPacket;
import net.minestom.server.network.packet.server.play.BlockActionPacket;
import net.minestom.server.network.packet.server.play.BlockBreakAnimationPacket;
import net.minestom.server.network.packet.server.play.BlockChangePacket;
import net.minestom.server.network.packet.server.play.BossBarPacket;
import net.minestom.server.network.packet.server.play.ChangeGameStatePacket;
import net.minestom.server.network.packet.server.play.ChunkDataPacket;
import net.minestom.server.network.packet.server.play.ClearTitlesPacket;
import net.minestom.server.network.packet.server.play.CloseWindowPacket;
import net.minestom.server.network.packet.server.play.CollectItemPacket;
import net.minestom.server.network.packet.server.play.DisplayScoreboardPacket;
import net.minestom.server.network.packet.server.play.DisguisedChatPacket;
import net.minestom.server.network.packet.server.play.DestroyEntitiesPacket;
import net.minestom.server.network.packet.server.play.EntityAnimationPacket;
import net.minestom.server.network.packet.server.play.EntityEquipmentPacket;
import net.minestom.server.network.packet.server.play.EntityHeadLookPacket;
import net.minestom.server.network.packet.server.play.EntityMetaDataPacket;
import net.minestom.server.network.packet.server.play.EntityPositionAndRotationPacket;
import net.minestom.server.network.packet.server.play.EntityPositionPacket;
import net.minestom.server.network.packet.server.play.EntityPositionSyncPacket;
import net.minestom.server.network.packet.server.play.EntityRotationPacket;
import net.minestom.server.network.packet.server.play.EntitySoundEffectPacket;
import net.minestom.server.network.packet.server.play.EntityStatusPacket;
import net.minestom.server.network.packet.server.play.EntityTeleportPacket;
import net.minestom.server.network.packet.server.play.EntityVelocityPacket;
import net.minestom.server.network.packet.server.play.ExplosionPacket;
import net.minestom.server.network.packet.server.play.HeldItemChangePacket;
import net.minestom.server.network.packet.server.play.HitAnimationPacket;
import net.minestom.server.network.packet.server.play.JoinGamePacket;
import net.minestom.server.network.packet.server.play.MultiBlockChangePacket;
import net.minestom.server.network.packet.server.play.OpenWindowPacket;
import net.minestom.server.network.packet.server.play.ParticlePacket;
import net.minestom.server.network.packet.server.play.PlayerAbilitiesPacket;
import net.minestom.server.network.packet.server.play.PlayerChatMessagePacket;
import net.minestom.server.network.packet.server.play.PlayerInfoRemovePacket;
import net.minestom.server.network.packet.server.play.PlayerInfoUpdatePacket;
import net.minestom.server.network.packet.server.play.PlayerListHeaderAndFooterPacket;
import net.minestom.server.network.packet.server.play.PlayerPositionAndLookPacket;
import net.minestom.server.network.packet.server.play.ResetScorePacket;
import net.minestom.server.network.packet.server.play.RespawnPacket;
import net.minestom.server.network.packet.server.play.ScoreboardObjectivePacket;
import net.minestom.server.network.packet.server.play.ServerDifficultyPacket;
import net.minestom.server.network.packet.server.play.SetCooldownPacket;
import net.minestom.server.network.packet.server.play.SetCursorItemPacket;
import net.minestom.server.network.packet.server.play.SetExperiencePacket;
import net.minestom.server.network.packet.server.play.SetPassengersPacket;
import net.minestom.server.network.packet.server.play.SetSlotPacket;
import net.minestom.server.network.packet.server.play.SetTimePacket;
import net.minestom.server.network.packet.server.play.SetTitleSubTitlePacket;
import net.minestom.server.network.packet.server.play.SetTitleTextPacket;
import net.minestom.server.network.packet.server.play.SetTitleTimePacket;
import net.minestom.server.network.packet.server.play.SoundEffectPacket;
import net.minestom.server.network.packet.server.play.SpawnEntityPacket;
import net.minestom.server.network.packet.server.play.SpawnPositionPacket;
import net.minestom.server.network.packet.server.play.SwingAnimationPacket;
import net.minestom.server.network.packet.server.play.SystemChatPacket;
import net.minestom.server.network.packet.server.play.TeamsPacket;
import net.minestom.server.network.packet.server.play.UpdateHealthPacket;
import net.minestom.server.network.packet.server.play.UpdateLightPacket;
import net.minestom.server.network.packet.server.play.UpdateScorePacket;
import net.minestom.server.network.packet.server.play.WindowItemsPacket;
import net.minestom.server.network.packet.server.play.WindowPropertyPacket;
import net.minestom.server.network.packet.server.play.WorldEventPacket;

import java.io.IOException;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;

/**
 * Modern (779) clientbound play packets -> protocol 47 (1.8) packets.
 * 1.8 packet ids and layouts follow ViaVersion/ViaRewind (GPL-3.0, RK_01/RaphiMC and contributors).
 */
final class LegacyPlayS2C {

    private LegacyPlayS2C() { }

    static void handle(LegacySession s, ServerPacket p) throws Exception {
        if (p instanceof JoinGamePacket join) {
            handleJoin(s, join);
        } else if (p instanceof SpawnPositionPacket spawnPos) {
            Point bp = spawnPos.worldPos().blockPosition();
            Wire.Writer w = new Wire.Writer();
            w.writePosition(bp.blockX(), bp.blockY(), bp.blockZ());
            s.sendLegacy(0x05, w.toByteArray());
        } else if (p instanceof ChunkDataPacket chunk) {
            Wire.Writer w = new Wire.Writer();
            LegacyChunks.writeChunkPacket(w, chunk, s.registries(), s.hasSkyLight());
            s.sendLegacy(0x21, w.toByteArray());
        } else if (p instanceof net.minestom.server.network.packet.server.play.UnloadChunkPacket unload) {
            Wire.Writer w = new Wire.Writer();
            LegacyChunks.writeEmptyChunk(w, unload.chunkX(), unload.chunkZ());
            s.sendLegacy(0x21, w.toByteArray());
        } else if (p instanceof UpdateLightPacket) {
            // 1.8 carries light inside chunk data; live light updates are not relayed (documented gap).
        } else if (p instanceof BlockChangePacket bc) {
            Point pos = bc.blockPosition();
            int legacy = LegacyBlocks.legacyStateId(bc.blockStateId());
            Wire.Writer w = new Wire.Writer();
            w.writePosition(pos.blockX(), pos.blockY(), pos.blockZ());
            w.writeVarInt(legacy);
            s.sendLegacy(0x23, w.toByteArray());
        } else if (p instanceof MultiBlockChangePacket mbc) {
            handleMultiBlockChange(s, mbc);
        } else if (p instanceof BlockBreakAnimationPacket bba) {
            Point pos = bba.blockPosition();
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(bba.entityId());
            w.writePosition(pos.blockX(), pos.blockY(), pos.blockZ());
            w.writeByte(bba.destroyStage());
            s.sendLegacy(0x25, w.toByteArray());
        } else if (p instanceof BlockActionPacket ba) {
            Point pos = ba.blockPosition();
            Wire.Writer w = new Wire.Writer();
            w.writePosition(pos.blockX(), pos.blockY(), pos.blockZ());
            w.writeByte(ba.actionId());
            w.writeByte(ba.actionParam());
            Block b = Block.fromBlockId(ba.blockId());
            int legacyId = b == null ? 1 : LegacyBlocks.legacyBlock(b) >> 4;
            w.writeVarInt(legacyId);
            s.sendLegacy(0x24, w.toByteArray());
        } else if (p instanceof SpawnEntityPacket spawn) {
            handleSpawn(s, spawn);
        } else if (p instanceof DestroyEntitiesPacket destroy) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(destroy.entityIds().size());
            for (int id : destroy.entityIds()) {
                w.writeVarInt(id);
                s.entities().remove(id);
            }
            s.sendLegacy(0x13, w.toByteArray());
        } else if (p instanceof EntityTeleportPacket tp) {
            Pos pos = tp.position();
            moveEntityTeleport(s, tp.entityId(), pos.x(), pos.y(), pos.z(), pos.yaw(), pos.pitch(), tp.onGround());
        } else if (p instanceof EntityPositionSyncPacket sync) {
            Point end = sync.position().endPosition();
            moveEntityTeleport(s, sync.entityId(), end.x(), end.y(), end.z(), sync.yaw(), sync.pitch(), sync.onGround());
        } else if (p instanceof EntityPositionPacket ep) {
            applyRelativeMove(s, ep.entityId(), ep.delta(), null, null, ep.onGround());
        } else if (p instanceof EntityPositionAndRotationPacket epr) {
            applyRelativeMove(s, epr.entityId(), epr.delta(), epr.yaw(), epr.pitch(), epr.onGround());
        } else if (p instanceof EntityRotationPacket er) {
            LegacyEntityTracker.TrackedEntity te = s.entities().get(er.entityId());
            if (te != null) {
                te.yaw = er.yaw();
                te.pitch = er.pitch();
                Wire.Writer w = new Wire.Writer();
                w.writeVarInt(er.entityId());
                w.writeByte(angle(er.yaw()));
                w.writeByte(angle(er.pitch()));
                w.writeBoolean(er.onGround());
                s.sendLegacy(0x16, w.toByteArray());
            }
        } else if (p instanceof EntityHeadLookPacket ehl) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(ehl.entityId());
            w.writeByte(angle(ehl.yaw()));
            s.sendLegacy(0x19, w.toByteArray());
        } else if (p instanceof EntityVelocityPacket ev) {
            LegacyEntityTracker.TrackedEntity te = s.entities().get(ev.entityId());
            Vec v = ev.velocity();
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(ev.entityId());
            w.writeShort(clampVelocity(v.x()));
            w.writeShort(clampVelocity(v.y()));
            w.writeShort(clampVelocity(v.z()));
            s.sendLegacy(0x12, w.toByteArray());
        } else if (p instanceof EntityEquipmentPacket eq) {
            for (Map.Entry<net.minestom.server.entity.EquipmentSlot, ItemStack> e : eq.equipments().entrySet()) {
                int legacySlot = switch (e.getKey()) {
                    case MAIN_HAND -> 0;
                    case BOOTS -> 1;
                    case LEGGINGS -> 2;
                    case CHESTPLATE -> 3;
                    case HELMET -> 4;
                    default -> -1;
                };
                if (legacySlot < 0) continue;
                Wire.Writer w = new Wire.Writer();
                w.writeVarInt(eq.entityId());
                w.writeShort(legacySlot);
                LegacyItems.writeSlot(w, e.getValue());
                s.sendLegacy(0x04, w.toByteArray());
            }
        } else if (p instanceof EntityMetaDataPacket md) {
            handleMetadata(s, md);
        } else if (p instanceof EntityStatusPacket es) {
            if ((es.status() & 0xFF) <= 23) {
                Wire.Writer w = new Wire.Writer();
                w.writeInt(es.entityId());
                w.writeByte(es.status());
                s.sendLegacy(0x1A, w.toByteArray());
            }
        } else if (p instanceof SwingAnimationPacket sw) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(sw.entityId());
            w.writeByte(0);
            s.sendLegacy(0x0B, w.toByteArray());
        } else if (p instanceof HitAnimationPacket hit) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(hit.entityId());
            w.writeByte(1);
            s.sendLegacy(0x0B, w.toByteArray());
        } else if (p instanceof EntityAnimationPacket ea) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(ea.entityId());
            w.writeByte(switch (ea.animation()) {
                case LEAVE_BED -> 2;
                case CRITICAL_EFFECT -> 4;
                case MAGICAL_CRITICAL_EFFECT -> 5;
            });
            s.sendLegacy(0x0B, w.toByteArray());
        } else if (p instanceof CollectItemPacket ci) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(ci.collectedEntityId());
            w.writeVarInt(ci.collectorEntityId());
            s.sendLegacy(0x0D, w.toByteArray());
        } else if (p instanceof SetPassengersPacket) {
            // 1.8 has no Set Passengers packet (attached entities use Attach Entity); ignored.
        } else if (p instanceof AttachEntityPacket attach) {
            Wire.Writer w = new Wire.Writer();
            w.writeInt(attach.attachedEntityId());
            w.writeInt(attach.holdingEntityId());
            w.writeBoolean(false);
            s.sendLegacy(0x1B, w.toByteArray());
        } else if (p instanceof PlayerPositionAndLookPacket pos) {
            s.markTeleport(pos.teleportId(), pos.position(), pos.yaw(), pos.pitch());
            Wire.Writer w = new Wire.Writer();
            w.writeDouble(pos.position().x());
            w.writeDouble(pos.position().y());
            w.writeDouble(pos.position().z());
            w.writeFloat(pos.yaw());
            w.writeFloat(pos.pitch());
            w.writeByte(0);
            s.sendLegacy(0x08, w.toByteArray());
            s.sendTeleportConfirm();
        } else if (p instanceof PlayerAbilitiesPacket ab) {
            Wire.Writer w = new Wire.Writer();
            w.writeByte(ab.flags());
            w.writeFloat(ab.flyingSpeed());
            w.writeFloat(ab.walkingSpeed());
            s.sendLegacy(0x39, w.toByteArray());
        } else if (p instanceof UpdateHealthPacket hp) {
            Wire.Writer w = new Wire.Writer();
            w.writeFloat(hp.health());
            w.writeVarInt(hp.food());
            w.writeFloat(hp.foodSaturation());
            s.sendLegacy(0x06, w.toByteArray());
        } else if (p instanceof SetExperiencePacket xp) {
            Wire.Writer w = new Wire.Writer();
            w.writeFloat(xp.percentage());
            w.writeVarInt(xp.level());
            w.writeVarInt(xp.totalExperience());
            s.sendLegacy(0x1F, w.toByteArray());
        } else if (p instanceof HeldItemChangePacket held) {
            Wire.Writer w = new Wire.Writer();
            w.writeByte(held.slot());
            s.sendLegacy(0x09, w.toByteArray());
        } else if (p instanceof SetTimePacket time) {
            Wire.Writer w = new Wire.Writer();
            long ticks = time.gameTime();
            if (!time.clocks().isEmpty()) {
                try {
                    ticks = time.clocks().values().iterator().next().totalTicks();
                } catch (Throwable ignored) {
                }
            }
            w.writeLong(time.gameTime());
            w.writeLong(ticks);
            s.sendLegacy(0x03, w.toByteArray());
        } else if (p instanceof ServerDifficultyPacket diff) {
            s.setDifficulty(diff.difficulty());
            Wire.Writer w = new Wire.Writer();
            w.writeByte(s.difficulty);
            s.sendLegacy(0x41, w.toByteArray());
        } else if (p instanceof net.minestom.server.network.packet.server.play.InitializeWorldBorderPacket wb) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(3);
            w.writeDouble(wb.x());
            w.writeDouble(wb.z());
            w.writeDouble(wb.oldDiameter() / 2.0);
            w.writeDouble(wb.newDiameter() / 2.0);
            w.writeVarInt((int) Math.min(Integer.MAX_VALUE, wb.speed()));
            w.writeVarInt(wb.portalTeleportBoundary());
            w.writeVarInt(wb.warningTime());
            w.writeVarInt(wb.warningBlocks());
            s.sendLegacy(0x44, w.toByteArray());
        } else if (p instanceof net.minestom.server.network.packet.server.play.WorldBorderSizePacket wb) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(0);
            w.writeDouble(wb.diameter() / 2.0);
            s.sendLegacy(0x44, w.toByteArray());
        } else if (p instanceof net.minestom.server.network.packet.server.play.WorldBorderLerpSizePacket wb) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(1);
            w.writeDouble(wb.oldDiameter() / 2.0);
            w.writeDouble(wb.newDiameter() / 2.0);
            w.writeVarInt((int) Math.min(Integer.MAX_VALUE, wb.speed()));
            s.sendLegacy(0x44, w.toByteArray());
        } else if (p instanceof net.minestom.server.network.packet.server.play.WorldBorderCenterPacket wb) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(2);
            w.writeDouble(wb.x());
            w.writeDouble(wb.z());
            s.sendLegacy(0x44, w.toByteArray());
        } else if (p instanceof net.minestom.server.network.packet.server.play.WorldBorderWarningDelayPacket wb) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(4);
            w.writeVarInt(wb.warningTime());
            s.sendLegacy(0x44, w.toByteArray());
        } else if (p instanceof net.minestom.server.network.packet.server.play.WorldBorderWarningReachPacket wb) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(5);
            w.writeVarInt(wb.warningBlocks());
            s.sendLegacy(0x44, w.toByteArray());
        } else if (p instanceof ChangeGameStatePacket gs) {
            Wire.Writer w = new Wire.Writer();
            w.writeByte(gs.reason().ordinal());
            w.writeFloat(gs.value());
            if (gs.reason() == ChangeGameStatePacket.Reason.CHANGE_GAMEMODE) {
                s.gameMode = (byte) (int) gs.value();
            }
            s.sendLegacy(0x2B, w.toByteArray());
        } else if (p instanceof RespawnPacket respawn) {
            s.setDimensionFromSpawnInfo(respawn.playerSpawnInfo());
            s.entities().clear();
            Wire.Writer w = new Wire.Writer();
            w.writeInt(s.dimension);
            w.writeByte(s.difficulty);
            w.writeByte(s.gameMode);
            w.writeString("default");
            s.sendLegacy(0x07, w.toByteArray());
        } else if (p instanceof KeepAlivePacket ka) {
            s.lastKeepAliveId = ka.id();
            if (Boolean.getBoolean("lattice.via.debug")) {
                System.out.println("[lattice] via: S2C keepalive id=" + ka.id());
            }
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt((int) ka.id());
            s.sendLegacy(0x00, w.toByteArray());
        } else if (p instanceof SystemChatPacket chat) {
            s.sendChat(chat.message(), chat.overlay() ? 2 : 1);
        } else if (p instanceof DisguisedChatPacket chat) {
            s.sendChat(chat.message(), 0);
        } else if (p instanceof PlayerChatMessagePacket chat) {
            Component content = chat.unsignedContent() != null ? chat.unsignedContent()
                    : Component.text(chat.messageBody().content());
            s.sendChat(content, 0);
        } else if (p instanceof ActionBarPacket bar) {
            s.sendChat(bar.text(), 2);
        } else if (p instanceof SetTitleTextPacket title) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(0);
            w.writeString(LegacyComponents.json(title.title()));
            s.sendLegacy(0x45, w.toByteArray());
        } else if (p instanceof SetTitleSubTitlePacket sub) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(1);
            w.writeString(LegacyComponents.json(sub.subtitle()));
            s.sendLegacy(0x45, w.toByteArray());
        } else if (p instanceof SetTitleTimePacket t) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(2);
            w.writeInt(t.fadeIn());
            w.writeInt(t.stay());
            w.writeInt(t.fadeOut());
            s.sendLegacy(0x45, w.toByteArray());
        } else if (p instanceof ClearTitlesPacket ct) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(ct.reset() ? 4 : 3);
            s.sendLegacy(0x45, w.toByteArray());
        } else if (p instanceof PlayerListHeaderAndFooterPacket hf) {
            Wire.Writer w = new Wire.Writer();
            w.writeString(LegacyComponents.json(hf.header()));
            w.writeString(LegacyComponents.json(hf.footer()));
            s.sendLegacy(0x47, w.toByteArray());
        } else if (p instanceof PlayerInfoUpdatePacket info) {
            handlePlayerInfo(s, info);
        } else if (p instanceof PlayerInfoRemovePacket remove) {
            s.removeFromTab(remove.uuids());
        } else if (p instanceof ScoreboardObjectivePacket obj) {
            Wire.Writer w = new Wire.Writer();
            w.writeString(obj.objectiveName());
            w.writeByte(obj.mode());
            if (obj.mode() == 0 || obj.mode() == 2) {
                w.writeString(LegacyComponents.legacy(obj.objectiveValue(), 32));
                w.writeString("integer");
            }
            s.sendLegacy(0x3B, w.toByteArray());
        } else if (p instanceof DisplayScoreboardPacket disp) {
            Wire.Writer w = new Wire.Writer();
            w.writeByte(disp.position());
            w.writeString(disp.scoreName());
            s.sendLegacy(0x3D, w.toByteArray());
        } else if (p instanceof UpdateScorePacket score) {
            Wire.Writer w = new Wire.Writer();
            w.writeByte(0);
            w.writeString(score.entityName());
            w.writeString(score.objectiveName());
            w.writeVarInt(score.score());
            s.sendLegacy(0x3C, w.toByteArray());
        } else if (p instanceof ResetScorePacket reset) {
            if (reset.objective() != null) {
                Wire.Writer w = new Wire.Writer();
                w.writeByte(1);
                w.writeString(reset.owner());
                w.writeString(reset.objective());
                s.sendLegacy(0x3C, w.toByteArray());
            }
        } else if (p instanceof net.minestom.server.network.packet.server.play.TabCompletePacket tab) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(tab.matches().size());
            for (net.minestom.server.network.packet.server.play.TabCompletePacket.Match m : tab.matches()) {
                w.writeString(m.match());
            }
            s.sendLegacy(0x3A, w.toByteArray());
        } else if (p instanceof net.minestom.server.network.packet.server.common.ResourcePackPushPacket rp) {
            Wire.Writer w = new Wire.Writer();
            w.writeString(rp.url());
            w.writeString(rp.hash() == null ? "" : rp.hash());
            s.sendLegacy(0x48, w.toByteArray());
        } else if (p instanceof TeamsPacket team) {
            handleTeam(s, team);
        } else if (p instanceof BossBarPacket bar) {
            handleBossBar(s, bar);
        } else if (p instanceof OpenWindowPacket open) {
            handleOpenWindow(s, open);
        } else if (p instanceof CloseWindowPacket close) {
            Wire.Writer w = new Wire.Writer();
            w.writeByte(close.windowId());
            s.sendLegacy(0x2E, w.toByteArray());
        } else if (p instanceof WindowItemsPacket items) {
            handleWindowItems(s, items);
        } else if (p instanceof SetSlotPacket slot) {
            if (slot.windowId() == 0 && slot.slot() == 45) return;
            s.stateId = slot.stateId();
            Wire.Writer w = new Wire.Writer();
            w.writeByte(slot.windowId());
            w.writeShort(slot.slot());
            LegacyItems.writeSlot(w, slot.itemStack());
            s.sendLegacy(0x2F, w.toByteArray());
        } else if (p instanceof net.minestom.server.network.packet.server.play.SetPlayerInventorySlotPacket slot) {
            int at = slot.slot();
            if (at < 0 || at > 39) return; // 40 is the off hand
            // 1.8 takes window 0 only for the hotbar while another window is open; the rest goes by that window
            boolean open = s.openWindowId != 0 && at >= 9 && at < 36;
            Wire.Writer w = new Wire.Writer();
            w.writeByte(open ? s.openWindowId : 0);
            w.writeShort(at < 9 ? 36 + at : at >= 36 ? 44 - at : open ? s.openWindowSlots + at - 9 : at);
            LegacyItems.writeSlot(w, slot.itemStack());
            s.sendLegacy(0x2F, w.toByteArray());
        } else if (p instanceof SetCursorItemPacket cursor) {
            Wire.Writer w = new Wire.Writer();
            w.writeByte(-1);
            w.writeShort(-1);
            LegacyItems.writeSlot(w, cursor.itemStack());
            s.sendLegacy(0x2F, w.toByteArray());
        } else if (p instanceof WindowPropertyPacket prop) {
            Wire.Writer w = new Wire.Writer();
            w.writeByte(prop.windowId());
            w.writeShort(prop.property());
            w.writeShort(prop.value());
            s.sendLegacy(0x31, w.toByteArray());
        } else if (p instanceof net.minestom.server.network.packet.server.play.ChunkBatchFinishedPacket finished) {
            // A modern client acknowledges every chunk batch; 1.8 has no equivalent, so the proxy acks for it.
            s.modern().writeClient(net.minestom.server.network.ConnectionState.PLAY,
                    new net.minestom.server.network.packet.client.play.ClientChunkBatchReceivedPacket(9.0f));
        } else if (p instanceof net.minestom.server.network.packet.server.play.ChunkBatchStartPacket) {
            // ignored
        } else if (p instanceof SoundEffectPacket sound) {
            sendSound(s, sound.soundEvent(), sound.origin(), sound.volume(), sound.pitch());
        } else if (p instanceof EntitySoundEffectPacket sound) {
            LegacyEntityTracker.TrackedEntity te = s.entities().get(sound.entityId());
            if (te != null && te.spawned) {
                sendSound(s, sound.soundEvent(), new Vec(te.x, te.y, te.z), sound.volume(), sound.pitch());
            }
        } else if (p instanceof ParticlePacket particle) {
            sendParticle(s, particle);
        } else if (p instanceof WorldEventPacket ev) {
            Point pos = ev.position();
            Wire.Writer w = new Wire.Writer();
            w.writeInt(ev.effectId());
            w.writePosition(pos.blockX(), pos.blockY(), pos.blockZ());
            w.writeInt(ev.data());
            w.writeBoolean(ev.disableRelativeVolume());
            s.sendLegacy(0x28, w.toByteArray());
        } else if (p instanceof net.minestom.server.network.packet.server.play.EntityEffectPacket effect) {
            int effectId = legacyEffectId(effect.potion().effect().key().value());
            if (effectId > 0) {
                Wire.Writer w = new Wire.Writer();
                w.writeVarInt(effect.entityId());
                w.writeByte(effectId);
                w.writeByte(effect.potion().amplifier());
                w.writeVarInt(effect.potion().duration());
                w.writeBoolean(effect.potion().isAmbient());
                s.sendLegacy(0x1D, w.toByteArray());
            }
        } else if (p instanceof net.minestom.server.network.packet.server.play.RemoveEntityEffectPacket effect) {
            int effectId = legacyEffectId(effect.potionEffect().key().value());
            if (effectId > 0) {
                Wire.Writer w = new Wire.Writer();
                w.writeVarInt(effect.entityId());
                w.writeByte(effectId);
                s.sendLegacy(0x1E, w.toByteArray());
            }
        } else if (p instanceof net.minestom.server.network.packet.server.play.EntityAttributesPacket attributes) {
            handleAttributes(s, attributes);
        } else if (p instanceof net.minestom.server.network.packet.server.play.CameraPacket camera) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(camera.cameraId());
            s.sendLegacy(0x43, w.toByteArray());
        } else if (p instanceof SetCooldownPacket cooldown) {
            maybeCooldownIndicator(s, cooldown);
        } else if (p instanceof ExplosionPacket explosion) {
            // Block updates and sounds arrive separately; send a minimal 1.8 explosion particle/knockback event.
            Wire.Writer w = new Wire.Writer();
            Point c = explosion.center();
            w.writeFloat((float) c.x());
            w.writeFloat((float) c.y());
            w.writeFloat((float) c.z());
            w.writeFloat(explosion.radius());
            w.writeInt(0); // affected block records
            w.writeFloat(0f);
            w.writeFloat(0f);
            w.writeFloat(0f);
            s.sendLegacy(0x27, w.toByteArray());
        }
    }

    /** The id 1.8 gives its own sprint modifier; under any other id the client would add a second one. */
    private static final java.util.UUID SPRINT = java.util.UUID.fromString("662A6B8D-DA3E-4C1C-8813-96EA6097278D");

    /** Speed, slowness, sprinting and extra hearts: a 1.8 client takes them from here, not from the effect. */
    private static void handleAttributes(LegacySession s,
            net.minestom.server.network.packet.server.play.EntityAttributesPacket packet) throws IOException {
        Wire.Writer w = new Wire.Writer();
        int count = 0;
        for (var property : packet.properties()) {
            String key = switch (property.attribute().key().value()) {
                case "movement_speed" -> "generic.movementSpeed";
                case "max_health" -> "generic.maxHealth";
                case "attack_damage" -> "generic.attackDamage";
                case "knockback_resistance" -> "generic.knockbackResistance";
                case "follow_range" -> "generic.followRange";
                default -> null;
            };
            if (key == null) continue;
            count++;
            w.writeString(key);
            w.writeDouble(property.value());
            w.writeVarInt(property.modifiers().size());
            for (var m : property.modifiers()) {
                java.util.UUID id = m.id().value().equals("sprinting") ? SPRINT
                        : java.util.UUID.nameUUIDFromBytes(m.id().asString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                w.writeLong(id.getMostSignificantBits());
                w.writeLong(id.getLeastSignificantBits());
                w.writeDouble(m.amount());
                w.writeByte(m.operation().ordinal());
            }
        }
        if (count == 0) return;
        Wire.Writer head = new Wire.Writer();
        head.writeVarInt(packet.entityId());
        head.writeInt(count);
        head.writeBytes(w.toByteArray());
        s.sendLegacy(0x20, head.toByteArray());
    }

    private static void handleJoin(LegacySession s, JoinGamePacket join) throws IOException {
        s.playerEntityId = join.entityId();
        s.setDimensionFromSpawnInfo(join.playerSpawnInfo());
        s.entities().track(join.entityId(), "minecraft:player");
        Wire.Writer w = new Wire.Writer();
        w.writeInt(join.entityId());
        int gm = s.gameMode & 7;
        if (join.isHardcore()) gm |= 8;
        w.writeByte(gm);
        w.writeByte(s.dimension);
        w.writeByte(s.difficulty);
        w.writeByte(Math.min(255, Math.max(0, join.maxPlayers())));
        w.writeString("default");
        w.writeBoolean(join.reducedDebugInfo());
        s.sendLegacy(0x01, w.toByteArray());
    }

    private static void handleMultiBlockChange(LegacySession s, MultiBlockChangePacket mbc) throws IOException {
        long packed = mbc.chunkSectionPosition();
        int chunkX = (int) (packed >> 42);
        int chunkZ = (int) ((packed >> 20) & 0x3FFFFF);
        int section = (int) (packed & 0xFFFFF);
        for (long entry : mbc.blocks()) {
            int index = (int) (entry & 0xFFF);
            int modernState = (int) (entry >>> 12);
            int x = (chunkX << 4) + ((index >> 8) & 15);
            int y = (section << 4) + (index & 15);
            int z = (chunkZ << 4) + ((index >> 4) & 15);
            Wire.Writer w = new Wire.Writer();
            w.writePosition(x, y, z);
            w.writeVarInt(LegacyBlocks.legacyStateId(modernState));
            s.sendLegacy(0x23, w.toByteArray());
        }
    }

    private static void handleSpawn(LegacySession s, SpawnEntityPacket spawn) throws IOException {
        String key = spawn.type().key().value();
        LegacyEntityTracker.TrackedEntity te = s.entities().track(spawn.entityId(), key);
        Pos pos = spawn.position();
        te.x = pos.x();
        te.y = pos.y();
        te.z = pos.z();
        te.yaw = pos.yaw();
        te.pitch = pos.pitch();
        te.spawned = true;

        if (key.equals("player") || key.equals("minecraft:player")) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(spawn.entityId());
            w.writeUuid(spawn.uuid());
            w.writeFixedPosition(pos.x(), pos.y(), pos.z());
            w.writeByte(angle(pos.yaw()));
            w.writeByte(angle(pos.pitch()));
            w.writeShort(0);
            w.writeByte(0x7F);
            s.sendLegacy(0x0C, w.toByteArray());
        } else if (te.legacyType == 2) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(spawn.entityId());
            w.writeFixedPosition(pos.x(), pos.y(), pos.z());
            w.writeShort(1);
            s.sendLegacy(0x11, w.toByteArray());
        } else if (te.living && te.legacyType <= 127) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(spawn.entityId());
            w.writeByte(te.legacyType);
            w.writeFixedPosition(pos.x(), pos.y(), pos.z());
            w.writeByte(angle(pos.yaw()));
            w.writeByte(angle(pos.pitch()));
            w.writeByte(angle(spawn.headRot()));
            Vec v = spawn.velocity();
            w.writeShort(clampVelocity(v.x()));
            w.writeShort(clampVelocity(v.y()));
            w.writeShort(clampVelocity(v.z()));
            w.writeByte(0x7F);
            s.sendLegacy(0x0F, w.toByteArray());
        } else if (te.legacyType == 9) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(spawn.entityId());
            w.writeString("Kebab");
            w.writePosition(pos.blockX(), pos.blockY(), pos.blockZ());
            w.writeByte(0);
            s.sendLegacy(0x10, w.toByteArray());
        } else {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(spawn.entityId());
            w.writeByte(te.legacyType & 0xFF);
            w.writeFixedPosition(pos.x(), pos.y(), pos.z());
            w.writeByte(angle(pos.pitch()));
            w.writeByte(angle(pos.yaw()));
            int data = spawn.data();
            w.writeInt(data);
            if (data > 0) {
                Vec v = spawn.velocity();
                w.writeShort(clampVelocity(v.x()));
                w.writeShort(clampVelocity(v.y()));
                w.writeShort(clampVelocity(v.z()));
            }
            s.sendLegacy(0x0E, w.toByteArray());
            Vec v = spawn.velocity();
            if (data <= 0 && (v.x() != 0 || v.y() != 0 || v.z() != 0)) {
                Wire.Writer vel = new Wire.Writer();
                vel.writeVarInt(spawn.entityId());
                vel.writeShort(clampVelocity(v.x()));
                vel.writeShort(clampVelocity(v.y()));
                vel.writeShort(clampVelocity(v.z()));
                s.sendLegacy(0x12, vel.toByteArray());
            }
        }
    }

    private static void handleMetadata(LegacySession s, EntityMetaDataPacket md) throws IOException {
        LegacyEntityTracker.TrackedEntity te = s.entities().get(md.entityId());
        if (te == null) return;
        Map<Integer, Metadata.Entry<?>> entries = md.entries();
        boolean isPlayer = te.typeKey.equals("player") || te.typeKey.equals("minecraft:player");
        boolean isItem = te.typeKey.equals("item") || te.typeKey.equals("minecraft:item");
        boolean hasFlags = false;
        for (Map.Entry<Integer, Metadata.Entry<?>> e : entries.entrySet()) {
            int idx = e.getKey();
            Object v = e.getValue().value();
            if (idx == 0 && v instanceof Byte b) {
                te.flags = b & 0xFF;
                hasFlags = true;
            } else if (idx == 8 && te.living && v instanceof Byte b) {
                te.usingItem = (b & 1) != 0;
                hasFlags = true;
            }
        }
        int legacyFlags = te.flags & (0x01 | 0x02 | 0x08 | 0x20);
        if (te.usingItem) legacyFlags |= 0x10;

        Wire.Writer w = new Wire.Writer();
        w.writeVarInt(md.entityId());
        if (hasFlags) {
            w.writeByte((0 << 5) | 0);
            w.writeByte(legacyFlags);
        }
        for (Map.Entry<Integer, Metadata.Entry<?>> e : entries.entrySet()) {
            int idx = e.getKey();
            Object v = e.getValue().value();
            if (idx == 1 && v instanceof Integer air) {
                writeMeta(w, 1, 1, (short) air.intValue());
            } else if (idx == 2) {
                if (v instanceof Component c) {
                    writeMeta(w, 2, 4, LegacyComponents.legacy(c));
                } else if (v == null) {
                    writeMeta(w, 2, 4, "");
                }
            } else if (idx == 3 && v instanceof Boolean b) {
                writeMeta(w, 3, 0, (byte) (b ? 1 : 0));
            } else if (idx == 4 && v instanceof Boolean b) {
                writeMeta(w, 4, 0, (byte) (b ? 1 : 0));
            } else if (idx == 8 && isItem && v instanceof ItemStack stack) {
                w.writeByte((5 << 5) | 10);
                LegacyItems.writeSlot(w, stack);
            } else if (idx == 9 && te.living && v instanceof Float f) {
                writeMeta(w, 6, 3, f);
            } else if (idx == 11 && te.living && v instanceof Boolean b) {
                writeMeta(w, 8, 0, (byte) (b ? 1 : 0));
            } else if (idx == 12 && te.living && v instanceof Integer n) {
                writeMeta(w, 9, 0, (byte) (n.intValue() & 0xFF));
            } else if (idx == 16 && isPlayer && v instanceof Byte b) {
                writeMeta(w, 10, 0, b);
            }
        }
        w.writeByte(0x7F);
        s.sendLegacy(0x1C, w.toByteArray());
    }

    private static void writeMeta(Wire.Writer w, int index, int type, Object value) {
        w.writeByte((type << 5) | (index & 0x1F));
        switch (type) {
            case 0 -> w.writeByte(((Number) value).intValue());
            case 1 -> w.writeShort(((Number) value).shortValue());
            case 2 -> w.writeInt(((Number) value).intValue());
            case 3 -> w.writeFloat(((Number) value).floatValue());
            case 4 -> w.writeString(String.valueOf(value));
            default -> { }
        }
    }

    private static void handlePlayerInfo(LegacySession s, PlayerInfoUpdatePacket info) throws IOException {
        var actions = info.actions();
        var entries = info.entries();
        if (actions.contains(PlayerInfoUpdatePacket.Action.ADD_PLAYER)) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(0);
            w.writeVarInt(entries.size());
            for (PlayerInfoUpdatePacket.Entry e : entries) {
                w.writeUuid(e.uuid());
                w.writeString(e.username() == null ? "" : e.username());
                w.writeVarInt(e.properties().size());
                for (PlayerInfoUpdatePacket.Property prop : e.properties()) {
                    w.writeString(prop.name());
                    w.writeString(prop.value());
                    if (prop.signature() != null) {
                        w.writeBoolean(true);
                        w.writeString(prop.signature());
                    } else {
                        w.writeBoolean(false);
                    }
                }
                w.writeVarInt(e.gameMode() == null ? 0 : e.gameMode().ordinal());
                w.writeVarInt(e.latency());
                if (e.displayName() != null) {
                    w.writeBoolean(true);
                    w.writeString(LegacyComponents.json(e.displayName()));
                } else {
                    w.writeBoolean(false);
                }
            }
            s.sendLegacy(0x38, w.toByteArray());
            // 1.8 has no unlisted entries: once the client has the skin, the name comes off the tab list again
            if (actions.contains(PlayerInfoUpdatePacket.Action.UPDATE_LISTED)) {
                List<java.util.UUID> hidden = new ArrayList<>();
                for (PlayerInfoUpdatePacket.Entry e : entries) if (!e.listed()) hidden.add(e.uuid());
                if (!hidden.isEmpty()) s.removeFromTabLater(hidden);
            }
        }
        if (actions.contains(PlayerInfoUpdatePacket.Action.UPDATE_GAME_MODE)) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(1);
            w.writeVarInt(entries.size());
            for (PlayerInfoUpdatePacket.Entry e : entries) {
                w.writeUuid(e.uuid());
                w.writeVarInt(e.gameMode() == null ? 0 : e.gameMode().ordinal());
            }
            s.sendLegacy(0x38, w.toByteArray());
        }
        if (actions.contains(PlayerInfoUpdatePacket.Action.UPDATE_LATENCY)) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(2);
            w.writeVarInt(entries.size());
            for (PlayerInfoUpdatePacket.Entry e : entries) {
                w.writeUuid(e.uuid());
                w.writeVarInt(e.latency());
            }
            s.sendLegacy(0x38, w.toByteArray());
        }
        if (actions.contains(PlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME)) {
            Wire.Writer w = new Wire.Writer();
            w.writeVarInt(3);
            w.writeVarInt(entries.size());
            for (PlayerInfoUpdatePacket.Entry e : entries) {
                w.writeUuid(e.uuid());
                if (e.displayName() != null) {
                    w.writeBoolean(true);
                    w.writeString(LegacyComponents.json(e.displayName()));
                } else {
                    w.writeBoolean(false);
                }
            }
            s.sendLegacy(0x38, w.toByteArray());
        }
    }

    private static void handleTeam(LegacySession s, TeamsPacket team) throws IOException {
        Wire.Writer w = new Wire.Writer();
        w.writeString(team.teamName());
        TeamsPacket.Action action = team.action();
        if (action instanceof TeamsPacket.CreateTeamAction create) {
            w.writeByte(0);
            writeTeamSettings(w, create.settings());
            w.writeVarInt(create.entities().size());
            for (String e : create.entities()) w.writeString(e);
        } else if (action instanceof TeamsPacket.RemoveTeamAction) {
            w.writeByte(1);
        } else if (action instanceof TeamsPacket.UpdateTeamAction update) {
            w.writeByte(2);
            writeTeamSettings(w, update.settings());
        } else if (action instanceof TeamsPacket.AddEntitiesToTeamAction add) {
            w.writeByte(3);
            w.writeVarInt(add.entities().size());
            for (String e : add.entities()) w.writeString(e);
        } else if (action instanceof TeamsPacket.RemoveEntitiesToTeamAction remove) {
            w.writeByte(4);
            w.writeVarInt(remove.entities().size());
            for (String e : remove.entities()) w.writeString(e);
        } else {
            return;
        }
        s.sendLegacy(0x3E, w.toByteArray());
    }

    private static void writeTeamSettings(Wire.Writer w, TeamsPacket.Settings settings) {
        // plain strings here, unlike chat; the name takes its colour from the end of the prefix
        String code = settings.color() == null ? "" : "\u00a7" + Integer.toHexString(settings.color().ordinal());
        String prefix = LegacyComponents.legacy(settings.teamPrefix(), 16 - code.length());
        w.writeString(LegacyComponents.legacy(settings.displayName(), 32));
        w.writeString(prefix.endsWith(code) ? prefix : prefix + code);
        w.writeString(LegacyComponents.legacy(settings.teamSuffix(), 16));
        // 1.8 friendly fire: 0 = always, 1 = never, 2 = only own team? Use never when bit 0 is unset.
        boolean allowFriendly = (settings.friendlyFlags() & 1) != 0;
        w.writeByte(allowFriendly ? 0 : 1);
        w.writeString(switch (settings.nameTagVisibility()) {
            case ALWAYS -> "always";
            case NEVER -> "never";
            case HIDE_FOR_OTHER_TEAMS -> "hideForOtherTeams";
            case HIDE_FOR_OWN_TEAM -> "hideForOwnTeam";
        });
        int color = settings.color() == null ? 16 : settings.color().ordinal();
        w.writeByte(color);
    }

    private static void handleBossBar(LegacySession s, BossBarPacket bar) throws IOException {
        UUID_Action:
        {
            if (bar.action() instanceof BossBarPacket.AddAction add) {
                LegacyBossBar b = s.bossBar(bar.uuid(), true);
                b.setTitle(add.title());
                b.setHealth(add.health());
                b.show();
                break UUID_Action;
            } else if (bar.action() instanceof BossBarPacket.RemoveAction) {
                s.removeBossBar(bar.uuid());
            } else if (bar.action() instanceof BossBarPacket.UpdateHealthAction health) {
                LegacyBossBar b = s.bossBar(bar.uuid(), false);
                if (b != null) b.setHealth(health.health());
            } else if (bar.action() instanceof BossBarPacket.UpdateTitleAction title) {
                LegacyBossBar b = s.bossBar(bar.uuid(), false);
                if (b != null) b.setTitle(title.title());
            }
        }
    }

    private static void handleOpenWindow(LegacySession s, OpenWindowPacket open) throws IOException {
        int type = open.windowType();
        String legacyType = "minecraft:chest";
        int slots = 27;
        switch (type) {
            case 0 -> { legacyType = "minecraft:chest"; slots = 9; }
            case 1 -> { legacyType = "minecraft:chest"; slots = 18; }
            case 2 -> { legacyType = "minecraft:chest"; slots = 27; }
            case 3 -> { legacyType = "minecraft:chest"; slots = 36; }
            case 4 -> { legacyType = "minecraft:chest"; slots = 45; }
            case 5 -> { legacyType = "minecraft:chest"; slots = 54; }
            case 6, 7 -> { legacyType = "minecraft:crafting_table"; slots = 10; }
            case 8 -> { legacyType = "minecraft:chest"; slots = 27; }
            case 9 -> { legacyType = "minecraft:anvil"; slots = 3; }
            case 10 -> { legacyType = "minecraft:beacon"; slots = 1; }
            case 12 -> { legacyType = "minecraft:brewing_stand"; slots = 5; }
            case 13 -> { legacyType = "minecraft:crafting_table"; slots = 10; }
            case 14 -> { legacyType = "minecraft:enchanting_table"; slots = 2; }
            case 15, 22 -> { legacyType = "minecraft:furnace"; slots = 3; }
            case 16 -> { legacyType = "minecraft:chest"; slots = 27; }
            case 17 -> { legacyType = "minecraft:hopper"; slots = 5; }
            case 20, 21 -> { legacyType = "minecraft:chest"; slots = 27; }
            default -> { legacyType = "minecraft:chest"; slots = 27; }
        }
        s.openWindowId = open.windowId();
        s.openWindowType = type;
        s.openWindowSlots = slots;
        Wire.Writer w = new Wire.Writer();
        w.writeByte(open.windowId());
        w.writeString(legacyType);
        w.writeString(LegacyComponents.json(open.title()));
        w.writeByte(slots);
        s.sendLegacy(0x2D, w.toByteArray());
    }

    private static void handleWindowItems(LegacySession s, WindowItemsPacket items) throws IOException {
        s.stateId = items.stateId();
        List<ItemStack> list = items.items();
        int count = list.size();
        if (items.windowId() == 0) count = Math.min(45, count);
        else if (s.openWindowId == items.windowId() && s.openWindowSlots > 0) {
            count = Math.min(count, s.openWindowSlots + 36);
        }
        Wire.Writer w = new Wire.Writer();
        w.writeByte(items.windowId());
        w.writeShort(count);
        for (int i = 0; i < count; i++) {
            LegacyItems.writeSlot(w, list.get(i));
        }
        s.sendLegacy(0x30, w.toByteArray());
    }

    private static void moveEntityTeleport(LegacySession s, int entityId, double x, double y, double z,
                                           float yaw, float pitch, boolean onGround) throws IOException {
        LegacyEntityTracker.TrackedEntity te = s.entities().get(entityId);
        if (te != null) {
            te.x = x; te.y = y; te.z = z; te.yaw = yaw; te.pitch = pitch;
        }
        Wire.Writer w = new Wire.Writer();
        w.writeVarInt(entityId);
        w.writeFixedPosition(x, y, z);
        w.writeByte(angle(yaw));
        w.writeByte(angle(pitch));
        w.writeBoolean(onGround);
        s.sendLegacy(0x18, w.toByteArray());
    }

    private static void applyRelativeMove(LegacySession s, int entityId, net.minestom.server.network.packet.server.play.data.VecDelta delta,
                                          Float yaw, Float pitch, boolean onGround) throws IOException {
        LegacyEntityTracker.TrackedEntity te = s.entities().get(entityId);
        if (te == null) return;
        double dx = 0, dy = 0, dz = 0;
        if (delta instanceof net.minestom.server.network.packet.server.play.data.VecDelta.Linear l) {
            dx = l.deltaX() / 4096.0;
            dy = l.deltaY() / 4096.0;
            dz = l.deltaZ() / 4096.0;
        } else if (delta instanceof net.minestom.server.network.packet.server.play.data.VecDelta.Stepped st) {
            for (var step : st.steps()) {
                dx += step.deltaX() / 4096.0;
                dy += step.deltaY() / 4096.0;
                dz += step.deltaZ() / 4096.0;
            }
        }
        te.x += dx; te.y += dy; te.z += dz;
        if (yaw != null) te.yaw = yaw;
        if (pitch != null) te.pitch = pitch;
        moveEntityTeleport(s, entityId, te.x, te.y, te.z, te.yaw, te.pitch, onGround);
    }

    private static byte angle(float degrees) {
        return (byte) (degrees * 256.0f / 360.0f);
    }

    private static short clampVelocity(double v) {
        double scaled = v * 8000.0;
        if (Math.abs(v) > 10) scaled = v; // already in protocol units
        if (scaled > Short.MAX_VALUE) scaled = Short.MAX_VALUE;
        if (scaled < Short.MIN_VALUE) scaled = Short.MIN_VALUE;
        return (short) Math.round(scaled);
    }

    private static void sendSound(LegacySession s, net.minestom.server.sound.SoundEvent event, Point origin,
                                  float volume, float pitch) throws IOException {
        String legacy = legacySoundName(event.key().value());
        if (legacy == null) return;
        Wire.Writer w = new Wire.Writer();
        w.writeString(legacy);
        w.writeInt((int) (origin.x() * 8.0));
        w.writeInt((int) (origin.y() * 8.0));
        w.writeInt((int) (origin.z() * 8.0));
        w.writeFloat(volume);
        w.writeFloat(pitch);
        s.sendLegacy(0x29, w.toByteArray());
    }

    private static String legacySoundName(String key) {
        String base = key.startsWith("minecraft:") ? key.substring(10) : key;
        return switch (base) {
            case "block.note_block.harp", "block.note_block.basedrum", "block.note_block.bass",
                 "block.note_block.bell", "block.note_block.chime", "block.note_block.flute",
                 "block.note_block.guitar", "block.note_block.xylophone", "block.note_block.iron_xylophone",
                 "block.note_block.cow_bell", "block.note_block.didgeridoo", "block.note_block.bit",
                 "block.note_block.banjo", "block.note_block.pling" -> "note.harp";
            case "block.note_block.snare" -> "note.snare";
            case "block.note_block.hat" -> "note.hat";
            case "entity.player.levelup" -> "random.levelup";
            case "entity.player.hurt" -> "game.player.hurt";
            case "entity.player.hurt_small" -> "game.player.hurt";
            case "entity.player.death" -> "game.player.die";
            case "entity.player.big_fall" -> "game.player.hurt.fall.big";
            case "entity.player.small_fall" -> "game.player.hurt.fall.small";
            case "entity.player.attack.nodamage" -> "random.successful_hit";
            case "entity.player.attack.crit" -> "random.successful_hit";
            case "entity.player.attack.sweep" -> "random.successful_hit";
            case "entity.experience_orb.pickup" -> "random.orb";
            case "entity.item.pickup" -> "random.pop";
            case "entity.item.break" -> "random.break";
            case "entity.arrow.shoot" -> "random.bow";
            case "entity.arrow.hit" -> "random.bowhit";
            case "entity.arrow.hit_player" -> "random.successful_hit";
            case "entity.generic.explode" -> "random.explode";
            case "entity.generic.extinguish_fire" -> "random.fizz";
            case "entity.generic.splash" -> "game.player.swim.splash";
            case "entity.generic.eat" -> "random.eat";
            case "block.chest.open" -> "random.chestopen";
            case "block.chest.close" -> "random.chestclosed";
            case "block.chest.locked" -> "random.door_close";
            case "block.wooden_button.click_on", "block.stone_button.click_on", "ui.button.click" -> "random.click";
            case "block.wooden_button.click_off", "block.stone_button.click_off" -> "random.click";
            case "block.anvil.use" -> "random.anvil_use";
            case "block.anvil.break" -> "random.anvil_break";
            case "block.anvil.land" -> "random.anvil_land";
            case "block.glass.break" -> "dig.glass";
            case "block.stone.break" -> "dig.stone";
            case "block.grass.break" -> "dig.grass";
            case "block.wood.break" -> "dig.wood";
            case "block.gravel.break" -> "dig.gravel";
            case "block.sand.break" -> "dig.sand";
            case "block.cloth.break" -> "dig.cloth";
            case "block.stone.place" -> "dig.stone";
            case "block.wood.place" -> "dig.wood";
            case "block.grass.place" -> "dig.grass";
            case "block.gravel.place" -> "dig.gravel";
            case "block.sand.place" -> "dig.sand";
            case "block.cloth.place" -> "dig.cloth";
            case "block.glass.place" -> "dig.glass";
            case "block.stone.step" -> "step.stone";
            case "block.grass.step" -> "step.grass";
            case "block.wood.step" -> "step.wood";
            case "block.gravel.step" -> "step.gravel";
            case "block.sand.step" -> "step.sand";
            case "block.cloth.step" -> "step.cloth";
            case "block.snow.step" -> "step.snow";
            case "block.ladder.step" -> "step.ladder";
            case "entity.enderman.teleport" -> "mob.endermen.portal";
            case "entity.enderman.ambient" -> "mob.endermen.idle";
            case "entity.enderman.hurt" -> "mob.endermen.hit";
            case "entity.blaze.hurt" -> "mob.blaze.hit";
            case "entity.blaze.ambient" -> "mob.blaze.breathe";
            case "entity.firework_rocket.launch" -> "fireworks.launch";
            case "entity.firework_rocket.twinkle" -> "fireworks.twinkle";
            case "entity.firework_rocket.blast" -> "fireworks.blast";
            case "entity.tnt.primed" -> "creeper.primed";
            case "entity.creeper.primed" -> "creeper.primed";
            case "entity.lightning_bolt.thunder" -> "ambient.weather.thunder";
            case "entity.lightning_bolt.impact" -> "ambient.weather.thunder";
            case "entity.ender_pearl.throw" -> "random.bow";
            case "entity.snowball.throw" -> "random.bow";
            case "entity.egg.throw" -> "random.bow";
            case "entity.fishing_hook.retrieve" -> "random.bow";
            case "entity.fishing_hook.splash" -> "random.splash";
            case "entity.generic.drink" -> "random.drink";
            case "entity.player.burp" -> "random.burp";
            case "entity.chicken.egg" -> "mob.chicken.plop";
            case "entity.sheep.shear" -> "mob.sheep.shear";
            case "block.piston.extend" -> "tile.piston.out";
            case "block.piston.contract" -> "tile.piston.in";
            case "block.fence_gate.open" -> "random.door_open";
            case "block.fence_gate.close" -> "random.door_close";
            case "block.wooden_door.open", "block.wooden_door.close" -> "random.door_open";
            case "block.iron_door.open" -> "random.door_open";
            case "block.iron_door.close" -> "random.door_close";
            case "block.end_portal.spawn" -> "mob.endermen.portal";
            case "block.end_portal_frame.fill" -> "block.end_portal_frame.fill";
            case "block.portal.trigger" -> "portal.trigger";
            case "block.portal.ambient" -> "portal.portal";
            case "block.portal.travel" -> "portal.travel";
            case "entity.zombie.ambient" -> "mob.zombie.say";
            case "entity.zombie.hurt" -> "mob.zombie.hurt";
            case "entity.zombie.death" -> "mob.zombie.death";
            case "entity.skeleton.ambient" -> "mob.skeleton.say";
            case "entity.skeleton.hurt" -> "mob.skeleton.hurt";
            case "entity.skeleton.death" -> "mob.skeleton.death";
            case "entity.spider.ambient" -> "mob.spider.say";
            case "entity.spider.hurt" -> "mob.spider.say";
            case "entity.spider.death" -> "mob.spider.death";
            case "entity.creeper.ambient" -> "mob.creeper.say";
            case "entity.creeper.hurt" -> "mob.creeper.say";
            case "entity.creeper.death" -> "mob.creeper.death";
            case "entity.villager.ambient" -> "mob.villager.idle";
            case "entity.villager.hurt" -> "mob.villager.hit";
            case "entity.villager.death" -> "mob.villager.death";
            case "entity.villager.yes" -> "mob.villager.yes";
            case "entity.villager.no" -> "mob.villager.no";
            case "entity.villager.trading" -> "mob.villager.haggle";
            case "entity.generic.hurt" -> "game.neutral.hurt";
            case "entity.generic.death" -> "game.neutral.die";
            case "entity.generic.big_fall" -> "game.neutral.hurt.fall.big";
            case "entity.generic.small_fall" -> "game.neutral.hurt.fall.small";
            case "entity.witch.ambient" -> "mob.witch.idle";
            case "entity.witch.hurt" -> "mob.witch.hurt";
            case "entity.witch.death" -> "mob.witch.death";
            case "entity.witch.drink" -> "mob.witch.drink";
            case "entity.witch.throw" -> "mob.witch.throw";
            case "entity.wither.ambient" -> "mob.wither.idle";
            case "entity.wither.hurt" -> "mob.wither.hurt";
            case "entity.wither.death" -> "mob.wither.death";
            case "entity.wither.spawn" -> "mob.wither.spawn";
            case "entity.ghast.ambient" -> "mob.ghast.moan";
            case "entity.ghast.hurt" -> "mob.ghast.scream";
            case "entity.ghast.death" -> "mob.ghast.death";
            case "entity.ghast.shoot" -> "mob.ghast.fireball";
            case "entity.slime.jump" -> "mob.slime.big";
            case "entity.slime.squish" -> "mob.slime.small";
            case "entity.magma_cube.jump" -> "mob.slime.big";
            case "entity.ender_dragon.growl" -> "mob.enderdragon.growl";
            case "entity.ender_dragon.flap" -> "mob.enderdragon.wings";
            case "entity.ender_dragon.hurt" -> "mob.enderdragon.hit";
            case "entity.ender_dragon.death" -> "mob.enderdragon.end";
            case "ambient.weather.rain" -> "ambient.weather.rain";
            case "ambient.weather.thunder" -> "ambient.weather.thunder";
            default -> base.length() == 0 ? null : base;
        };
    }

    private static void sendParticle(LegacySession s, ParticlePacket packet) throws IOException {
        String key = packet.particle().key().value();
        int id = legacyParticleId(key);
        if (id < 0) {
            if (s.settings().rewindBool("replace-particles", true)) id = 11; // smoke
            else return;
        }
        Wire.Writer w = new Wire.Writer();
        w.writeInt(id);
        w.writeBoolean(packet.longDistance());
        w.writeFloat((float) packet.x());
        w.writeFloat((float) packet.y());
        w.writeFloat((float) packet.z());
        w.writeFloat(packet.offsetX());
        w.writeFloat(packet.offsetY());
        w.writeFloat(packet.offsetZ());
        w.writeFloat(packet.maxSpeedX());
        w.writeInt(packet.particleCount());
        s.sendLegacy(0x2A, w.toByteArray());
    }

    private static int legacyParticleId(String key) {
        String base = key.startsWith("minecraft:") ? key.substring(10) : key;
        return switch (base) {
            case "explosion", "poof" -> 0;
            case "explosion_emitter", "large_explosion" -> 1;
            case "huge_explosion" -> 2;
            case "firework" -> 3;
            case "bubble" -> 4;
            case "splash" -> 5;
            case "fishing" -> 6;
            case "underwater" -> 7;
            case "crit" -> 9;
            case "enchanted_hit" -> 10;
            case "smoke" -> 11;
            case "large_smoke" -> 12;
            case "spell" -> 13;
            case "instant_effect" -> 14;
            case "effect" -> 15;
            case "ambient_entity_effect" -> 16;
            case "witch" -> 17;
            case "dripping_water" -> 18;
            case "dripping_lava" -> 19;
            case "angry_villager" -> 20;
            case "happy_villager" -> 21;
            case "note" -> 23;
            case "portal" -> 24;
            case "enchant" -> 25;
            case "flame" -> 26;
            case "lava" -> 27;
            case "footstep" -> 28;
            case "cloud" -> 29;
            case "dust", "dust_color_transition" -> 30;
            case "snowflake" -> 31;
            case "item_snowball" -> 32;
            case "slime" -> 33;
            case "heart" -> 34;
            case "barrier" -> 35;
            case "item" -> 36;
            case "block", "block_marker", "falling_dust" -> 38;
            case "water_drop" -> 39;
            case "mob_appearance" -> 41;
            case "totem_of_undying" -> 21;
            case "critical" -> 9;
            default -> -1;
        };
    }

    private static int legacyEffectId(String key) {
        String base = key.startsWith("minecraft:") ? key.substring(10) : key;
        return switch (base) {
            case "speed" -> 1;
            case "slowness" -> 2;
            case "haste" -> 3;
            case "mining_fatigue" -> 4;
            case "strength" -> 5;
            case "instant_health" -> 6;
            case "instant_damage" -> 7;
            case "jump_boost" -> 8;
            case "nausea" -> 9;
            case "regeneration" -> 10;
            case "resistance" -> 11;
            case "fire_resistance" -> 12;
            case "water_breathing" -> 13;
            case "invisibility" -> 14;
            case "blindness" -> 15;
            case "night_vision" -> 16;
            case "hunger" -> 17;
            case "weakness" -> 18;
            case "poison" -> 19;
            case "wither" -> 20;
            case "health_boost" -> 21;
            case "absorption" -> 22;
            case "saturation" -> 23;
            default -> -1;
        };
    }

    private static void maybeCooldownIndicator(LegacySession s, SetCooldownPacket cooldown) throws IOException {
        String mode = s.settings().rewindString("cooldown-indicator", "TITLE").toUpperCase(java.util.Locale.ROOT);
        if (mode.equals("DISABLED")) return;
        if (s.settings().rewindInt("cooldown-ticks", 0) < 0) return;
        // 1.8 has no cooldown packet; show a simple action bar indicator when configured for action bar.
        if (mode.equals("ACTION_BAR")) {
            s.sendChat(Component.text("Cooldown"), 2);
        }
    }
}
