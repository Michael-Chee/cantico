# -*- coding: utf-8 -*-
"""爱的旋律: contents pages 4-17 (two columns, high-resolution OCR).
The contents numbers are the book's page numbers. From 进堂咏 (number 40) on, PDF page = number - 4
(PDF 36 = 40, PDF 598 = 602). The mass settings at the start (numbers 1-39) share pages in the PDF
(18-35, two or three songs per page), so each is located by its title in a full-page OCR.
Numbers the OCR missed are found again by matching the title against the pages between its neighbours.
Usage: python build_ailove.py -> import_toc/爱的旋律.json"""
import json
import re
import sys
from difflib import SequenceMatcher
from pathlib import Path

from scan_helpers import UNIT, TOP, load, norm_text
from finalize_helpers import looks_like_heading

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).resolve().parent
STEM = "爱的旋律"
OFFSET, MASS_LAST, MASS_FIRST_PDF, MASS_LAST_PDF, LAST_PRINTED = -4, 39, 18, 35, 606
COLUMNS = [((0, 62), (63, 81)), ((82, 126), (127, 150))]
SKIP = {"目录", "目錄", "歌曲目录", "弥撒经曲", "献礼弥撒", "四旬期", "复活期", "常年期", "圣人庆节"}


def split_variant(text):
    """'主怜颂1' -> ('主怜颂', '1'); digits at the end are the variant number of the mass setting."""
    core = norm_text(text)
    match = re.match(r"^(.*?)(\d{1,2})$", core)
    return (match.group(1), match.group(2)) if match else (core, "")


def score(title, text):
    core, variant = split_variant(title)
    t_core, t_variant = split_variant(text)
    if len(t_core) < 2:
        return 0.0
    value = SequenceMatcher(None, core, t_core).ratio()
    if variant and t_variant:
        if variant == t_variant and (core.endswith(t_core) or t_core.endswith(core)) and len(t_core) >= 2:
            return 0.9  # 页顶只认出半个标题（「信经3」->「经3」），但集号一致
        value = value if variant == t_variant else value * 0.5
    elif variant:
        value = min(value, 0.5)  # 页面上只有「圣圣圣」没有集号，不能确认是哪一套
    return value


def full_texts(page):
    path = HERE / "import_full_ocr" / ("%s_%04d.json" % (STEM, page))
    return [norm_text(b[4]) for b in json.loads(path.read_text(encoding="utf-8"))] if path.is_file() else []


def best_page(title, low, high):
    """Best (score, pdf page) for a title among pages low..high (top OCR, plus full OCR for the mass pages)."""
    best = (0.0, None)
    for page in range(max(low, MASS_FIRST_PDF), min(high, MASS_LAST_PDF) + 1):
        for text in full_texts(page):
            best = max(best, (score(title, text), page), key=lambda x: x[0])
    for page in range(max(low, MASS_LAST_PDF + 1), high + 1):
        for box in load(STEM, page, TOP):
            best = max(best, (score(title, box[4]), page), key=lambda x: x[0])
    return best


def strip_numbers(column):
    """Page numbers read from a high-zoom OCR of the number strip of one column: {page: [[x0,y0,x1,y1,text,1.0], ...]}."""
    path = HERE / ("strip_ai_left.json" if column == 0 else "strip_ai_right.json")
    data = json.loads(path.read_text(encoding="utf-8")) if path.is_file() else {}
    return {int(page): [[r[0], r[2], r[1], r[3], r[4].strip(), 1.0] for r in rows if r[4].strip().isdigit()]
            for page, rows in data.items()}


STRIPS = {0: strip_numbers(0), 1: strip_numbers(1)}


def toc_rows():
    rows = []
    for page in range(4, 18):
        boxes = json.loads((HERE / "import_toc_ocr_hi" / ("%s_%03d.json" % (STEM, page))).read_text(encoding="utf-8"))
        for column, ((t_lo, t_hi), (p_lo, p_hi)) in enumerate(COLUMNS):
            titles, numbers = [], []
            for box in boxes:
                cx, text = (box[0] + box[2]) / 2 / UNIT, box[4].strip()
                if p_lo <= cx <= p_hi and re.fullmatch(r"\d{1,3}", text):
                    numbers.append(box)
                elif t_lo <= cx <= t_hi and text:
                    titles.append(box)
            numbers += [n for n in STRIPS[column].get(page, []) if 10 <= int(n[4]) <= LAST_PRINTED and not any(
                abs(n[1] - o[1]) < 3 and n[4] == o[4] for o in numbers)]  # 补上宽幅识别漏掉的两位数页码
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
                number = int(numbers[best][4]) if best is not None else None
                if number is not None and not 1 <= number <= LAST_PRINTED:
                    number = None
                rows.append([page, column, round(title[1] / UNIT), text, number])
                if best is not None:
                    used.add(best)
    rows.sort(key=lambda r: (r[0], r[1], r[2]))
    return rows


def to_pdf(number):
    return number + OFFSET if number > MASS_LAST else None  # mass settings are located by title


def main():
    rows = []
    for page, column, y, title, number in toc_rows():
        if not title or title in SKIP or looks_like_heading(title) or re.fullmatch(r"[\d\s\-—~]+", title):
            continue
        title = re.sub(r"^([\u4e00-\u9fff]+?)(\d{1,2})$", r"\1 \2", title)  # 「主怜颂1」->「主怜颂 1」
        if rows and re.fullmatch(r"[（(].{1,6}[)）]", title) and rows[-1][2] == page:
            rows[-1][0] += title
            continue
        rows.append([title, number, page])
    print("目录行", len(rows), "| 无页码", sum(1 for r in rows if r[1] is None))

    # 页码倒序（正文部分）：与前后都对不上的那个是认错的，置空后重新找
    fixed = 0
    for index in range(1, len(rows) - 1):
        prev = next((r[1] for r in reversed(rows[:index]) if r[1] is not None and r[1] > MASS_LAST), None)
        nxt = next((r[1] for r in rows[index + 1:] if r[1] is not None and r[1] > MASS_LAST), None)
        current = rows[index][1]
        if current is None or current <= MASS_LAST or prev is None or nxt is None:
            continue
        if current < prev and nxt >= prev:
            rows[index][1] = None
            fixed += 1
        elif current < prev and nxt < prev:
            for back in range(index - 1, -1, -1):
                if rows[back][1] is not None and rows[back][1] > MASS_LAST:
                    rows[back][1] = None
                    fixed += 1
                    break
    print("倒序页码置空:", fixed)

    # 每行：[歌名, 目录页码, 目录所在页, PDF 页]
    for row in rows:
        row.append(to_pdf(row[1]) if row[1] is not None else None)
    # 弥撒曲集（目录号 1-39）：每页有两三首、没有页码，按歌名在整页 OCR 里找所在页
    missing = []
    for row in rows:
        if row[1] is None or row[1] > MASS_LAST:
            continue
        value, page = best_page(row[0], MASS_FIRST_PDF, MASS_LAST_PDF)
        if value >= 0.8:
            row[3] = page
        else:
            row[3] = None
            missing.append((row[0], row[1], round(value, 2)))
    print("弥撒曲集在 PDF 第 18-35 页找不到的:", missing)
    # 目录号 19-39（弥撒曲 5-13）在扫描件里整段缺失（PDF 第 36 页起已是目录号 40 的进堂咏），这些行不收
    absent = [r for r in rows if r[1] is not None and 19 <= r[1] <= MASS_LAST and not r[3]]
    for row in absent:
        value, page = best_page(row[0], MASS_LAST_PDF + 1, 604)  # 个别（如圣若瑟修院院歌）其实在书末
        if value >= 0.8:
            row[3] = page
            print("   书末找到:", row[0], page, round(value, 2))
    rows = [r for r in rows if not (r[1] is not None and 19 <= r[1] <= MASS_LAST and not r[3])]
    print("扫描件缺页而未收的目录行:", [(r[0], r[1]) for r in absent if not r[3]])
    # 没页码的行：在前后已定位的行之间找歌名最像的一页
    guessed = []
    for index, row in enumerate(rows):
        if row[1] is not None:
            continue
        prev = next((r[3] for r in reversed(rows[:index]) if r[3]), None)
        nxt = next((r[3] for r in rows[index + 1:] if r[3]), None)
        low = max(prev or MASS_FIRST_PDF, (nxt or MASS_FIRST_PDF) - 15)
        high = nxt if nxt else MASS_LAST_PDF
        value, page = best_page(row[0], low, high)
        if value >= 0.5:
            row[3] = page
            guessed.append([row[0], page, round(value, 2)])
        elif looks_like_heading(row[0]) or (split_variant(row[0])[1] and int(split_variant(row[0])[1]) >= 5):
            row[3] = None  # 标题行，或弥撒曲 5-13（扫描件里没有）
        else:
            row[3] = low
            guessed.append(["?? " + row[0], low, round(value, 2)])
    print("按歌名定位:", len(guessed), "| 低分的:", [g for g in guessed if g[2] < 0.5][:20])

    out = []
    for title, number, _, page in rows:
        if not page:
            if number is None:
                print("   丢弃:", title, number)
            continue
        printed = number if number is not None else (page + OFFSET if page > MASS_LAST_PDF else page - 17)
        out.append({"title": title, "printed": printed, "page": page})
    out.sort(key=lambda e: (e["page"], e["printed"]))
    pages = [e["page"] for e in out]
    print("歌曲条目", len(out), "| PDF 页范围", min(pages), "-", max(pages))
    print("前 12 条:", [(e["title"], e["printed"], e["page"]) for e in out[:12]])
    print("抽样:", [(e["title"], e["printed"], e["page"]) for e in out if e["title"] in ("爱的转变", "求主收纳我献祭饼", "朝圣之途", "太阳颂", "微声盼望")])
    (HERE / "import_toc" / (STEM + ".json")).write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")


if __name__ == "__main__":
    main()
