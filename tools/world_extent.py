#!/usr/bin/env python3
"""Per-map vertical extent, read straight from the region files.

For fitting the build-limit guesser: the fields the importer could actually know at import time
are geometric, so these are the candidates.

Reported per world:
  max_y      highest non-air block anywhere (what the importer's maxY+30 starts from)
  min_y      lowest non-air block
  max_top    highest COLUMN TOP - the highest thing you could stand on
  core_max   highest block within 128 blocks of the origin, which ignores a decorative spire or
             a stray cloud far from the arena
  core_min   lowest block within the same radius

0 is air and 1 is stone in 1.8 ids; the scan skips nothing else, so a map's own glass or leaves
count as blocks, which is correct - they are real geometry.

Usage: tools/world_extent.py <world dir> [...]  →  JSON on stdout
"""
import json
import os
import struct
import sys
import zlib

AIR = {0}


class Tag:
    """Parsed NBT tag, so a compound field reads as tag.value rather than a bare tuple."""
    __slots__ = ("type", "value")

    def __init__(self, t, v):
        self.type = t
        self.value = v


def parse_nbt(b, i=0):
    def name(j):
        n = struct.unpack(">H", b[j:j + 2])[0]
        return b[j + 2:j + 2 + n].decode("utf-8", "replace"), j + 2 + n

    def payload(j, t):
        if t == 1: return struct.unpack(">b", b[j:j + 1])[0], j + 1
        if t == 2: return struct.unpack(">h", b[j:j + 2])[0], j + 2
        if t == 3: return struct.unpack(">i", b[j:j + 4])[0], j + 4
        if t == 4: return struct.unpack(">q", b[j:j + 8])[0], j + 8
        if t == 5: return struct.unpack(">f", b[j:j + 4])[0], j + 4
        if t == 6: return struct.unpack(">d", b[j:j + 8])[0], j + 8
        if t == 7:
            n = struct.unpack(">i", b[j:j + 4])[0]
            return b[j + 4:j + 4 + n], j + 4 + n
        if t == 8: return name(j)
        if t == 9:
            it = b[j]; n = struct.unpack(">i", b[j + 1:j + 5])[0]; j += 5
            out = []
            for _ in range(n):
                v, j = payload(j, it); out.append(v)
            return out, j
        if t == 10:
            out = {}
            while j < len(b):
                ct = b[j]; j += 1
                if ct == 0: return out, j
                k, j = name(j)
                v, j = payload(j, ct)
                out[k] = Tag(ct, v)
            return out, j
        if t == 11:
            n = struct.unpack(">i", b[j:j + 4])[0]
            return list(struct.unpack(">%di" % n, b[j + 4:j + 4 + 4 * n])), j + 4 + 4 * n
        if t == 12:
            n = struct.unpack(">i", b[j:j + 4])[0]
            return list(struct.unpack(">%dq" % n, b[j + 4:j + 4 + 8 * n])), j + 4 + 8 * n
        raise ValueError(t)

    t = b[i]; i += 1
    if t == 0: return {}, i
    _k, i = name(i)
    v, i = payload(i, t)
    return v, i


def extent(world, radius=128):
    region = os.path.join(world, "region")
    if not os.path.isdir(region):
        return None
    max_y = min_y = None
    core_max = core_min = None
    tops = {}
    for fn in sorted(os.listdir(region)):
        if not fn.endswith(".mca"):
            continue
        path = os.path.join(region, fn)
        with open(path, "rb") as f:
            header = f.read(4096)
        for slot in range(1024):
            if header[slot * 4 + 3] == 0:
                continue
            off = struct.unpack(">I", b"\x00" + header[slot * 4:slot * 4 + 3])[0]
            cnt = header[slot * 4 + 3]
            with open(path, "rb") as f:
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
            lv = lvl.value if isinstance(lvl, Tag) else lvl
            xp = lv.get("xPos"); zp = lv.get("zPos"); secs = lv.get("Sections")
            if not (xp and zp and secs):
                continue
            cx, cz = xp.value * 16, zp.value * 16
            in_core = abs(cx + 8) <= radius and abs(cz + 8) <= radius
            for sec in secs.value:
                if not isinstance(sec, dict):
                    continue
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
                    bid = data[idx]
                    if bid in AIR:
                        continue
                    y = base + idx // 256
                    if max_y is None or y > max_y: max_y = y
                    if min_y is None or y < min_y: min_y = y
                    if in_core:
                        if core_max is None or y > core_max: core_max = y
                        if core_min is None or y < core_min: core_min = y
                    col = (cx + idx % 16, cz + (idx // 16) % 16)
                    if y > tops.get(col, -1):
                        tops[col] = y
    if max_y is None:
        return None
    return {"max_y": max_y, "min_y": min_y, "max_top": max(tops.values()) if tops else None,
            "core_max": core_max, "core_min": core_min,
            "columns": len(tops)}


def main():
    out = {}
    for w in sys.argv[1:]:
        name = os.path.basename(w.rstrip("/"))
        r = extent(w)
        out[name] = r
        if r:
            print("%-32s max_y=%-4s min_y=%-4s max_top=%-4s core=%-4s..%-4s cols=%d"
                  % (name[:32], r["max_y"], r["min_y"], r["max_top"], r["core_min"], r["core_max"], r["columns"]),
                  file=sys.stderr)
    json.dump(out, sys.stdout, indent=1)


if __name__ == "__main__":
    main()
