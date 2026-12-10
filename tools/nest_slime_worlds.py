#!/usr/bin/env python3
"""Move flat slime worlds into per-family folders: bedwars/<id>.swofty, skywars/<id>.swofty, ...

CSWM 5.2.0 stores worlds under arbitrarily nested relative paths, so the layout is a choice,
and a flat directory is the wrong one: a map NAME is not unique across families. The archive
holds a Bedwars and a Skywars 'Frost', 'Glacier', 'Temple', 'Sanctuary' and more, and a flat
`frost.swofty` can only hold one of them.

The family for each id comes from the map.yml the importer wrote (its `family:` line), which
is the authority. An id with no map.yml is left alone and reported, rather than being guessed
into a family - a world filed under the wrong one is invisible to its own queue.

Nothing is deleted. A move that would overwrite an existing file is skipped and reported, so
a second run is a no-op.
"""
import os
import re
import shutil
import sys

MAPS = sys.argv[1] if len(sys.argv) > 1 else "run/plugins/Lattice/maps"
SLIME = sys.argv[2] if len(sys.argv) > 2 else "run/slime_worlds"


def family_of(yml):
    """(family, slime id) from a map.yml. The id comes from `name:`, because the repo names its
    folders after the display name ('Airshow') while the slime id is the lowercased, squashed
    form ('airshow') - keying on the folder name left 235 worlds with no family."""
    family = None
    name = None
    try:
        with open(yml, encoding="utf-8", errors="replace") as f:
            for line in f:
                m = re.match(r"^family:\s*(\w+)", line)
                if m:
                    family = m.group(1).lower()
                m = re.match(r'^name:\s*"?([^"\n]+)"?', line)
                if m:
                    name = m.group(1).strip()
    except OSError:
        pass
    sid = re.sub(r"[^a-z0-9]+", "_", name.lower()) if name else None
    return family, sid


def main():
    # id -> family, from every map.yml the importer wrote
    fam = {}
    for family in os.listdir(MAPS):
        fdir = os.path.join(MAPS, family)
        if not os.path.isdir(fdir):
            continue
        for mid in os.listdir(fdir):
            yml = os.path.join(fdir, mid, "map.yml")
            if os.path.isfile(yml):
                f, sid = family_of(yml)
                if f and sid:
                    fam[sid] = f

    moved = already = orphan = clash = 0
    orphans = []
    for f in sorted(os.listdir(SLIME)):
        if not f.endswith(".swofty"):
            continue
        src = os.path.join(SLIME, f)
        if os.path.isdir(os.path.join(SLIME, os.path.basename(src))):
            continue
        mid = f[:-len(".swofty")]
        # already nested?
        if os.sep in f:
            already += 1
            continue
        family = fam.get(mid)
        if not family:
            orphan += 1
            orphans.append(f)
            continue
        destdir = os.path.join(SLIME, family)
        dest = os.path.join(destdir, f)
        if os.path.exists(dest):
            clash += 1
            continue
        os.makedirs(destdir, exist_ok=True)
        shutil.move(src, dest)
        moved += 1

    print("moved %d, already nested %d, no map.yml %d, would-clash %d"
          % (moved, already, orphan, clash))
    if orphans:
        print("left flat (no map.yml to name their family):")
        for o in orphans:
            print("   ", o)
    # report the resulting layout
    print("\nlayout:")
    for d in sorted(os.listdir(SLIME)):
        p = os.path.join(SLIME, d)
        if os.path.isdir(p):
            n = len([x for x in os.listdir(p) if x.endswith(".swofty")])
            print("   %-10s %d" % (d, n))
    flat = [x for x in os.listdir(SLIME) if x.endswith(".swofty")]
    print("   %-10s %d" % ("(flat)", len(flat)))


if __name__ == "__main__":
    main()
