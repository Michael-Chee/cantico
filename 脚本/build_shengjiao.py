# -*- coding: utf-8 -*-
"""Apply manual corrections to the OCR draft and write the song index of 《圣教歌选》."""
import os, sys, json, re
BASE = os.path.dirname(os.path.abspath(__file__))
sys.stdout.reconfigure(encoding="utf-8")
OUT_DIR = r"C:\Users\Administrator\Doubao\chats\2026-12-12\new-chat\歌单数据"
os.makedirs(OUT_DIR, exist_ok=True)

draft = json.load(open(os.path.join(BASE, "hymn_pages", "toc_draft.json"), encoding="utf-8"))
PDF_OFFSET = 13  # printed page N == PDF page N + 13 (checked on pages 46 and 586)

# (pdf page, column, y): (title, page)  -- page "" marks a heading, page None keeps the existing page
FIX = {
    (6, "L", 318): ("", None),                     # 目录
    (6, "L", 538): ("常年期主日洒圣水曲", "1"),
    (6, "L", 601): ("复活期主日洒圣水曲", "2"),
    (6, "L", 664): ("天神弥撒", "3"),
    (6, "R", 478): ("天主圣子恳请降临", None),
    (6, "R", 1595): ("睡吧！别涕哭！", None),
    (6, "R", 2093): ("月皎星繁夜深静", None),
    (7, "L", 2138): ("圣瞻礼五——建定圣体大礼", None),
    (7, "L", 2265): ("我给你们一条新诫命", None),
    (7, "R", 258): ("圣瞻礼六 耶稣受难", None),
    (8, "L", 638): ("恳求造物圣神降临", None),
    (8, "L", 888): ("恳求圣神降临", None),
    (8, "R", 2066): ("你们应当称谢上主", "281"),
    (9, "L", 387): ("基督君王的侍卫", None),
    (9, "L", 706): ("爱的诫命", None),
    (9, "L", 1020): ("我要永远赞美你", None),
    (10, "L", 2002): ("全心爱玛利亚", "381"),
    (11, "L", 310): ("赞颂圣若瑟", None),
    (11, "L", 501): ("荣福的圣若瑟", None),
    (11, "R", 1291): ("天主十诫歌", None),
    (11, "R", 1682): ("祷", None),
    (11, "R", 2142): ("若", None),
    (12, "L", 246): ("因相爱别人能认出我们是基督徒", "463"),
    (12, "L", 310): ("", None),
    (12, "L", 1610): ("谁合乎主使用", "484"),
    (13, "L", 1054): ("当祢呼唤我的时候", None),
    (13, "L", 1796): ("赞颂圣三", None),
    (13, "L", 1858): ("天主的凝视", None),
    (13, "R", 930): ("主的怜悯慈爱", None),
}


def norm(t):
    t = re.sub(r"\((.+?)\)", r"（\1）", t)
    return t.strip()


songs, sections = [], []
section, group = "", ""
for pno in sorted(draft, key=int):
    d = draft[pno]
    seq = [(e["y"], "L", e) for e in d["cols"]["L"]] + [(e["y"], "R", e) for e in d["cols"]["R"]]
    for y, c, e in seq:
        title, page = norm(e["title"]), e["page"]
        if (int(pno), c, y) in FIX:
            t2, p2 = FIX[(int(pno), c, y)]
            title = t2
            if p2 is not None:
                page = p2
        if not title:
            continue
        if not page:
            if re.match(r"^[一二三四五六七八九十]+、", title):
                section, group = title, ""
                sections.append({"title": section})
            else:
                group = title
            continue
        songs.append({
            "id": len(songs) + 1,
            "title": title,
            "section": section,
            "group": group,
            "page": int(page),
            "pdfPage": int(page) + PDF_OFFSET,
        })

book = {
    "book": "圣教歌选",
    "source": "3_圣教歌选.pdf",
    "totalPdfPages": 601,
    "pdfPageOffset": PDF_OFFSET,
    "note": "page 为书内印刷页码；pdfPage 为打开 PDF 时应跳转的页序号（从 1 开始）。",
    "sections": sections,
    "songs": songs,
}
json.dump(book, open(os.path.join(OUT_DIR, "songs_shengjiao.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=2)

# quick integrity report
pages = [s["page"] for s in songs]
bad = [(a["title"], a["page"], b["title"], b["page"]) for a, b in zip(songs, songs[1:])
       if b["page"] < a["page"] and a["section"] == b["section"]]
print("sections:", [s["title"] for s in sections])
print("songs:", len(songs), "| page range:", min(pages), "-", max(pages))
print("groups:", sorted({s["group"] for s in songs}))
print("out-of-order pairs:", len(bad))
for b in bad:
    print("   ", b)
dups = {}
for s in songs:
    dups.setdefault(s["title"], []).append(s["page"])
print("duplicate titles:", {k: v for k, v in dups.items() if len(v) > 1})
