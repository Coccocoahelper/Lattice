#!/usr/bin/env python3
"""Fit the importer's build-limit guesser against the official limits.

The importer guessed `maxY + 30`, which is wrong for two reasons:
  1. every Bed Wars capture carries its waiting lobby ~40 blocks above the arena, so maxY is the
     LOBBY's top, not the arena's;
  2. even the arena's own tallest block is not the ceiling - Hypixel's maximum build limit sits a
     little under the tallest decoration.

So the guesser needs to separate the arena from the lobby first. That is a vertical clustering
problem: the arena is one contiguous band of blocks, and the lobby is an isolated band far above
it, with an air gap between.

This tool measures, per map, the arena band and then reports how the official floor and ceiling
relate to it, so the rule is fitted rather than invented.

Usage: tools/fit_build_limits.py <limits.json> <worlds root> [max maps]
"""
import collections
import json
import os
import statistics
import struct
import sys
import zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from world_extent import parse_nbt, Tag  # noqa: E402


def y_histogram(world):
    """Count of non-air blocks per Y across the whole world."""
    region = os.path.join(world, "region")
    if not os.path.isdir(region):
        return None
    h = collections.Counter()
    for fn in sorted(os.listdir(region)):
        if not fn.endswith(".mca"):
            continue
        p = os.path.join(region, fn)
        with open(p, "rb") as f:
            header = f.read(4096)
        for slot in range(1024):
            if header[slot * 4 + 3] == 0:
                continue
            off = struct.unpack(">I", b"\x00" + header[slot * 4:slot * 4 + 3])[0]
            cnt = header[slot * 4 + 3]
            with open(p, "rb") as f:
                f.seek(off * 4096)
                blob = f.read(cnt * 4096)
            if len(blob) < 5:
                continue
            ln = struct.unpack(">I", blob[0:4])[0]
            try:
                raw = zlib.decompress(blob[5:4 + ln]) if blob[4] == 2 else blob[5:4 + ln]
                root, _ = parse_nbt(raw)
            except Exception:
                continue
            lvl = root.get("Level")
            if not lvl:
                continue
            lv = lvl.value
            secs = lv.get("Sections")
            if not secs:
                continue
            for sec in secs.value:
                if not isinstance(sec, dict):
                    continue
                ys = sec.get("Y"); bl = sec.get("Blocks")
                if not (ys and bl):
                    continue
                base = ys.value * 16
                data = bl.value
                if not isinstance(data, (bytes, bytearray)):
                    continue
                for idx in range(min(4096, len(data))):
                    if data[idx] == 0:
                        continue
                    h[base + idx // 256] += 1
    return h or None


def arena_band(h, gap=8, min_share=0.02):
    """The arena's vertical band: the largest cluster of Y levels, merging gaps <= `gap`.

    A waiting lobby floats 30-50 blocks above the arena, which is a much bigger gap than any
    gap inside the arena itself (a 1.8 map is built in layers a block or two apart).
    """
    ys = sorted(h)
    if not ys:
        return None
    clusters, cur = [], [ys[0]]
    for y in ys[1:]:
        if y - cur[-1] <= gap:
            cur.append(y)
        else:
            clusters.append(cur); cur = [y]
    clusters.append(cur)
    # the arena is the cluster holding the most blocks, not merely the lowest: a lobby is small
    best = max(clusters, key=lambda c: sum(h[y] for y in c))
    return best[0], best[-1]


def main():
    if len(sys.argv) < 3:
        sys.exit("usage: fit_build_limits.py <limits.json> <worlds root> [max maps]")
    limits = json.load(open(sys.argv[1]))
    root = sys.argv[2]
    cap = int(sys.argv[3]) if len(sys.argv) > 3 else 60

    # index extracted worlds by map name
    worlds = {}
    for dirpath, dirnames, filenames in os.walk(root):
        if "level.dat" in filenames:
            worlds[os.path.basename(dirpath)] = dirpath
            dirnames[:] = []

    rows = []
    print("scanning...")
    for name, rec in sorted(limits.items()):
        if rec.get("min") is None and rec.get("max") is None:
            continue
        w = worlds.get(name)
        if not w:
            continue
        h = y_histogram(w)
        if not h:
            continue
        band = arena_band(h)
        if not band:
            continue
        lo, hi = band
        rows.append({"name": name, "band_lo": lo, "band_hi": hi,
                     "world_min": min(h), "world_max": max(h),
                     "wiki_floor": rec.get("min"), "wiki_ceil": rec.get("max")})
        if len(rows) >= cap:
            break

    if not rows:
        sys.exit("no overlap between the limits file and the extracted worlds")

    print("measured %d map(s)\n" % len(rows))

    # how far the band sits from the official limits
    fl = [(r["wiki_floor"] - r["band_lo"]) for r in rows if r["wiki_floor"] is not None]
    cl = [(r["wiki_ceil"] - r["band_hi"]) for r in rows if r["wiki_ceil"] is not None]
    print("floor = band_lo + d:")
    if fl:
        print("   d: mean %.2f  median %d  min %d  max %d  (n=%d)"
              % (statistics.mean(fl), statistics.median(fl), min(fl), max(fl), len(fl)))
        print("   counts:", dict(collections.Counter(fl).most_common(8)))
    print("ceiling = band_hi + d:")
    if cl:
        print("   d: mean %.2f  median %d  min %d  max %d  (n=%d)"
              % (statistics.mean(cl), statistics.median(cl), min(cl), max(cl), len(cl)))
        print("   counts:", dict(collections.Counter(cl).most_common(8)))

    # the old guesser, for contrast
    old_floor_err = [r["wiki_floor"] - 0 for r in rows if r["wiki_floor"] is not None]
    old_ceil_err = [r["wiki_ceil"] - (r["world_max"] + 30) for r in rows if r["wiki_ceil"] is not None]
    if old_ceil_err:
        print("\nold guesser (world_max + 30) vs official ceiling:")
        print("   median error %d, mean %.1f, worst %d"
              % (statistics.median(old_ceil_err), statistics.mean(old_ceil_err),
                 max(old_ceil_err, key=abs)))

    json.dump(rows, open("/home/ubuntu/.hermes/cache/scratch/fit_rows.json", "w"), indent=1)
    print("\nper-map detail written to fit_rows.json")


if __name__ == "__main__":
    main()
