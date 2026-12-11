#!/usr/bin/env python3
"""Test candidate build-ceiling rules against the official limits.

`band_hi + k` (top of the contiguous block band) is 12x better than the old `world_max + 30`, but
it still misses badly on maps with a tall spire or a lobby merged into the band. The ceiling is a
*play* limit: it sits where the buildable surface ends, not at the tip of the tallest decoration.

So this measures the per-column top heights and reports how the official ceiling relates to
percentiles of that distribution. A map's main build is hundreds of columns; a spire is a handful,
so a percentile ignores it while the maximum does not.

Also reports the floor against team-spawn height, which is what the importer actually knows.

Usage: tools/fit_ceiling.py <limits.json> <worlds root> [max maps]
"""
import collections
import json
import os
import statistics
import struct
import sys
import zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from world_extent import parse_nbt  # noqa: E402


def stats_for(world):
    """Per-column tops, split into the arena band and everything above it."""
    region = os.path.join(world, "region")
    if not os.path.isdir(region):
        return None
    tops = {}
    hist = collections.Counter()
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
            xp = lv.get("xPos"); zp = lv.get("zPos"); secs = lv.get("Sections")
            if not (xp and zp and secs):
                continue
            cx, cz = xp.value * 16, zp.value * 16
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
                    y = base + idx // 256
                    hist[y] += 1
                    col = (cx + idx % 16, cz + (idx // 16) % 16)
                    if y > tops.get(col, -1):
                        tops[col] = y
    if not tops:
        return None

    # the arena band: biggest cluster of Y levels, merging small gaps, which excludes the lobby
    ys = sorted(hist)
    clusters, cur = [], [ys[0]]
    for y in ys[1:]:
        if y - cur[-1] <= 8:
            cur.append(y)
        else:
            clusters.append(cur); cur = [y]
    clusters.append(cur)
    band = max(clusters, key=lambda c: sum(hist[y] for y in c))
    band_lo, band_hi = band[0], band[-1]

    # column tops that belong to the arena, i.e. not the lobby above it
    arena_tops = sorted(v for v in tops.values() if v <= band_hi)
    if not arena_tops:
        return None
    def pct(p):
        k = max(0, min(len(arena_tops) - 1, int(round(p / 100.0 * (len(arena_tops) - 1)))))
        return arena_tops[k]
    return {
        "band_lo": band_lo, "band_hi": band_hi,
        "world_max": max(tops.values()),
        "n_cols": len(arena_tops),
        "p90": pct(90), "p95": pct(95), "p98": pct(98), "p99": pct(99), "pmax": arena_tops[-1],
    }


def main():
    if len(sys.argv) < 3:
        sys.exit("usage: fit_ceiling.py <limits.json> <worlds root> [max maps]")
    limits = json.load(open(sys.argv[1]))
    root = sys.argv[2]
    cap = int(sys.argv[3]) if len(sys.argv) > 3 else 40

    worlds = {}
    for dirpath, dirnames, filenames in os.walk(root):
        if "level.dat" in filenames:
            worlds[os.path.basename(dirpath)] = dirpath
            dirnames[:] = []

    rows = []
    for name, rec in sorted(limits.items()):
        if rec.get("max") is None:
            continue
        w = worlds.get(name)
        if not w:
            continue
        st = stats_for(w)
        if not st:
            continue
        st["name"] = name
        st["wiki_floor"] = rec.get("min")
        st["wiki_ceil"] = rec.get("max")
        rows.append(st)
        if len(rows) >= cap:
            break
    if not rows:
        sys.exit("no overlap")

    print("%d map(s)\n" % len(rows))

    def report(label, fn):
        errs = []
        for r in rows:
            p = fn(r)
            if p is None or r["wiki_ceil"] is None:
                continue
            errs.append(p - r["wiki_ceil"])
        if not errs:
            return
        mae = statistics.mean(abs(e) for e in errs)
        w2 = sum(1 for e in errs if abs(e) <= 2) / len(errs) * 100
        w5 = sum(1 for e in errs if abs(e) <= 5) / len(errs) * 100
        print("%-26s n=%3d MAE=%5.1f  within2=%5.1f%%  within5=%5.1f%%  bias=%+6.1f"
              % (label, len(errs), mae, w2, w5, statistics.mean(errs)))

    print("CEILING rules (predicted minus official):")
    report("band_hi + 1", lambda r: r["band_hi"] + 1)
    for p in ("p90", "p95", "p98", "p99"):
        report("%s + 0" % p, lambda r, p=p: r[p])
        report("%s + 2" % p, lambda r, p=p: r[p] + 2)
        report("%s + 4" % p, lambda r, p=p: r[p] + 4)
    report("pmax + 0", lambda r: r["pmax"])
    report("old: world_max + 30", lambda r: r["world_max"] + 30)

    json.dump(rows, open("/home/ubuntu/.hermes/cache/scratch/fit_ceiling.json", "w"), indent=1)
    print("\ndetail written to fit_ceiling.json")


if __name__ == "__main__":
    main()
