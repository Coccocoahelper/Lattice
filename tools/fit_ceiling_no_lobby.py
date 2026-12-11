#!/usr/bin/env python3
"""Fit the ceiling rule after excluding the waiting lobby at its known height.

Density thresholds were tried and failed: the waiting-lobby floor is 265-625 glass blocks in a
SINGLE layer, which is denser than most arena layers, so "top dense layer" picks the lobby and
overshoots by ~47. Density cannot tell a lobby platform from an arena roof.

But the lobby's height does not have to be inferred - the importer knows it. It computes the
waiting spawn and writes it, and map.yml carries it. So the honest rule is:

    arena = every block NOT within L halfWheel of the waiting spawn
    ceiling = top of that arena + offset

This re-fits the offset with the lobby removed, which is a much cleaner feature set than gap
clustering.

Usage: tools/fit_ceiling_no_lobby.py [y_profiles.json] [maps root]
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
    """map name -> waiting spawn Y, from map.yml."""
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


def main():
    data = json.load(open(PROFILES))
    lobby = lobby_y()
    print("%d profile(s), %d with a waiting spawn\n" % (len(data), len(lobby)))

    rows = []
    for name, d in data.items():
        if d.get("wiki_ceil") is None:
            continue
        hist = {int(k): v for k, v in d["hist"].items()}
        ly = lobby.get(name)
        rows.append({"name": name, "hist": hist, "wiki": d["wiki_ceil"], "lobby_y": ly})

    with_lobby = [r for r in rows if r["lobby_y"] is not None]
    print("maps with a known lobby height: %d\n" % len(with_lobby))

    def score(label, fn, rs):
        errs = []
        for r in rs:
            p = fn(r)
            if p is None:
                continue
            errs.append(p - r["wiki"])
        if not errs:
            return None
        mae = statistics.mean(abs(e) for e in errs)
        w2 = sum(1 for e in errs if abs(e) <= 2) / len(errs) * 100
        w5 = sum(1 for e in errs if abs(e) <= 5) / len(errs) * 100
        print("%-40s n=%3d MAE=%5.2f w2=%5.1f%% w5=%5.1f%% bias=%+6.1f"
              % (label, len(errs), mae, w2, w5, statistics.mean(errs)))
        return mae

    def top_excluding(r, margin, off):
        ly = r["lobby_y"]
        if ly is None:
            return None
        keep = [y for y in r["hist"] if y < ly - margin]
        if not keep:
            return None
        return max(keep) + off

    def band_excluding(r, margin, off, gap=8):
        """Top of the biggest contiguous cluster below the lobby."""
        ly = r["lobby_y"]
        if ly is None:
            return None
        ys = sorted(y for y in r["hist"] if y < ly - margin)
        if not ys:
            return None
        clusters, cur = [], [ys[0]]
        for y in ys[1:]:
            if y - cur[-1] <= gap:
                cur.append(y)
            else:
                clusters.append(cur); cur = [y]
        clusters.append(cur)
        best = max(clusters, key=lambda c: sum(r["hist"][y] for y in c))
        return best[-1] + off

    print("baseline (no lobby exclusion, top of everything):")
    score("max(hist) + 1", lambda r: max(r["hist"]) + 1, with_lobby)

    print("\nexclude everything within `margin` below the lobby, then take the top:")
    best = (None, 1e9)
    for margin in (2, 4, 6, 8, 10, 14, 20):
        for off in (0, 1, 2, 3, 4, 5, 6, 8):
            m = score("top_below_lobby margin=%-2d +%d" % (margin, off),
                      lambda r, m=margin, o=off: top_excluding(r, m, o), with_lobby)
            if m is not None and m < best[1]:
                best = ("top_below_lobby margin=%d +%d" % (margin, off), m)

    print("\nband below the lobby (contiguous cluster), then + offset:")
    for margin in (2, 4, 6, 10):
        for off in (0, 1, 2, 3):
            m = score("band_below_lobby margin=%-2d +%d" % (margin, off),
                      lambda r, m=margin, o=off: band_excluding(r, m, o), with_lobby)
            if m is not None and m < best[1]:
                best = ("band_below_lobby margin=%d +%d" % (margin, off), m)

    print("\nbest: %s (MAE %.2f)" % best)


if __name__ == "__main__":
    main()
