#!/usr/bin/env python3
"""Write the archive's pool into each map's `tags:` so a duels mode only picks its own maps.

The queue asks MapService for every map of a family with the right team count, which for DUELS
means all 142 of them: a Sumo duel could therefore be handed a Bridge map, a 33-block bridge
with players spawning over the void. The pool the map came from is the thing that distinguishes
them, and the importer threw it away because the archive's pool is in the MEGA folder path, not
in the world.

Pool -> tag, matching the mode ids the duels module already uses:

  Sumo Duels Maps        -> sumo
  The Bridge Maps        -> bridge
  Spleef Duels Maps      -> spleef
  Bow Spleef Duels Maps  -> bowspleef
  Bedwars Duels Maps     -> bedwars
  Bed Rush Duels Maps    -> bedrush
  Skywars Duels Maps     -> skywars
  Quakecraft Duels Maps  -> quake
  Parkour Duels Maps     -> parkour
  UHC 4v4 / Deathmatch   -> uhc
  Standard Duels Maps    -> classic
  Duel Arena Maps        -> classic
  Lobby                  -> lobby   (never queues)

An existing `tags:` line is merged rather than replaced, so a hand-added tag survives.
"""
import json
import os
import re
import sys

MANIFEST = sys.argv[1] if len(sys.argv) > 1 else "/home/ubuntu/.hermes/cache/scratch/manifest.json"
MAPS = sys.argv[2] if len(sys.argv) > 2 else "run/plugins/Lattice/maps"

# longest first: 'Bow Spleef Duels Maps' must win over 'Spleef Duels Maps'
POOL_TAGS = [
    ("bow spleef duels maps", "bowspleef"),
    ("bed rush duels maps", "bedrush"),
    ("bedwars duels maps", "bedwars"),
    ("skywars duels maps", "skywars"),
    ("quakecraft duels maps", "quake"),
    ("parkour duels maps", "parkour"),
    ("sumo duels maps", "sumo"),
    ("spleef duels maps", "spleef"),
    ("the bridge maps", "bridge"),
    ("uhc 4v4 duels maps", "uhc"),
    ("uhc deathmatch maps", "uhc"),
    ("duel arena maps", "classic"),
    ("standard duels maps", "classic"),
    ("lobby", "lobby"),
]


def sid(name):
    return re.sub(r"[^a-z0-9]+", "_", name.lower())


def tag_for(pool):
    p = pool.lower()
    for needle, tag in POOL_TAGS:
        if needle in p:
            return tag
    return None


def main():
    rows = json.load(open(MANIFEST))
    duels = [r for r in rows if r["family"].upper() == "DUELS"]
    by_id = {sid(r["name"]): tag_for(r["pool"]) for r in duels}

    written = merged = no_tag = missing = 0
    untagged = []
    for mid in sorted(os.listdir(os.path.join(MAPS, "duels"))):
        yml = os.path.join(MAPS, "duels", mid, "map.yml")
        if not os.path.isfile(yml):
            continue
        # the repo names these folders after the DISPLAY name ('Agni Temple'), the server after the
        # id ('agni_temple'), so resolve the manifest key from the file's own name: line
        text = open(yml, encoding="utf-8", errors="replace").read()
        m = re.search(r'^name:\s*"?([^"\n]+)"?', text, re.M)
        key = sid(m.group(1).strip()) if m else mid
        tag = by_id.get(key) or by_id.get(mid)
        if not tag:
            # the id may be pool-suffixed (courtyard_standard_duels_maps); fall back to a prefix match
            for k, v in by_id.items():
                if v and mid.startswith(k):
                    tag = v
                    break
        if not tag:
            no_tag += 1
            untagged.append(mid)
            continue
        lines = open(yml, encoding="utf-8", errors="replace").read().splitlines()
        out, found = [], False
        for line in lines:
            m = re.match(r"^tags:\s*(.*)$", line)
            if m:
                found = True
                existing = [t.strip().strip("[]\"' ") for t in m.group(1).split(",")]
                existing = [t for t in existing if t]
                if tag not in existing:
                    existing.append(tag)
                out.append("tags: [" + ", ".join(existing) + "]")
            else:
                out.append(line)
        if not found:
            # put it right after the family line, which every map.yml has
            for i, line in enumerate(out):
                if line.startswith("family:"):
                    out.insert(i + 1, "tags: [" + tag + "]")
                    break
            else:
                out.append("tags: [" + tag + "]")
            written += 1
        else:
            merged += 1
        open(yml, "w", encoding="utf-8").write("\n".join(out) + "\n")

    print("duels map.yml tagged: %d added, %d updated" % (written, merged))
    if untagged:
        print("no pool tag (%d):" % len(untagged))
        for u in untagged[:20]:
            print("   ", u)
    # print the distribution, which is the assertion that the pools came out right
    import collections
    dist = collections.Counter()
    for mid in os.listdir(os.path.join(MAPS, "duels")):
        yml = os.path.join(MAPS, "duels", mid, "map.yml")
        if os.path.isfile(yml):
            for line in open(yml, encoding="utf-8", errors="replace"):
                m = re.match(r"^tags:\s*\[(.*)\]", line.strip())
                if m:
                    dist[m.group(1)] += 1
                    break
    print("\nresulting tags:")
    for k, n in dist.most_common():
        print("   %-24s %d" % (k, n))


if __name__ == "__main__":
    main()
