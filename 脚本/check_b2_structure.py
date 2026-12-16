# -*- coding: utf-8 -*-
"""Structure check of the b2 directory: songs sharing a page, gaps, ordering."""
import json, sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
config = json.loads(Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\books.json").read_text(encoding="utf-8"))
book = next(b for b in config["books"] if b["id"] == "b2")
songs = sorted(book["songs"], key=lambda s: (s["page"], s["no"]))
print("songs:", len(songs), "pages:", book["pages"])

starts = {}
for s in songs:
    starts.setdefault(s["page"], []).append(s)
shared = {p: v for p, v in starts.items() if len(v) > 1}
print("pages where 2+ songs start:", len(shared), "shared by", sum(len(v) for v in shared.values()), "songs")
for p, v in sorted(shared.items())[:40]:
    print("  p%d (printed %d): %s" % (p, p - 13, " + ".join("%s《%s》%s页" % (s["no"], s["title"], s.get("pages", 1)) for s in v)))

covered = set()
for s in songs:
    covered.update(range(s["page"], s["page"] + s.get("pages", 1)))
gaps = [p for p in range(1, book["pages"] + 1) if p not in covered]
print("pages not covered by any song (%d):" % len(gaps), gaps)

overlap = []
for a, b in zip(songs, songs[1:]):
    if a["page"] + a.get("pages", 1) > b["page"]:
        overlap.append((a["no"], a["title"], a["page"], a.get("pages", 1), b["no"], b["title"], b["page"]))
print("songs whose page range runs into the next song:", len(overlap))
for o in overlap[:40]:
    print("  %s《%s》p%d(%d页) -> %s《%s》p%d" % o)

print("multi-page songs:", sum(1 for s in songs if s.get("pages", 1) > 1))
print("scan flag true:", sum(1 for s in songs if s.get("scan")), "false:", sum(1 for s in songs if not s.get("scan")))
