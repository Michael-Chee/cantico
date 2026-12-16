# -*- coding: utf-8 -*-
"""解析会话工作区 OCR 缓存，生成 b10 甲/乙/丙段草稿表（仅定位，最终以谱面像素为准）。"""
import json, re, os

WS = r"C:\Users\Administrator\AppData\Local\Doubao\User Data\Default\.doubao\agent_mode\workspace\.sessions\38458826482916866\agents\m_0cwG8gwfkgc"
ROOT = r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook"

t = json.load(open(WS + r"\b10_score_titles.json", encoding="utf-8"))
m = json.load(open(WS + r"\b10_score_map.json", encoding="utf-8"))

MUSICAL = re.compile(r"^[A-G][#b]?\s*[0-9]/4|^J=|^F[0-9]/|^D[0-9]/|^C[0-9]/|^B[0-9]/|^Em|^Am|^Dm|^Gm|^Bm|^Fm|^Bb|^Eb|^A7|^C7|^G7|^E7|^Fim|^F#m|^D#")
ALLELUIA = re.compile(r"阿肋路亞|阿肋路亚|福音前歡呼|歡呼詞|欢呼词|繼抒詠|继抒咏|光荣頌|光荣颂")

rows = []
for k in sorted(t, key=lambda x: int(x)):
    n = int(k)
    if n < 131 or n > 456:
        continue
    lines = [x.strip() for x in t[k] if x and x.strip()]
    festival = lines[0] if lines else ""
    center = lines[1] if len(lines) > 1 else ""
    code = m.get(k, "")
    if isinstance(code, list):
        code = code[0] if code else ""
    kind = "?"
    if ALLELUIA.search(festival + " " + center):
        kind = "allelulia"
    elif MUSICAL.match(center):
        center = ""  # OCR 未抓到中央咏号
        kind = "title?"
    else:
        kind = "title"
    rows.append({"webp": n, "code": code, "festival": festival, "center": center, "kind": kind})

json.dump(rows, open(ROOT + r"\tmp\b10_draft_scores.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)

# 统计每年、咏号缺失页
for yr, lo, hi in [("甲",131,236),("乙",237,348),("丙",349,456)]:
    sub = [r for r in rows if lo <= r["webp"] <= hi]
    miss = [r["webp"] for r in sub if not r["center"]]
    print(yr, "webp 数", len(sub), "咏号缺失", miss)
