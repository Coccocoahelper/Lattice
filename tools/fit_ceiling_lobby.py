#!/usr/bin/env python3
"""Exploit the waiting-lobby clearance: 51 of 90 maps have world_max = ceiling + 53 exactly.

That number is not geometry, it is Hypixel's own rule: the waiting lobby is placed a fixed 53
blocks above the build ceiling. So the ceiling can be recovered from the lobby's position rather
than from the arena's top - which matters because the arena top is what the band rule gets wrong.

The lobby is the topmost cluster of layers, separated from the arena by a gap. Its FLOOR is the
most reliable anchor: a lobby platform is a thin slab, so its bottom layer is sharp, while its top
is whatever railing or roof the builder added.

This searches: ceiling = lobby_floor - k, and hybrids that fall back between the band rule and the
lobby rule depending on whether a lobby is visibly separated.

Usage: tools/fit_ceiling_lobby.py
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
        above = [c for c in cs if c[0] > arena[-1]]
        rows.append({
            "name": name, "hist": hist, "wiki": d["wiki_ceil"],
            "band_lo": arena[0], "band_hi": arena[-1],
            "lobby_floor": above[0][0] if above else None,
            "lobby_top": above[-1][-1] if above else None,
            "world_max": max(hist),
        })
    print("%d map(s), %d with a separated lobby\n"
          % (len(rows), sum(1 for r in rows if r["lobby_floor"] is not None)))

    def score(label, fn, rs=None):
        rs = rs or rows
        errs = []
        for r in rs:
            p = fn(r)
            if p is None:
                continue
            errs.append(p - r["wiki"])
        if not errs:
            print("%-44s (no data)" % label)
            return None
        mae = statistics.mean(abs(e) for e in errs)
        w2 = sum(1 for e in errs if abs(e) <= 2) / len(errs) * 100
        w5 = sum(1 for e in errs if abs(e) <= 5) / len(errs) * 100
        print("%-44s n=%3d MAE=%5.2f w2=%5.1f%% w5=%5.1f%% bias=%+6.1f"
              % (label, len(errs), mae, w2, w5, statistics.mean(errs)))
        return mae

    print("baseline:")
    score("band_hi + 1", lambda r: r["band_hi"] + 1)
    score("world_max - 53", lambda r: r["world_max"] - 53)

    print("\nfrom the lobby's own floor:")
    best = (None, 1e9)
    for k in range(30, 66):
        m = score("lobby_floor - %d" % k, lambda r, k=k: (r["lobby_floor"] - k) if r["lobby_floor"] is not None else None)
        if m is not None and m < best[1]:
            best = ("lobby_floor - %d" % k, m)

    print("\nhybrid: lobby rule when a lobby is separated, band rule otherwise:")
    for k in range(40, 62):
        def hy(r, k=k):
            if r["lobby_floor"] is not None:
                return r["lobby_floor"] - k
            return r["band_hi"] + 1
        m = score("hybrid lobby_floor-%d else band+1" % k, hy)
        if m is not None and m < best[1]:
            best = ("hybrid lobby_floor-%d else band+1" % k, m)

    print("\nbest: %s (MAE %.2f)" % best)

    # where does the winning rule still miss?
    name, _ = best
    k = None
    for tok in name.replace("else", " ").split():
        if tok.startswith("lobby_floor-"):
            k = int(tok.split("-")[1])
    if k is None:
        return
    def rule(r):
        return (r["lobby_floor"] - k) if r["lobby_floor"] is not None else r["band_hi"] + 1
    print("\nworst 10 under the winning rule:")
    print("%-24s %6s %6s %7s %8s" % ("map", "wiki", "pred", "err", "lobby"))
    bad = sorted(rows, key=lambda r: -abs(rule(r) - r["wiki"]))[:10]
    for r in bad:
        print("%-24s %6d %6d %+7d %8s"
              % (r["name"][:24], r["wiki"], rule(r), rule(r) - r["wiki"], r["lobby_floor"]))


if __name__ == "__main__":
    main()
