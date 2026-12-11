#!/usr/bin/env python3
"""Test whether a multi-feature fit beats the single-term ceiling rule.

The profile of Fort Doon shows the limit is not a geometric fact: its arena tops at y=88 and the
official ceiling is 140, 52 blocks higher. That is a designer's allowance for how much sky players
get, not a measurement. Most maps do sit near "arena top + 1", which is why that rule scores 7
blocks of error, but a handful are far above and no geometric quantity predicts them.

This fits an ordinary least-squares model over the features a re-import can compute, and reports
whether it actually beats the constant-offset rule - with a held-out split, because a fitted model
that only wins on its own training rows is not an improvement.

Features: band_hi, band_lo, spawn_min (lowest team spawn), world_max, n_cols, and the gap between
the arena top and the lowest lobby layer.

Usage: tools/fit_ceiling_lsq.py
"""
import glob
import json
import os
import random
import statistics

import yaml

PROFILES = "/home/ubuntu/.hermes/cache/scratch/y_profiles.json"
MAPS = "maps"


def lobby_y():
    out = {}
    for f in glob.glob(os.path.join(MAPS, "bedwars", "*", "map.yml")):
        try:
            d = yaml.safe_load(open(f, encoding="utf-8", errors="replace")) or {}
        except Exception:
            continue
        name = d.get("name") or os.path.basename(os.path.dirname(f))
        pts = (d.get("points") or {}).get("waiting.lobby") or []
        if pts and isinstance(pts[0], dict) and "y" in pts[0]:
            out[name] = pts[0]["y"]
    return out


def spawn_min():
    out = {}
    for f in glob.glob(os.path.join(MAPS, "bedwars", "*", "map.yml")):
        try:
            d = yaml.safe_load(open(f, encoding="utf-8", errors="replace")) or {}
        except Exception:
            continue
        name = d.get("name") or os.path.basename(os.path.dirname(f))
        ys = [p["y"] for k, v in (d.get("points") or {}).items()
              if k.endswith(".spawn") and v and isinstance(v[0], dict) and "y" in v[0]
              for p in v]
        if ys:
            out[name] = min(ys)
    return out


def band(hist, gap=8):
    ys = sorted(hist)
    clusters, cur = [], [ys[0]]
    for y in ys[1:]:
        if y - cur[-1] <= gap:
            cur.append(y)
        else:
            clusters.append(cur); cur = [y]
    clusters.append(cur)
    best = max(clusters, key=lambda c: sum(hist[y] for y in c))
    return best[0], best[-1]


def solve(a, b):
    """Tiny least squares via normal equations (features are few, no numpy needed)."""
    n = len(a)
    m = len(a[0])
    # augment with the target
    ata = [[sum(a[k][i] * a[k][j] for k in range(n)) for j in range(m)] + [0.0] for i in range(m)]
    for i in range(m):
        ata[i][m] = sum(a[k][i] * b[k] for k in range(n))
    # gaussian elimination
    for c in range(m):
        piv = max(range(c, m), key=lambda r: abs(ata[r][c]))
        if abs(ata[piv][c]) < 1e-9:
            continue
        ata[c], ata[piv] = ata[piv], ata[c]
        pv = ata[c][c]
        for j in range(c, m + 1):
            ata[c][j] /= pv
        for r in range(m):
            if r == c:
                continue
            f = ata[r][c]
            if f == 0:
                continue
            for j in range(c, m + 1):
                ata[r][j] -= f * ata[c][j]
    return [ata[i][m] for i in range(m)]


def main():
    data = json.load(open(PROFILES))
    lob = lobby_y()
    spn = spawn_min()

    rows = []
    for name, d in data.items():
        if d.get("wiki_ceil") is None:
            continue
        hist = {int(k): v for k, v in d["hist"].items()}
        lo, hi = band(hist)
        rows.append({
            "name": name, "wiki": d["wiki_ceil"],
            "band_lo": lo, "band_hi": hi, "world_max": max(hist),
            "n_cols": len(hist), "spawn": spn.get(name), "lobby": lob.get(name),
        })
    rows = [r for r in rows if r["spawn"] is not None]
    print("%d map(s) with both a profile and spawns\n" % len(rows))

    def feats(r):
        return [1.0, r["band_hi"], r["band_lo"], r["spawn"], r["world_max"],
                float(r["n_cols"]) / 1000.0]

    # constant-offset baseline on the same rows
    base = [r["band_hi"] + 1 for r in rows]
    errs = [b - r["wiki"] for b, r in zip(base, rows)]
    print("baseline band_hi+1 : MAE %.2f  within5 %.1f%%"
          % (statistics.mean(abs(e) for e in errs),
             sum(1 for e in errs if abs(e) <= 5) / len(errs) * 100))

    for seed in (1, 2, 3):
        random.seed(seed)
        idx = list(range(len(rows)))
        random.shuffle(idx)
        cut = int(len(idx) * 0.7)
        tr = [rows[i] for i in idx[:cut]]
        te = [rows[i] for i in idx[cut:]]
        w = solve([feats(r) for r in tr], [float(r["wiki"]) for r in tr])
        pred_tr = [sum(wi * fi for wi, fi in zip(w, feats(r))) for r in tr]
        pred_te = [sum(wi * fi for wi, fi in zip(w, feats(r))) for r in te]
        e_tr = [p - r["wiki"] for p, r in zip(pred_tr, tr)]
        e_te = [p - r["wiki"] for p, r in zip(pred_te, te)]
        e_te_base = [r["band_hi"] + 1 - r["wiki"] for r in te]
        print("split %d: train MAE %5.2f | TEST MAE %5.2f (baseline on same test set %5.2f)"
              % (seed, statistics.mean(abs(e) for e in e_tr),
                 statistics.mean(abs(e) for e in e_te),
                 statistics.mean(abs(e) for e in e_te_base)))
        print("          test within5 %.1f%% vs baseline %.1f%%"
              % (sum(1 for e in e_te if abs(e) <= 5) / len(e_te) * 100,
                 sum(1 for e in e_te_base if abs(e) <= 5) / len(e_te_base) * 100))
        if seed == 1:
            print("          weights:", ["%.3f" % x for x in w])


if __name__ == "__main__":
    main()
