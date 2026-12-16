# -*- coding: utf-8 -*-
"""由 b10_A_observations.json 生成甲年块落地草案 rows。标题页 + 尾随叶（阿肋路亚/福音前欢呼词）。"""
import json, re

ROOT = r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook"
obs = json.load(open(ROOT + r"\tmp\b10_A_observations.json", encoding="utf-8"))
V = obs["verified_titles"]

# 节日括号内二次括号改写为中点
def bracket_fest(f: str) -> str:
    f = f.replace("（", "·").replace("）", "")
    f = re.sub(r"·+", "·", f).strip("·")
    return f

rows = []
for k in sorted(V, key=lambda x: int(x)):
    w = int(k)
    info = V[k]
    fest = bracket_fest(info["festival"])
    center = info["center"]
    rows.append({"page": w, "title": f"{center}（{fest}）"})
    # 尾随叶
    tw = w + 1
    genre = "福音前欢呼词" if "四旬期" in fest else "阿肋路亚"
    rows.append({"page": tw, "title": f"{genre}（{fest}）"})

json.dump({"rows": rows}, open(ROOT + r"\tmp\b10_A_proposal.json", "w", encoding="utf-8"),
          ensure_ascii=False, indent=1)
print("甲年条目数：", len(rows))
for r in rows:
    print(r["page"], r["title"])
