# -*- coding: utf-8 -*-
"""Print the structure of books.json without dumping every song."""
import json, sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
cfg = json.loads(Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\books.json").read_text(encoding="utf-8"))
print("top-level keys:", list(cfg.keys()))
print("reservedNoSegments:", cfg.get("reservedNoSegments"))
print("defaults:", json.dumps(cfg.get("defaults"), ensure_ascii=False))
for book in cfg["books"]:
    meta = {k: v for k, v in book.items() if k != "songs"}
    print("-----", json.dumps(meta, ensure_ascii=False))
    songs = book["songs"]
    print("   songs:", len(songs), "| keys of first:", list(songs[0].keys()), "| with explicit no:", sum("no" in s for s in songs))
    for s in songs[:3] + songs[-3:]:
        print("   ", json.dumps(s, ensure_ascii=False))
