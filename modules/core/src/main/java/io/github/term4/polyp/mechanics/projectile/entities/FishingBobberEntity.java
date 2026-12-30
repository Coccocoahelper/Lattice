package io.github.term4.polyp.mechanics.projectile.entities;

import io.github.term4.polyp.Polyp;
import io.github.term4.polyp.Services;
import io.github.term4.polyp.config.FieldValue;
import io.github.term4.polyp.mechanics.knockback.KnockbackSystem;
import io.github.term4.polyp.mechanics.projectile.ProjectileConfigResolver;
import io.github.term4.polyp.mechanics.projectile.ProjectileSnapshot;
import io.github.term4.polyp.mechanics.projectile.ProjectileSystem;
import io.github.term4.polyp.mechanics.projectile.types.ProjectileTypeConfig;
import io.github.term4.polyp.platform.player.OptimizedPlayer;
import io.github.term4.polyp.tracking.ClientInfoTracker;
import io.github.term4.polyp.tracking.motion.MotionTracker;
import io.github.term4.polyp.util.tick.TickScaler;
import io.github.term4.polyp.world.MechanicsWorld;
import io.github.term4.polyp.world.WorldPolicy;
import java.util.concurrent.ThreadLocalRandom;
import net.minestom.server.ServerFlag;
import net.minestom.server.collision.Aerodynamics;
import net.minestom.server.collision.BoundingBox;
import net.minestom.server.collision.PhysicsResult;
import net.minestom.server.coordinate.Point;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.LivingEntity;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.metadata.other.FishingHookMeta;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.Material;
import net.minestom.server.network.packet.server.play.EntityPositionSyncPacket;
import net.minestom.server.network.packet.server.play.data.PositionPath;
import net.minestom.server.network.packet.server.play.EntityTeleportPacket;
import net.minestom.server.network.packet.server.play.EntityVelocityPacket;
import net.minestom.server.tag.Tag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Compatibility shadow of Polyp 0.3.0's {@code FishingBobberEntity} against Minestom 26.4.1, whose
 * {@code EntityPositionSyncPacket} constructor changed; only the sync of a hook in water differs.
 */
public class FishingBobberEntity extends ManagedProjectile {
    public static final Tag<FishingBobberEntity> ACTIVE_BOBBER = Tag.Transient("polyp:active-bobber");
    private static final double BOX_HEIGHT = 0.25;
    private static final int GROUND_DESPAWN_TICKS = 1200;
    private static final BoundingBox MOVE_BOX = new BoundingBox(0.25, 0.25, 0.25);
    private final ProjectileTypeConfig.RodPull rodPull;
    private final ProjectileTypeConfig.RodDurability rodDurability;
    private final double lineSnapDistanceSq;
    private final boolean hookedMetadata;
    @Nullable
    private final Boolean hookHalt;
    private final boolean hookWater;
    @Nullable
    private Pos waterSyncedAt;
    private boolean waterDense;
    private final boolean hookStick;
    @Nullable
    private Entity hooked;
    private boolean bobbing;
    private long groundTicks;
    private boolean contactPending;
    private boolean grounded;
    private boolean wet;
    private double gravityBt;
    private boolean modernOrder;
    private boolean latched;

    public FishingBobberEntity(@Nullable Entity shooter, @NotNull EntityType entityType, ProjectileSnapshot snap, ProjectileTypeConfig effectiveConfig) {
        super(shooter, entityType, snap, effectiveConfig);
        ((FishingHookMeta)this.getEntityMeta()).setOwnerEntity(shooter);
        ProjectileConfigResolver.ProjectileContext ctx = ProjectileConfigResolver.ProjectileContext.of(snap, this.services());
        this.rodPull = FieldValue.resolve(effectiveConfig.rodPull, ctx, ProjectileTypeConfig.RodPull.VANILLA_1_8);
        this.rodDurability = FieldValue.resolve(effectiveConfig.rodDurability, ctx, ProjectileTypeConfig.RodDurability.VANILLA_1_8);
        double lineSnap = FieldValue.resolve(effectiveConfig.lineSnapDistance, ctx, 32.0);
        this.lineSnapDistanceSq = lineSnap * lineSnap;
        this.hookedMetadata = FieldValue.resolve(effectiveConfig.hookedMetadata, ctx, Boolean.TRUE);
        this.hookHalt = effectiveConfig.hookHalt != null ? effectiveConfig.hookHalt.resolve(ctx) : null;
        this.hookWater = FieldValue.resolve(effectiveConfig.hookWater, ctx, Boolean.TRUE);
        this.hookStick = FieldValue.resolve(effectiveConfig.hookStick, ctx, Boolean.FALSE);
    }

    private boolean haltOnHook() {
        return this.hookHalt != null ? this.hookHalt : this.modernOrder;
    }

    @Nullable
    public Entity getHookedEntity() {
        return this.hooked;
    }

    public void setHookedEntity(@Nullable Entity entity) {
        this.hooked = entity;
        if (this.hookedMetadata) {
            ((FishingHookMeta)this.getEntityMeta()).setHookedEntity(entity);
        }

        if (entity != null && this.haltOnHook()) {
            this.setVelocity(Vec.ZERO);
        }
    }

    @Override
    protected void onImpact(@Nullable Entity hitEntity) {
        super.onImpact(hitEntity);
        if (hitEntity != null) {
            this.setHookedEntity(hitEntity);
            if (this.haltOnHook()) {
                this.setDeflected();
            }
        }
    }

    @Override
    protected void movementTick() {
        if (this.hooked != null) {
            if (this.hookedValid()) {
                return;
            }

            this.setHookedEntity(null);
        }

        if (!this.latched) {
            this.latch();
        }

        if (this.modernOrder) {
            if (this.tickModernWater()) {
                return;
            }
        } else {
            if (this.contactPending) {
                this.contactPending = false;
                ThreadLocalRandom r = ThreadLocalRandom.current();
                this.velocityBt = new Vec(
                    this.velocityBt.x() * r.nextFloat() * 0.2F, this.velocityBt.y() * r.nextFloat() * 0.2F, this.velocityBt.z() * r.nextFloat() * 0.2F
                );
                this.velocity = this.velocityBt.mul((double)ServerFlag.SERVER_TICKS_PER_SECOND);
            }

            this.tickLegacyWater();
        }

        super.movementTick();
        if (this.grounded && !this.contactPending && Math.abs(this.velocityBt.y()) > 0.1) {
            this.grounded = false;
        }
    }

    private void latch() {
        Aerodynamics aero = this.getAerodynamics();
        this.gravityBt = aero.gravity();
        this.modernOrder = this.physicsOrder == ProjectileTypeConfig.PhysicsOrder.DRAG_BEFORE_MOVE;
        this.physicsOrder = ProjectileTypeConfig.PhysicsOrder.DRAG_AFTER_MOVE;
        this.setAerodynamics(new Aerodynamics(0.0, aero.horizontalAirResistance(), aero.verticalAirResistance()));
        this.latched = true;
    }

    private void tickLegacyWater() {
        double coverage = this.hookWater ? this.waterCoverage() : 0.0;
        this.wet = coverage > 0.0;
        float f2 = 0.92F;
        double verticalExtra = 1.0;
        if (this.wet) {
            f2 = (float)(f2 * 0.9);
            verticalExtra = 0.8;
        }

        this.setAcceleration(new Vec(0.0, this.gravityBt * (2.0 * coverage - 1.0), 0.0));
        this.setAerodynamics(new Aerodynamics(0.0, f2, verticalExtra * f2));
    }

    private boolean tickModernWater() {
        Pos pos = this.getPosition();
        int blockY = (int)Math.floor(pos.y());
        double liquidHeight = this.hookWater ? Math.max(0.0, this.waterSurface(pos.x(), pos.y(), pos.z()) - blockY) : 0.0;
        boolean inWater = liquidHeight > 0.0;
        if (!this.bobbing && inWater) {
            this.velocityBt = this.velocityBt.mul(0.3, 0.2, 0.3);
            this.velocity = this.velocityBt.mul((double)ServerFlag.SERVER_TICKS_PER_SECOND);
            this.bobbing = true;
            return true;
        } else {
            if (this.bobbing && inWater) {
                double force = pos.y() + this.velocityBt.y() - (blockY + liquidHeight);
                if (Math.abs(force) < 0.01) {
                    force += Math.signum(force) * 0.1;
                }

                this.velocityBt = new Vec(
                    this.velocityBt.x() * (this.subStepping() ? 0.9 : TickScaler.dragPerTick(this.scopeSubject(), 0.9)),
                    this.velocityBt.y()
                        - (
                            this.subStepping()
                                ? force * ThreadLocalRandom.current().nextFloat() * 0.2
                                : TickScaler.gravityPerTick(this.scopeSubject(), force * ThreadLocalRandom.current().nextFloat() * 0.2)
                        ),
                    this.velocityBt.z() * (this.subStepping() ? 0.9 : TickScaler.dragPerTick(this.scopeSubject(), 0.9))
                );
            }

            if (!inWater && !this.isOnGround()) {
                this.velocityBt = this.velocityBt
                    .sub(0.0, this.subStepping() ? this.gravityBt : TickScaler.gravityPerTick(this.scopeSubject(), this.gravityBt), 0.0);
            }

            this.velocity = this.velocityBt.mul((double)ServerFlag.SERVER_TICKS_PER_SECOND);
            return false;
        }
    }

    private boolean touchesWater(Point p) {
        if (this.getInstance() == null) {
            return false;
        } else {
            MechanicsWorld world = MechanicsWorld.of(this);
            int x = (int)Math.floor(p.x());
            int z = (int)Math.floor(p.z());
            return !world.isChunkLoaded(x >> 4, z >> 4) ? false : world.getBlock(x, (int)Math.floor(p.y()), z).compare(Block.WATER);
        }
    }

    private double waterCoverage() {
        Pos pos = this.getPosition();
        double coverage = 0.0;
        int lastBy = Integer.MIN_VALUE;
        double surface = Double.NEGATIVE_INFINITY;

        for (int slab = 0; slab < 5; slab++) {
            double slabMin = pos.y() + 0.25 * slab / 5.0;
            int by = (int)Math.floor(slabMin);
            if (by != lastBy) {
                lastBy = by;
                surface = this.waterSurface(pos.x(), slabMin, pos.z());
            }

            if (surface > slabMin) {
                coverage += 0.2;
            }
        }

        return coverage;
    }

    private double waterSurface(double x, double y, double z) {
        Instance instance = this.getInstance();
        if (instance == null) {
            return Double.NEGATIVE_INFINITY;
        } else {
            MechanicsWorld world = MechanicsWorld.of(this);
            int bx = (int)Math.floor(x);
            int by = (int)Math.floor(y);
            int bz = (int)Math.floor(z);
            Block block = world.getBlock(bx, by, bz);
            if (!block.compare(Block.WATER)) {
                return Double.NEGATIVE_INFINITY;
            } else if (world.getBlock(bx, by + 1, bz).compare(Block.WATER)) {
                return by + 1;
            } else {
                String level = block.getProperty("level");
                int lvl = level != null ? Integer.parseInt(level) : 0;
                if (lvl >= 8) {
                    lvl = 0;
                }

                return by + 1 - (lvl + 1) / 9.0;
            }
        }
    }

    @Override
    protected boolean canHit(@NotNull Entity entity) {
        return !this.bobbing && super.canHit(entity);
    }

    @Override
    protected BoundingBox moveBox() {
        return MOVE_BOX;
    }

    @Override
    protected boolean stickOnBlockContact() {
        return this.hookStick || !this.modernOrder;
    }

    @Override
    protected void onBlockClip(PhysicsResult physics) {
        if (physics.isOnGround() || physics.collisionX() || physics.collisionZ()) {
            if (this.modernOrder) {
                if (!this.bobbing) {
                    this.setVelocityBt(Vec.ZERO);
                }
            } else {
                float f2 = this.wet ? 0.45F : 0.5F;
                this.setAerodynamics(new Aerodynamics(0.0, f2, (this.wet ? 0.8 : 1.0) * f2));
            }
        }
    }

    @Override
    protected Pos stickPlacement(Pos resolvedPosition, Vec flightDir) {
        return this.hookStick ? super.stickPlacement(resolvedPosition, flightDir) : this.getPosition();
    }

    @Override
    protected boolean freezeOnStick() {
        return this.hookStick;
    }

    @Override
    protected boolean onStuck() {
        this.contactPending = true;
        this.rearmShooterImmunity();
        if (this.grounded) {
            return false;
        } else {
            this.grounded = true;
            return super.onStuck();
        }
    }

    private boolean hookedValid() {
        return this.hooked != null
            && !this.hooked.isRemoved()
            && this.hooked.getInstance() == this.getInstance()
            && !(this.hooked instanceof LivingEntity living && living.isDead())
            && WorldPolicy.canAffect(this, this.hooked);
    }

    private void pinTo(Pos target) {
        Pos pos = this.getPosition();
        Pos pinned = target.withView(pos.yaw(), pos.pitch());
        this.refreshPosition(pinned, false, false);
        if (this.getSynchronizationTicks() <= 0L && !pinned.samePoint(this.lastSyncedPosition)) {
            this.sendPacketToViewersAndSelf(new EntityTeleportPacket(this.getEntityId(), pinned, Vec.ZERO, 0, false));
            this.lastSyncedPosition = pinned;
        }
    }

    @Override
    protected void updateProjectile(long time) {
        super.updateProjectile(time);
        if (!this.isRemoved()) {
            if (this.shouldStopFishing()) {
                this.remove();
            } else {
                if (this.modernOrder && !this.isStuck() && this.isOnGround()) {
                    if (++this.groundTicks >= TickScaler.duration(this.scopeSubject(), 1200, ProjectileSystem.KEY)) {
                        this.remove();
                        return;
                    }
                } else {
                    this.groundTicks = 0L;
                }

                if (this.hooked != null && this.hookedValid()) {
                    this.pinTo(this.hooked.getPosition().add(0.0, this.hooked.getBoundingBox().height() * 0.8, 0.0));
                }

                if (this.hooked == null && this.velocitySyncInterval <= 0 && this.getSynchronizationTicks() <= 0L) {
                    Pos pos = this.getPosition();
                    if (!this.waterDense) {
                        this.waterDense = this.touchesWater(pos) || this.touchesWater(pos.add(this.velocityBt.mul(2.0)));
                    }

                    if (this.waterDense && (this.waterSyncedAt == null || pos.distanceSquared(this.waterSyncedAt) > 1.0E-8)) {
                        this.waterSyncedAt = pos;
                        ClientInfoTracker clientInfo = Polyp.getInstance().clientInfo();
                        EntityPositionSyncPacket sync = new EntityPositionSyncPacket(this.getEntityId(), new PositionPath.Linear(pos),
                                pos.yaw(), pos.pitch(), pos.yaw(), this.isOnGround());

                        for (Player viewer : this.getViewers()) {
                            if ((!this.hookWater || clientInfo == null || clientInfo.isLegacy(viewer) != !this.modernOrder)
                                && !(viewer instanceof OptimizedPlayer op && !op.compat().hookPredictionEscort())) {
                                viewer.sendPacket(sync);
                                viewer.sendPacket(new EntityVelocityPacket(this.getEntityId(), this.wireVelocityFor(viewer)));
                            }
                        }
                    }
                }
            }
        }
    }

    private boolean shouldStopFishing() {
        Entity owner = this.getShooter();
        if (owner == null || owner.isRemoved()) {
            return true;
        } else if (!WorldPolicy.canAffect(this, owner)) {
            return true;
        } else {
            if (owner instanceof LivingEntity living) {
                if (living.isDead()) {
                    return true;
                }

                if (!holdsRod(living)) {
                    return true;
                }
            }

            return this.getPosition().distanceSquared(owner.getPosition()) > this.lineSnapDistanceSq;
        }
    }

    private static boolean holdsRod(LivingEntity holder) {
        return holder.getItemInMainHand().material() == Material.FISHING_ROD || holder.getItemInOffHand().material() == Material.FISHING_ROD;
    }

    public int retrieve() {
        int cost = 0;
        if (this.hookedValid()) {
            this.pullHooked();
            cost = this.rodDurability.entity();
        }

        if (this.isStuck() || this.isOnGround()) {
            cost = this.rodDurability.ground();
        }

        this.remove();
        return cost;
    }

    private void pullHooked() {
        Entity owner = this.getShooter();
        if (owner != null && this.hooked != null) {
            if (!(this.hooked instanceof Player) || this.rodPull.pullPlayers()) {
                Pos anglerPos = owner.getPosition();
                Pos pos = this.getPosition();
                Vec toAngler = new Vec(anglerPos.x() - pos.x(), anglerPos.y() - pos.y(), anglerPos.z() - pos.z());
                Vec delta = toAngler.mul(this.rodPull.factor()).add(0.0, Math.sqrt(toAngler.length()) * this.rodPull.yBoost(), 0.0);
                if (this.hooked instanceof Player player) {
                    Vec folded = MotionTracker.positionDelta(player).add(delta);
                    if (!this.rodPull.wireVelocity()) {
                        MotionTracker.foldDelivered(player, folded);
                        return;
                    }

                    Vec out = folded.mul((double)ServerFlag.SERVER_TICKS_PER_SECOND);
                    Services s = this.services();
                    KnockbackSystem kb = s != null ? s.knockback() : null;
                    if (kb != null) {
                        kb.deliver(player, out);
                    } else {
                        player.setVelocity(out);
                    }
                } else {
                    this.hooked.setVelocity(this.hooked.getVelocity().add(delta.mul((double)ServerFlag.SERVER_TICKS_PER_SECOND)));
                }
            }
        }
    }

    @Override
    public void remove() {
        Entity owner = this.getShooter();
        if (owner != null && owner.getTag(ACTIVE_BOBBER) == this) {
            owner.removeTag(ACTIVE_BOBBER);
        }

        super.remove();
    }
}
