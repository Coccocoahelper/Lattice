#!/usr/bin/env python3
"""Tag every lobby world `lobby`, and derive which game mode it belongs to.

A lobby is not an arena: it is the hub a queue's players wait in and are returned to. The
archive keeps them in a `Lobby/` pool per family, but once imported the pool is gone and the
only remaining signal is the map's name ('Bedwars Lobby 2023', 'Halloween Skywars Lobby 2024',
'Duels Lobby 2018'). Without the tag a lobby is a legal two-team/eight-team map and can be
handed to a queue as an arena.

This writes three things:

  tags: [lobby]      always, so isLobby() excludes it from templatesFor()
  tags: [... show]   which mode's hub it is (bedwars / skywars / duels), used by the lobby
                     selector so a player only sees hubs for the mode they picked
  lobby-for: <id>    the mode family in a scalar, for anything that does not want to parse tags

The archive's own `Lobby` pool is the authority where it exists; the name is the fallback for
worlds whose pool line was lost.
"""
import json
import os
import re
import sys

MANIFEST = sys.argv[1] if len(sys.argv) > 1 else "/home/ubuntu/.hermes/cache/scratch/manifest.json"
MAPS = sys.argv[2] if len(sys.argv) > 2 else "run/plugins/Lattice/maps"


def sid(name):
    return re.sub(r"[^a-z0-9]+", "_", name.lower())


def main():
    # id -> (is_lobby, family) from the archive pools
    rows = json.load(open(MANIFEST))
    pool_info = {}
    for r in rows:
        pool = (r["pool"] or "").lower()
        fam = r["family"].lower()
        pool_info[sid(r["name"])] = ("lobby" in pool or "lobby" in r["name"].lower(), fam)

    changed = 0
    found = []
    for fam in ("bedwars", "skywars", "duels"):
        fdir = os.path.join(MAPS, fam)
        if not os.path.isdir(fdir):
            continue
        for mid in sorted(os.listdir(fdir)):
            yml = os.path.join(fdir, mid, "map.yml")
            if not os.path.isfile(yml):
                continue
            text = open(yml, encoding="utf-8", errors="replace").read()
            mn = re.search(r'^name:\s*"?([^"\n]+)"?', text, re.M)
            name = mn.group(1).strip() if mn else mid
            info = pool_info.get(sid(name)) or pool_info.get(sid(mid))
            by_pool = info[0] if info else False
            by_name = "lobby" in name.lower()
            if not (by_pool or by_name):
                continue

            tags = ["lobby"]
            # the mode whose hub this is; 'duels lobby' style names say so directly
            lobby_fam = fam
            if "bedwars" in name.lower():
                lobby_fam = "bedwars"
            elif "skywars" in name.lower():
                lobby_fam = "skywars"
            elif "duels" in name.lower():
                lobby_fam = "duels"
            tags.append(lobby_fam + "_lobby")

            lines = text.splitlines()
            out, replaced = [], False
            for line in lines:
                if re.match(r"^tags:", line):
                    out.append("tags: [" + ", ".join(tags) + "]")
                    replaced = True
                elif re.match(r"^lobby-for:", line):
                    continue
                else:
                    out.append(line)
            if not replaced:
                for i, line in enumerate(out):
                    if line.startswith("family:"):
                        out.insert(i + 1, "tags: [" + ", ".join(tags) + "]")
                        break
                else:
                    out.append("tags: [" + ", ".join(tags) + "]")
            # the scalar, after the family line
            for i, line in enumerate(out):
                if line.startswith("family:"):
                    out.insert(i + 1, "lobby-for: " + lobby_fam)
                    break
            open(yml, "w", encoding="utf-8").write("\n".join(out) + "\n")
            changed += 1
            found.append((fam, name, lobby_fam))

    print("tagged %d lobby world(s)" % changed)
    import collections
    dist = collections.Counter(f[0] for f in found)
    for k, n in sorted(dist.items()):
        print("   %-8s %d" % (k, n))
    if changed:
        print("\nsample:")
        for f in found[:8]:
            print("   ", f)


if __name__ == "__main__":
    main()
