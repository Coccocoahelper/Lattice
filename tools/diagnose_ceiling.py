#!/usr/bin/env python3
"""Find what distinguishes the maps the ceiling rule gets wrong.

`band_hi + 1` averages 7 blocks of error, but the distribution matters more than the mean: if the
misses are one recognisable class, a second term can catch them. This joins the measured geometry
with features a re-import can compute cheaply and prints the misses beside those features, so a
hypothesis can be tested instead of guessed:

  n_cols       how many columns the arena has (a small arena is more likely to be mis-banded)
  band_height  band_hi - band_lo
  gap_above    world_max - band_hi    (how far the lobby floats above the arena)
  cols_above   columns whose top is above the band, i.e. spire or lobby material
  spread       p99 - p50-style width of the column-top distribution

Usage: tools/diagnose_ceiling.py <fit_ceiling.json>
"""
import collections
import json
import statistics
import sys

SRC = sys.argv[1] if len(sys.argv) > 1 else "/home/ubuntu/.hermes/cache/scratch/fit_ceiling.json"


def main():
    rows = [r for r in json.load(open(SRC)) if r.get("wiki_ceil") is not None]
    for r in rows:
        r["err"] = (r["band_hi"] + 1) - r["wiki_ceil"]
    print("%d map(s), mean abs err %.2f\n" % (len(rows), statistics.mean(abs(r["err"]) for r in rows)))

    ok = [r for r in rows if abs(r["err"]) <= 5]
    bad = [r for r in rows if abs(r["err"]) > 5]
    print("within 5: %d   outside 5: %d\n" % (len(ok), len(bad)))

    def med(key, group):
        v = [r[key] for r in group if r.get(key) is not None]
        return statistics.median(v) if v else float("nan")

    print("%-22s %10s %10s" % ("feature (median)", "within5", "outside5"))
    for key in ("n_cols", "band_hi", "band_lo", "world_max", "p99", "pmax"):
        if not any(key in r for r in rows):
            continue
        print("%-22s %10.1f %10.1f" % (key, med(key, ok), med(key, bad)))

    # the derived feature that matters: does the band stop before the world's top?
    for r in rows:
        r["gap_above"] = r["world_max"] - r["band_hi"]
    print("%-22s %10.1f %10.1f" % ("gap_above", med("gap_above", ok), med("gap_above", bad)))
    print()

    print("worst 18 misses:")
    print("%-24s %6s %6s %6s %6s %7s" % ("map", "band_hi", "wiki", "err", "gap", "cols"))
    for r in sorted(rows, key=lambda x: -abs(x["err"]))[:18]:
        print("%-24s %6d %6d %+6d %6d %7d"
              % (r["name"][:24], r["band_hi"], r["wiki_ceil"], r["err"], r["gap_above"], r["n_cols"]))

    # is the error a constant per map, or does it scale with how tall the arena is?
    print("\nerror vs band height:")
    buckets = collections.defaultdict(list)
    for r in rows:
        h = r["band_hi"] - r["band_lo"]
        buckets[min(h // 10 * 10, 60)].append(r["err"])
    for k in sorted(buckets):
        v = buckets[k]
        print("   band %2d-%2d: n=%2d mean err %+6.1f  mean abs %.1f"
              % (k, k + 9, len(v), statistics.mean(v), statistics.mean(abs(e) for e in v)))


if __name__ == "__main__":
    main()
