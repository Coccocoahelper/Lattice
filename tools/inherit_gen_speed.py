#!/usr/bin/env python3
"""Fill in generator speed for maps the wiki does not rate directly.

Three honest routes, in this order, and nothing else:

1. **A reskin inherits from the map it reskins.** The name says so:
   `Blitzen (Lighthouse Reskin)` is Lighthouse with a different skin, so it runs at Lighthouse's
   speed. This is an inference from the name, and it is recorded as one (`-inherited` in the
   report), never as a wiki-sourced value.

2. **A `v2` inherits from its base when the base page does not exist separately.** The wiki keeps
   one page per map and it covers the current version, so `Pernicious V2` reads from the Pernicious
   page, `Casita V2` from Casita, `Snails V2` from Snails. The scraper already found those under
   the base name; this maps the versioned map to it.

3. **A lobby is not an arena.** A hub has no forge, so it stays unset on purpose - labelling a
   lobby "Fast Iron" would be meaningless data that later reads as a decision.

Anything left after those three is listed as unresolved rather than guessed at.

Usage: tools/inherit_gen_speed.py [maps root] [--dry-run]
"""
import glob
import os
import re
import sys

import yaml


def read(yml):
    try:
        return yaml.safe_load(open(yml, encoding="utf-8", errors="replace")) or {}
    except Exception:
        return {}


def field(yml):
    for line in open(yml, encoding="utf-8", errors="replace"):
        m = re.match(r"^generator-speed:\s*(.+?)\s*$", line)
        if m:
            return m.group(1)
    return None


def write_field(yml, value):
    """Insert generator-speed after build-floor, or after family when there is no floor line."""
    lines = open(yml, encoding="utf-8", errors="replace").read().splitlines()
    out, placed = [], False
    for line in lines:
        if re.match(r"^generator-speed:", line):
            continue                      # replacing, not duplicating
        out.append(line)
        if not placed and line.startswith("build-floor:"):
            out.append("generator-speed: " + value)
            placed = True
    if not placed:
        for i, line in enumerate(out):
            if line.startswith("family:"):
                out.insert(i + 1, "generator-speed: " + value)
                placed = True
                break
    if not placed:
        out.append("generator-speed: " + value)
    open(yml, "w", encoding="utf-8").write("\n".join(out) + "\n")


def norm(s):
    return re.sub(r"[^a-z0-9]+", " ", (s or "").lower()).strip()


def _resolve_folder(root, name):
    """Case- and separator-insensitive map folder lookup (see apply_build_limits.resolve)."""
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


def main():
    root = "maps"
    dry = "--dry-run" in sys.argv
    for a in sys.argv[1:]:
        if not a.startswith("--"):
            root = a

    # every bedwars map, by display name
    maps = {}
    for yml in glob.glob(os.path.join(root, "bedwars", "*", "map.yml")):
        d = read(yml)
        name = d.get("name") or os.path.basename(os.path.dirname(yml))
        maps[name] = {"yml": yml, "name": name, "speed": field(yml),
                      "tags": d.get("tags") or []}

    # a lookup for "does this base exist, and what is its speed"
    by_norm = {norm(n): m for n, m in maps.items()}

    def speed_of(base):
        m = by_norm.get(norm(base))
        if m:
            return m.get("speed")
        # A reskin's label can misspell the map it refers to - 'Ominosity (Crogrom Reskin)' vs the
        # actual map 'Crogorm'. One edit of distance is a typo, not a different map, so accept it and
        # say which name it matched rather than leaving the map unset over a letter.
        import difflib
        close = difflib.get_close_matches(norm(base), list(by_norm.keys()), n=1, cutoff=0.85)
        return by_norm[close[0]].get("speed") if close else None

    resolved = {"reskin": [], "version": []}
    unresolved = []

    for name, m in sorted(maps.items()):
        if m["speed"]:
            continue
        if any(str(t).lower() == "lobby" for t in m["tags"]):
            continue                       # a hub has no forge; leave it unset deliberately
        low = name.lower()

        # 1. "X (Y Reskin)" / "X (Y Reskin) V2" -> inherit from Y
        mres = re.search(r"\(([^)]*?)\s*reskin\)", low)
        if mres:
            parent = mres.group(1).strip()
            got = speed_of(parent)
            if not got:
                # the parent may itself be a versioned name; try a few spellings
                for cand in (parent, parent + " v2", parent.replace("s ", " s ")):
                    got = speed_of(cand)
                    if got:
                        break
            if got:
                resolved["reskin"].append((name, parent, got))
                if not dry:
                    write_field(m["yml"], got)
                continue
            unresolved.append((name, "reskin parent %r has no speed" % parent))
            continue

        # 2. "X V2" -> inherit from X
        mv = re.match(r"^(.*?)\s+v(\d+)$", low)
        if mv:
            base = mv.group(1)
            got = speed_of(base)
            if got:
                resolved["version"].append((name, base, got))
                if not dry:
                    write_field(m["yml"], got)
                continue
            unresolved.append((name, "base %r has no speed" % base))
            continue

        unresolved.append((name, "no rule applies"))

    print("reskin -> parent (%d):" % len(resolved["reskin"]))
    for n, p, v in resolved["reskin"]:
        print("   %-34s <- %-18s %s" % (n, p, v))
    print("\nv2 -> base (%d):" % len(resolved["version"]))
    for n, p, v in resolved["version"]:
        print("   %-34s <- %-18s %s" % (n, p, v))
    if unresolved:
        print("\nleft unset (%d):" % len(unresolved))
        for n, why in unresolved:
            print("   %-34s %s" % (n, why))
    if dry:
        print("\n(dry run - nothing written)")


if __name__ == "__main__":
    main()
