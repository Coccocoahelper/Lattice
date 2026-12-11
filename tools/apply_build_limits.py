#!/usr/bin/env python3
"""Write the wiki's build limits into each Bed Wars map.yml, and report every change.

Two fields, and they are not equally trustworthy in the existing tree:

- **build-floor** is set on almost nothing. The importer never derives it, so a missing floor is
  simply absent and the wiki's Minimum Build Limit is the only real source.
- **build-limit** is set on every map, but from the importer's own heuristic (`maxY + 30`), not
  from a published figure. So an existing value there is a guess that happens to look authored,
  and leaving it alone would keep the guess.

Because the goal is "accurate to how it is on Hypixel", the wiki value wins where the wiki
publishes a number - and every changed map is printed with its before/after so the diff is
auditable rather than a silent rewrite. Where the wiki says `Unknown` or has no page, the current
value is left exactly as it was.

`?` and `Unknown` are never coerced to numbers: a `?` written into a ceiling is a ceiling of zero.

Usage: tools/apply_build_limits.py <limits.json> [maps root] [--dry-run]
"""
import json
import os
import re
import sys

import yaml


def resolve(root, name):
    """Find a map's folder regardless of case or separator style.

    The archive manifest spells a name one way and map.yml another ("Trick or Yeet" vs
    "Trick Or Yeet"), and the importer files by underscored id while the repo uses the display
    name. A case-sensitive join therefore misses a real map and reports it as "no folder", so
    try the exact path, then a normalised scan of every folder.
    """
    exact = os.path.join(root, "bedwars", name, "map.yml")
    if os.path.isfile(exact):
        return exact
    slug = re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_")
    alt = os.path.join(root, "bedwars", slug, "map.yml")
    if os.path.isfile(alt):
        return alt
    want = re.sub(r"[^a-z0-9]+", "", name.lower())
    base = os.path.join(root, "bedwars")
    if os.path.isdir(base):
        for d in os.listdir(base):
            if re.sub(r"[^a-z0-9]+", "", d.lower()) == want:
                cand = os.path.join(base, d, "map.yml")
                if os.path.isfile(cand):
                    return cand
    return None


def set_scalar(yml, key, value):
    """Set `key: value` in place, keeping the file's line order."""
    lines = open(yml, encoding="utf-8", errors="replace").read().splitlines()
    out, done = [], False
    for line in lines:
        if re.match(r"^" + re.escape(key) + r":", line):
            if not done:
                out.append("%s: %s" % (key, value))
                done = True
            continue
        out.append(line)
    if not done:
        for i, line in enumerate(out):
            if line.startswith("family:"):
                out.insert(i + 1, "%s: %s" % (key, value))
                done = True
                break
    if not done:
        out.append("%s: %s" % (key, value))
    open(yml, "w", encoding="utf-8").write("\n".join(out) + "\n")


def current(yml, key):
    for line in open(yml, encoding="utf-8", errors="replace"):
        m = re.match(r"^" + re.escape(key) + r":\s*(-?\d+)", line)
        if m:
            return int(m.group(1))
    return None


def main():
    if len(sys.argv) < 2:
        sys.exit("usage: apply_build_limits.py <limits.json> [maps root] [--dry-run]")
    limits = json.load(open(sys.argv[1]))
    root = "maps"
    dry = "--dry-run" in sys.argv
    for a in sys.argv[2:]:
        if not a.startswith("--"):
            root = a

    changed_floor = changed_limit = 0
    same = 0
    no_folder = 0
    diffs = []
    for name, rec in sorted(limits.items()):
        yml = resolve(root, name)
        if yml is None:
            no_folder += 1
            continue
        before_f = current(yml, "build-floor")
        before_l = current(yml, "build-limit")
        new_f = rec.get("min")
        new_l = rec.get("max")
        touched = []
        if isinstance(new_f, int) and new_f >= 0 and new_f != before_f:
            touched.append("floor %s->%s" % (before_f, new_f))
            if not dry:
                set_scalar(yml, "build-floor", new_f)
            changed_floor += 1
        if isinstance(new_l, int) and new_l > 0 and new_l != before_l:
            touched.append("limit %s->%s" % (before_l, new_l))
            if not dry:
                set_scalar(yml, "build-limit", new_l)
            changed_limit += 1
        if not touched:
            same += 1
        elif len(touched) > 1 or True:
            diffs.append((name, before_f, new_f, before_l, new_l))

    print("%s: floor changes %d, limit changes %d, already matching %d, no folder %d"
          % ("dry run" if dry else "applied", changed_floor, changed_limit, same, no_folder))
    print("\nfirst 25 maps that differed (floor old->new, limit old->new):")
    for n, bf, nf, bl, nl in diffs[:25]:
        print("   %-30s floor %-5s->%-5s  limit %-5s->%-5s"
              % (n[:30], bf if bf is not None else "-", nf if nf is not None else "-",
                 bl if bl is not None else "-", nl if nl is not None else "-"))
    if len(diffs) > 25:
        print("   ... and %d more" % (len(diffs) - 25))


if __name__ == "__main__":
    main()
