#!/usr/bin/env python3
"""Print the Y profile of specific maps, to see why the ceiling rule misses.

Aggregate scores hide the structure. This dumps the layers that matter - the top of the arena, any
lobby above it, and the gap between - so a rule can be designed against what the data actually looks
like rather than against a summary.

Usage: tools/show_profile.py <map> [<map> ...]
"""
import json
import sys

SRC = "/home/ubuntu/.hermes/cache/scratch/y_profiles.json"


def main():
    data = json.load(open(SRC))
    names = sys.argv[1:] or list(data)[:1]
    for n in names:
        d = data.get(n)
        if not d:
            print("%s: not in profiles" % n)
            continue
        hist = {int(k): v for k, v in d["hist"].items()}
        wiki = d["wiki_ceil"]
        ys = sorted(hist)
        print("\n=== %s   official ceiling %s  (layers %d..%d)" % (n, wiki, ys[0], ys[-1]))
        # print layers with counts, marking the official ceiling and any big gap
        prev = None
        for y in ys:
            n_blocks = hist[y]
            mark = ""
            if wiki is not None and y == wiki:
                mark += "  <== OFFICIAL CEILING"
            if prev is not None and y - prev > 6:
                mark += "  <-- GAP %d" % (y - prev)
            if n_blocks >= 1000:
                mark += "  (big layer)"
            print("   y=%3d  %6d%s" % (y, n_blocks, mark))
            prev = y


if __name__ == "__main__":
    main()
