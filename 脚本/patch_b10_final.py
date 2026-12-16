# -*- coding: utf-8 -*-
"""b10 收尾：移除 4 条委任礼礼仪参照（复用现成圣咏、无独立谱面）与 1 条谱叶缺失的目录歌；
随后 b10 全本重排 no。依据扫描目录 webp13/14 与谱面核对结论。
"""
import json, io, shutil, sys
from pathlib import Path

ROOT = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook")
CFG = ROOT / "books.json"
BAK = ROOT / "tmp" / "books.pre-b10-final.json"

DROP = {
    "10385": ("传协会员委任礼", "礼仪参照：复用咏三九 乙153 → webp279（10213），无独立谱面"),
    "10386": ("读经员辅祭员委任礼", "礼仪参照：复用咏十八 乙85→105（10050）、咏三九 乙153→279（10213），无独立谱面"),
    "10387": ("送圣体员委任礼", "礼仪参照：复用咏一一八 甲181→201（10137）、咏一四七 甲53→73（10027），无独立谱面"),
    "10388": ("圣秩候补人授职礼", "礼仪参照：复用咏三九 乙153→279（10213），无独立谱面"),
    "10396": ("圣经目录歌", "目录标 丙218；该印刷叶在扫描提取时缺失（丙213/214/217/218 均无对应 webp），无谱可开"),
}

shutil.copy2(CFG, BAK)
print("backup ->", BAK)

cfg = json.loads(CFG.read_text(encoding="utf-8"))
b10 = [x for x in cfg["books"] if x["id"] == "b10"][0]
songs = b10["songs"]

kept, dropped = [], []
for s in songs:
    if s["no"] in DROP:
        dropped.append((s["no"], s["title"], DROP[s["no"]][1]))
    else:
        kept.append(s)

# 全本重排 no，从 10001 起
start = int(b10["noNamespace"]["start"])
for i, s in enumerate(kept):
    s["no"] = str(start + i)

b10["songs"] = kept

print("removed:")
for d in dropped:
    print("  ", d[0], d[1], "::", d[2])
print("b10 songs: %d -> %d" % (len(songs), len(kept)))

CFG.write_text(json.dumps(cfg, ensure_ascii=False, indent=1), encoding="utf-8")
print("written:", CFG)
