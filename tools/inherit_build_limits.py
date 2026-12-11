#!/usr/bin/env python3
"""Fill build-floor / build-limit for maps the wiki does not rate directly.

The rules are the same three used for generator speed, and for the same reason: a reskin has no
page of its own and a `v2` usually shares its base's page.

1. **`X (Y Reskin)` inherits from Y.** Blitzen (Lighthouse Reskin) takes Lighthouse's limits.
   An inference from the name, reported as one.
2. **`X V2` inherits from X** when the wiki has no separate page for the versioned name.
3. **A lobby is skipped.** A hub has no build height of its own; inventing one would be data that
   reads as a decision later.

A misspelt parent is matched at one edit of distance - 'Ominosity (Crogrom Reskin)' is Crogorm.

Nothing is written over a value that is already there: this only fills gaps.

Usage: tools/inherit_build_limits.py [maps root] [--dry-run]
"""
import difflib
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


def int_field(yml, key):
    for line in open(yml, encoding="utf-8", errors="replace"):
        m = re.match(r"^" + re.escape(key) + r":\s*(-?\d+)", line)
        if m:
            return int(m.group(1))
    return None


def set_scalar(yml, key, value):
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

    maps = {}
    for yml in glob.glob(os.path.join(root, "bedwars", "*", "map.yml")):
        d = read(yml)
        name = d.get("name") or os.path.basename(os.path.dirname(yml))
        maps[name] = {"yml": yml, "name": name, "tags": d.get("tags") or [],
                      "floor": int_field(yml, "build-floor"),
                      "limit": int_field(yml, "build-limit")}
    by_norm = {norm(n): m for n, m in maps.items()}

    def parent_of(base):
        m = by_norm.get(norm(base))
        if m:
            return m
        close = difflib.get_close_matches(norm(base), list(by_norm.keys()), n=1, cutoff=0.85)
        return by_norm[close[0]] if close else None

    filled = {"reskin": [], "version": []}
    unresolved = []
    for name, m in sorted(maps.items()):
        if m["floor"] is not None and m["limit"] is not None:
            continue
        if any(str(t).lower() == "lobby" for t in m["tags"]):
            continue
        low = name.lower()
        parent = None
        kind = None
        mres = re.search(r"\(([^)]*?)\s*reskin\)", low)
        if mres:
            parent = parent_of(mres.group(1).strip())
            kind = "reskin"
        else:
            mv = re.match(r"^(.*?)\s+v(\d+)$", low)
            if mv:
                parent = parent_of(mv.group(1))
                kind = "version"
        if parent is None:
            unresolved.append((name, "no parent"))
            continue
        did = []
        if m["floor"] is None and parent["floor"] is not None:
            did.append("floor=%d" % parent["floor"])
            if not dry:
                set_scalar(m["yml"], "build-floor", parent["floor"])
        if m["limit"] is None and parent["limit"] is not None:
            did.append("limit=%d" % parent["limit"])
            if not dry:
                set_scalar(m["yml"], "build-limit", parent["limit"])
        if did:
            bucket = filled["reskin"] if kind == "reskin" else filled["version"]
            bucket.append((name, parent["name"], " ".join(did)))
        else:
            unresolved.append((name, "parent %s has nothing to give" % parent["name"]))

    for kind in ("reskin", "version"):
        print("%s -> parent (%d):" % (kind, len(filled[kind])))
        for n, p, what in filled[kind]:
            print("   %-34s <- %-22s %s" % (n, p, what))
    if unresolved:
        print("\nleft unset (%d):" % len(unresolved))
        for n, why in unresolved:
            print("   %-34s %s" % (n, why))
    if dry:
        print("\n(dry run - nothing written)")


if __name__ == "__main__":
    main()
