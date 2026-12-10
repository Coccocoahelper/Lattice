#!/usr/bin/env python3
"""Build the import manifest from the downloaded archive zips.

The zip names carry the whole path from the MEGA folder, flattened with '__':

    Hypixel Map Archive__!Hypixel Maps__Bedwars__Solo-Doubles Maps__Regular__Amazon.zip

so the family, the pool and the map name are all recoverable without the extracted tree
(which has already lost them, because two different pools both contain 'Picnic' and
'Cryptic' and both extracted into the same directory). The manifest is the authority for
which pool a world belongs to; the extracted folder is only the blocks.
"""
import collections
import json
import os
import sys

SRC = sys.argv[1] if len(sys.argv) > 1 else "/home/ubuntu/.hermes/cache/scratch/megadl"
OUT = sys.argv[2] if len(sys.argv) > 2 else "/home/ubuntu/.hermes/cache/scratch/manifest.json"


def parse(zipname):
    stem = zipname[:-4]
    parts = stem.split("__")
    if len(parts) < 3:
        return None
    rest = parts[2:]                 # Bedwars, Solo-Doubles Maps, Regular, Amazon
    return {
        "zip": zipname,
        "family": rest[0],
        "name": rest[-1],
        "pool": " / ".join(rest[1:-1]),
    }


def main():
    rows = []
    for z in sorted(os.listdir(SRC)):
        if not z.endswith(".zip"):
            continue
        r = parse(z)
        if r:
            rows.append(r)
    print("%d zips parsed" % len(rows))

    fams = collections.Counter(r["family"] for r in rows)
    for f, n in fams.most_common():
        print("  %-12s %d" % (f, n))

    # Pools matter: the same map name is a different arena in a different pool, so an import
    # keyed on name alone silently merges a 4v4 Picnic with a Capture Picnic.
    dup = collections.defaultdict(lambda: collections.Counter())
    for r in rows:
        dup[r["family"]][r["name"]] += 1
    total_dup = 0
    for f, cnt in dup.items():
        clashes = {n: c for n, c in cnt.items() if c > 1}
        if clashes:
            total_dup += len(clashes)
            print("\n%s: %d name(s) used by more than one pool" % (f, len(clashes)))
            for n, c in list(clashes.items())[:20]:
                pools = [r["pool"] for r in rows if r["family"] == f and r["name"] == n]
                print("   %-24s x%d  %s" % (n, c, " | ".join(pools)))
    print("\n%d colliding name(s) total - these need a pool suffix in their map id" % total_dup)

    with open(OUT, "w") as fh:
        json.dump(rows, fh, indent=1)
    print("wrote %s" % OUT)


if __name__ == "__main__":
    main()
