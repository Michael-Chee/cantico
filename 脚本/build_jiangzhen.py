# -*- coding: utf-8 -*-
"""姜震圣咏曲集: three contents lists, each with its own 頁次 numbering that maps to its own section of the PDF.
  PDF p3-4  共有答唱咏   頁次 1-56   -> PDF page = 頁次 + 17  (p18 = 頁次 1)
  PDF p5-6  甲年         頁次 57-90  -> PDF page = 頁次 + 19  (p76 = 頁次 57)
  PDF p7-10 乙年         頁次 57-114 -> PDF page = 頁次 + 79  (p136 = 頁次 57)
  丙年 part (p196-262) has no contents list in the scan; entries are built from each page's own heading.
Columns: 頁次 | 曲號 | 禮儀名稱 | 聖經出處 | 答句 | 演唱者. Titles become「年份 禮儀名稱 · 答句」.
Usage: python build_jiangzhen.py -> import_toc/姜震圣咏曲集.json"""
import json
import re
import sys
from pathlib import Path

from scan_helpers import UNIT, TOP, load, norm_text, similarity

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).resolve().parent
STEM = "姜震圣咏曲集"
NUMBER, CODE, NAME, VERSE = (16, 25), (25, 33), (33, 63), (78, 131)
HEADINGS = {"頁次", "貢次", "真次", "真次．曲號", "曲號", "禮儀名稱", "瞻禮名", "瞻禮名聖經出虚", "聖經出處", "答句", "演唱者",
            "真次曲號瞻禮名聖經出", "目錄"}
SECTIONS = [  # (contents pages, 頁次 -> PDF offset, year prefix)
    ((3, 4), 17, ""),      # 共有答唱咏 頁次 1-56  -> p18-p74
    ((5, 6), 19, "甲年 "),  # 甲年 頁次 57-114 -> p76-p133
    ((7, 8), 79, "乙年 "),  # 乙年 頁次 57-114 -> p136-p193
    ((9, 10), 139, "丙年 "),  # 丙年 頁次 57-114 -> p196-p253
]


def column(boxes, low, high):
    return [b for b in boxes if low <= (b[0] + b[2]) / 2 / UNIT <= high and b[4].strip()]


def same_row(box, cy, tolerance=2.2):
    return abs((box[1] + box[3]) / 2 / UNIT - cy) <= tolerance


def parse_toc(pages, start):
    """Rows of one contents list: [(頁次, 曲號, 名稱, 答句)], with unrecognised 頁次 filled in by order.
    start = the first 頁次 of this list (1 for the common part, 57 for each year)."""
    rows = []
    for page in pages:
        boxes = json.loads((HERE / "import_toc_ocr_hi" / ("%s_%03d.json" % (STEM, page))).read_text(encoding="utf-8"))
        # 第 5-10 页的识别框坐标是 1500 基准的两倍，统一折回 1500 基准
        scale = 2.0 if max(b[2] for b in boxes) > 200 * UNIT else 1.0
        if scale != 1.0:
            boxes = [[b[0] / scale, b[1] / scale, b[2] / scale, b[3] / scale] + list(b[4:]) for b in boxes]
        names = sorted([n for n in column(boxes, *NAME) if norm_text(n[4]) not in HEADINGS
                        and re.search(r"[\u4e00-\u9fff]", norm_text(n[4]))], key=lambda b: b[1])
        merged = []
        for name in names:  # a name broken into two boxes on the same line counts once
            if merged and abs((name[1] + name[3]) / 2 - (merged[-1][1] + merged[-1][3]) / 2) < UNIT * 1.2:
                merged[-1] = merged[-1][:4] + [merged[-1][4] + name[4]] + list(merged[-1][5:])
            else:
                merged.append(name)
        numbers, codes, verses = column(boxes, *NUMBER), column(boxes, *CODE), column(boxes, *VERSE)
        page_rows = []
        for name in merged:
            text = norm_text(name[4])
            cy = (name[1] + name[3]) / 2 / UNIT
            number = next((n for n in numbers if same_row(n, cy) and re.fullmatch(r"\d{1,3}", n[4].strip())), None)
            code = next((c for c in codes if same_row(c, cy) and re.fullmatch(r"[A-H]\d{1,2}", norm_text(c[4]))), None)
            verse = next((v for v in verses if same_row(v, cy)), None)
            page_rows.append([int(number[4]) if number else None, norm_text(code[4]) if code else "", text,
                              norm_text(verse[4]) if verse else ""])
        # 单个数字的頁次 OCR 认不出：按前后认出的頁次顺序补号
        anchored = [i for i, r in enumerate(page_rows) if r[0] is not None]
        before = page_rows[anchored[0]][0] - (rows[-1][0] + 1 if rows else start) if anchored else 0
        if anchored and before == anchored[0] > 0:
            for i in range(anchored[0]):  # 页首 1-9 这类单个数字认不出：行数正好对上就按顺序补
                page_rows[i][0] = page_rows[anchored[0]][0] - anchored[0] + i
        for a, b in zip(anchored, anchored[1:]):
            gap = page_rows[b][0] - page_rows[a][0] - 1
            between = [i for i in range(a + 1, b) if page_rows[i][0] is None]
            if gap == len(between):
                for i, value in zip(between, range(page_rows[a][0] + 1, page_rows[b][0])):
                    page_rows[i][0] = value
            elif gap == 0 and between and all(len(page_rows[i][2]) <= 12 for i in between):
                for i in between:  # 两行的礼名被拆成两格：并到上一行
                    page_rows[a][2] += page_rows[i][2]
                    page_rows[i][2] = ""
            elif between:
                print("  !! 第 %d 页 頁次 %d-%d 之间有 %d 行但只差 %d" % (page, page_rows[a][0], page_rows[b][0], len(between), gap))
        for r in page_rows:
            if r[0] is None and r[2]:
                print("  !! 第 %d 页没补上頁次: %s" % (page, r[2][:14]))
        rows.extend(r for r in page_rows if r[0] is not None and r[2])
    return rows


def main():
    out = []
    for pages, offset, prefix in SECTIONS:
        rows = parse_toc(range(pages[0], pages[1] + 1), 1 if not prefix else 57)
        rows = [r for r in rows if r[0] <= 114]  # 共有目录末尾「附錄（在合訂本最後）」的 117/121/123/127 无法定位，不收
        seen = [r[0] for r in rows]
        print("%s目录: %d 条, 頁次 %d-%d, 缺号 %s" % (prefix or "共有", len(rows), seen[0], seen[-1], [n for n in range(seen[0], seen[-1] + 1) if n not in seen]))
        good = bad = 0
        for number, code, name, verse in rows:
            title = prefix + (code + " " if code else "") + name + (" · " + verse if verse else "")
            page = number + offset
            tops = [norm_text(t[4]) for t in load(STEM, page, TOP) if isinstance(t[4], str)]
            key = re.sub(r"^(甲年|乙年|丙年)?\s*[A-H]\d*\s*", "", title)[:2]
            hit = any(similarity(key, t[:2]) >= 0.5 for t in tops if len(t) >= 2)
            good += hit
            bad += not hit
            if not hit:
                print("   页顶没对上: 頁次 %d p%d %s | 页顶 %s" % (number, page, title[:16], [t[:12] for t in tops][:3]))
            out.append({"title": title.replace("|", " "), "printed": number, "page": page})
        print("   页顶抽查: 对上 %d / 没对上 %d" % (good, bad))
    out.sort(key=lambda o: o["page"])
    target = HERE / "import_toc" / (STEM + ".json")
    target.write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    pages = [o["page"] for o in out]
    print("写出", target.name, len(out), "条 | PDF 页", pages[0], "-", pages[-1], "| 倒序", sum(1 for i in range(1, len(pages)) if pages[i] < pages[i - 1]))
    print("前 3 条:", [(o["title"][:22], o["page"]) for o in out[:3]])
    print("中间:", [(o["title"][:22], o["page"]) for o in out[54:58]])
    print("后 3 条:", [(o["title"][:22], o["page"]) for o in out[-3:]])


if __name__ == "__main__":
    main()
