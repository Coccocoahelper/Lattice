#!/usr/bin/env python3
"""Cross-validate the ceiling hybrid, so the win is not an artefact of tuning on its own rows.

The grid search picked gap>=45 / world_max-53 / band_hi+0 by scoring all 90 maps and then reporting
the best score on those same 90 maps. That always flatters a rule. This re-runs the search on a
random 70% and scores the winner on the held-out 30%, several times, and reports the baseline on
the same held-out rows.

If the held-out gain survives, the rule is real; if it collapses to the baseline, the grid found
noise.

Usage: tools/validate_ceiling.py [folds]
"""
import json
import random
import statistics
import sys

SRC = "/home/ubuntu/.hermes/cache/scratch/y_profiles.json"
FOLDS = int(sys.argv[1]) if len(sys.argv) > 1 else 5


def clusters(hist, gap=8):
    ys = sorted(hist)
    out, cur = [], [ys[0]]
    for y in ys[1:]:
        if y - cur[-1] <= gap:
            cur.append(y)
        else:
            out.append(cur); cur = [y]
    out.append(cur)
    return out


def load():
    data = json.load(open(SRC))
    rows = []
    for name, d in data.items():
        if d.get("wiki_ceil") is None:
            continue
        hist = {int(k): v for k, v in d["hist"].items()}
        cs = clusters(hist)
        arena = max(cs, key=lambda c: sum(hist[y] for y in c))
        rows.append({"name": name, "wiki": d["wiki_ceil"], "band_hi": arena[-1],
                     "world_max": max(hist), "gap": max(hist) - arena[-1]})
    return rows


def mae(rows, fn):
    errs = [fn(r) - r["wiki"] for r in rows]
    return statistics.mean(abs(e) for e in errs), sum(1 for e in errs if abs(e) <= 5) / len(errs) * 100


def main():
    rows = load()
    print("%d map(s), %d fold(s)\n" % (len(rows), FOLDS))

    base = lambda r: r["band_hi"] + 1
    held_base, held_hyb = [], []
    for seed in range(1, FOLDS + 1):
        random.seed(seed)
        idx = list(range(len(rows)))
        random.shuffle(idx)
        cut = int(len(idx) * 0.7)
        tr = [rows[i] for i in idx[:cut]]
        te = [rows[i] for i in idx[cut:]]

        # tune on the training rows only
        best = None
        for gap in (25, 30, 35, 40, 45, 50, 55):
            for lo in (50, 51, 52, 53, 54, 55):
                for bo in (0, 1, 2, 3):
                    fn = lambda r, g=gap, l=lo, b=bo: (r["world_max"] - l) if r["gap"] >= g else (r["band_hi"] + b)
                    m, _ = mae(tr, fn)
                    if best is None or m < best[0]:
                        best = (m, gap, lo, bo)
        _, gap, lo, bo = best
        hype = lambda r, g=gap, l=lo, b=bo: (r["world_max"] - l) if r["gap"] >= g else (r["band_hi"] + b)

        mb, wb = mae(te, base)
        mh, wh = mae(te, hype)
        held_base.append((mb, wb))
        held_hyb.append((mh, wh))
        print("fold %d: tuned gap>=%d/%d/%d | TEST baseline MAE %5.2f w5 %4.1f%% | hybrid MAE %5.2f w5 %4.1f%%"
              % (seed, gap, lo, bo, mb, wb, mh, wh))

    print("\nmean held-out: baseline MAE %.2f w5 %.1f%% | hybrid MAE %.2f w5 %.1f%%"
          % (statistics.mean(m for m, _ in held_base), statistics.mean(w for _, w in held_base),
             statistics.mean(m for m, _ in held_hyb), statistics.mean(w for _, w in held_hyb)))


if __name__ == "__main__":
    main()
