package net.h2020.minestom;

import org.yaml.snakeyaml.Yaml;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Editable Bed Wars shop catalogue (shops/bedwars.yml) and bundled Quick Buy presets
 * (shops/quick-buy-presets.yml). Exported from the code table on first enable, overlaid by load(), and re-read by
 * /h2020 reload / /lattice reload.
 */
public final class ShopConfig {

    private static Path overrideDir;

    private ShopConfig() { }

    public static void setDirForTest(Path dir) { overrideDir = dir; }

    public static Path shopsDir() {
        if (overrideDir != null) return overrideDir;
        try { return LatticeConfig.dataDir().resolve("shops"); }
        catch (Throwable t) { return Path.of("run/plugins/Lattice/shops"); }
    }

    public static Path catalogPath() { return shopsDir().resolve("bedwars.yml"); }
    public static Path presetsPath() { return shopsDir().resolve("quick-buy-presets.yml"); }

    /** Write the current catalogue to shops/bedwars.yml when it does not exist. */
    public static synchronized boolean export() {
        Path f = catalogPath();
        if (Files.isRegularFile(f)) return false;
        try {
            if (f.getParent() != null) Files.createDirectories(f.getParent());
            List<String> lines = new ArrayList<String>();
            lines.add("# Bed Wars shop catalogue. Edit names, categories and prices, or set enabled: false to hide an item.");
            lines.add("# Optional: icon: red_wool and description: \"...\". They change the menu, not what is bought.");
            lines.add("# Currency: IRON, GOLD, EMERALD, DIAMOND. Restart or /h2020 reload to apply.");
            for (ShopItem i : ShopItem.values()) {
                lines.add("");
                lines.add(i.name().toLowerCase(Locale.ROOT) + ":");
                lines.add("  name: \"" + i.displayName + "\"");
                lines.add("  category: " + i.category.name());
                lines.add("  currency: " + i.currency.name());
                lines.add("  price: " + i.cost);
                lines.add("  enabled: true");
            }
            Files.write(f, lines, StandardCharsets.UTF_8);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Apply shops/bedwars.yml: name, description, icon, category, price, currency and enabled. Unknown ids are ignored. */
    @SuppressWarnings("unchecked")
    public static synchronized void load() {
        ShopItem.resetOverrides();
        Path f = catalogPath();
        if (!Files.isRegularFile(f)) return;
        try {
            Object root = new Yaml().load(Files.readString(f, StandardCharsets.UTF_8));
            if (!(root instanceof Map<?, ?> map)) return;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                ShopItem item;
                try { item = ShopItem.valueOf(String.valueOf(e.getKey()).toUpperCase(Locale.ROOT)); }
                catch (IllegalArgumentException ex) { continue; }
                if (!(e.getValue() instanceof Map<?, ?> cfg)) continue;
                if (cfg.containsKey("enabled")) {
                    Object en = cfg.get("enabled");
                    boolean on = en instanceof Boolean b ? b : !"false".equalsIgnoreCase(String.valueOf(en));
                    ShopItem.setEnabled(item, on);
                } else {
                    ShopItem.setEnabled(item, true);
                }
                ShopCategory category = null;
                if (cfg.get("category") != null) {
                    try { category = ShopCategory.valueOf(String.valueOf(cfg.get("category")).toUpperCase(Locale.ROOT)); }
                    catch (IllegalArgumentException ignored) { }
                }
                ShopItem.setLook(item, new ShopItem.Look(
                        cfg.get("name") == null ? null : LatticeConfig.color(String.valueOf(cfg.get("name"))),
                        cfg.get("description") == null ? null : LatticeConfig.color(String.valueOf(cfg.get("description"))),
                        cfg.get("icon") == null ? null : MenuStyle.material(cfg.get("icon"), "shops/bedwars.yml " + e.getKey()),
                        category));
                ShopItem.Currency cur = item.currency;
                if (cfg.get("currency") != null) {
                    try { cur = ShopItem.Currency.valueOf(String.valueOf(cfg.get("currency")).toUpperCase(Locale.ROOT)); }
                    catch (IllegalArgumentException ignored) { }
                }
                int price = -1;
                if (cfg.get("price") instanceof Number n) price = Math.max(1, n.intValue());
                else if (cfg.get("price") != null) {
                    try { price = Math.max(1, Integer.parseInt(String.valueOf(cfg.get("price")).trim())); }
                    catch (NumberFormatException ignored) { }
                }
                if (price > 0) ShopItem.overridePrice(item, cur, price);
                else if (cur != item.currency) ShopItem.overridePrice(item, cur, -1);
            }
        } catch (Throwable ignored) {
            // malformed edits must not take the shop down; defaults remain
        }
    }

    /** Seed the bundled rusher/defensive/clutch Quick Buy presets on first use. */
    public static synchronized boolean ensurePresets() {
        Path f = presetsPath();
        if (Files.isRegularFile(f)) return false;
        try {
            if (f.getParent() != null) Files.createDirectories(f.getParent());
            String text = "# Named Quick Buy layouts a player can import from /settings -> Import Quick Buy layout.\n"
                    + "# Each key is a name the player types; the value is bedwars shop item ids in slot order.\n"
                    + "# \"default\" is always available and does not need an entry here.\n\n"
                    + "rusher:\n  - wool\n  - stone_sword\n  - iron_armor\n  - pickaxe\n  - fireball\n  - tnt\n\n"
                    + "defensive:\n  - wool\n  - hardened_clay\n  - end_stone\n  - iron_sword\n  - iron_armor\n  - golden_apple\n  - water_bucket\n\n"
                    + "clutch:\n  - wool\n  - ender_pearl\n  - golden_apple\n  - water_bucket\n  - fireball\n  - ladder\n";
            Files.writeString(f, text, StandardCharsets.UTF_8);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
