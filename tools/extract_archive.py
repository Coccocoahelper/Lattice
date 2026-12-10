#!/usr/bin/env python3
"""Extract the archive zips into a family-scoped tree so no world can be lost to a name clash.

The zips are flat-named but carry their family and pool, e.g.

    ...__!Hypixel Maps__Bedwars__Solo-Doubles Maps__Regular__Amazon.zip

Extracting all of them into one directory silently merges worlds that share a name across
families: 27 names are used by two families in this archive (`Frost`, `Glacier`, `Lighthouse`,
`Rooftop`, `Temple`, `Sanctuary`, `Courtyard`, ...). The last archive extracted wins, so a
Bedwars `Frost` folder can end up holding the Skywars `Frost` blocks, and the importer then
derives eight beds from a map that has none.

Each zip is therefore extracted under <out>/<Family>/<Pool...>/<Name>/, which is also the
shape import_archive.py expects. The name collision inside a family (Picnic 4v4 vs Capture,
26 Duels Bridge names) is kept as a separate folder per pool and resolved to a suffixed id
by the importer.
"""
import os
import re
import subprocess
import sys
import zipfile

SRC = sys.argv[1] if len(sys.argv) > 1 else "/home/ubuntu/.hermes/cache/scratch/megadl"
OUT = sys.argv[2] if len(sys.argv) > 2 else "/home/ubuntu/.hermes/cache/scratch/worlds"


def split(zipname):
    parts = zipname[:-4].split("__")
    if len(parts) < 3:
        return None
    rest = parts[2:]          # Bedwars, Solo-Doubles Maps, Regular, Amazon
    return rest[0], rest[1:-1], rest[-1]


def main():
    os.makedirs(OUT, exist_ok=True)
    n = 0
    skipped = []
    for z in sorted(os.listdir(SRC)):
        if not z.endswith(".zip"):
            continue
        got = split(z)
        if not got:
            skipped.append(z)
            continue
        family, pools, name = got
        dest = os.path.join(OUT, family, *pools, name)
        # the zip may hold the world at its root or in a wrapper folder; flatten to `dest`
        try:
            with zipfile.ZipFile(os.path.join(SRC, z)) as zf:
                members = zf.namelist()
                tops = {m.split("/")[0] for m in members if m.strip()}
                # one wrapper directory that is not level.dat -> strip it
                strip = ""
                if len(tops) == 1:
                    only = tops.pop()
                    if not any(m == only or m == only + "/" for m in members) or True:
                        if any(m.startswith(only + "/") for m in members):
                            strip = only + "/"
                os.makedirs(dest, exist_ok=True)
                for m in members:
                    if m.endswith("/"):
                        continue
                    rel = m[len(strip):] if strip and m.startswith(strip) else m
                    if not rel or rel.startswith("__MACOSX"):
                        continue
                    out = os.path.join(dest, rel)
                    os.makedirs(os.path.dirname(out), exist_ok=True)
                    with zf.open(m) as src, open(out, "wb") as fh:
                        fh.write(src.read())
                lock = os.path.join(dest, "session.lock")
                if os.path.exists(lock):
                    os.remove(lock)
                n += 1
        except Exception as e:
            skipped.append("%s (%s)" % (z, e))

    worlds = 0
    for dirpath, _, files in os.walk(OUT):
        if "level.dat" in files:
            worlds += 1
    print("extracted %d zip(s) -> %d world(s) under %s" % (n, worlds, OUT))
    if skipped:
        print("skipped %d:" % len(skipped))
        for s in skipped[:20]:
            print("   ", s)


if __name__ == "__main__":
    main()
