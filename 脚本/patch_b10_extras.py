# -*- coding: utf-8 -*-
import json

ROOT = r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook"
p = ROOT + r"\books.json"
cfg = json.load(open(p, encoding="utf-8"))
b = [x for x in cfg["books"] if x["id"] == "b10"][0]
songs = b["songs"]

# 已对谱确认: 旧标题 -> (新标题, 新页码)
confirmed = {
    "光茶颂": ("光荣颂", 94),
    "宗徒信经": ("宗徒信经", 248),
    "墅家经": ("圣家经", 322),
    "阿肋路亚二部和弊": ("阿肋路亚（二重唱）", 322),
    "圣母经": ("圣母经", 362),
    "圣三光茶颂": ("圣三光荣颂", 362),
    "墅水歌": ("圣水歌", 420),
}
# 仅校错别字名，页码待核
rename_only = {
    "停协会员委任礼": "传协会员委任礼",
    "圣秩候运人收丝礼": "圣秩候补人授职礼",
    "坚经目丝歌": "圣经目录歌",
}
# 重复行，整行删除
delete_titles = {"慈悲串经歌"}

out = []
for s in songs:
    t = s["title"]
    if t in delete_titles:
        print("删除重复行:", t, "page", s["page"])
        continue
    if t in confirmed:
        nt, pg = confirmed[t]
        print("更新:", t, "->", nt, "p", pg)
        s["title"], s["page"] = nt, pg
    elif t in rename_only:
        print("校名:", t, "->", rename_only[t])
        s["title"] = rename_only[t]
    out.append(s)

for idx, s in enumerate(out):
    s["no"] = str(10001 + idx)
b["songs"] = out
json.dump(cfg, open(p, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print("完成 b10 条数", len(out))
