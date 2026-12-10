#!/usr/bin/env python3
"""Copy the imported maps out of the server's data folder and into the repo, so a fresh
clone ships them.

Two things travel and they are different shapes:

  slime_worlds/<id>.swofty   the blocks. This is what makes a map playable; without it a
                             map.yml is just coordinates pointing at nothing.
  maps/<family>/<Name>/map.yml  the arena points the importer derived (spawns, beds,
                             generators, shop/upgrade NPCs). The repo keeps these under a
                             capitalised name folder, the server under a lowercase id.

Nothing is deleted and no existing map is overwritten: the four authored BedWars maps and
the SkyWars maps shipped in the repo use hand-checked coordinates, and an import must never
replace those with derived ones. Only ids the repo does not already have are copied.

The `<map>/world/` folders the importer stages are deliberately NOT copied: /lattice convert
already moved their blocks into the .swofty file, and copying them doubles the repo for a
copy nothing reads.
"""
import os
import re
import shutil
import sys

RUN = sys.argv[1] if len(sys.argv) > 1 else "run/plugins/Lattice"
REPO = sys.argv[2] if len(sys.argv) > 2 else "."
SLIME_RUN = os.path.join(RUN, "..", "..", "slime_worlds")   # <root>/run/slime_worlds
if not os.path.isdir(SLIME_RUN):
    SLIME_RUN = os.path.join(RUN, "slime_worlds")

REPO_SLIME = os.path.join(REPO, "slime_worlds")
REPO_MAPS = os.path.join(REPO, "maps")


def name_of(yml):
    """The map's display name, which is what the repo folders are named after."""
    try:
        with open(yml, encoding="utf-8", errors="replace") as f:
            for line in f:
                m = re.match(r'^name:\s*"?([^"\n]+)"?', line)
                if m:
                    return m.group(1).strip()
    except OSError:
        pass
    return None


def main():
    os.makedirs(REPO_SLIME, exist_ok=True)
    os.makedirs(REPO_MAPS, exist_ok=True)

    copied_slime = skipped_slime = 0
    for f in sorted(os.listdir(SLIME_RUN)):
        if not f.endswith(".swofty"):
            continue
        dst = os.path.join(REPO_SLIME, f)
        if os.path.exists(dst):
            skipped_slime += 1
            continue
        shutil.copy2(os.path.join(SLIME_RUN, f), dst)
        copied_slime += 1

    copied_yml = skipped_yml = 0
    for fam in sorted(os.listdir(os.path.join(RUN, "maps"))):
        famdir = os.path.join(RUN, "maps", fam)
        if not os.path.isdir(famdir):
            continue
        for mid in sorted(os.listdir(famdir)):
            yml = os.path.join(famdir, mid, "map.yml")
            if not os.path.isfile(yml):
                continue
            nice = name_of(yml) or mid
            outdir = os.path.join(REPO_MAPS, fam, nice)
            out = os.path.join(outdir, "map.yml")
            if os.path.exists(out):
                skipped_yml += 1
                continue
            os.makedirs(outdir, exist_ok=True)
            shutil.copy2(yml, out)
            copied_yml += 1

    print("slime:  %d copied, %d already present" % (copied_slime, skipped_slime))
    print("map.yml: %d copied, %d already present" % (copied_yml, skipped_yml))
    print("repo slime_worlds now: %d" % len([f for f in os.listdir(REPO_SLIME) if f.endswith('.swofty')]))
    print("repo map.yml now:      %d" % sum(1 for r, _, fs in os.walk(REPO_MAPS) if 'map.yml' in fs))


if __name__ == "__main__":
    main()
