#!/usr/bin/env python3
"""Import a Hypixel map archive into Lattice, all of it, headlessly.

Two server commands do the work, and the order matters:

  /lattice mapimportdir <staging> <family> [tags]
        stages each world, loads it in Bukkit, derives map.yml from its own blocks
        (beds -> spawns and bed points, dyed wool -> team colours, diamond/emerald blocks
        -> generators, chests -> island cages, chests next to a bed -> shop and upgrades),
        then leaves the blocks at <map>/world for the convert step. One world per second,
        so a bulk run never trips the tick watchdog.

  /lattice convert <map>
        takes <map>/world, imports it into the slime store as <map id>.swofty, and deletes
        the world folder. This is the step that makes it playable without a folder on disk.

mapimportdir only reads worlds sitting directly in one directory, and the archive nests
them by pool (Solo-Doubles/Regular, Standard/Seasonal/Halloween, ...), so this script walks
the extracted tree, groups the worlds into one staging folder per invocation, and runs the
pair per group. Groups are per (family, pool) because the same map name in two pools is a
different arena and must not share an id.

Ids are derived exactly as Slime.id() does it (lowercase, non-alphanumerics to '_'), with a
pool suffix only where the archive actually reuses a name inside one family - 28 names, of
which the Duels 'The Bridge 4 Teams' set is most of it.

Usage:
  tools/import_archive.py --extracted <dir> --manifest manifest.json \
      [--family BEDWARS] [--limit N] [--dry-run] [--groups 'Solo-Doubles.*']

The server must be running and started with --fifo.
"""
import argparse
import collections
import json
import os
import re
import shutil
import sys
import time

FIFO = "run/cmd.fifo"
LOG = "run/server.log"
STAGE_ROOT = "run/plugins/Lattice/staging"


def size():
    try:
        return os.path.getsize(LOG)
    except OSError:
        return 0


def tail(offset):
    try:
        with open(LOG, "r", errors="replace") as f:
            f.seek(offset)
            return re.sub(r"\x1b\[[0-9;]*m", "", f.read())
    except OSError:
        return ""


def send(cmd):
    """The launcher keeps a reader on the fifo, so this returns once the server has it."""
    with open(FIFO, "w") as f:
        f.write(cmd + "\n")


def until(pattern, offset, timeout):
    end = time.time() + timeout
    got = ""
    while time.time() < end:
        got += tail(offset)
        offset = size()
        if re.search(pattern, got):
            return got
        time.sleep(1.0)
    return got


def map_id(name, pool):
    """Slime.id() as the game computes it: lowercased, non-alphanumerics to '_', then STRIPPED.

    MapImporter.safeFolder() is the same substitution WITHOUT the strip, so a name ending in
    ')' (every "<X> (<Y> Reskin)" map) files its folder as '..._reskin_' while its slime world
    is '..._reskin'. Checking the folder spelling reports 57 converted maps as missing.
    """
    return re.sub(r"[^a-z0-9]+", "_", name.lower())


def slug(s):
    return re.sub(r"[^a-z0-9]+", "_", s.lower()).strip("_")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--extracted", required=True)
    ap.add_argument("--manifest", required=True)
    ap.add_argument("--family", action="append", default=[])
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--groups", default="", help="regex on '<pool>' to select a subset")
    args = ap.parse_args()

    if not os.path.exists(FIFO):
        sys.exit("no %s - start the server with ./start-server.sh --fifo first" % FIFO)

    rows = json.load(open(args.manifest))
    fams = [f.upper() for f in args.family] or ["BEDWARS", "SKYWARS", "DUELS"]
    rows = [r for r in rows if r["family"].upper() in fams]
    if args.groups:
        rx = re.compile(args.groups)
        rows = [r for r in rows if rx.search(r["pool"])]

    # ids must be unique per family; only the collisions get a pool suffix, so the common
    # case keeps a clean id ('amazon', 'airshow') and a clashing one is legible ('picnic_4v4')
    byfam = collections.defaultdict(collections.Counter)
    for r in rows:
        byfam[r["family"]][r["name"]] += 1
    for r in rows:
        if byfam[r["family"]][r["name"]] > 1:
            r["id"] = map_id(r["name"], r["pool"]) + "_" + slug(r["pool"].split(" / ")[0])
        else:
            r["id"] = map_id(r["name"], r["pool"])
        # the family-scoped extraction tree: <out>/<Family>/<Pool...>/<Name>
        pool_bits = [p for p in r["pool"].split(" / ") if p]
        r["dir"] = os.path.join(args.extracted, r["family"], *pool_bits, r["name"])

    missing = [r for r in rows if not os.path.isfile(os.path.join(r["dir"], "level.dat"))]
    rows = [r for r in rows if r not in missing]
    print("%d map(s) selected, %d missing their world folder" % (len(rows), len(missing)))
    if args.limit:
        rows = rows[:args.limit]
        print("limited to %d" % len(rows))

    # group by (family, pool): one staging folder and one mapimportdir per group
    groups = collections.OrderedDict()
    for r in rows:
        groups.setdefault((r["family"], r["pool"]), []).append(r)

    results = []
    for (fam, pool), items in groups.items():
        gname = "%s__%s" % (fam.lower(), slug(pool))
        stage = os.path.join(STAGE_ROOT, gname)
        print("\n=== %s / %s : %d map(s) -> %s" % (fam, pool or "(root)", len(items), stage))
        if args.dry_run:
            for r in items:
                print("   %-30s %s" % (r["id"], r["name"]))
            continue

        if os.path.isdir(stage):
            shutil.rmtree(stage)
        os.makedirs(stage)
        for r in items:
            dst = os.path.join(stage, r["name"])
            shutil.copytree(r["dir"], dst)
            lock = os.path.join(dst, "session.lock")
            if os.path.exists(lock):
                os.remove(lock)

        # 1. derive map.yml for every world in this group, one per second
        off = size()
        send("lattice mapimportdir %s %s" % (os.path.abspath(stage), fam.lower()))
        # the reply is "Bulk import done: N map(s)." - the regex has to match that exact casing,
        # because a lowercase-only pattern reported 'did not report completion' on a run that
        # had in fact imported every world in the group
        got = until(r"Bulk import done|bulk import done|no world folders",
                    off, timeout=120 + 8 * len(items))
        done = re.search(r"Bulk import done:\s*(\d+)", got or "")
        if "no world folders" in (got or ""):
            print("   grouped import refused: no world folders")
            for r in items:
                results.append((r["id"], "group-failed", "no world folders at that path"))
            shutil.rmtree(stage, ignore_errors=True)
            continue
        if not done:
            print("   ! grouped import did not report completion")

        # 2. convert the whole group in one command. `convert all` rebuilds every slime world
        #    it knows about, so calling it per map made a 710-map run quadratic (each call
        #    re-serialised every previously converted map). One call per group is linear.
        off = size()
        send("lattice convert all")
        until(r"Converted \d+ map|not installed", off, timeout=600 + 20 * len(items))
        for r in items:
            # the game stores the slime file under Slime.id(map NAME), not under the suffixed
            # archive id, so that is what has to exist on disk
            swofty = os.path.join("run/slime_worlds", map_id(r["name"], r["pool"]) + ".swofty")
            if os.path.exists(swofty):
                results.append((r["id"], "converted", ""))
                print("   %-30s %-16s" % (r["id"], "converted"), flush=True)
            else:
                results.append((r["id"], "not-registered", "no slime file after convert all"))
                print("   %-30s %-16s" % (r["id"], "not-registered"), flush=True)

        shutil.rmtree(stage, ignore_errors=True)

    print("\n--- summary ---")
    counts = collections.Counter(s for _, s, _ in results)
    for s, n in counts.most_common():
        print("%-18s %d" % (s, n))
    bad = [(i, s, d) for i, s, d in results if s not in ("converted", "present")]
    if bad:
        print("\n--- not converted (%d) ---" % len(bad))
        for i, s, d in bad[:60]:
            print("  %-30s %-16s %s" % (i, s, d))
    with open("/home/ubuntu/.hermes/cache/scratch/import_results.json", "w") as f:
        json.dump(results, f, indent=1)


def last_error(text):
    for line in reversed(text.splitlines()):
        if re.search(r"failed|error|exception|could not|no map", line, re.I):
            return line.strip()[:140]
    return "no message"


if __name__ == "__main__":
    main()
