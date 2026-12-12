#!/usr/bin/env python3
"""Collect Hypixel Quick Buy item slugs from Bordic's cached API, so the mapping is evidence-based.

Bordic republishes Hypixel's player data without an API key. Each player's layout is
stats.Bedwars.favourites_<mode> - a comma-separated list of the shop's own item ids, which are
DISPLAY slugs ("chainmail_boots", "speed_ii_potion_(45_seconds)", "stick_(knockback_i)") rather than
the enum names this server uses, so an import has to translate them.

Rather than invent the translations, this samples real players and reports every distinct slug seen,
which is what the mapping table in BedwarsAdminTools is built from.

Usage: tools/collect_hypixel_shop_slugs.py <uuid-or-name> [...]
"""
import json
import subprocess
import sys

API = "https://api.bordic.xyz/v3/cache/hypixel?uuid="

# a spread of players known to have played Bed Wars, so the sample covers many items
SAMPLE = [
    "786162f9-eb75-4a15-bd87-6e9b892906ea",
    "07a9b1e8a1b41f9fb5b6f6a5d1b8b1c8",
]


def fetch(uuid):
    r = subprocess.run(["curl", "-sS", "--max-time", "30", "-A", "Mozilla/5.0", API + uuid],
                       capture_output=True, text=True, timeout=60)
    if r.returncode != 0 or not r.stdout:
        return None
    try:
        d = json.loads(r.stdout)
    except Exception:
        return None
    if not d.get("success"):
        return None
    return d.get("player") or {}


def main():
    targets = sys.argv[1:] or SAMPLE
    slugs = {}
    for t in targets:
        p = fetch(t)
        if not p:
            print("no data for", t)
            continue
        name = p.get("displayname") or p.get("playername") or t
        bw = (p.get("stats") or {}).get("Bedwars") or {}
        favs = {k: v for k, v in bw.items() if k.startswith("favourites")}
        if not favs:
            print("%-18s no favourites (%d bedwars keys)" % (name, len(bw)))
            continue
        for key, value in favs.items():
            for slug in str(value).split(","):
                s = slug.strip()
                if not s:
                    continue
                # keep an example player for each slug, so a mapping can be checked against a real layout
                slugs.setdefault(s, set()).add(name)
        print("%-18s %d layout(s): %s" % (name, len(favs), ", ".join(sorted(favs))))

    print("\n%d distinct slug(s):" % len(slugs))
    for s in sorted(slugs):
        print("   %-34s (seen on %s)" % (s, ", ".join(sorted(slugs[s]))[:60]))
    json.dump({k: sorted(v) for k, v in slugs.items()}, open("/tmp/shop_slugs.json", "w"), indent=1)


if __name__ == "__main__":
    main()
