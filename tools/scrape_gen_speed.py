#!/usr/bin/env python3
"""Scrape the Generator Speed category for every Bed Wars map from hypixel.minecraft.wiki.

The wiki publishes, per map page, a `wikitable` row set that includes **Generator Speed** with
one of a few named values ("Fast Iron", "Slow Iron", ...). That per-map category is the authority
for how fast a map's team forge runs, and it cannot be derived from the world: two arenas of the
same size can be authored at different speeds, and the category is a designer's choice.

Values that are not one of the known categories are reported and skipped rather than guessed at,
because inventing a speed for a map is worse than leaving it on the server default.

Usage: tools/scrape_gen_speed.py [--out gen_speed.json] [map ...]
"""
import html
import json
import os
import re
import subprocess
import sys
import time

BASE = "https://hypixel.minecraft.wiki"
INDEX = BASE + "/w/Bed_Wars:Maps"
CACHE = "/tmp/bw_pages"


def get(url, tries=3):
    """Fetch through curl: urllib is refused with 403 whatever User-Agent it sends."""
    for n in range(tries):
        try:
            r = subprocess.run(["curl", "-sS", "--max-time", "60", "-A", "curl/8.0", url],
                               capture_output=True, text=True, timeout=90)
            if r.returncode == 0 and r.stdout:
                return r.stdout
        except Exception:
            pass
        time.sleep(1 + n)
    return ""


def map_names():
    """Map names to scrape.

    The Maps index does NOT link the individual map pages - they live at the colon form
    /w/Bed_Wars:<Name>, which nothing on the index points at. Scraping the index for links
    therefore finds zero maps (measured: 20 links, all network-level pages). The names come from
    the archive manifest instead, which is also the right scope: only maps this server actually
    has are worth a page fetch.
    """
    names = []
    mf = os.environ.get("BW_MANIFEST")
    if mf and os.path.isfile(mf):
        for r in json.load(open(mf)):
            if r.get("family", "").lower() != "bedwars":
                continue
            pool = (r.get("pool") or "").lower()
            if "lobby" in pool:
                continue
            n = r["name"]
            if n not in names:
                names.append(n)
    return names


def gen_speed(page):
    """The Generator Speed value from a map page, or None."""
    t = re.search(r'<table class="wikitable">.*?</table>', page, re.S)
    if not t:
        return None
    rows = re.findall(r"<tr[^>]*>(.*?)</tr>", t.group(0), re.S)
    grid = []
    for r in rows:
        cells = [html.unescape(re.sub(r"<[^>]+>", "", c)).strip()
                 for c in re.findall(r"<t[hd][^>]*>(.*?)</t[hd]>", r, re.S)]
        grid.append([c for c in cells if c])
    # header row carries the labels, the next row the values, positionally
    for i, row in enumerate(grid):
        for j, cell in enumerate(row):
            if "generator speed" in cell.lower():
                if i + 1 < len(grid) and j < len(grid[i + 1]):
                    return grid[i + 1][j].strip()
    return None


def main():
    argv = sys.argv[1:]
    out = "gen_speed.json"
    if "--out" in argv:
        i = argv.index("--out"); out = argv[i + 1]; del argv[i:i + 2]
    names = argv or map_names()
    if not names:
        sys.exit("could not read the map index")
    os.makedirs(CACHE, exist_ok=True)
    print("%d map page(s) to read" % len(names))

    found = {}
    unknown = []
    missing = []
    for n in names:
        slug = n.replace(" ", "_")
        cache = os.path.join(CACHE, slug + ".html")
        if os.path.isfile(cache):
            page = open(cache, encoding="utf-8", errors="replace").read()
        else:
            page = get("%s/w/Bed_Wars:%s" % (BASE, slug))
            if page:
                open(cache, "w", encoding="utf-8").write(page)
            time.sleep(0.4)
        if not page:
            missing.append(n); continue
        speed = gen_speed(page)
        if not speed:
            missing.append(n)
        elif re.search(r"(fast|slow|medium|normal)\s*iron", speed, re.I):
            found[n] = speed
        else:
            unknown.append((n, speed))

    print("\nby category:")
    tally = {}
    for v in found.values():
        tally[v] = tally.get(v, 0) + 1
    for v, k in sorted(tally.items(), key=lambda kv: -kv[1]):
        print("   %-14s %d" % (v, k))
    if unknown:
        print("\nunrecognised values (%d):" % len(unknown))
        for n, v in unknown[:10]:
            print("   %-24s %r" % (n, v))
    if missing:
        print("\nno generator speed (%d): %s" % (len(missing), ", ".join(missing[:12])))

    json.dump(found, open(out, "w"), indent=1, sort_keys=True)
    print("\nwrote %s (%d maps)" % (out, len(found)))


if __name__ == "__main__":
    main()
