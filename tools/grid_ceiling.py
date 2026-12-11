#!/usr/bin/env python3
"""Grid-search build-ceiling rules against the official limits.

The band-cluster rule fails in two opposite directions (merging the lobby, or splitting a tall
arena), because clustering on gaps is fragile. This searches rules built on the per-Y block COUNT
instead, which separates an arena layer from a lobby platform and from a spire by how much material
each holds.

Rules considered:

  dense_top(m, k)      the highest Y whose count is at least k, then + offset. A layer with fewer
                       than k blocks is a spire or a lobby roof, not buildable surface.
  band_from_dense      the top of the contiguous run of dense layers, from the densest layer
  frac_top(m, f)       the highest Y holding at least f of the peak layer's blocks

Each is scored by mean absolute error and by how many maps land within 2 and 5 blocks, so a rule
that is merely unbiased but wildly scattered cannot win.

Usage: tools/grid_ceiling.py [y_profiles.json]
"""
import json
import statistics
import sys

SRC = sys.argv[1] if len(sys.argv) > 1 else "/home/ubuntu/.hermes/cache/scratch/y_profiles.json"


def dense_top(hist, k):
    ys = [y for y, n in hist.items() if n >= k]
    return max(ys) if ys else None


def band_from_dense(hist, gap=6):
    """Walk up from the densest layer while layers stay dense, merging gaps <= `gap`."""
    if not hist:
        return None
    peak_y = max(hist, key=lambda y: hist[y])
    peak = hist[peak_y]
    ys = sorted(hist)
    lo = peak_y
    while True:
        nxt = [y for y in ys if y < lo and hist[y] >= peak * 0.25 and lo - y <= gap]
        if not nxt:
            break
        lo = max(nxt)
    hi = peak_y
    while True:
        nxt = [y for y in ys if y > hi and hist[y] >= peak * 0.25 and y - hi <= gap]
        if not nxt:
            break
        hi = min(nxt)
    return lo, hi


def main():
    data = json.load(open(SRC))
    rows = []
    for name, d in data.items():
        if d.get("wiki_ceil") is None:
            continue
        hist = {int(k): v for k, v in d["hist"].items()}
        rows.append({"name": name, "hist": hist, "wiki": d["wiki_ceil"],
                     "floor": d.get("wiki_floor")})
    print("%d map(s)\n" % len(rows))

    def score(label, fn):
        errs = []
        for r in rows:
            p = fn(r["hist"])
            if p is None:
                continue
            errs.append(p - r["wiki"])
        if not errs:
            return None
        mae = statistics.mean(abs(e) for e in errs)
        w2 = sum(1 for e in errs if abs(e) <= 2) / len(errs) * 100
        w5 = sum(1 for e in errs if abs(e) <= 5) / len(errs) * 100
        print("%-34s n=%3d MAE=%5.2f w2=%5.1f%% w5=%5.1f%% bias=%+6.1f"
              % (label, len(errs), mae, w2, w5, statistics.mean(errs)))
        return mae

    best = (None, 1e9)
    for k in (5, 10, 20, 40, 80, 120, 160, 200):
        for off in (0, 1, 2, 3, 4, 6):
            m = score("dense_top k=%-3d +%d" % (k, off),
                      lambda h, k=k, off=off: (dense_top(h, k) + off) if dense_top(h, k) is not None else None)
            if m is not None and m < best[1]:
                best = ("dense_top k=%d +%d" % (k, off), m)

    for gap in (4, 6, 8, 10):
        for off in (0, 1, 2, 3):
            m = score("band_from_dense gap=%-2d +%d" % (gap, off),
                      lambda h, gap=gap, off=off: (band_from_dense(h, gap)[1] + off) if band_from_dense(h, gap) else None)
            if m is not None and m < best[1]:
                best = ("band_from_dense gap=%d +%d" % (gap, off), m)

    print("\nbest: %s (MAE %.2f)" % best)


if __name__ == "__main__":
    main()
