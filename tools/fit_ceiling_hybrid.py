#!/usr/bin/env python3
"""Pick between the two ceiling rules based on whether the lobby is clearly above the arena.

Two facts from the fits:

  * `world_max - 53` is EXACT (within 2 blocks) on 63% of maps - these are the ones where Hypixel
    placed the waiting lobby the standard 53 blocks above the build ceiling.
  * `band_hi + 1` is within 2 on only 37%, but has no bias, so it wins on the maps where the lobby
    offset is not 53.

They fail on disjoint sets, so choosing per map should beat both. The discriminator is the gap
between the arena's top and the world's top: when a lobby is clearly separated (a large gap),
trust the lobby; when the arena runs up to the world's top, there is no good lobby anchor and the
band rule is all we have.

This grid-searches the gap threshold and the two offsets together.

Usage: tools/fit_ceiling_hybrid.py
"""
import json
import statistics

SRC = "/home/ubuntu/.hermes/cache/scratch/y_profiles.json"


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


def main():
    data = json.load(open(SRC))
    rows = []
    for name, d in data.items():
        if d.get("wiki_ceil") is None:
            continue
        hist = {int(k): v for k, v in d["hist"].items()}
        cs = clusters(hist)
        arena = max(cs, key=lambda c: sum(hist[y] for y in c))
        rows.append({"name": name, "hist": hist, "wiki": d["wiki_ceil"],
                     "band_hi": arena[-1], "world_max": max(hist),
                     "gap": max(hist) - arena[-1]})
    print("%d map(s)\n" % len(rows))

    def score(label, fn):
        errs = [fn(r) - r["wiki"] for r in rows]
        mae = statistics.mean(abs(e) for e in errs)
        w2 = sum(1 for e in errs if abs(e) <= 2) / len(errs) * 100
        w5 = sum(1 for e in errs if abs(e) <= 5) / len(errs) * 100
        return mae, w2, w5, statistics.mean(errs), label

    print("%-46s %6s %7s %7s %7s" % ("rule", "MAE", "w2", "w5", "bias"))
    def show(res):
        mae, w2, w5, bias, label = res
        print("%-46s %6.2f %6.1f%% %6.1f%% %+7.1f" % (label, mae, w2, w5, bias))

    show(score("band_hi + 1", lambda r: r["band_hi"] + 1))
    show(score("world_max - 53", lambda r: r["world_max"] - 53))

    best = None
    for gap in (20, 25, 30, 35, 40, 45, 50, 55):
        for lob_off in (50, 51, 52, 53, 54, 55):
            for band_off in (0, 1, 2, 3):
                def fn(r, g=gap, lo=lob_off, bo=band_off):
                    return (r["world_max"] - lo) if r["gap"] >= g else (r["band_hi"] + bo)
                res = score("gap>=%d -> world_max-%d else band_hi+%d" % (gap, lob_off, band_off), fn)
                if best is None or res[0] < best[0][0]:
                    best = (res, gap, lob_off, band_off)

    res, gap, lob_off, band_off = best
    print("\nbest hybrid:")
    show(res)

    def rule(r):
        return (r["world_max"] - lob_off) if r["gap"] >= gap else (r["band_hi"] + band_off)

    n_lob = sum(1 for r in rows if r["gap"] >= gap)
    print("\nused the lobby branch on %d of %d maps" % (n_lob, len(rows)))

    print("\nworst 12 under the hybrid:")
    print("%-24s %5s %5s %7s %5s" % ("map", "wiki", "pred", "err", "gap"))
    for r in sorted(rows, key=lambda r: -abs(rule(r) - r["wiki"]))[:12]:
        print("%-24s %5d %5d %+7d %5d"
              % (r["name"][:24], r["wiki"], rule(r), rule(r) - r["wiki"], r["gap"]))


if __name__ == "__main__":
    main()
