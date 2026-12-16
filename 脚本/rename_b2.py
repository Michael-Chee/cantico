# -*- coding: utf-8 -*-
"""Rename book b2 to 圣教歌选 in books.json, keeping the file's formatting."""
import json, sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
config_path = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\books.json")
config = json.loads(config_path.read_text(encoding="utf-8"))
book = next(b for b in config["books"] if b["id"] == "b2")
before = (book["title"], book["ui"]["settingsLabel"])
book["title"] = "圣教歌选"
book["ui"]["settingsLabel"] = "圣教歌选"
config_path.write_bytes(
    (json.dumps(config, ensure_ascii=False, indent=2).replace("\n", "\r\n") + "\r\n").encode("utf-8")
)
print("b2 title/label:", before, "->", (book["title"], book["ui"]["settingsLabel"]))
