package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.MinecraftServer;
import net.minestom.server.component.DataComponents;
import net.minestom.server.entity.Player;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventDispatcher;
import net.minestom.server.event.EventListener;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.inventory.InventoryClickEvent;
import net.minestom.server.event.inventory.InventoryPreClickEvent;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.click.Click;
import net.minestom.server.inventory.click.ClickType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * What menus.yml changes about a chest menu, applied as the menu is opened: title, filler, and per item the icon, name,
 * lore and slot, or no item at all; plus items of the operator's own that run a command.
 *
 * <p>A menu is built as if there were no configuration. When an item was moved, a click on it is handed on as a click
 * on the slot the menu put it in, so no menu needs to know. Every click in a menu opened here is cancelled, and menus
 * that listen for {@link InventoryClickEvent} still get theirs.
 */
public final class MenuStyle {

    private static final Logger LOG = Logger.getLogger(MenuStyle.class.getName());
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    /** Clicked slot to the slot the menu knows, -1 for none; and the commands behind the operator's own items. */
    private record Layout(Map<Integer, Integer> slots, Map<Integer, List<String>> commands) { }

    private static final Map<Inventory, Layout> OPENED =
            Collections.synchronizedMap(new WeakHashMap<Inventory, Layout>());

    private MenuStyle() { }

    public static void install(EventNode<Event> events) {
        events.addListener(InventoryPreClickEvent.class, MenuStyle::translate);
        // last, and also when a game that protects the player's items has cancelled the click
        EventNode<Event> last = EventNode.all("lattice:menu-clicks").setPriority(Integer.MAX_VALUE);
        last.addListener(EventListener.builder(InventoryPreClickEvent.class).ignoreCancelled(false).handler(event -> {
            if (!(event.getInventory() instanceof Inventory inv) || !OPENED.containsKey(inv)) {
                if (event.getPlayer().getOpenInventory() instanceof Inventory open && OPENED.containsKey(open))
                    event.setCancelled(true);
                return;
            }
            event.setCancelled(true);
            if (event.getSlot() < 0) return;
            EventDispatcher.call(new InventoryClickEvent(inv, event.getPlayer(), event.getSlot(),
                    type(event.getClick()), event.getClickedItem(), event.getPlayer().getInventory().getCursorItem()));
        }).build());
        events.addChild(last);
    }

    /** Open a menu under the name menus.yml knows it by. */
    public static void open(Player p, String id, Inventory inv) {
        if (p == null || inv == null) return;
        if (!OPENED.containsKey(inv)) OPENED.put(inv, apply(id, inv));
        p.openInventory(inv);
    }

    private static void translate(InventoryPreClickEvent event) {
        Layout layout = event.getInventory() instanceof Inventory inv ? OPENED.get(inv) : null;
        if (layout == null) return;
        int slot = event.getSlot();
        List<String> commands = layout.commands.get(slot);
        Integer known = layout.slots.get(slot);
        if (commands != null) {
            consume(event);
            Player p = event.getPlayer();
            p.closeInventory();
            for (String c : commands) MinecraftServer.getCommandManager().execute(p, c.startsWith("/") ? c.substring(1) : c);
        } else if (known != null && known < 0) {
            consume(event);
        } else if (known != null) {
            event.setClick(switch (event.getClick()) {
                case Click.LeftShift c -> new Click.LeftShift(known);
                case Click.RightShift c -> new Click.RightShift(known);
                case Click.Right c -> new Click.Right(known);
                default -> new Click.Left(known);
            });
        }
    }

    private static void consume(InventoryPreClickEvent event) {
        event.setCancelled(true);
        event.setClick(new Click.Left(-1));
    }

    private static ClickType type(Click click) {
        return switch (click) {
            case Click.LeftShift c -> ClickType.SHIFT_CLICK;
            case Click.RightShift c -> ClickType.SHIFT_CLICK;
            case Click.Right c -> ClickType.RIGHT_CLICK;
            case Click.Double c -> ClickType.DOUBLE_CLICK;
            default -> ClickType.LEFT_CLICK;
        };
    }

    private static Layout apply(String id, Inventory inv) {
        Layout layout = new Layout(new HashMap<Integer, Integer>(), new HashMap<Integer, List<String>>());
        Map<String, Object> style = LatticeConfig.menuStyle(id);
        if (style.isEmpty()) return layout;
        String where = "menus." + id;
        if (style.get("title") != null)
            inv.setTitle(text(style.get("title"), "%title%", LEGACY.serialize(inv.getTitle())));

        int size = inv.getSize();
        ItemStack[] built = new ItemStack[size];
        ItemStack filler = ItemStack.AIR;
        for (int i = 0; i < size; i++) {
            built[i] = inv.getItemStack(i);
            if (isFiller(built[i])) filler = built[i];
        }
        if (style.get("filler") != null) {
            ItemStack shipped = filler;
            Material pane = "none".equalsIgnoreCase(String.valueOf(style.get("filler"))) ? Material.AIR
                    : material(style.get("filler"), where + ".filler");
            if (pane != null) filler = pane == Material.AIR ? ItemStack.AIR : ItemStack.of(pane).withCustomName(Component.text(" "));
            for (int i = 0; i < size; i++)
                if (built[i].isAir() || !shipped.isAir() && built[i].equals(shipped)) inv.setItemStack(i, filler);
        }

        Map<Integer, Map<String, Object>> edits = new LinkedHashMap<Integer, Map<String, Object>>();
        for (Map.Entry<String, Object> e : section(style.get("items")).entrySet()) {
            int slot = find(built, e.getKey());
            if (slot >= 0) edits.put(slot, section(e.getValue()));
        }
        for (Map.Entry<Integer, Map<String, Object>> e : edits.entrySet()) {
            if (!hidden(e.getValue()) && target(e.getValue(), e.getKey(), size) == e.getKey()) continue;
            inv.setItemStack(e.getKey(), filler);
            layout.slots.put(e.getKey(), -1);
        }
        for (Map.Entry<Integer, Map<String, Object>> e : edits.entrySet()) {
            if (hidden(e.getValue())) continue;
            int to = target(e.getValue(), e.getKey(), size);
            inv.setItemStack(to, restyle(built[e.getKey()], e.getValue(), where));
            layout.slots.put(to, e.getKey());
        }
        for (Map.Entry<String, Object> e : section(style.get("add")).entrySet()) {
            Map<String, Object> cfg = section(e.getValue());
            int slot = target(cfg, -1, size);
            if (slot < 0) {
                warn(where + ".add." + e.getKey() + " needs a slot from 0 to " + (size - 1));
                continue;
            }
            inv.setItemStack(slot, restyle(ItemStack.of(Material.PAPER), cfg, where + ".add." + e.getKey()));
            layout.slots.put(slot, -1);
            layout.commands.put(slot, commands(cfg));
        }
        return layout;
    }

    /** An item is named by its slot, counted from 0 at the top left, or by its name without colours. */
    private static int find(ItemStack[] built, String key) {
        if (key.matches("\\d{1,2}")) {
            int slot = Integer.parseInt(key);
            return slot < built.length ? slot : -1;
        }
        for (int i = 0; i < built.length; i++)
            if (!isFiller(built[i]) && plainName(built[i]).equalsIgnoreCase(key.trim())) return i;
        return -1;
    }

    static ItemStack restyle(ItemStack base, Map<String, Object> cfg, String where) {
        ItemStack out = base;
        Material icon = cfg.get("icon") == null ? null : material(cfg.get("icon"), where + " icon");
        if (icon != null) out = out.withMaterial(icon);
        Component name = base.get(DataComponents.CUSTOM_NAME);
        if (cfg.get("name") != null)
            out = out.withCustomName(text(cfg.get("name"), "%name%", name == null ? "" : LEGACY.serialize(name)));
        if (cfg.get("lore") != null) {
            List<Component> built = base.get(DataComponents.LORE) == null ? List.of() : base.get(DataComponents.LORE);
            List<Component> lore = new ArrayList<Component>();
            for (Object line : cfg.get("lore") instanceof List<?> l ? l : List.of(cfg.get("lore"))) {
                if (String.valueOf(line).trim().equals("%lore%")) lore.addAll(built);
                else lore.add(text(line, "%lore%", ""));
            }
            out = out.withLore(lore);
        }
        if (cfg.get("amount") instanceof Number n) out = out.withAmount(Math.max(1, Math.min(64, n.intValue())));
        return out;
    }

    static boolean hidden(Map<String, Object> cfg) { return "true".equalsIgnoreCase(String.valueOf(cfg.get("hidden"))); }

    static int target(Map<String, Object> cfg, int def, int size) {
        return cfg.get("slot") instanceof Number n && n.intValue() >= 0 && n.intValue() < size ? n.intValue() : def;
    }

    static List<String> commands(Map<String, Object> cfg) {
        List<String> out = new ArrayList<String>();
        for (Object c : cfg.get("command") instanceof List<?> l ? l : cfg.get("command") == null ? List.of()
                : List.of(cfg.get("command"))) out.add(String.valueOf(c));
        return out;
    }

    /** A current item id, or one of the 1.8 names the older menus.yml files use. */
    static Material material(Object value, String where) {
        String name = String.valueOf(value).trim().toLowerCase(Locale.ROOT).replace("minecraft:", "");
        name = switch (name) {
            case "bed" -> "red_bed";
            case "eye_of_ender" -> "ender_eye";
            case "skull_item" -> "player_head";
            case "wool" -> "white_wool";
            case "book_and_quill" -> "writable_book";
            case "workbench" -> "crafting_table";
            case "fireball" -> "fire_charge";
            case "firework" -> "firework_rocket";
            case "monster_egg" -> "zombie_spawn_egg";
            case "stained_glass_pane" -> "gray_stained_glass_pane";
            case "wood" -> "oak_planks";
            case "ender_stone" -> "end_stone";
            default -> name;
        };
        Material m = null;
        try { m = Material.fromKey("minecraft:" + name); } catch (RuntimeException ignored) { }
        if (m == null) warn(where + ": there is no item called '" + value + "'");
        return m;
    }

    static Map<String, Object> section(Object value) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (value instanceof Map<?, ?> m) for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        return out;
    }

    private static Component text(Object value, String placeholder, String shipped) {
        return LEGACY.deserialize(LatticeConfig.color(String.valueOf(value)).replace(placeholder, shipped));
    }

    private static boolean isFiller(ItemStack item) {
        return item.material().key().value().endsWith("glass_pane") && plainName(item).isBlank();
    }

    private static String plainName(ItemStack item) {
        Component name = item.get(DataComponents.CUSTOM_NAME);
        return name == null ? "" : LEGACY.serialize(name).replaceAll("\u00a7.", "").trim();
    }

    private static void warn(String what) {
        if (WARNED.add(what)) LOG.warning("[menus.yml] " + what);
    }
}
