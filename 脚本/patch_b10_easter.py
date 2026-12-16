# -*- coding: utf-8 -*-
"""b10 圣周/复活期段落地：按 tmp/b10_easter_proposal.json 替换 no 10030–10053 一段，改名/改页码/补 13 首，全本连续重排 no。"""
import json

ROOT = r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook"
cfg = json.load(open(ROOT + r"\books.json", encoding="utf-8"))
b10 = [b for b in cfg["books"] if b["id"] == "b10"][0]
songs = b10["songs"]
prop = json.load(open(ROOT + r"\tmp\b10_easter_proposal.json", encoding="utf-8"))["rows"]

LO, HI = 10030, 10053
prefix, block_old, suffix = [], {}, []
for s in songs:
    n = int(s["no"])
    if n < LO:
        prefix.append(s)
    elif n <= HI:
        block_old[s["no"]] = s
    else:
        suffix.append(s)

used = set()
new_block = []
for r in prop:
    if r["src"].startswith("exist:"):
        key = r["src"].split(":", 1)[1]
        assert key in block_old, f"缺旧条目 {key}"
        s = block_old[key]
        s["title"] = r["title"]
        s["page"] = r["page"]
        used.add(key)
        new_block.append(s)
    else:
        new_block.append({"no": "", "title": r["title"], "page": r["page"], "pages": 1, "scan": True})

missing = set(block_old) - used
assert not missing, f"未被配对的旧条目：{missing}"

b10["songs"] = prefix + new_block + suffix

for i, s in enumerate(b10["songs"]):
    s["no"] = str(10001 + i)

json.dump(cfg, open(ROOT + r"\books.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)
print("prefix", len(prefix), "block", len(new_block), "suffix", len(suffix), "b10 现条数：", len(b10["songs"]))
for s in b10["songs"][29:66]:
    print(s["no"], "p%s" % s["page"], s["title"])
