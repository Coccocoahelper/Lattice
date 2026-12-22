package net.h2020.minestom;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.metadata.other.ArmorStandMeta;
import net.minestom.server.instance.Instance;

import java.util.ArrayList;
import java.util.List;

/** Clickable-NPC hologram: one invisible marker armor stand per line, viewer-scoped like core's Hologram. */
public final class NpcHologram {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    public static final double SPACING = 0.28;
    private static final double MARKER_NAME_OFFSET = 0.5;

    private final List<Entity> stands = new ArrayList<Entity>();
    private final List<String> lines = new ArrayList<String>();
    private Pos bottom;

    public NpcHologram(Instance instance, Pos bottom, List<String> initial) {
        this.bottom = bottom;
        int n = initial.size();
        for (int i = 0; i < n; i++) {
            Entity as = new Entity(EntityType.ARMOR_STAND);
            as.setAutoViewable(false);
            as.setNoGravity(true);
            as.setInvisible(true);
            as.setCustomName(LEGACY.deserialize(initial.get(i)));
            as.setCustomNameVisible(true);
            try {
                as.editEntityMeta(ArmorStandMeta.class, m -> {
                    m.setMarker(true);
                    m.setSmall(true);
                    m.setHasNoBasePlate(true);
                });
            } catch (Throwable ignored) { }
            double y = bottom.y() + (n - 1 - i) * SPACING - MARKER_NAME_OFFSET;
            as.setInstance(instance, new Pos(bottom.x(), y, bottom.z(), 0f, 0f)).join();
            stands.add(as);
            lines.add(initial.get(i));
        }
    }

    public List<String> lines() { return new ArrayList<String>(lines); }
    public List<Integer> entityIds() {
        List<Integer> ids = new ArrayList<Integer>();
        for (Entity as : stands) ids.add(as.getEntityId());
        return ids;
    }
    public List<Pos> standPositions() {
        List<Pos> out = new ArrayList<Pos>();
        for (Entity as : stands) out.add(as.getPosition());
        return out;
    }
    public void show(Player p) { for (Entity as : stands) as.addViewer(p); }
    public void hide(Player p) { for (Entity as : stands) as.removeViewer(p); }

    public void setLine(int index, String text) {
        if (index < 0 || index >= stands.size() || text == null || text.equals(lines.get(index))) return;
        lines.set(index, text);
        stands.get(index).setCustomName(LEGACY.deserialize(text));
    }

    public void moveTo(Pos newBottom) {
        if (newBottom == null) return;
        this.bottom = newBottom;
        int n = stands.size();
        for (int i = 0; i < n; i++) {
            double y = newBottom.y() + (n - 1 - i) * SPACING - MARKER_NAME_OFFSET;
            stands.get(i).teleport(new Pos(newBottom.x(), y, newBottom.z(), 0f, 0f));
        }
    }

    public void remove() {
        for (Entity as : stands) as.remove();
        stands.clear();
    }
}
