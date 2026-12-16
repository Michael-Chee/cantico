# -*- coding: utf-8 -*-
import json

ROOT = r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook"
cfg = json.load(open(ROOT + r"\books.json", encoding="utf-8"))
b = [x for x in cfg["books"] if x["id"] == "b10"][0]
songs = b["songs"]

prop = json.load(open(ROOT + r"\tmp\b10_B_proposal.json", encoding="utf-8"))["rows"]

# 定位旧乙块首行（乙年主日）与旧丙块首行（丙年君王节）
i_b = next(i for i, s in enumerate(songs) if s["title"] == "乙年主日")
i_c = next(i for i, s in enumerate(songs) if s["title"].startswith("耶稣基督警世君王节"))
print("旧乙块区间", i_b, i_c - 1, "旧丙首行", i_c)

prefix = songs[:i_b]
suffix = songs[i_c:]

new_block = []
for r in prop:
    new_block.append({"no": "", "title": r["title"], "page": r["page"],
                      "pages": 1, "scan": True})

merged = prefix + new_block + suffix
# 全本重排编号
for idx, s in enumerate(merged):
    s["no"] = str(10001 + idx)
b["songs"] = merged

json.dump(cfg, open(ROOT + r"\books.json", "w", encoding="utf-8"),
          ensure_ascii=False, indent=1)
print("落地完成 b10 条数", len(merged), "乙新增", len(new_block))
