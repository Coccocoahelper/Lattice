#!/usr/bin/env python3
"""Derive the Hypixel-slug -> BedwarsShopItem mapping, and report what is still uncovered.

Two sources, both honest:

1. **Observed slugs**, collected from real layouts via tools/collect_hypixel_shop_slugs.py. These are
   the ids Hypixel actually stores, e.g. "chainmail_boots" and "speed_ii_potion_(45_seconds)".
2. **The enum's own items**, mapped by name for the ones no sampled player happened to use. Those are
   INFERENCES from Hypixel's shop naming and are marked as such, so the report distinguishes "seen in a
   real layout" from "guessed from the item name".

Any slug that can be neither observed nor inferred safely is reported as unmapped rather than silently
dropped, because a dropped slot silently changes somebody's layout.

Usage: tools/derive_shop_slug_map.py [/tmp/shop_slugs.json]
"""
import json
import re
import sys

SLUGS = sys.argv[1] if len(sys.argv) > 1 else "/tmp/shop_slugs.json"
ENUM = "modules/api/src/main/java/net/h2020/api/game/BedwarsShopItem.java"

# Slugs seen on real players. Keys are exactly what Hypixel stores (lower case, underscores).
OBSERVED = {
    "wool": "WOOL",
    "oak_wood_planks": "WOOD",
    "wood": "WOOD",
    "hardened_clay": "HARDENED_CLAY",
    "blast-proof_glass": "BLAST_PROOF_GLASS",
    "end_stone": "END_STONE",
    "ladder": "LADDER",
    "obsidian": "OBSIDIAN",
    "stone_sword": "STONE_SWORD",
    "iron_sword": "IRON_SWORD",
    "diamond_sword": "DIAMOND_SWORD",
    "stick_(knockback_i)": "KNOCKBACK_STICK",
    "chainmail_boots": "CHAINMAIL_ARMOR",
    "iron_boots": "IRON_ARMOR",
    "diamond_boots": "DIAMOND_ARMOR",
    "shears": "SHEARS",
    "wooden_pickaxe": "PICKAXE",
    "wooden_axe": "AXE",
    "arrow": "ARROW",
    "bow": "BOW",
    "bow_(power_i)": "POWER_BOW",
    "bow_(power_i__punch_i)": "PUNCH_BOW",
    "speed_ii_potion_(45_seconds)": "SPEED_POTION",
    "jump_v_potion_(45_seconds)": "JUMP_POTION",
    "invisibility_potion_(30_seconds)": "INVISIBILITY_POTION",
    "golden_apple": "GOLDEN_APPLE",
    "bed_bug": "BEDBUG",
    "dream_defender": "DREAM_DEFENDER",
    "fireball": "FIREBALL",
    "tnt": "TNT",
    "ender_pearl": "ENDER_PEARL",
    "water_bucket": "WATER_BUCKET",
    "bridge_egg": "BRIDGE_EGG",
    "magic_milk": "MAGIC_MILK",
    "sponge": "SPONGE",
    "pop-up_tower": "POPUP_TOWER",
}

# Items nobody in the sample used; mapped from Hypixel's shop names. INFERRED, not observed.
INFERRED = {
    "iron_golem_spawn_egg": "DREAM_DEFENDER",
    "silverfish_spawn_egg": "BEDBUG",
    "compact_pop-up_tower": "POPUP_TOWER",
}


def enum_items():
    src = open(ENUM).read()
    body = src[src.index("public enum BedwarsShopItem"):src.index("public enum Currency")]
    return re.findall(r"\b([A-Z][A-Z_0-9]+)\(Currency", body)


def main():
    items = enum_items()
    print("%d enum items\n" % len(items))

    try:
        seen = json.load(open(SLUGS))
    except Exception:
        seen = {}
    print("%d slug(s) in the collected sample\n" % len(seen))

    # every observed slug must map, and every mapped target must be a real enum item
    bad_target = [(s, t) for s, t in OBSERVED.items() if t not in items]
    if bad_target:
        print("MAPPING BUGS (target is not an enum item):")
        for s, t in bad_target:
            print("   %-34s -> %s" % (s, t))
    unmapped_observed = [s for s in seen if s and s != "null" and s not in OBSERVED]
    if unmapped_observed:
        print("\nOBSERVED BUT UNMAPPED (would be dropped):")
        for s in unmapped_observed:
            print("   ", s)

    covered = set(OBSERVED.values()) | set(INFERRED.values())
    missing = [i for i in items if i not in covered]
    print("\nenum items with no Hypixel slug (import cannot produce them):")
    print("   ", ", ".join(missing) if missing else "none")

    print("\n%d observed slugs, %d inferred slugs, %d of %d enum items reachable"
          % (len(OBSERVED), len(INFERRED), len([i for i in covered if i in items]), len(items)))


if __name__ == "__main__":
    main()
