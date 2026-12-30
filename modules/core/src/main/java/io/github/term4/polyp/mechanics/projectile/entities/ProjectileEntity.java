package io.github.term4.polyp.mechanics.projectile.entities;

import io.github.term4.polyp.Polyp;
import io.github.term4.polyp.entity.MechanicsEntity;
import io.github.term4.polyp.mechanics.projectile.types.ProjectileTypeConfig;
import io.github.term4.polyp.platform.player.OptimizedPlayer;
import io.github.term4.polyp.tracking.ClientInfoTracker;
import io.github.term4.polyp.tracking.motion.FluidFlow;
import io.github.term4.polyp.tracking.motion.VelocityRule;
import io.github.term4.polyp.util.Directions;
import io.github.term4.polyp.util.tick.TickScaler;
import io.github.term4.polyp.world.MechanicsWorld;
import io.github.term4.polyp.world.WorldPolicy;
import java.util.ArrayDeque;
import java.util.Collection;
import net.minestom.server.ServerFlag;
import net.minestom.server.collision.Aerodynamics;
import net.minestom.server.collision.BoundingBox;
import net.minestom.server.collision.EntityCollisionResult;
import net.minestom.server.collision.PhysicsResult;
import net.minestom.server.collision.Shape;
import net.minestom.server.collision.ShapeImpl;
import net.minestom.server.coordinate.Point;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.LivingEntity;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.metadata.projectile.ProjectileMeta;
import net.minestom.server.event.EventDispatcher;
import net.minestom.server.event.entity.projectile.ProjectileCollideWithBlockEvent;
import net.minestom.server.event.entity.projectile.ProjectileCollideWithEntityEvent;
import net.minestom.server.event.entity.projectile.ProjectileUncollideEvent;
import net.minestom.server.instance.WorldBorder;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.block.BlockFace;
import net.minestom.server.instance.block.Block.Getter.Condition;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.network.packet.server.SendablePacket;
import net.minestom.server.network.packet.server.play.EntityTeleportPacket;
import net.minestom.server.network.packet.server.play.EntityVelocityPacket;
import net.minestom.server.network.packet.server.play.ParticlePacket;
import net.minestom.server.network.packet.server.play.SpawnEntityPacket;
import net.minestom.server.particle.Particle;
import net.minestom.server.tag.Tag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Compatibility shadow of Polyp 0.3.0's {@code ProjectileEntity} against Minestom 26.4.1, which has no
 * {@code Particle.ITEM_SNOWBALL} any more: a snowball that hit something failed on its particles before it was removed
 * and stayed for good. Only {@code breakParticles()} differs.
 */
public abstract class ProjectileEntity extends MechanicsEntity {
    public static final int DEFAULT_SHOOTER_IMMUNITY_TICKS = 5;
    public static final double DEFAULT_ENTITY_HIT_GROW = 0.3;
    public static final Tag<Boolean> PROJECTILE_COLLIDABLE = Tag.Boolean("polyp:projectile-collidable");
    private static final double LEFT_OWNER_INFLATE = 1.0;
    private static final float ROTATION_LERP = 0.2F;
    protected int shooterImmunityTicks = 5;
    private long shooterImmuneUntilAlive;
    protected double entityHitGrow = 0.3;
    protected int velocitySyncInterval;
    protected boolean broadcastMovement;
    private long autoVelocityCounter = 1L;
    protected ProjectileTypeConfig.PhysicsOrder physicsOrder = ProjectileTypeConfig.PhysicsOrder.DRAG_AFTER_MOVE;
    protected boolean leftOwnerImmunity;
    private boolean leftOwner;
    protected double stickPullback = 0.05;
    protected Vec velocityBt = Vec.ZERO;
    private double waterDrag = 1.0;
    private double waterPush;
    private ProjectileTypeConfig.WaterModel waterModel = ProjectileTypeConfig.WaterModel.LEGACY;
    private boolean legacyBlockRay = false;
    private boolean inWater;
    protected Vec acceleration = Vec.ZERO;
    protected Pos shooterOriginPos;
    @Nullable
    protected Entity shooter;
    @Nullable
    private Pos spawnPosition;
    @Nullable
    protected Vec collisionDirection;
    @Nullable
    private Pos impactPosition;
    @Nullable
    private BlockFace impactFace;
    @Nullable
    private Point impactCell;
    @Nullable
    private Shape impactShape;
    private final ArrayDeque<Pos> stepHistory = new ArrayDeque<>();
    @Nullable
    protected Point stuckCollisionPoint;
    @Nullable
    private Pos stuckPlacement;
    private long stuckSyncCounter;
    private long flightSyncCounter;
    @Nullable
    private PhysicsResult previousPhysicsResult;
    private float prevYaw;
    private float prevPitch;
    private boolean rotationInitialized;
    private float stuckYaw;
    private float stuckPitch;
    private boolean justBecameStuck;
    private boolean deflectedThisTick;
    protected boolean deflectVisible;
    private boolean pendingRemove;
    private int powerLevel;
    private int punchLevel;
    private int flameLevel;
    private boolean entityHits = true;
    private double stepCarry;
    @Nullable
    private Vec lastBroadcastBt;
    private static final double SYNC_SEND_THRESHOLD = 0.125;
    private static final int SYNC_KEEPALIVE_TICKS = 60;
    private long lastSyncSendTick;
    private boolean allowVelocityPacket;
    private boolean velocityCarried;

    protected final boolean inWater() {
        return this.inWater;
    }

    protected ProjectileEntity(@Nullable Entity shooter, @NotNull EntityType entityType) {
        super(entityType);
        this.shooter = shooter;
        this.shooterOriginPos = shooter != null ? shooter.getPosition() : Pos.ZERO;
        this.preventBlockPlacement = false;
        if (this.getEntityMeta() instanceof ProjectileMeta meta) {
            meta.setShooter(shooter);
        }

        this.setBoundingBox(0.0, 0.0, 0.0);
    }

    protected boolean onHit(@NotNull Entity entity) {
        return false;
    }

    protected boolean onStuck() {
        return false;
    }

    protected void onUnstuck() {
    }

    protected void updateProjectile(long time) {
    }

    protected boolean canHit(@NotNull Entity entity) {
        if (!WorldPolicy.canAffect(this, entity)) {
            return false;
        } else if (entity instanceof ProjectileEntity pe) {
            return pe.collidableTarget() && !this.collidableTarget();
        } else {
            return !(entity instanceof LivingEntity living)
                ? Boolean.TRUE.equals(entity.getTag(PROJECTILE_COLLIDABLE))
                : !living.isDead() && !(entity instanceof Player p && p.getGameMode() == GameMode.SPECTATOR);
        }
    }

    protected boolean collidableTarget() {
        return false;
    }

    @Override
    public boolean hasEntityCollision() {
        return this.collidableTarget();
    }

    protected BoundingBox collisionBox() {
        return this.getBoundingBox();
    }

    public boolean deflectBy(@Nullable Entity deflector) {
        return false;
    }

    public void reassignShooter(@Nullable Entity newShooter) {
        this.shooter = newShooter;
        if (this.getEntityMeta() instanceof ProjectileMeta meta) {
            meta.setShooter(newShooter);
        }

        this.leftOwner = false;
        if (newShooter != null) {
            this.shooterOriginPos = newShooter.getPosition();
        }
    }

    @Nullable
    public Entity getShooter() {
        return this.shooter;
    }

    @NotNull
    protected Entity scopeSubject() {
        return (Entity)(this.shooter != null && !this.shooter.isRemoved() ? this.shooter : this);
    }

    protected boolean subStepping() {
        return TickScaler.stepsPerTick(this.scopeSubject()) > 1.0;
    }

    @NotNull
    public Pos getShooterOriginPos() {
        return this.shooterOriginPos;
    }

    public void setShooterOriginPos(@NotNull Pos pos) {
        this.shooterOriginPos = pos;
    }

    public boolean isStuck() {
        return this.collisionDirection != null;
    }

    @Nullable
    public Pos impactPosition() {
        return this.impactPosition;
    }

    @Nullable
    public BlockFace impactFace() {
        return this.impactFace;
    }

    @Nullable
    public Point impactCell() {
        return this.impactCell;
    }

    @Nullable
    public Shape impactShape() {
        return this.impactShape;
    }

    public Iterable<Pos> stepHistory() {
        return this.stepHistory;
    }

    @Nullable
    public Pos getSpawnPosition() {
        return this.spawnPosition;
    }

    public void setSpawnPosition(@NotNull Pos pos) {
        this.spawnPosition = pos;
    }

    @Nullable
    public Point getStuckPoint() {
        return this.stuckCollisionPoint;
    }

    @Nullable
    public Point getStuckBlockPosition() {
        return this.stuckCollisionPoint != null && this.collisionDirection != null
            ? this.stuckCollisionPoint.add(this.collisionDirection.mul(0.5)).asBlockVec()
            : null;
    }

    @Nullable
    public Block getStuckBlock() {
        Point pos = this.getStuckBlockPosition();
        return pos != null && this.instance != null ? MechanicsWorld.of(this).getBlock(pos) : null;
    }

    public void setShooterImmunityTicks(int ticks) {
        this.shooterImmunityTicks = ticks;
    }

    public void setEntityHits(boolean v) {
        this.entityHits = v;
    }

    public void setEntityHitGrow(double grow) {
        this.entityHitGrow = grow;
    }

    public void setVelocitySyncInterval(int interval) {
        this.velocitySyncInterval = interval;
    }

    public void setWaterPhysics(double drag, double push, ProjectileTypeConfig.WaterModel model) {
        this.waterDrag = drag;
        this.waterPush = push;
        this.waterModel = model;
    }

    public void setBroadcastMovement(boolean v) {
        this.broadcastMovement = v;
    }

    public void setLegacyBlockRay(boolean v) {
        this.legacyBlockRay = v;
    }

    public void setPhysicsOrder(@NotNull ProjectileTypeConfig.PhysicsOrder order) {
        this.physicsOrder = order;
    }

    public void setLeftOwnerImmunity(boolean v) {
        this.leftOwnerImmunity = v;
    }

    public void setStickPullback(double v) {
        this.stickPullback = v;
    }

    public void setAcceleration(@NotNull Vec a) {
        this.acceleration = a;
    }

    public int powerLevel() {
        return this.powerLevel;
    }

    public int punchLevel() {
        return this.punchLevel;
    }

    public int flameLevel() {
        return this.flameLevel;
    }

    public void setProjectileEnchants(int power, int punch, int flame) {
        this.powerLevel = power;
        this.punchLevel = punch;
        this.flameLevel = flame;
    }

    protected void rearmShooterImmunity() {
        this.shooterImmuneUntilAlive = this.getAliveTicks() + this.shooterImmunityTicks;
    }

    protected void setDeflected() {
        this.deflectedThisTick = true;
    }

    @NotNull
    public Vec velocityBt() {
        return this.velocityBt;
    }

    public void setVelocityBt(@NotNull Vec bt) {
        this.velocityBt = this.subStepping() ? bt : TickScaler.fromClientVelocity(this.scopeSubject(), bt);
        this.velocity = this.velocityBt.mul((double)ServerFlag.SERVER_TICKS_PER_SECOND);
    }

    @Override
    public void setVelocity(@NotNull Vec velocity) {
        this.velocityBt = velocity.div((double)ServerFlag.SERVER_TICKS_PER_SECOND);
        this.velocity = velocity;
        if (this.isStuck() && !this.velocityBt.isZero()) {
            EventDispatcher.call(new ProjectileUncollideEvent(this));
            this.collisionDirection = null;
            this.stuckCollisionPoint = null;
            this.setNoGravity(false);
            this.onUnstuck();
        }

        if (!this.isStuck()) {
            this.broadcastWireVelocity();
        }
    }

    @Override
    public void tick(long time) {
        if (MechanicsWorld.ownsCurrentTick(this)) {
            if (this.isStuck()) {
                if (!this.isRemoved()) {
                    this.updateProjectile(time);
                    if (!this.isRemoved()) {
                        if (this.stuckSyncCounter++ % Math.max(1L, this.getSynchronizationTicks()) == 0L) {
                            this.resyncStuck();
                        }

                        if (this.shouldUnstuck()) {
                            this.unstick();
                        }
                    }
                }
            } else {
                super.tick(time);
                if (this.pendingRemove) {
                    this.pendingRemove = false;
                    this.breakParticles();
                    this.remove();
                } else {
                    if (!this.isRemoved()) {
                        this.updateProjectile(time);
                    }

                    if (!this.isRemoved()) {
                        this.anchorLegacyViewersUnderDilation();
                    }
                }
            }
        }
    }

    private void anchorLegacyViewersUnderDilation() {
        if (!this.isStuck() && TickScaler.stepsPerTick(this.scopeSubject()) != 1.0) {
            Pos pos = this.getPosition();
            Vec step = this.legacyVelocityForPacket();
            ClientInfoTracker clientInfo = Polyp.getInstance().clientInfo();

            for (Player viewer : this.getViewers()) {
                if (clientInfo.isLegacy(viewer)) {
                    viewer.sendPacket(new EntityTeleportPacket(this.getEntityId(), pos, step, 0, this.onGround));
                }
            }
        }
    }

    @Override
    protected void movementTick() {
        double rate = TickScaler.stepsPerTick(this.scopeSubject());
        if (rate <= 1.0) {
            this.movementStep(false);
        } else {
            this.stepCarry += rate;
            int steps = (int)this.stepCarry;
            this.stepCarry -= steps;

            for (int i = 0; i < steps; i++) {
                this.movementStep(true);
                if (this.pendingRemove || this.isRemoved() || this.isStuck() || this.vehicle != null) {
                    break;
                }
            }
        }
    }

    private void movementStep(boolean nativeStep) {
        this.gravityTickCount = this.isStuck() ? 0 : this.gravityTickCount + 1;
        if (this.vehicle == null && !this.isStuck()) {
            MechanicsWorld world = MechanicsWorld.of(this);
            if (world.isInVoid(this.position)) {
                this.pendingRemove = true;
            } else {
                if (this.waterDrag < 1.0 || this.waterPush > 0.0) {
                    if (this.waterModel == ProjectileTypeConfig.WaterModel.MODERN) {
                        FluidFlow.ItemSample sample = FluidFlow.itemModernSample(world, this.position, this.getEntityType().boundingBox(), Block.WATER);
                        this.inWater = sample.height() > 0.0;
                        if (this.inWater && this.waterPush > 0.0) {
                            Vec cur = sample.current(
                                nativeStep ? this.waterPush : TickScaler.gravityPerTick(this.scopeSubject(), this.waterPush), this.velocityBt.x(), this.velocityBt.z()
                            );
                            if (!cur.isZero()) {
                                this.velocityBt = this.velocityBt.add(cur);
                                this.velocity = this.velocityBt.mul((double)ServerFlag.SERVER_TICKS_PER_SECOND);
                            }
                        }
                    } else {
                        Vec flow = FluidFlow.waterContact(world, this.position, this.getEntityType().boundingBox());
                        this.inWater = flow != null;
                        if (this.inWater && this.waterPush > 0.0 && !flow.isZero()) {
                            this.velocityBt = this.velocityBt
                                .add(flow.mul(nativeStep ? this.waterPush : TickScaler.gravityPerTick(this.scopeSubject(), this.waterPush)));
                            this.velocity = this.velocityBt.mul((double)ServerFlag.SERVER_TICKS_PER_SECOND);
                        }
                    }
                }

                if (!this.rotationInitialized && this.velocityBt.lengthSquared() > 1.0E-8) {
                    this.prevYaw = Directions.yaw(this.velocityBt);
                    this.prevPitch = Directions.pitch(this.velocityBt);
                    this.rotationInitialized = true;
                }

                if (this.physicsOrder == ProjectileTypeConfig.PhysicsOrder.DRAG_BEFORE_MOVE && !this.coasting()) {
                    this.applyDragGravity(nativeStep);
                }

                PhysicsResult physics = this.legacyBlockRay
                    ? LegacyBlockRay.sweep(world, this.collisionBox(), this.position, this.velocityBt, this.previousPhysicsResult)
                    : world.sweepLoaded(this.collisionBox(), this.position, this.velocityBt, this.previousPhysicsResult, true);
                boolean blockContact = physics.hasCollision() && this.stickOnBlockContact();
                BoundingBox moveBox = this.moveBox();
                if (moveBox != this.collisionBox() && !blockContact) {
                    physics = world.sweepLoaded(moveBox, this.position, this.velocityBt, physics, true);
                }

                this.previousPhysicsResult = physics;
                Pos resolved = physics.hasCollision() ? physics.newPosition() : this.position.add(this.velocityBt);
                Pos newPosition = applyWorldBorder(world.worldBorder(), this.position, resolved);
                if (this.entityHits) {
                    if (this.leftOwnerImmunity && !this.leftOwner && this.shooter != null && !this.withinShooterBox(this.position)) {
                        this.leftOwner = true;
                    }

                    boolean shooterImmune = (this.leftOwnerImmunity ? this.shooter != null && !this.leftOwner : this.getAliveTicks() < this.shooterImmunityTicks)
                        || this.getAliveTicks() < this.shooterImmuneUntilAlive;
                    Collection<EntityCollisionResult> hits = world.sweepEntities(
                        this.collisionBox().growSymmetrically(this.entityHitGrow, this.entityHitGrow, this.entityHitGrow),
                        this.position,
                        this.velocityBt,
                        3.0,
                        e -> e != this && (!shooterImmune || e != this.shooter) && this.canHit(e),
                        physics
                    );
                    if (!hits.isEmpty()) {
                        EntityCollisionResult hit = hits.iterator().next();
                        ProjectileCollideWithEntityEvent event = new ProjectileCollideWithEntityEvent(this, hit.collisionPoint().asPos(), hit.entity());
                        EventDispatcher.call(event);
                        if (!event.isCancelled()) {
                            this.impactPosition = hit.collisionPoint().asPos();
                            boolean deflected = hit.entity() instanceof ProjectileEntity target && target.deflectBy(this.getShooter());
                            if (this.onHit(hit.entity()) || deflected) {
                                this.pendingRemove = true;
                                return;
                            }
                        }

                        if (this.deflectedThisTick) {
                            this.deflectedThisTick = false;
                            this.refreshPosition(hit.collisionPoint().asPos().withView(this.prevYaw, this.prevPitch), false, false);
                            return;
                        }
                    }
                }

                if (world.isChunkLoaded(newPosition)) {
                    this.justBecameStuck = false;
                    if (blockContact) {
                        this.impactPosition = newPosition;

                        for (int axis = 0; axis < 3; axis++) {
                            if (physics.collisionShapes()[axis] instanceof ShapeImpl) {
                                Point hitPoint = physics.collisionPoints()[axis];
                                this.impactCell = physics.collisionShapePositions()[axis];
                                this.impactShape = physics.collisionShapes()[axis];
                                Block hitBlock = this.impactCell != null
                                    ? world.getBlock(this.impactCell, Condition.TYPE)
                                    : world.getBlock(hitPoint.sub(0.0, 1.0E-6, 0.0), Condition.TYPE);
                                this.stick(hitBlock, hitPoint, axis, newPosition);
                                if (this.isRemoved() || this.pendingRemove) {
                                    return;
                                }
                                break;
                            }
                        }
                    } else if (physics.hasCollision()) {
                        this.velocityBt = physics.newVelocity();
                        this.velocity = this.velocityBt.mul((double)ServerFlag.SERVER_TICKS_PER_SECOND);
                        this.onBlockClip(physics);
                    }

                    if (this.physicsOrder == ProjectileTypeConfig.PhysicsOrder.DRAG_AFTER_MOVE && !this.justBecameStuck && !this.coasting()) {
                        this.applyDragGravity(nativeStep);
                    }

                    this.onGround = physics.isOnGround();
                    float yaw = this.prevYaw;
                    float pitch = this.prevPitch;
                    if (this.justBecameStuck) {
                        yaw = this.stuckYaw;
                        pitch = this.stuckPitch;
                    } else {
                        Vec displacement = newPosition.sub(this.position).asVec();
                        if (displacement.lengthSquared() > 1.0E-8) {
                            yaw = lerpRotation(this.prevYaw, Directions.yaw(displacement));
                            pitch = lerpRotation(this.prevPitch, Directions.pitch(displacement));
                        }
                    }

                    this.prevYaw = yaw;
                    this.prevPitch = pitch;
                    Pos place = this.justBecameStuck && this.stuckPlacement != null ? this.stuckPlacement : newPosition;
                    this.stepHistory.addFirst(this.position);
                    if (this.stepHistory.size() > 64) {
                        this.stepHistory.removeLast();
                    }

                    this.refreshPosition(place.withView(yaw, pitch), false, this.broadcastMovement);
                    if (this.justBecameStuck && this.isStuck()) {
                        this.lastSyncedPosition = this.getPosition();
                    }

                    if (this.gravityTickCount == 1 && this.velocitySyncInterval > 0 && !this.isStuck()) {
                        this.broadcastWireVelocity();
                    }
                }
            }
        }
    }

    private static Pos applyWorldBorder(WorldBorder border, Pos current, Pos next) {
        double radius = border.diameter() / 2.0;
        boolean x = next.x() > border.centerX() + radius || next.x() < border.centerX() - radius;
        boolean z = next.z() > border.centerZ() + radius || next.z() < border.centerZ() - radius;
        return !x && !z ? next : next.withCoord(x ? current.x() : next.x(), next.y(), z ? current.z() : next.z());
    }

    private void applyDragGravity(boolean nativeStep) {
        Aerodynamics aero = this.getAerodynamics();
        boolean wet = this.inWater && this.waterDrag < 1.0;
        double baseH = wet ? this.waterDrag : aero.horizontalAirResistance();
        double baseV = wet ? this.waterDrag : aero.verticalAirResistance();
        double hDrag = nativeStep ? baseH : TickScaler.dragPerTick(this.scopeSubject(), baseH);
        double vDrag = nativeStep ? baseV : TickScaler.dragPerTick(this.scopeSubject(), baseV);
        double gravity = this.hasNoGravity() ? 0.0 : (nativeStep ? aero.gravity() : TickScaler.gravityPerTick(this.scopeSubject(), aero.gravity()));
        Vec accel = this.acceleration.mul(nativeStep ? 1.0 : TickScaler.gravityPerTick(this.scopeSubject(), 1.0));
        this.velocityBt = this.physicsOrder == ProjectileTypeConfig.PhysicsOrder.DRAG_BEFORE_MOVE
            ? this.velocityBt.add(accel).sub(0.0, gravity, 0.0).mul(hDrag, vDrag, hDrag)
            : this.velocityBt.add(accel).mul(hDrag, vDrag, hDrag).sub(0.0, gravity, 0.0);
        this.velocity = this.velocityBt.mul((double)ServerFlag.SERVER_TICKS_PER_SECOND);
    }

    private boolean withinShooterBox(Point point) {
        if (this.shooter == null) {
            return false;
        } else {
            BoundingBox bb = this.shooter.getBoundingBox();
            Pos sp = this.shooter.getPosition();
            double g = 1.0;
            return point.x() >= sp.x() + bb.relativeStart().x() - g
                && point.x() <= sp.x() + bb.relativeEnd().x() + g
                && point.y() >= sp.y() + bb.relativeStart().y() - g
                && point.y() <= sp.y() + bb.relativeEnd().y() + g
                && point.z() >= sp.z() + bb.relativeStart().z() - g
                && point.z() <= sp.z() + bb.relativeEnd().z() + g;
        }
    }

    private static float lerpRotation(float from, float target) {
        while (target - from < -180.0F) {
            from -= 360.0F;
        }

        while (target - from >= 180.0F) {
            from += 360.0F;
        }

        return from + (target - from) * 0.2F;
    }

    private void stick(Block hitBlock, Point hitPoint, int hitAxis, Pos resolvedPosition) {
        ProjectileCollideWithBlockEvent event = new ProjectileCollideWithBlockEvent(this, hitPoint.asPos(), hitBlock);
        EventDispatcher.call(event);
        if (!event.isCancelled()) {
            if (this.velocityBt.lengthSquared() > 1.0E-8) {
                this.stuckYaw = lerpRotation(this.prevYaw, Directions.yaw(this.velocityBt));
                this.stuckPitch = lerpRotation(this.prevPitch, Directions.pitch(this.velocityBt));
            } else {
                this.stuckYaw = this.prevYaw;
                this.stuckPitch = this.prevPitch;
            }
            Vec normal = switch (hitAxis) {
                case 0 -> new Vec(Math.signum(this.velocityBt.x()), 0.0, 0.0);
                case 1 -> new Vec(0.0, Math.signum(this.velocityBt.y()), 0.0);
                case 2 -> new Vec(0.0, 0.0, Math.signum(this.velocityBt.z()));
                default -> this.velocityBt.normalize();
            };

            this.impactFace = switch (hitAxis) {
                case 0 -> this.velocityBt.x() > 0.0 ? BlockFace.WEST : BlockFace.EAST;
                case 1 -> this.velocityBt.y() > 0.0 ? BlockFace.BOTTOM : BlockFace.TOP;
                case 2 -> this.velocityBt.z() > 0.0 ? BlockFace.NORTH : BlockFace.SOUTH;
                default -> null;
            };
            boolean breakOnHit = this.onStuck();
            if (!this.isRemoved()) {
                if (breakOnHit) {
                    this.setVelocityBt(Vec.ZERO);
                    this.pendingRemove = true;
                } else {
                    Vec flightDir = this.velocityBt.lengthSquared() > 1.0E-8 ? this.velocityBt.normalize() : normal;
                    this.stuckPlacement = this.stickPlacement(resolvedPosition, flightDir);
                    this.justBecameStuck = true;
                    if (this.freezeOnStick()) {
                        this.collisionDirection = normal;
                        this.stuckCollisionPoint = hitPoint;
                        this.stuckSyncCounter = 0L;
                        this.setNoGravity(true);
                        this.setVelocityBt(Vec.ZERO);
                    }
                }
            }
        }
    }

    protected boolean freezeOnStick() {
        return true;
    }

    protected boolean coasting() {
        return false;
    }

    protected BoundingBox moveBox() {
        return this.collisionBox();
    }

    protected boolean stickOnBlockContact() {
        return true;
    }

    protected void onBlockClip(PhysicsResult physics) {
    }

    protected Pos stickPlacement(Pos resolvedPosition, Vec flightDir) {
        return resolvedPosition.sub(flightDir.mul(this.stickPullback));
    }

    private boolean shouldUnstuck() {
        if (this.collisionDirection != null && this.stuckCollisionPoint != null) {
            Point intoBlock = this.stuckCollisionPoint.add(this.collisionDirection.mul(0.5));
            MechanicsWorld world = MechanicsWorld.of(this);
            return !world.isChunkLoaded(intoBlock) ? false : world.getBlock(intoBlock.asBlockVec(), Condition.TYPE).air();
        } else {
            return false;
        }
    }

    private void unstick() {
        EventDispatcher.call(new ProjectileUncollideEvent(this));
        this.collisionDirection = null;
        this.stuckCollisionPoint = null;
        this.setNoGravity(false);
        this.onUnstuck();
    }

    private Vec displacementBt() {
        double rate = TickScaler.stepsPerTick(this.scopeSubject());
        return rate > 1.0 ? this.velocityBt.mul(rate) : this.velocityBt;
    }

    private Vec wireFloor(Vec v) {
        VelocityRule rule = VelocityRule.scoped(this.scopeSubject());
        return !v.isZero() && VelocityRule.wireFloored(rule) ? VelocityRule.wireFloor(rule, v) : v;
    }

    @Override
    protected Vec getVelocityForPacket() {
        return this.isStuck() ? Vec.ZERO : this.wireFloor(TickScaler.wireVelocity(this.scopeSubject(), this.displacementBt()));
    }

    private Vec legacyVelocityForPacket() {
        return this.isStuck() ? Vec.ZERO : this.wireFloor(this.displacementBt());
    }

    protected Vec wireVelocityFor(@NotNull Player viewer) {
        return Polyp.getInstance().clientInfo().isLegacy(viewer) ? this.legacyVelocityForPacket() : this.getVelocityForPacket();
    }

    private void sendPerViewerVelocity(ProjectileEntity.WirePacket packet) {
        Vec modern = this.getVelocityForPacket();
        Vec legacy = this.legacyVelocityForPacket();
        ClientInfoTracker clientInfo = Polyp.getInstance().clientInfo();

        for (Player viewer : this.getViewers()) {
            viewer.sendPacket(packet.build(this.getEntityId(), clientInfo.isLegacy(viewer) ? legacy : modern));
        }
    }

    private void broadcastWireVelocity() {
        if (!this.velocityBt.equals(this.lastBroadcastBt)) {
            this.lastBroadcastBt = this.velocityBt;
            this.sendPerViewerVelocity((id, vel) -> new EntityVelocityPacket(id, vel));
        }
    }

    @Override
    protected void synchronizePosition() {
        if (!this.pendingRemove) {
            if (this.hasNoGravity() && this.velocityBt.isZero()) {
                if (this.getSynchronizationTicks() <= 1L) {
                    this.setSynchronizationTicks(ServerFlag.ENTITY_SYNCHRONIZATION_TICKS);
                }

                super.synchronizePosition();
            } else if (this.isStuck()) {
                this.lastSyncedPosition = this.getPosition();
            } else if (this.getSynchronizationTicks() > 0L) {
                if (this.flightSyncCounter++ % Math.max(1L, this.getSynchronizationTicks()) == 0L) {
                    Pos pos = this.getPosition();
                    if (!(Math.abs(pos.x() - this.lastSyncedPosition.x()) < 0.125)
                        || !(Math.abs(pos.y() - this.lastSyncedPosition.y()) < 0.125)
                        || !(Math.abs(pos.z() - this.lastSyncedPosition.z()) < 0.125)
                        || this.getAliveTicks() - this.lastSyncSendTick >= TickScaler.clientTicks(this.scopeSubject(), 60)) {
                        this.lastSyncSendTick = this.getAliveTicks();
                        boolean carriesVelocity = this.velocitySyncInterval <= 0 || this.velocitySyncInterval >= this.getSynchronizationTicks();
                        if (carriesVelocity) {
                            this.sendPerViewerVelocity((id, vel) -> new EntityTeleportPacket(id, pos, vel, 0, this.onGround));
                        } else {
                            this.sendPacketToViewersAndSelf(new EntityTeleportPacket(this.getEntityId(), pos, Vec.ZERO, 0, this.onGround));
                        }

                        if (carriesVelocity && this.velocitySyncInterval > 0) {
                            this.velocityCarried = true;
                        }

                        this.lastSyncedPosition = pos;
                    }
                }
            }
        }
    }

    private void resyncStuck() {
        Pos pos = this.getPosition();
        this.sendPacketToViewersAndSelf(new EntityTeleportPacket(this.getEntityId(), pos, Vec.ZERO, 0, true));
        this.sendVelocityToViewers(Vec.ZERO);
        this.lastSyncedPosition = pos;
    }

    private void sendVelocityToViewers(@NotNull Vec velocity) {
        this.allowVelocityPacket = true;

        try {
            this.sendPacketToViewersAndSelf(new EntityVelocityPacket(this.getEntityId(), velocity));
        } finally {
            this.allowVelocityPacket = false;
        }
    }

    @Override
    public void sendPacketToViewers(@NotNull SendablePacket packet) {
        if (!(packet instanceof EntityVelocityPacket) || this.allowVelocityPacket) {
            super.sendPacketToViewers(packet);
        } else if (!this.pendingRemove) {
            if (!this.hasNoGravity() || !this.velocityBt.isZero()) {
                if (this.velocitySyncInterval > 0) {
                    if (this.autoVelocityCounter++ % this.velocitySyncInterval == 0L) {
                        if (this.velocityCarried) {
                            this.velocityCarried = false;
                        } else {
                            this.broadcastWireVelocity();
                        }
                    }
                }
            }
        }
    }

    @Override
    public void updateNewViewer(@NotNull Player player) {
        int data = this.shooter != null ? this.shooter.getEntityId() : 0;
        Pos pos = this.getAliveTicks() <= 1L && this.spawnPosition != null ? this.spawnPosition : this.getPosition();
        player.sendPacket(new SpawnEntityPacket(this.getEntityId(), this.getUuid(), this.getEntityType(), pos, pos.yaw(), data, this.wireVelocityFor(player)));
        player.sendPacket(this.getMetadataPacket());
    }

    private void breakParticles() {
        EntityType type = this.getEntityType();
        Particle particle;
        float offset;
        int count;
        if (type == EntityType.SNOWBALL) {
            particle = Particle.ITEM.withItem(ItemStack.of(Material.SNOWBALL));
            offset = 0.0F;
            count = 8;
        } else if (type == EntityType.EGG) {
            particle = Particle.ITEM.withItem(ItemStack.of(Material.EGG));
            offset = 0.05F;
            count = 8;
        } else {
            if (type != EntityType.ENDER_PEARL) {
                return;
            }

            particle = Particle.PORTAL;
            offset = 0.5F;
            count = 32;
        }

        Pos pos = this.getPosition();
        ParticlePacket packet = new ParticlePacket(particle, pos.x(), pos.y(), pos.z(), 0.0F, 0.0F, 0.0F, offset, count);
        ClientInfoTracker clientInfo = Polyp.getInstance().clientInfo();

        for (Player viewer : this.getViewers()) {
            if (!clientInfo.isLegacy(viewer) && !(viewer instanceof OptimizedPlayer op && op.compat().isAnimatiumClient())) {
                viewer.sendPacket(packet);
            }
        }
    }

    @FunctionalInterface
    private interface WirePacket {
        SendablePacket build(int var1, Vec var2);
    }
}
