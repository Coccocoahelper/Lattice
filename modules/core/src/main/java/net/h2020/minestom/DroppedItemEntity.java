package net.h2020.minestom;

import net.minestom.server.entity.ItemEntity;
import net.minestom.server.event.EventDispatcher;
import net.minestom.server.event.entity.EntityItemMergeEvent;
import net.minestom.server.instance.EntityTracker;
import net.minestom.server.instance.Instance;
import net.minestom.server.item.ItemStack;
import net.minestom.server.utils.time.TimeUnit;

/**
 * A dropped item with the parts of HypixelRecreation's {@code VanillaItemEntity} Minestom omits: a 6000-tick
 * despawn (5 minutes, 1.8 {@code EntityItem.age}) and merging that ignores the pickup delay (1.8 combines fresh
 * drops immediately; Minestom's own scan waits until both items are pickable).
 */
public final class DroppedItemEntity extends ItemEntity {

    public static final int DESPAWN_TICKS = 6000;
    private static final int MERGE_CHECK_INTERVAL_TICKS = 10;
    private static final float MERGE_RANGE = 0.5f;

    private int despawnTicks = DESPAWN_TICKS;
    private int ticksSinceMergeCheck;

    public DroppedItemEntity(ItemStack itemStack) {
        super(itemStack);
        setMergeRange(MERGE_RANGE);
    }

    public int despawnTicks() { return despawnTicks; }

    public void setDespawnTicks(int despawnTicks) { this.despawnTicks = despawnTicks; }

    @Override
    public void spawn() {
        super.spawn();
        if (despawnTicks > 0) scheduleRemove(despawnTicks, TimeUnit.SERVER_TICK);
    }

    @Override
    public void update(long time) {
        if (++ticksSinceMergeCheck < MERGE_CHECK_INTERVAL_TICKS) return;
        ticksSinceMergeCheck = 0;
        mergeNearby();
    }

    private void mergeNearby() {
        Instance instance = getInstance();
        if (instance == null || isRemoved() || !isMergeable()) return;
        instance.getEntityTracker().nearbyEntities(getPosition(), getMergeRange(),
                EntityTracker.Target.ITEMS, other -> {
                    if (other == this || other.isRemoved()) return;
                    if (!(other instanceof ItemEntity item)) return;
                    if (item.getInstance() != instance || !item.isMergeable()) return;
                    ItemStack held = getItemStack();
                    ItemStack absorbed = item.getItemStack();
                    if (held.isAir() || absorbed.isAir() || !held.isSimilar(absorbed)) return;
                    int total = held.amount() + absorbed.amount();
                    if (total <= 0 || total > held.maxStackSize()) return;
                    EntityItemMergeEvent event = new EntityItemMergeEvent(this, item,
                            held.withAmount(total));
                    EventDispatcher.callCancellable(event, () -> {
                        setItemStack(event.getResult());
                        item.remove();
                    });
                });
    }
}
