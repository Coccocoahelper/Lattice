#!/usr/bin/env python3
"""Test whether a map's build ceiling is physically marked in its world.

A guess can never be 100% accurate on maps whose limit is a designer's choice, so the only route to
exactness is finding the limit IN the data. Hypothesis: Hypixel marks the ceiling with a barrier
layer (id 166), or the 1.8 world's own HeightMap is clamped to it.

This looks, per map, for:
  - barrier blocks and the distribution of their Y (a ceiling marker is a wide, flat layer)
  - the tallest barrier Y
  - whether the world's block data simply STOPS at a certain height (nothing above it at all)

and compares each to the published Maximum Build Limit.

Usage: tools/probe_ceiling_markers.py <limits.json> <worlds root> [max maps]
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

BARRIER = 166


def scan(world):
    region = os.path.join(world, "region")
    if not os.path.isdir(region):
        return None
    barrier_hist = collections.Counter()
    all_hist = collections.Counter()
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
            secs = lvl.value.get("Sections")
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
                    b = data[idx]
                    if b > 127:
                        b -= 256
                    if b == 0:
                        continue
                    y = base + idx // 256
                    all_hist[y] += 1
                    if b == BARRIER:
                        barrier_hist[y] += 1
    return {"all": dict(all_hist), "barrier": dict(barrier_hist)}


def main():
    if len(sys.argv) < 3:
        sys.exit("usage: probe_ceiling_markers.py <limits.json> <worlds root> [max maps]")
    limits = json.load(open(sys.argv[1]))
    root = sys.argv[2]
    cap = int(sys.argv[3]) if len(sys.argv) > 3 else 60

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
        r = scan(w)
        if not r:
            continue
        barr = r["barrier"]
        top_barrier = max(barr) if barr else None
        widest = max(barr.items(), key=lambda kv: kv[1])[0] if barr else None
        rows.append({"name": name, "wiki": rec["max"], "world_max": max(r["all"]),
                     "barrier_top": top_barrier,
                     "barrier_widest": widest,
                     "barrier_layers": len(barr),
                     "barrier_total": sum(barr.values())})
        print("%-26s ceil=%-4s world_max=%-4s barrier_top=%-5s widest=%-5s layers=%d"
              % (name[:26], rec["max"], max(r["all"]), top_barrier, widest, len(barr)), file=sys.stderr)
        if len(rows) >= cap:
            break

    print("\n%d map(s)\n" % len(rows))

    with_barr = [r for r in rows if r["barrier_top"] is not None]
    print("maps with any barrier: %d of %d\n" % (len(with_barr), len(rows)))
    if not with_barr:
        return

    for key, label in (("barrier_top", "tallest barrier Y"),
                       ("barrier_widest", "widest barrier layer Y")):
        errs = [r[key] - r["wiki"] for r in with_barr]
        exact = sum(1 for e in errs if e == 0)
        w2 = sum(1 for e in errs if abs(e) <= 2) / len(errs) * 100
        print("%-26s n=%3d  EXACT=%3d (%4.1f%%)  within2=%5.1f%%  MAE=%5.1f  bias=%+5.1f"
              % (label, len(errs), exact, exact / len(errs) * 100, w2,
                 statistics.mean(abs(e) for e in errs), statistics.mean(errs)))


if __name__ == "__main__":
    main()
