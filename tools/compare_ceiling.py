#!/usr/bin/env python3
"""Compare the current ceiling rule against the lobby-aware one, map by map.

The aggregate MAE barely moves (7.04 -> 6.74), so the question is whether the new rule fixes the
CATEGORY of failure that the old one cannot: a map whose waiting lobby sits close enough to the
arena that gap-clustering merges them. Those maps overshot by 30-37 blocks. A rule that excludes
everything at or above the known lobby height cannot make that mistake at all.

Reports, for both rules: overall MAE, worst case, how many maps are within 2/5/10, and the change
per map for the ones that were worst under the old rule.

Usage: tools/compare_ceiling.py [y_profiles.json] [maps root]
"""
import glob
import json
import os
import statistics
import sys

import yaml

PROFILES = sys.argv[1] if len(sys.argv) > 1 else "/home/ubuntu/.hermes/cache/scratch/y_profiles.json"
MAPS = sys.argv[2] if len(sys.argv) > 2 else "maps"


def lobby_y():
    out = {}
    for f in glob.glob(os.path.join(MAPS, "bedwars", "*", "map.yml")):
        try:
            d = yaml.safe_load(open(f, encoding="utf-8", errors="replace")) or {}
        except Exception:
            continue
        pts = (d.get("points") or {}).get("waiting.lobby") or []
        if pts and isinstance(pts[0], dict) and "y" in pts[0]:
            out[d.get("name") or os.path.basename(os.path.dirname(f))] = pts[0]["y"]
    return out


def band_top(ys, hist, gap=8):
    clusters, cur = [], [ys[0]]
    for y in ys[1:]:
        if y - cur[-1] <= gap:
            cur.append(y)
        else:
            clusters.append(cur); cur = [y]
    clusters.append(cur)
    best = max(clusters, key=lambda c: sum(hist[y] for y in c))
    return best[-1]


def main():
    data = json.load(open(PROFILES))
    lobby = lobby_y()
    rows = []
    for name, d in data.items():
        if d.get("wiki_ceil") is None:
            continue
        hist = {int(k): v for k, v in d["hist"].items()}
        rows.append({"name": name, "hist": hist, "wiki": d["wiki_ceil"],
                     "lobby_y": lobby.get(name)})

    def old(r):
        return band_top(sorted(r["hist"]), r["hist"]) + 1

    def new(r):
        ly = r["lobby_y"]
        if ly is None:
            return old(r)
        ys = sorted(y for y in r["hist"] if y < ly - 2)
        if not ys:
            return old(r)
        return band_top(ys, r["hist"]) + 1

    for r in rows:
        r["old"] = old(r)
        r["new"] = new(r)
        r["old_err"] = r["old"] - r["wiki"]
        r["new_err"] = r["new"] - r["wiki"]

    def summarise(label, key):
        errs = [r[key] for r in rows]
        a = [abs(e) for e in errs]
        print("%-8s MAE=%5.2f  worst=%3d  within2=%5.1f%%  within5=%5.1f%%  within10=%5.1f%%"
              % (label, statistics.mean(a), max(a, key=abs) if False else max(errs, key=abs),
                 sum(1 for e in a if e <= 2) / len(a) * 100,
                 sum(1 for e in a if e <= 5) / len(a) * 100,
                 sum(1 for e in a if e <= 10) / len(a) * 100))

    print("%d map(s)\n" % len(rows))
    summarise("old", "old_err")
    summarise("new", "new_err")

    improved = [r for r in rows if abs(r["new_err"]) < abs(r["old_err"])]
    worsened = [r for r in rows if abs(r["new_err"]) > abs(r["old_err"])]
    print("\nimproved %d, unchanged %d, worsened %d"
          % (len(improved), len(rows) - len(improved) - len(worsened), len(worsened)))

    print("\nold rule's worst 10, and what the new rule gives:")
    print("%-24s %6s %6s %7s %7s" % ("map", "lobbyY", "wiki", "old err", "new err"))
    for r in sorted(rows, key=lambda x: -abs(x["old_err"]))[:10]:
        print("%-24s %6s %6d %+7d %+7d"
              % (r["name"][:24], r["lobby_y"], r["wiki"], r["old_err"], r["new_err"]))

    if worsened:
        print("\nworsened (new rule is further from official):")
        for r in sorted(worsened, key=lambda x: -abs(x["new_err"]))[:8]:
            print("   %-24s wiki %3d  old %+3d  new %+3d" % (r["name"][:24], r["wiki"], r["old_err"], r["new_err"]))


if __name__ == "__main__":
    main()
