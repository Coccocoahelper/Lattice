package net.h2020.minestom;

import net.h2020.api.game.BedwarsTools;
import net.minestom.server.command.CommandSender;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.block.Block;
import org.yaml.snakeyaml.Yaml;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bed Wars admin/import hooks core can call through the {@link BedwarsTools} service. */
public final class BedwarsToolsImpl implements BedwarsTools {

    private static final Map<String, String> HYPIXEL_SLUGS = buildSlugMap();

    @Override public void teamChest(CommandSender sender, Player asPlayerOrNull) { }
    @Override public void placeCheck(CommandSender sender, Block block) { }
    @Override public void testDeposit(CommandSender sender, Player player, boolean enderChest) { }
    @Override public void generators(CommandSender sender, Player asPlayerOrNull) { }
    @Override public void tower(CommandSender sender, Pos at) { }
    @Override public void reload() { }
    @Override public void applySprint(boolean on) { }

    @Override public List<String> quickBuyLayout(Player p) {
        return p == null ? java.util.Collections.emptyList() : ShopMenu.layoutNames(p.getUuid());
    }

    @Override public String setQuickBuyLayout(Player p, List<String> items) {
        if (p == null) return "no player";
        return ShopMenu.setLayoutNames(p.getUuid(), items);
    }

    @Override public List<String> defaultQuickBuyLayout() {
        List<String> out = new ArrayList<String>();
        for (ShopItem i : ShopMenu.defaultQuickBuy()) out.add(i == null ? null : i.name());
        return out;
    }

    @Override public List<String> namedQuickBuyLayout(String name) {
        if (name == null) return null;
        String key = name.trim();
        if (key.equalsIgnoreCase("default")) return defaultQuickBuyLayout();
        Path presets = Path.of(System.getProperty("lattice.config", "run/plugins/Lattice/config.yml"))
                .toAbsolutePath().getParent().resolve("shops").resolve("quick-buy-presets.yml");
        if (Files.isRegularFile(presets)) {
            try {
                Object root = new Yaml().load(Files.newBufferedReader(presets));
                if (root instanceof Map<?, ?> m) {
                    Object raw = m.get(key.toLowerCase(Locale.ROOT));
                    if (raw == null) raw = m.get(key);
                    if (raw instanceof List<?> l && !l.isEmpty()) {
                        List<String> out = new ArrayList<String>();
                        for (Object o : l) out.add(o == null ? null : String.valueOf(o));
                        return out;
                    }
                }
            } catch (Exception ignored) { }
        }
        return fromHypixel(key);
    }

    private static List<String> fromHypixel(String usernameOrUuid) {
        String base = "https://api.bordic.xyz/v3/cache/hypixel";
        try {
            String param = usernameOrUuid.matches("[0-9a-fA-F-]{32,36}") ? "uuid" : "name";
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(
                    base + "?" + param + "=" + java.net.URLEncoder.encode(usernameOrUuid.trim(), "UTF-8"))
                    .openConnection();
            c.setRequestProperty("User-Agent", "Lattice/1.0");
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() != 200) return null;
            String body = new java.util.Scanner(c.getInputStream(), "UTF-8").useDelimiter("\\A").next();
            return parseFavourites(body);
        } catch (Throwable t) {
            return null;
        }
    }

    static List<String> parseFavourites(String body) {
        if (body == null) return null;
        Matcher m = Pattern.compile("\"favourites_[a-z0-9_]+\"\\s*:\\s*\"([^\"]*)\"").matcher(body);
        if (!m.find()) return null;
        String csv = m.group(1);
        if (csv.trim().isEmpty()) return null;
        List<String> out = new ArrayList<String>();
        for (String raw : csv.split(",", -1)) {
            String slug = raw.trim().toLowerCase(Locale.ROOT);
            if (slug.isEmpty() || slug.equals("null") || slug.equals("empty")) {
                out.add(null);
                continue;
            }
            out.add(HYPIXEL_SLUGS.get(slug));
        }
        return out;
    }

    private static Map<String, String> buildSlugMap() {
        Map<String, String> m = new HashMap<String, String>();
        m.put("wool", "WOOL");
        m.put("oak_wood_planks", "WOOD");
        m.put("wood", "WOOD");
        m.put("hardened_clay", "HARDENED_CLAY");
        m.put("blast-proof_glass", "BLAST_PROOF_GLASS");
        m.put("end_stone", "END_STONE");
        m.put("ladder", "LADDER");
        m.put("obsidian", "OBSIDIAN");
        m.put("stone_sword", "STONE_SWORD");
        m.put("iron_sword", "IRON_SWORD");
        m.put("diamond_sword", "DIAMOND_SWORD");
        m.put("stick_(knockback_i)", "KNOCKBACK_STICK");
        m.put("chainmail_boots", "CHAINMAIL_ARMOR");
        m.put("iron_boots", "IRON_ARMOR");
        m.put("diamond_boots", "DIAMOND_ARMOR");
        m.put("shears", "SHEARS");
        m.put("wooden_pickaxe", "PICKAXE");
        m.put("wooden_axe", "AXE");
        m.put("arrow", "ARROW");
        m.put("bow", "BOW");
        m.put("bow_(power_i)", "POWER_BOW");
        m.put("bow_(power_i__punch_i)", "PUNCH_BOW");
        m.put("speed_ii_potion_(45_seconds)", "SPEED_POTION");
        m.put("jump_v_potion_(45_seconds)", "JUMP_POTION");
        m.put("invisibility_potion_(30_seconds)", "INVISIBILITY_POTION");
        m.put("golden_apple", "GOLDEN_APPLE");
        m.put("bed_bug", "BEDBUG");
        m.put("dream_defender", "DREAM_DEFENDER");
        m.put("fireball", "FIREBALL");
        m.put("tnt", "TNT");
        m.put("ender_pearl", "ENDER_PEARL");
        m.put("water_bucket", "WATER_BUCKET");
        m.put("bridge_egg", "BRIDGE_EGG");
        m.put("magic_milk", "MAGIC_MILK");
        m.put("sponge", "SPONGE");
        m.put("pop-up_tower", "POPUP_TOWER");
        m.put("iron_golem_spawn_egg", "DREAM_DEFENDER");
        m.put("silverfish_spawn_egg", "BEDBUG");
        m.put("compact_pop-up_tower", "POPUP_TOWER");
        return m;
    }
}
