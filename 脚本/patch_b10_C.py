# -*- coding: utf-8 -*-
import json

ROOT = r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook"
cfg = json.load(open(ROOT + r"\books.json", encoding="utf-8"))
b = [x for x in cfg["books"] if x["id"] == "b10"][0]
songs = b["songs"]

prop = json.load(open(ROOT + r"\tmp\b10_C_proposal.json", encoding="utf-8"))["rows"]

# 旧丙块首行（警世君王节），附加段首行（停协会员委任礼）
i_c = next(i for i, s in enumerate(songs) if s["title"].startswith("耶稣基督警世君王节"))
i_x = next(i for i, s in enumerate(songs) if s["title"] == "停协会员委任礼")
print("旧丙块区间", i_c, i_x - 1, "附加段首行", i_x)

prefix = songs[:i_c]
suffix = songs[i_x:]

new_block = [{"no": "", "title": r["title"], "page": r["page"],
              "pages": 1, "scan": True} for r in prop]

merged = prefix + new_block + suffix
for idx, s in enumerate(merged):
    s["no"] = str(10001 + idx)
b["songs"] = merged

json.dump(cfg, open(ROOT + r"\books.json", "w", encoding="utf-8"),
          ensure_ascii=False, indent=1)
print("落地完成 b10 条数", len(merged), "丙新增", len(new_block))
