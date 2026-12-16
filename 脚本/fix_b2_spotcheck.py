# -*- coding: utf-8 -*-
"""Apply three hymnal fixes found in the spot check: two titles and one page count."""
import json, sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
ROOT = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook")
config = json.loads((ROOT / "books.json").read_text(encoding="utf-8"))
corrections_path = ROOT / "docs/b2-directory-corrections.json"
corrections = json.loads(corrections_path.read_text(encoding="utf-8"))
book = next(b for b in config["books"] if b["id"] == "b2")
by_no = {s["no"]: s for s in book["songs"]}
changes = {c["no"]: c for c in corrections["changes"]}

FIXES = [
    ("2462", "title", "圣瞻礼五—建立圣体大礼", "圣瞻礼五—建定圣体大礼"),
    ("2392", "title", "当呼唤我的时候", "当祢呼唤我的时候"),
]
for no, field, before, after in FIXES:
    song = by_no[no]
    if song[field] != before:
        raise SystemExit("unexpected value for %s: %r" % (no, song[field]))
    song[field] = after
    if no not in changes:
        restored = dict(song)
        restored[field] = before
        changes[no] = {"no": no, "before": restored, "after": dict(restored)}
    changes[no]["after"][field] = after
    print("%s %s: %s -> %s" % (no, field, before, after))

song = next(s for s in book["songs"] if s["title"] == "感谢弥撒")
no = song["no"]
if (song["page"], song["pages"]) != (126, 12):
    raise SystemExit("unexpected 感谢弥撒: %r" % song)
song["pages"] = 13
if no not in changes:
    changes[no] = {"no": no, "before": dict(song), "after": dict(song)}
changes[no]["before"]["pages"] = 12
changes[no]["after"]["pages"] = 13
corrections["changes"] = list(changes.values())
print("%s 感谢弥撒 pages: 12 -> 13 (page 138 was not covered by any song)" % no)

for path, data in ((ROOT / "books.json", config), (corrections_path, corrections)):
    text = json.dumps(data, ensure_ascii=False, indent=2)
    if path.name == "books.json":
        text = text.replace("\n", "\r\n") + "\r\n"
    else:
        text = text.replace("\r\n", "\n")
        if not path.read_bytes().endswith(b"\n"):
            text = text.rstrip("\n")
        else:
            text += "\n"
    path.write_bytes(text.encode("utf-8"))
print("updated books.json and docs/b2-directory-corrections.json")
