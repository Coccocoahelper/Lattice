#!/usr/bin/env python3
"""Scrape Minimum/Maximum Build Limit for every Bed Wars map from hypixel.minecraft.wiki.

Each map page carries a `wikitable` whose labels include **Minimum Build Limit** and **Maximum
Build Limit**. That per-map pair is the authority; the importer's own guess (`maxY + 30`) is a
heuristic and is not the published figure.

Page discovery is the part that goes wrong. The pages are at the colon form
`/w/Bed_Wars:<Name>`, the Maps index does not link them, and the slug is not always the display
name: `Santa's Rush` keeps its apostrophe, while `Trick or Yeet` is `Trick_or_Yeet`. So this tries
a few slug shapes per map and records which one worked, and a 404 is reported as "no page" rather
than being mistaken for "the page has no limits".

Values are numbers or absent. A `?` is dropped rather than coerced - a `?` written into a build
limit is a ceiling of zero, which is how the earlier scrape lost 23 maps.

Usage: BW_MANIFEST=<manifest.json> tools/scrape_build_limits.py [--out limits.json]
"""
import html
import json
import os
import re
import subprocess
import sys
import time

BASE = "https://hypixel.minecraft.wiki"
CACHE = "/tmp/bw_pages_limits"


def get(url, tries=2):
    for n in range(tries):
        try:
            r = subprocess.run(["curl", "-sS", "--max-time", "45", "-w", "\n%{http_code}",
                                "-A", "curl/8.0", url], capture_output=True, text=True, timeout=70)
            if r.returncode != 0:
                continue
            body, _, code = r.stdout.rpartition("\n")
            if code.strip() == "200":
                return body
            if code.strip() == "404":
                return None
        except Exception:
            pass
        time.sleep(0.5 + n)
    return None


def slugs(name):
    """Candidate page slugs for a map, most likely first."""
    out = []
    for s in (
        name,
        name.replace(" ", "_"),
        name.replace(" ", "_").replace("'", ""),
        name.replace(" ", "_").replace("'", "%27"),
        name.replace(" ", "_").replace(" Or ", "_or_"),
    ):
        if s not in out:
            out.append(s)
    return out


def limits_from(page):
    """(min, max) as ints, each None when absent or not a number."""
    t = re.search(r'<table class="wikitable">.*?</table>', page, re.S)
    if not t:
        return None, None
    rows = re.findall(r"<tr[^>]*>(.*?)</tr>", t.group(0), re.S)
    grid = []
    for r in rows:
        cells = [html.unescape(re.sub(r"<[^>]+>", "", c)).strip()
                 for c in re.findall(r"<t[hd][^>]*>(.*?)</t[hd]>", r, re.S)]
        grid.append([c for c in cells if c])
    lo = hi = None
    for i, row in enumerate(grid):
        for j, cell in enumerate(row):
            low = cell.lower()
            if "build limit" not in low:
                continue
            val = grid[i + 1][j] if i + 1 < len(grid) and j < len(grid[i + 1]) else None
            num = None
            if val and re.fullmatch(r"-?\d+", val.strip()):
                num = int(val.strip())
            if low.startswith("minimum"):
                lo = num
            elif low.startswith("maximum"):
                hi = num
    return lo, hi


def main():
    argv = sys.argv[1:]
    out = "limits.json"
    if "--out" in argv:
        i = argv.index("--out"); out = argv[i + 1]; del argv[i:i + 2]
    names = argv
    if not names:
        mf = os.environ.get("BW_MANIFEST")
        if not mf or not os.path.isfile(mf):
            sys.exit("pass map names, or set BW_MANIFEST to the archive manifest")
        names = []
        for r in json.load(open(mf)):
            if r.get("family", "").lower() != "bedwars":
                continue
            if "lobby" in (r.get("pool") or "").lower():
                continue
            if r["name"] not in names:
                names.append(r["name"])

    os.makedirs(CACHE, exist_ok=True)
    print("%d map(s) to look up" % len(names))

    found = {}
    no_page = []
    no_limits = []
    for idx, name in enumerate(names, 1):
        cache = os.path.join(CACHE, re.sub(r"[^A-Za-z0-9._-]+", "_", name) + ".json")
        if os.path.isfile(cache):
            rec = json.load(open(cache))
        else:
            rec = None
            for slug in slugs(name):
                page = get("%s/w/Bed_Wars:%s" % (BASE, slug))
                if page is None:
                    continue
                lo, hi = limits_from(page)
                rec = {"name": name, "slug": slug, "min": lo, "max": hi,
                       "has_table": bool(re.search(r'<table class="wikitable">', page))}
                break
            if rec is None:
                rec = {"name": name, "slug": None, "min": None, "max": None, "has_table": False}
            json.dump(rec, open(cache, "w"))
            time.sleep(0.3)
        if rec["slug"] is None:
            no_page.append(name)
        elif rec["min"] is None and rec["max"] is None:
            no_limits.append((name, rec["has_table"]))
        else:
            found[name] = rec
        if idx % 25 == 0:
            print("  %d/%d" % (idx, len(names)), flush=True)

    both = sum(1 for r in found.values() if r["min"] is not None and r["max"] is not None)
    only_min = sum(1 for r in found.values() if r["min"] is not None and r["max"] is None)
    only_max = sum(1 for r in found.values() if r["min"] is None and r["max"] is not None)
    renamed = [(r["name"], str(r["slug"])) for r in found.values()
               if isinstance(r.get("slug"), str) and r["slug"].replace("_", " ") != r["name"]]

    print("\nwith a value: %d (both %d, min only %d, max only %d)"
          % (len(found), both, only_min, only_max))
    print("no page at all: %d" % len(no_page))
    print("page but no limits: %d" % len(no_limits))
    if renamed:
        print("\nfound under a different slug (%d):" % len(renamed))
        for n, s in renamed[:12]:
            print("   %-32s -> %s" % (n, s))
    if no_limits:
        print("\npage exists, no numbers (%d):" % len(no_limits))
        for n, has in no_limits[:10]:
            print("   %-32s table=%s" % (n, has))

    json.dump(found, open(out, "w"), indent=1, sort_keys=True)
    print("\nwrote %s" % out)


if __name__ == "__main__":
    main()
