# -*- coding: utf-8 -*-
"""答唱咏（朱健仁）: contents pages 9-14 in four columns (主日名 | 曲號 | 答句 | 頁次).
Printed page n is PDF page n + 20 (PDF 21 = page 1). Titles become「主日名 · 答句」.
Usage: python build_dachang.py -> import_toc/答唱咏--朱健仁.json"""
import json
import re
import sys
from pathlib import Path

from scan_helpers import UNIT, TOP, load, norm_text

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).resolve().parent
STEM = "答唱咏--朱健仁"
OFFSET = 20
NAME, VERSE, PAGE = (12, 54), (58, 124), (124, 142)
HEADINGS = {"主日名", "主日名稱", "曲號", "答句", "頁次", "頁數", "目錄", "目录"}


def column_boxes(boxes, low, high):
    return [b for b in boxes if low <= (b[0] + b[2]) / 2 / UNIT <= high and b[4].strip()]


def hi_boxes(page):
    path = HERE / "import_toc_ocr_hi" / ("%s_%03d.json" % (STEM, page))
    return json.loads(path.read_text(encoding="utf-8")) if path.is_file() else load(STEM, page)


MANUAL_FIRST_PAGES = [1, 3, 5, 7, 9]  # 目录第 9 页开头几行的页码（个位数 OCR 认不出），按页面图读出


def main():
    rows = []
    for page in range(9, 15):
        boxes = hi_boxes(page)
        names, verses, pages = column_boxes(boxes, *NAME), column_boxes(boxes, *VERSE), column_boxes(boxes, *PAGE)
        names = sorted([n for n in names if not norm_text(n[4]).startswith("主日名") and norm_text(n[4]) not in HEADINGS
                        and re.search(r"[\u4e00-\u9fff]", norm_text(n[4]))], key=lambda b: b[1])
        pages = sorted(pages, key=lambda b: b[1])
        # 行距只有 3.4 个单位，按「最近的页码」配对容易串行：页码个数和行数一样时直接按顺序一一对应
        by_order = len(pages) == len(names)
        for index, name in enumerate(names):
            text = norm_text(name[4])
            cy = (name[1] + name[3]) / 2 / UNIT
            verse = min(verses, key=lambda v: abs((v[1] + v[3]) / 2 / UNIT - cy), default=None)
            if verse is not None and (abs((verse[1] + verse[3]) / 2 / UNIT - cy) > 3.5 or re.fullmatch(r"[\d\s]+", verse[4].strip())):
                verse = None
            number = pages[index] if by_order else min(pages, key=lambda p: abs((p[1] + p[3]) / 2 / UNIT - cy), default=None)
            if number is not None and not by_order and abs((number[1] + number[3]) / 2 / UNIT - cy) > 3.5:
                number = None
            digits = re.sub(r"\D", "", number[4]) if number is not None else ""
            value = int(digits) if digits and int(digits) <= 230 else None
            if page == 9 and index < len(MANUAL_FIRST_PAGES):
                value = MANUAL_FIRST_PAGES[index]
            # 第 14 页上半是「同一答句在甲乙丙三年的页码」对照表，不收；只收没答句、带页码的曲目行
            if page == 14 and verse is not None:
                continue
            rows.append([text, norm_text(verse[4]) if verse is not None else "", value, page])
    print("目录行", len(rows), "| 无页码", sum(1 for r in rows if r[2] is None), "| 无答句", sum(1 for r in rows if not r[1]))
    # 页码比上一行小（认错了，如 69 认成 691）：置空后沿用上一行
    for index in range(1, len(rows)):
        prev = next((r[2] for r in reversed(rows[:index]) if r[2] is not None), None)
        if rows[index][2] is not None and prev is not None and rows[index][2] < prev:
            rows[index][2] = None
    # 第 14 页末尾「經文選讀及聖歌」的页码写成「甲 74」，识别不出来，按放大图人工读出（与识别出的歌名顺序一致）
    MANUAL_14 = [74, 106, 122, 196, 196, 124, 124, 182, 218]
    pending = [r for r in rows if r[2] is None and r[3] == 14]
    for row, value in zip(pending, MANUAL_14):
        row[2] = value
    for row in pending[len(MANUAL_14):]:
        row[2] = -1  # 其余是分节标题
    for index, row in enumerate(rows):
        if row[2] is not None:
            continue
        nxt = next((r[2] for r in rows[index + 1:] if r[2] is not None), None)
        if prev is not None and (nxt is None or nxt >= prev):
            row[2] = prev
        else:
            row[2] = nxt if nxt is not None else -1
    dropped = [r for r in rows if r[2] <= 0]
    rows = [r for r in rows if r[2] > 0]
    print("丢弃（没页码）:", [(r[0], r[2]) for r in dropped][:20])
    pages = [r[2] for r in rows]
    backward = [(rows[i - 1][0], rows[i - 1][2], rows[i][0], rows[i][2]) for i in range(1, len(rows)) if rows[i][2] < rows[i - 1][2]]
    print("页码倒序处:", backward[:10])
    out = [{"title": (r[0] + " · " + r[1]) if r[1] else r[0], "printed": r[2], "page": r[2] + OFFSET} for r in rows]
    print("歌曲条目", len(out), "| 页码范围", min(pages), "-", max(pages))
    print("前 5 条:", [(e["title"], e["printed"], e["page"]) for e in out[:5]])
    print("后 3 条:", [(e["title"], e["printed"], e["page"]) for e in out[-3:]])
    # 抽查：页顶左侧印的是主日名
    checked = []
    for e in out[::40]:
        tops = [norm_text(b[4]) for b in load(STEM, e["page"], TOP) if b[0] / UNIT < 60]
        key = e["title"].split(" · ")[0][:4]
        checked.append((e["printed"], key, any(key[:2] in t for t in tops)))
    print("抽查页顶主日名:", checked)
    (HERE / "import_toc" / (STEM + ".json")).write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")


if __name__ == "__main__":
    main()
