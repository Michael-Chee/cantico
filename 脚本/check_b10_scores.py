# -*- coding: utf-8 -*-
import json, os
ROOT = r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook"
cfg = json.load(open(ROOT + r"\books.json", encoding="utf-8"))
b = [x for x in cfg["books"] if x["id"] == "b10"][0]
d = ROOT + r"\android\app\src\main\assets\scores\b10"
miss = [(s["no"], s["page"], s["title"]) for s in b["songs"]
        if not os.path.exists(os.path.join(d, "b10_%04d.webp" % s["page"]))]
print("b10 条数", len(b["songs"]), "缺谱", miss if miss else "无")
