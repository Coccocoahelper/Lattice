#!/usr/bin/env python3
"""Score candidate build-ceiling rules against the official limits.

The fit showed `band_hi + 1` and `p99 + 4` tie on mean absolute error (7.0), so this tests whether
a hybrid beats either. `band_hi` is the top of the arena's contiguous block band; `p99` is the 99th
percentile of arena column tops, which ignores a handful of spire columns. Their failure modes
differ - band_hi overshoots when the band swallows a lobby, p99 undershoots when the arena's own
top is a wide roof - so the combination is worth measuring rather than assuming.

Usage: tools/score_ceiling_rules.py [fit_ceiling.json]
"""
import json
import statistics
import sys

SRC = sys.argv[1] if len(sys.argv) > 1 else "/home/ubuntu/.hermes/cache/scratch/fit_ceiling.json"


def main():
    rows = json.load(open(SRC))
    print("%d row(s)" % len(rows))

    def score(label, fn):
        errs = []
        for r in rows:
            if r.get("wiki_ceil") is None:
                continue
            p = fn(r)
            if p is None:
                continue
            errs.append(p - r["wiki_ceil"])
        if not errs:
            print("%-38s (no data)" % label)
            return
        mae = statistics.mean(abs(e) for e in errs)
        w2 = sum(1 for e in errs if abs(e) <= 2) / len(errs) * 100
        w5 = sum(1 for e in errs if abs(e) <= 5) / len(errs) * 100
        print("%-38s n=%3d MAE=%5.2f w2=%5.1f%% w5=%5.1f%% bias=%+6.1f"
              % (label, len(errs), mae, w2, w5, statistics.mean(errs)))

    print()
    score("band_hi + 1", lambda r: r["band_hi"] + 1)
    score("p99 + 4", lambda r: r["p99"] + 4)
    score("p99 + 3", lambda r: r["p99"] + 3)
    score("p99 + 5", lambda r: r["p99"] + 5)
    score("min(band_hi+1, p99+4)", lambda r: min(r["band_hi"] + 1, r["p99"] + 4))
    score("max(band_hi+1, p99+4)", lambda r: max(r["band_hi"] + 1, r["p99"] + 4))
    score("avg(band_hi+1, p99+4)", lambda r: (r["band_hi"] + 1 + r["p99"] + 4) / 2)
    score("band_hi+1 clamped to p99+6", lambda r: min(r["band_hi"] + 1, r["p99"] + 6))
    score("pmax + 3", lambda r: r["pmax"] + 3)


if __name__ == "__main__":
    main()
