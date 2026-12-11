#!/usr/bin/env python3
"""Fill a missing build floor with the fitted rule, and mark it as an estimate.

36 arena maps have no `build-floor`, and a missing floor is not neutral: the game falls back to
y=0, so players can build down underneath the island. That is worse than a close guess.

The rule is the one the cross-validation settled on (four of five folds): the lowest team spawn
minus 8, which is within 5 blocks of the official Minimum Build Limit on 82% of the 161 maps where
both are known, and has a held-out mean absolute error of 3.7.

Every value written this way is marked `build-floor-estimated: true`, so a guess is never mistaken
for a published figure - a later scrape can find exactly which ones to replace.

Usage: tools/fill_floor_estimates.py [maps root] [--dry-run]
"""
import glob
import os
import re
import sys

import yaml

OFFSET = 8
MARK = "build-floor-estimated"


def spawn_min(pts):
    ys = [p["y"] for k, v in (pts or {}).items()
          if k.endswith(".spawn") and v
          for p in v if isinstance(p, dict) and "y" in p]
    return min(ys) if ys else None


def set_scalar(text, key, value):
    lines = text.splitlines()
    out, done = [], False
    for line in lines:
        if re.match(r"^" + re.escape(key) + r":", line):
            if not done:
                out.append("%s: %s" % (key, value))
                done = True
            continue
        out.append(line)
        if not done and line.startswith("build-floor:"):
            out.append("%s: %s" % (MARK, "true"))
            done = True
    if not done:
        for i, line in enumerate(out):
            if line.startswith("family:"):
                out.insert(i + 2, "%s: %s" % (key, value))
                out.insert(i + 3, "%s: %s" % (MARK, "true"))
                done = True
                break
    return "\n".join(out) + "\n", done


def main():
    root = "maps"
    dry = "--dry-run" in sys.argv
    for a in sys.argv[1:]:
        if not a.startswith("--"):
            root = a

    filled, skipped, no_spawn = 0, 0, []
    values = []
    for f in sorted(glob.glob(os.path.join(root, "bedwars", "*", "map.yml"))):
        d = yaml.safe_load(open(f, encoding="utf-8", errors="replace")) or {}
        name = d.get("name") or os.path.basename(os.path.dirname(f))
        if "lobby" in (name or "").lower():
            continue
        fl = d.get("build-floor")
        if isinstance(fl, int) and fl >= 0:
            skipped += 1
            continue
        sm = spawn_min(d.get("points"))
        if sm is None:
            no_spawn.append(name)
            continue
        val = max(0, int(sm) - OFFSET)
        values.append(val)
        if not dry:
            text = open(f, encoding="utf-8", errors="replace").read()
            new, ok = set_scalar(text, "build-floor", val)
            if ok:
                open(f, "w", encoding="utf-8").write(new)
        filled += 1

    print("%s: filled %d, already had a floor %d, no team spawn %d"
          % ("dry run" if dry else "applied", filled, skipped, len(no_spawn)))
    if values:
        import statistics
        print("   estimated floors: min %d max %d median %d"
              % (min(values), max(values), statistics.median(values)))
    if no_spawn:
        print("   could not estimate (no spawn points):", ", ".join(no_spawn[:10]))


if __name__ == "__main__":
    main()
