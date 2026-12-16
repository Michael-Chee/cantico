# -*- coding: utf-8 -*-
"""b10 固定节日段落地：按 tmp/b10_front_proposal.json 改名/改页码，插入两条缺录，全本连续重排 no。"""
import json, copy

ROOT = r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook"
cfg = json.load(open(ROOT + r"\books.json", encoding="utf-8"))
b10 = [b for b in cfg["books"] if b["id"] == "b10"][0]
songs = b10["songs"]
prop = json.load(open(ROOT + r"\tmp\b10_front_proposal.json", encoding="utf-8"))["rows"]

by_no = {s["no"]: s for s in songs}
used = set()

def make_title(r):
    inner = r["festival"] + (f" · {r['bracket']}" if r["bracket"] else "")
    return f"咏{r['psalm_cn']}（{inner}）"

new_front = []
for r in prop:
    title = make_title(r)
    if r["no"] == "NEW":
        obj = {"no": "", "title": title, "page": r["page"], "pages": 1, "scan": True}
        new_front.append(obj)
    else:
        s = by_no[r["no"]]
        s["title"] = title
        s["page"] = r["page"]
        used.add(r["no"])
        new_front.append(s)

tail = [s for s in songs if s["no"] not in used]
b10["songs"] = new_front + tail

# 连续重排编号 noNamespace start 10001 step 1
for i, s in enumerate(b10["songs"]):
    s["no"] = str(10001 + i)

json.dump(cfg, open(ROOT + r"\books.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)
print("b10 现条数：", len(b10["songs"]))
for s in b10["songs"][:30]:
    print(s["no"], "p%s" % s["page"], s["title"])
