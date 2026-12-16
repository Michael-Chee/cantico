# -*- coding: utf-8 -*-
"""b10 甲年主日段落地：替换 no 10067–10122 为 b10_A_proposal.json，全本重排 no。"""
import json

ROOT = r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook"
cfg = json.load(open(ROOT + r"\books.json", encoding="utf-8"))
b10 = [b for b in cfg["books"] if b["id"] == "b10"][0]
songs = b10["songs"]
prop = json.load(open(ROOT + r"\tmp\b10_A_proposal.json", encoding="utf-8"))["rows"]

LO, HI = 10067, 10122
prefix, suffix = [], []
for s in songs:
    n = int(s["no"])
    if n < LO:
        prefix.append(s)
    elif n <= HI:
        pass
    else:
        suffix.append(s)

new_block = [{"no": "", "title": r["title"], "page": r["page"], "pages": 1, "scan": True} for r in prop]
b10["songs"] = prefix + new_block + suffix

for i, s in enumerate(b10["songs"]):
    s["no"] = str(10001 + i)

json.dump(cfg, open(ROOT + r"\books.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)
print("prefix", len(prefix), "甲块", len(new_block), "suffix", len(suffix), "b10 现条数", len(b10["songs"]))
