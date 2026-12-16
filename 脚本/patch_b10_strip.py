# -*- coding: utf-8 -*-
"""b10 第一步安全清理：删除「 · 答句正文」尾巴；节日核心名/错字留待逐批对谱。"""
import json, re, io, sys

ROOT = r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook"
cfg = json.load(open(ROOT + r"\books.json", encoding="utf-8"))
b10 = [b for b in cfg["books"] if b["id"] == "b10"][0]
songs = b10["songs"]

changed = []
for s in songs:
    old = s["title"]
    # 以全角/半角中点、竖线分隔，取第一段（节日核心名）
    left = re.split(r"\s*[·•|｜]\s*", old, maxsplit=1)[0].strip()
    # 去尾部杂散标点
    left = left.rstrip(" ，。．.！!～~、＃#＊*·•")
    if left != old:
        changed.append((s["no"], old, left))
        s["title"] = left

json.dump(cfg, open(ROOT + r"\books.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)
print("清理尾巴条目数：", len(changed))
for no, old, new in changed[:15]:
    print(no, "|", old, "=>", new)
