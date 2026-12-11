#!/usr/bin/env python3
"""Write each Bed Wars map's Generator Speed into its map.yml.

Source is the wiki's per-map `Generator Speed` row, scraped by tools/scrape_gen_speed.py. The value
goes in as `generator-speed:` so the forge reads it as data, matching how build-floor and
build-limit are handled.

Three things this has to get right:

- **The split values.** Lighthouse and Pernicious are plainly Medium Iron. Lotus and Rooftop are
  `Slow Iron (Solo) / Medium Iron (Doubles)` - the same arena authored at two speeds depending on
  the queue. map.yml has one field, so the SOLO value is written (the stricter of the two, and the
  one a 1s map is judged on) and the split is reported so it is a known limitation rather than a
  silent half-truth.

- **An existing value is not overwritten.** A hand-set speed wins, exactly like build-limit.

- **Only maps that have a category.** A map the wiki has no page for keeps no field, and the forge
  then uses the server default - which is visible, rather than the map being silently labelled.

Usage: tools/apply_gen_speed.py <gen_speed.json> [maps root]
"""
import json
import os
import re
import sys


def parse_value(raw):
    """(canonical value, is_split) from a scraped wiki cell."""
    v = (raw or "").strip()
    if not v:
        return None, False
    if "\n" in v or "(" in v:
        # 'Slow Iron (Solo)\nMedium Iron (Doubles)' - take the Solo figure
        m = re.search(r"([A-Za-z]+)\s*Iron\s*\(\s*(Solo|Doubles)", v)
        if m:
            return m.group(1).capitalize() + " Iron", True
        m = re.search(r"([A-Za-z]+)\s*Iron", v)
        if m:
            return m.group(1).capitalize() + " Iron", True
    m = re.search(r"([A-Za-z]+)\s*Iron", v)
    if m:
        return m.group(1).capitalize() + " Iron", False
    return None, False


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
    if len(sys.argv) < 2:
        sys.exit("usage: apply_gen_speed.py <gen_speed.json> [maps root]")
    speeds = json.load(open(sys.argv[1]))
    root = sys.argv[2] if len(sys.argv) > 2 else "maps"

    written = skipped = split = 0
    split_names = []
    counts = {}
    for name, raw in sorted(speeds.items()):
        value, is_split = parse_value(raw)
        if not value:
            print("  no parse for %-24r %r" % (name, raw))
            continue
        if is_split:
            split += 1
            split_names.append((name, value, raw.replace("\n", " / ")))
        # the repo names bedwars folders after the display name
        yml = os.path.join(root, "bedwars", name, "map.yml")
        if not os.path.isfile(yml):
            slug = re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_")
            alt = os.path.join(root, "bedwars", slug, "map.yml")
            if os.path.isfile(alt):
                yml = alt
            else:
                skipped += 1
                continue
        text = open(yml, encoding="utf-8", errors="replace").read()
        if re.search(r"^generator-speed:", text, re.M):
            skipped += 1
            continue
        lines = text.splitlines()
        out, placed = [], False
        for line in lines:
            out.append(line)
            if not placed and re.match(r"^(build-limit|build-floor|family):", line):
                # keep the scalars together, after the family/build lines
                pass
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
        written += 1
        counts[value] = counts.get(value, 0) + 1

    print("\nwritten %d, skipped %d (already set or no folder)" % (written, skipped))
    for v, n in sorted(counts.items(), key=lambda kv: -kv[1]):
        print("   %-12s %d" % (v, n))
    if split_names:
        print("\nsplit Solo/Doubles maps (Solo value written):")
        for n, v, raw in split_names:
            print("   %-24s -> %-12s (%s)" % (n, v, raw))


if __name__ == "__main__":
    main()
