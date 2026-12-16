# -*- coding: utf-8 -*-
"""天路妙音: the contents list song numbers (not pages); each page header shows the number of the
song occupying the top of that page. Song n starts on the page whose header shows n together with
a title; a header number without a title means the song continues from the previous page.
Usage: python build_tianlu.py  -> import_toc/天路妙音.json"""
import json
import re
import sys

from scan_helpers import load, parse_columns, UNIT, TOP
from finalize_helpers import looks_like_heading

sys.stdout.reconfigure(encoding="utf-8")
HERE = __import__("pathlib").Path(__file__).resolve().parent
STEM = "天路妙音"
FIRST, LAST = 16, 585
COLUMNS = [((0, 60), (60, 78)), ((78, 128), (128, 152))]
SKIP = {"中文歌名目录", "经曲", "附录", "颂歌", "泰泽之歌"}
# 开头几页的单个数字 OCR 认不出，按页面放大图人工读出：页 -> 该页上开始的歌曲编号
MANUAL_STARTS = {16: [1, 2], 18: [3], 20: [4, 5], 21: [6, 7], 22: [8], 25: [9, 10], 26: [11]}
# 目录里整行没识别出来的几首，按页面顶部放大图读出的歌名
MANUAL_TITLES = {74: "天主经", 85: "领主咏", 95: "领主咏", 322: "他", 350: "掰饼"}


def header(page):
    """(number at the page margin, has a centred title) from the top OCR of a page."""
    boxes = load(STEM, page, TOP)
    number, title = None, False
    for box in boxes:
        text, cy = box[4].strip(), (box[1] + box[3]) / 2 / UNIT
        cx = (box[0] + box[2]) / 2 / UNIT
        if cy > 20:
            continue
        if re.fullmatch(r"\d{1,3}", text) and (cx < 40 or cx > 112):
            number = int(text)
        elif 40 <= cx <= 112 and not re.fullmatch(r"[\d\s=]+", text):
            title = True
    return number, title


def toc_rows():
    """Rows from the high-resolution contents OCR: [page, column, y, title, number or None]."""
    rows = []
    for page in range(3, 15):
        path = HERE / "import_toc_ocr_hi" / ("%s_%03d.json" % (STEM, page))
        boxes = json.loads(path.read_text(encoding="utf-8"))
        for column, ((t_lo, t_hi), (p_lo, p_hi)) in enumerate(COLUMNS):
            titles, numbers = [], []
            for box in boxes:
                cx, text = (box[0] + box[2]) / 2 / UNIT, box[4].strip()
                if p_lo <= cx <= p_hi and re.fullmatch(r"\d{1,3}", text):
                    numbers.append(box)
                elif t_lo <= cx <= t_hi and text:
                    titles.append(box)
            used = set()
            for title in titles:
                cy = (title[1] + title[3]) / 2 / UNIT
                best, distance = None, 5.0
                for index, number in enumerate(numbers):
                    if index in used:
                        continue
                    d = abs((number[1] + number[3]) / 2 / UNIT - cy)
                    if d <= distance:
                        best, distance = index, d
                text = re.sub(r"\s+", "", title[4])
                rows.append([page, column, round(title[1] / UNIT), text, int(numbers[best][4]) if best is not None else None])
                if best is not None:
                    used.add(best)
    rows.sort(key=lambda r: (r[0], r[1], r[2]))
    return rows


def main():
    rows = []
    for page, column, y, title, number in toc_rows():
        if not title or title in SKIP or looks_like_heading(title) or re.fullmatch(r"[\d\s\-—~]+", title):
            continue
        # 「福音前欢呼」+「(四旬期)」被拆成两行：括号行并入上一行
        if rows and re.fullmatch(r"[（(].{1,6}[)）]", title) and rows[-1][2] == page:
            rows[-1][0] += title
            rows[-1][1] = rows[-1][1] if rows[-1][1] is not None else number
            continue
        rows.append([title, number, page])
    print("目录行", len(rows), "| 无编号", sum(1 for r in rows if r[1] is None))
    # 第一页开头的单个数字（1–9）OCR 认不出：第一个有编号的行（编号 n）之前的 n-1 行依次编为 1..n-1，再往前的无编号行是标题
    first = next((i for i, r in enumerate(rows) if r[1] is not None), None)
    if first and first >= rows[first][1] - 1:
        start = first - (rows[first][1] - 1)
        for i in range(start, first):
            rows[i][1] = i - start + 1
        print("开头补编号 1 -", rows[first][1] - 1, "| 之前丢弃:", [r[0] for r in rows[:start]])
        rows = rows[start:]
    # 没编号的行：前后编号之间的空位正好等于这些行数时，按顺序补上编号
    known = [i for i, r in enumerate(rows) if r[1] is not None]
    for a, b in zip(known, known[1:]):
        gap = [i for i in range(a + 1, b) if rows[i][1] is None]
        if len(gap) == rows[b][1] - rows[a][1] - 1:
            for offset, i in enumerate(gap):
                rows[i][1] = rows[a][1] + 1 + offset
    rest = [r for r in rows if r[1] is None]
    print("仍无编号（按分节标题丢弃）:", len(rest), [r[0] for r in rest][:60])
    rows = [r for r in rows if r[1] is not None]
    numbers_in_order = [r[1] for r in rows]
    backward = [(rows[i - 1][0], rows[i - 1][1], rows[i][0], rows[i][1]) for i in range(1, len(rows)) if rows[i][1] <= rows[i - 1][1]]
    print("编号倒序处:", backward[:20])
    print("有效行", len(rows), "| 编号范围", min(numbers_in_order), "-", max(numbers_in_order),
          "| 缺的编号:", [n for n in range(1, max(numbers_in_order) + 1) if n not in set(numbers_in_order)][:30])
    present = set(numbers_in_order)
    # 目录里整行没识别出来的歌：用页眉编号找到它所在的页，再从该页顶部取歌名
    starts_all = {}
    for page in range(FIRST, LAST + 1):
        if page in MANUAL_STARTS:
            for n in MANUAL_STARTS[page]:
                starts_all[n] = page
            continue
        number, _ = header(page)
        if number is not None:
            starts_all.setdefault(number, page)
    recovered = []
    for n in range(1, max(numbers_in_order) + 1):
        if n in present:
            continue
        page = starts_all.get(n)
        if page is None:
            print("   缺", n, "：页眉里也没有，无法补")
            continue
        texts = [b[4].strip() for b in load(STEM, page, TOP) if 40 <= (b[0] + b[2]) / 2 / UNIT <= 112 and (b[1] + b[3]) / 2 / UNIT < 22]
        title = MANUAL_TITLES.get(n) or next((t for t in texts if re.search(r"[\u4e00-\u9fff]", t)), texts[0] if texts else "")
        recovered.append([title, n, page])
        print("   缺", n, "-> 第", page, "页顶部:", texts)
    rows.extend(recovered)

    starts = {}      # song number -> pdf page where it starts
    top = {}         # pdf page -> number in its header
    last = 0
    for page in range(FIRST, LAST + 1):
        if page in MANUAL_STARTS:
            for n in MANUAL_STARTS[page]:
                starts[n] = page
            last = max(MANUAL_STARTS[page])
            continue
        number, title = header(page)
        if number is None or number < last or number > last + 6:
            continue
        top[page] = number
        if title or top.get(page - 1, -1) >= number:
            starts[number] = page
        last = number
    numbers = sorted(starts)
    print("页眉编号起止:", numbers[0], "-", numbers[-1], "| 识别为起始页的编号数:", len(numbers))
    print("起始页不在递增顺序的:", [(n, starts[n]) for a, n in zip(numbers, numbers[1:]) if starts[n] < starts[a]][:10])

    out, missing = [], []
    for title, number, toc_page in rows:
        if number is None:
            missing.append(title)
            continue
        page = starts.get(number)
        if page is None:
            before = [n for n in numbers if n < number]
            page = starts[max(before)] if before else FIRST
        out.append({"title": title, "page": page, "printed": number})
    out.sort(key=lambda e: (e["page"], e["printed"]))
    print("歌曲条目", len(out), "| 无法定位:", missing[:10])
    print("前 8 条:", [(e["printed"], e["title"], e["page"]) for e in out[:8]])
    print("抽样:", [(e["printed"], e["title"], e["page"]) for e in out if e["printed"] in (40, 43, 125, 126, 332, 525, 626, 672)])
    (HERE / "import_toc" / (STEM + ".json")).write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")


if __name__ == "__main__":
    main()
