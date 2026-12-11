#!/usr/bin/env python3
"""Dump each map's per-Y block profile, so ceiling rules can be grid-searched without re-reading
region files.

The band-cluster rule has two opposite failure modes, visible in the first fit:

  +37  the band merged the waiting lobby into the arena (gap_above = 0 for those maps)
  -51  the band split a tall section off the arena and kept the bigger, lower part

Both come from clustering on gaps. A rule built on the per-Y block COUNT avoids that: an arena
layer has hundreds to thousands of blocks, a waiting-lobby platform has a few hundred, and a
decorative spire has a handful. So the profile is the thing to keep.

Writes a JSON of {map: {"hist": {y: count}, "lo": y, "hi": y}} plus the official limits.

Usage: tools/dump_y_profiles.py <limits.json> <worlds root> [max maps]
"""
import collections
import json
import os
import struct
import sys
import zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from world_extent import parse_nbt  # noqa: E402

OUT = "/home/ubuntu/.hermes/cache/scratch/y_profiles.json"


def profile(world):
    region = os.path.join(world, "region")
    if not os.path.isdir(region):
        return None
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
                    if data[idx]:
                        hist[base + idx // 256] += 1
    return dict(hist) if hist else None


def main():
    if len(sys.argv) < 3:
        sys.exit("usage: dump_y_profiles.py <limits.json> <worlds root> [max maps]")
    limits = json.load(open(sys.argv[1]))
    root = sys.argv[2]
    cap = int(sys.argv[3]) if len(sys.argv) > 3 else 80

    worlds = {}
    for dirpath, dirnames, filenames in os.walk(root):
        if "level.dat" in filenames:
            worlds[os.path.basename(dirpath)] = dirpath
            dirnames[:] = []

    out = {}
    for name, rec in sorted(limits.items()):
        if rec.get("max") is None:
            continue
        w = worlds.get(name)
        if not w:
            continue
        h = profile(w)
        if not h:
            continue
        out[name] = {"hist": h, "wiki_floor": rec.get("min"), "wiki_ceil": rec.get("max")}
        print("%-28s layers=%3d span=%d..%d ceil=%s"
              % (name[:28], len(h), min(h), max(h), rec.get("max")), file=sys.stderr)
        if len(out) >= cap:
            break

    json.dump(out, open(OUT, "w"))
    print("\nwrote %s with %d map(s)" % (OUT, len(out)))


if __name__ == "__main__":
    main()
