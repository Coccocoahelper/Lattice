#!/usr/bin/env python3
"""Reconcile the archive against what the server actually holds, per family and per pool.

The only trustworthy signal is the slime file on disk, because a map is playable only once
/lattice convert has written run/slime_worlds/<id>.swofty. Counting map.yml folders instead
over-reports: a folder can exist with no slime world behind it.

Ids use Slime.id()'s rule (lowercase, non-alphanumerics to '_', STRIPPED), not
MapImporter.safeFolder()'s (same but unstripped). The two differ only for names ending in a
non-alphanumeric - every "<X> (<Y> Reskin)" map - and using the folder spelling made a
complete set look 57 maps short.
"""
import collections
import json
import os
import re
import sys

MANIFEST = sys.argv[1] if len(sys.argv) > 1 else "/home/ubuntu/.hermes/cache/scratch/manifest.json"
SLIME_DIR = sys.argv[2] if len(sys.argv) > 2 else "run/slime_worlds"


def sid(name):
    # Slime.id() verbatim: lowercase, non-alphanumerics to '_', and NO strip. A name ending in
    # ')' therefore legitimately yields a trailing underscore ('alaric_catalyst_reskin_').
    return re.sub(r"[^a-z0-9]+", "_", name.lower())


def main():
    rows = json.load(open(MANIFEST))
    have = set(os.listdir(SLIME_DIR))

    per_family = collections.defaultdict(lambda: [0, 0])
    per_pool = collections.defaultdict(lambda: [0, 0])
    missing = collections.defaultdict(list)
    for r in rows:
        f, pool = r["family"], r["pool"] or "(root)"
        got = sid(r["name"]) + ".swofty" in have
        for bucket, key in ((per_family, f), (per_pool, f + " / " + pool)):
            bucket[key][1] += 1
            if got:
                bucket[key][0] += 1
        if not got:
            missing[f].append(r["name"])

    print("%-46s %s" % ("pool", "have/want"))
    for k in sorted(per_pool):
        h, w = per_pool[k]
        flag = "" if h == w else "   <-- %d short" % (w - h)
        print("%-46s %3d/%-3d%s" % (k, h, w, flag))

    print("\n--- per family ---")
    tot_h = tot_w = 0
    for f in sorted(per_family):
        h, w = per_family[f]
        tot_h += h
        tot_w += w
        print("%-12s %3d/%-3d" % (f, h, w))
    print("%-12s %3d/%-3d" % ("TOTAL", tot_h, tot_w))

    for f, names in missing.items():
        if not names:
            continue
        print("\nmissing in %s (%d):" % (f, len(names)))
        for n in sorted(names):
            print("   %s" % n)


if __name__ == "__main__":
    main()
