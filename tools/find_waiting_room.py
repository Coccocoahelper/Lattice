#!/usr/bin/env python3
"""Find the waiting lobby baked into a Hypixel Bed Wars capture, by reading its region files.

The question this answers: does the archive's world already contain the glass waiting room, or
does the server have to generate one? A live server probe only shows the copy one game currently
owns, so reading the raw region files is the honest way to answer it for a whole pack at once.

No Minecraft libraries. A .mca is a 4 KiB header of 1024 (offset, length) slots; each chunk is a
zlib stream whose NBT is Level -> Sections -> [{Y, Blocks}]. Blocks is a TAG_Byte_Array of 4096
legacy ids, signed, index = (y*16 + z)*16 + x inside the section.

Only the ids that make up a waiting room matter: glass 20, stained glass 95, barrier 166.

Usage: tools/find_waiting_room.py <world dir> [...] [--y-min N] [--y-max N]
"""
import os
import struct
import sys
import zlib


class Tag:
    """A parsed NBT tag: (type, value). Compounds are dicts of name -> Tag."""
    __slots__ = ("type", "value")

    def __init__(self, t, v):
        self.type = t
        self.value = v

    def __repr__(self):
        return "Tag(%d,%r)" % (self.type, self.value)


def _name(b, i):
    n = struct.unpack(">H", b[i:i + 2])[0]
    return b[i + 2:i + 2 + n].decode("utf-8", "replace"), i + 2 + n


def _payload(b, i, t):
    if t == 1: return struct.unpack(">b", b[i:i + 1])[0], i + 1
    if t == 2: return struct.unpack(">h", b[i:i + 2])[0], i + 2
    if t == 3: return struct.unpack(">i", b[i:i + 4])[0], i + 4
    if t == 4: return struct.unpack(">q", b[i:i + 8])[0], i + 8
    if t == 5: return struct.unpack(">f", b[i:i + 4])[0], i + 4
    if t == 6: return struct.unpack(">d", b[i:i + 8])[0], i + 8
    if t == 7:
        n = struct.unpack(">i", b[i:i + 4])[0]
        return b[i + 4:i + 4 + n], i + 4 + n
    if t == 8:
        return _name(b, i)
    if t == 9:
        it = b[i]
        n = struct.unpack(">i", b[i + 1:i + 5])[0]
        i += 5
        out = []
        for _ in range(n):
            v, i = _payload(b, i, it)
            out.append(v)
        return out, i
    if t == 10:
        out = {}
        while i < len(b):
            ct = b[i]; i += 1
            if ct == 0:
                return out, i
            k, i = _name(b, i)
            v, i = _payload(b, i, ct)
            out[k] = Tag(ct, v)
        return out, i
    if t == 11:
        n = struct.unpack(">i", b[i:i + 4])[0]
        return list(struct.unpack(">%di" % n, b[i + 4:i + 4 + 4 * n])), i + 4 + 4 * n
    if t == 12:
        n = struct.unpack(">i", b[i:i + 4])[0]
        return list(struct.unpack(">%dq" % n, b[i + 4:i + 4 + 8 * n])), i + 4 + 8 * n
    raise ValueError("nbt tag %d" % t)


def parse_nbt(b, i=0):
    t = b[i]; i += 1
    if t == 0:
        return {}, i
    _k, i = _name(b, i)
    return _payload(b, i, t)


def scan_world(world, y_min=0, y_max=256, ids=(20, 95, 166)):
    """Per-y counts of the waiting-room block ids across every chunk in the world."""
    region = os.path.join(world, "region")
    if not os.path.isdir(region):
        return None
    per_y = {}
    chunks = 0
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
            comp = blob[4]
            body = blob[5:4 + ln]
            try:
                raw = zlib.decompress(body) if comp == 2 else body
            except zlib.error:
                continue
            try:
                root, _ = parse_nbt(raw, 0)
            except Exception:
                continue
            lvl = root.get("Level") if isinstance(root, dict) else None
            secs = lvl.value.get("Sections") if lvl is not None and isinstance(lvl.value, dict) else None
            if secs is None:
                continue
            chunks += 1
            for sec in secs.value:
                if not isinstance(sec, dict):
                    continue
                sy = sec.get("Y")
                bl = sec.get("Blocks")
                if sy is None or bl is None:
                    continue
                base = sy.value * 16
                data = bl.value
                if not isinstance(data, (bytes, bytearray)):
                    continue
                for idx in range(min(4096, len(data))):
                    bid = data[idx]
                    if bid > 127:
                        bid -= 256
                    if bid in ids:
                        y = base + idx // 256
                        if y_min <= y <= y_max:
                            per_y[y] = per_y.get(y, 0) + 1
    return {"chunks": chunks, "per_y": per_y}


def main():
    argv = sys.argv[1:]
    y_min, y_max = 0, 256
    if "--y-min" in argv:
        i = argv.index("--y-min"); y_min = int(argv[i + 1]); del argv[i:i + 2]
    if "--y-max" in argv:
        i = argv.index("--y-max"); y_max = int(argv[i + 1]); del argv[i:i + 2]
    if not argv:
        sys.exit(__doc__)
    for w in argv:
        res = scan_world(w, y_min, y_max)
        name = os.path.basename(w.rstrip("/"))
        if res is None:
            print("%-38s no region/" % name[:38]); continue
        py = res["per_y"]
        if not py:
            print("%-38s chunks=%-4d no glass/barrier in range" % (name[:38], res["chunks"]))
            continue
        top = sorted(py.items(), key=lambda kv: -kv[1])[:3]
        print("%-38s chunks=%-4d glass=%-6d busiest %s"
              % (name[:38], res["chunks"], sum(py.values()),
                 "  ".join("y%d:%d" % (y, n) for y, n in top)))


if __name__ == "__main__":
    main()
