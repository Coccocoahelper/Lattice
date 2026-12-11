#!/usr/bin/env python3
"""Fit the build FLOOR against the official Minimum Build Limit, with cross-validation.

The ceiling has a second exact source (the waiting-lobby clearance); the floor has only geometry,
so the only route to a good floor guess is a better feature set. Candidates:

  spawn_min - k   the lowest team spawn, which is where players stand
  band_lo  + k    the lowest layer of the arena band
  world_min + k   the lowest block in the world (usually far under the islands)

and combinations, chosen by held-out error rather than fitted error.

Usage: tools/fit_floor.py [folds]
"""
import glob
import json
import os
import random
import statistics
import sys

import yaml

PROFILES = "/home/ubuntu/.hermes/cache/scratch/y_profiles.json"
MAPS = "maps"
FOLDS = int(sys.argv[1]) if len(sys.argv) > 1 else 5


def clusters(hist, gap=8):
    ys = sorted(hist)
    out, cur = [], [ys[0]]
    for y in ys[1:]:
        if y - cur[-1] <= gap:
            cur.append(y)
        else:
            out.append(cur); cur = [y]
    out.append(cur)
    return out


def map_points():
    """map name -> {'spawn_min', 'spawn_max', 'bed_min', 'mid'}"""
    out = {}
    for f in glob.glob(os.path.join(MAPS, "bedwars", "*", "map.yml")):
        try:
            d = yaml.safe_load(open(f, encoding="utf-8", errors="replace")) or {}
        except Exception:
            continue
        name = d.get("name") or os.path.basename(os.path.dirname(f))
        pts = d.get("points") or {}
        spawns = [p["y"] for k, v in pts.items() if k.endswith(".spawn") and v
                  for p in v if isinstance(p, dict) and "y" in p]
        beds = [p["y"] for k, v in pts.items() if k.endswith(".bed") and v
                for p in v if isinstance(p, dict) and "y" in p]
        mid = (pts.get("mid") or [{}])[0].get("y") if pts.get("mid") else None
        out[name] = {"spawn_min": min(spawns) if spawns else None,
                     "spawn_max": max(spawns) if spawns else None,
                     "bed_min": min(beds) if beds else None,
                     "mid": mid}
    return out


def main():
    data = json.load(open(PROFILES))
    pts = map_points()

    rows = []
    for name, d in data.items():
        if d.get("wiki_floor") is None:
            continue
        hist = {int(k): v for k, v in d["hist"].items()}
        cs = clusters(hist)
        arena = max(cs, key=lambda c: sum(hist[y] for y in c))
        p = pts.get(name) or {}
        if p.get("spawn_min") is None:
            continue
        rows.append({"name": name, "wiki": d["wiki_floor"],
                     "band_lo": arena[0], "band_hi": arena[-1],
                     "world_min": min(hist), "spawn_min": p["spawn_min"],
                     "bed_min": p.get("bed_min"), "mid": p.get("mid")})
    print("%d map(s) with a published floor and a spawn\n" % len(rows))

    def mae(rs, fn):
        e = [fn(r) - r["wiki"] for r in rs if fn(r) is not None]
        return statistics.mean(abs(x) for x in e), sum(1 for x in e if abs(x) <= 5) / len(e) * 100

    cands = []
    for k in range(0, 21):
        cands.append(("spawn_min - %d" % k, lambda r, k=k: r["spawn_min"] - k))
    for k in range(-4, 17):
        cands.append(("band_lo + %d" % k, lambda r, k=k: r["band_lo"] + k))
    for k in range(0, 30):
        cands.append(("world_min + %d" % k, lambda r, k=k: r["world_min"] + k))

    print("full-set scores (fitted, so flattering):")
    scored = []
    for label, fn in cands:
        m, w5 = mae(rows, fn)
        scored.append((m, w5, label, fn))
    for m, w5, label, _ in sorted(scored)[:6]:
        print("   %-22s MAE %5.2f  within5 %5.1f%%" % (label, m, w5))

    print("\nheld-out (tune on 70 per cent, score on the rest, %d folds):" % FOLDS)
    acc = {}
    for seed in range(1, FOLDS + 1):
        random.seed(seed)
        idx = list(range(len(rows)))
        random.shuffle(idx)
        cut = int(len(idx) * 0.7)
        tr = [rows[i] for i in idx[:cut]]
        te = [rows[i] for i in idx[cut:]]
        best = min(((mae(tr, fn)[0], label, fn) for label, fn in cands), key=lambda x: x[0])
        m, w5 = mae(te, best[2])
        acc[best[1]] = acc.get(best[1], 0) + 1
        print("   fold %d: chose %-20s held-out MAE %5.2f  within5 %5.1f%%" % (seed, best[1], m, w5))
    print("\nchosen across folds:", dict(sorted(acc.items(), key=lambda kv: -kv[1])))


if __name__ == "__main__":
    main()
