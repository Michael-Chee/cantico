# -*- coding: utf-8 -*-
"""Build the song list of 圣乐集 (PDF: 凤翔歌本.pdf) from its contents pages (5 pages, 4 columns).
Each PDF page is a two-page spread; the printed page number sits in the top corner of each half.
1) printed page -> PDF page: page numbers recognised in the top corners; the few that were missed
   are interpolated between their neighbours;
2) contents rows: bold section headings without a page number are dropped; songs whose page number
   the OCR missed take the page read from the contents image (PAGE_FIX, checked by eye).
Usage: python build_shengyue.py"""
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.stdout.reconfigure(encoding="utf-8")

from finalize_helpers import looks_like_heading, resolve  # noqa: E402
from scan_helpers import TOP, UNIT, load, parse_split  # noqa: E402

STEM = "凤翔歌本"
HI = HERE / "import_toc_ocr_hi"
FIRST, LAST = 7, 207
BODY_TOP = 18.0  # units: the page-header line is above this
COLUMNS = {
    2: [((120, 150), (150, 159)), ((160, 187), (186, 197))],
    3: [((18, 52), (52, 61)), ((61, 92), (92, 100)), ((117, 150), (150, 158)), ((159, 186), (186, 198))],
    4: [((18, 52), (52, 61)), ((61, 92), (92, 100)), ((117, 150), (150, 158)), ((159, 186), (186, 198))],
    5: [((18, 52), (52, 61)), ((61, 92), (92, 100)), ((117, 150), (150, 158)), ((159, 186), (186, 198))],
    6: [((18, 52), (48, 60)), ((61, 92), (90, 100))],
}
DROP = {"圣乐集", "目录"}
# 目录上页码没识别出来的行：按目录图逐条人工读出的印刷页码
PAGE_FIX = {
    "求主洁净我心": 108, "圣周四祝圣圣油弥撒": 131, "走、走、走": 114, "请赞美": 113,
    "恭向敬拜圣十字架": 222, "主的苦难": 221, "颂扬圣架歌": 218, "圣母痛苦词": 220, "耶稣升天": 238,
    "吾主圣心爱人情深(一)": 262, "吾主圣心爱人情深(二)": 263, "吾主圣心爱人情深(三)": 264,
    "我给你们一条新诫命": 261, "耶稣圣心无限慈爱": 261, "万福玛利亚": 282, "求平安歌": 283,
    "万福光耀海星": 297, "奉献中华于圣母": 304, "恭喜玛利亚": 305, "恭贺母皇": 306, "又圣母经": 307,
    "露德圣母": 308, "圣母升天（一）": 309, "圣母升天（二）": 310, "圣母升天（三）": 311,
    "圣母净配圣若瑟": 312, "为尔祈求主降临": 313, "大圣若瑟（二首）": 314, "大圣若瑟仁爱汪洋": 316,
    "福哉大圣若瑟": 316, "圣弥额尔": 317, "五伤圣父方济各": 318, "大圣五伤方济各": 318, "基督宗徒歌": 319,
    "圣女德助撒小白花": 320, "圣女小德兰为我等祈": 320, "圣女婴孩耶稣德兰": 321, "真福八端": 323,
    "和平工具": 349, "圣山": 350, "领主咏": 375, "天主经": 376, "谷中百合花": 377, "耶稣凯旋升天": 378,
    "圣伯多禄、圣保禄": 380, "祝你平安": 381, "我愿是一首歌": 381, "野地的花": 382, "在主里祝福你": 383,
    "迷失的羊": 384, "感谢主赐给我": 385, "护守天使可爱朋友": 385, "最知心的朋友": 386, "我的心歌弹咏唱": 387,
    "普天下颂扬上主": 387, "圣神的风": 388, "当圣神在我心": 388, "走向光明": 389, "远行": 390,
    "人生之舟": 391, "拉着你的手": 392, "真光照着我": 393, "基督的青年": 394, "好小耶稣": 395,
    "马槽歌": 395, "我只要主耶稣": 396, "常年期主日洒圣水曲": 397, "复活期主日洒圣水曲": 397,
    "复活期主日洒圣水经": 398, "常年期主日洒圣水经": 399, "常用经歌答句": 400,
    "耶稣至圣鞠父": 312, "定心祝文（大调)": 1, "定心祝文（小调）": 4, "已完功夫": 5, "天使调弥撒": 7,
    "五、大众弥撒": 45, "全能弥撒": 49, "天主经(五首)": 95,
}


def norm(text: str) -> str:
    return re.sub(r"[\s()（）·.．、,，:：\-—－]", "", text)


PAGE_FIX_NORM = {norm(k): v for k, v in PAGE_FIX.items()}


def header_pages(page: int) -> dict:
    """Printed page numbers in the top corners of one spread."""
    found = {}
    for box in load(STEM, page, TOP):
        text = box[4].strip().rstrip(".．·")
        center_y = (box[1] + box[3]) / 2 / UNIT
        center_x = (box[0] + box[2]) / 2 / UNIT
        if center_y <= BODY_TOP and re.fullmatch(r"\d{1,3}", text) and (center_x < 21 or center_x > 124):
            found["left" if center_x < 75 else "right"] = int(text)
    return found


def main() -> None:
    printed_to_pdf = {}
    for page in range(FIRST, LAST + 1):
        for number in header_pages(page).values():
            printed_to_pdf.setdefault(number, page)
    known = sorted(printed_to_pdf)

    def from_pdf(pdf: int) -> int:
        """跨页两页中的左侧印刷页码（歌名在右页时由调用方按匹配结果决定）。"""
        numbers = [n for n, p in printed_to_pdf.items() if p == pdf]
        return min(numbers) if numbers else pdf
    print("页眉页码：识别", len(known), "个，范围", known[0], "-", known[-1])

    def to_pdf(printed: int) -> int:
        if printed in printed_to_pdf:
            return printed_to_pdf[printed]
        lower = max([n for n in known if n < printed], default=known[0])
        upper = min([n for n in known if n > printed], default=known[-1])
        if upper == lower:
            return printed_to_pdf[lower]
        share = (printed - lower) / (upper - lower)
        return min(max(round(printed_to_pdf[lower] + share * (printed_to_pdf[upper] - printed_to_pdf[lower])), FIRST), LAST)

    parsed = []
    for number, columns in COLUMNS.items():
        boxes = json.loads((HI / ("%s_%03d.json" % (STEM, number))).read_text(encoding="utf-8"))
        parsed += [[number] + row for row in parse_split(boxes, columns, 1.6)]
    left = {}
    for row in parsed:
        if row[4] is not None:
            left[row[1]] = min(left.get(row[1], 99), row[5])
    rows, headings, last = [], [], 0
    for page, column, y, title, printed, x0 in parsed:
        key = norm(title)
        if printed is not None and printed < last - 2:
            printed = None  # 页码被认错（例如 262 认成 2）
        if printed is None and key in PAGE_FIX_NORM:
            printed = PAGE_FIX_NORM[key]
        if re.fullmatch(r"\d+", title):
            continue  # 目录页自身的页眉页码
        if title in DROP or (printed is None and key not in PAGE_FIX_NORM
                             and (looks_like_heading(title) or x0 - left.get(column, x0) > 1.5)):
            headings.append(title)
            continue
        if printed is None:
            print("仍缺页码:", title)
        else:
            last = printed
        rows.append([title, printed])
    print("目录行", len(parsed), "标题", len(headings), "歌曲行", len(rows))

    # 目录页码即书上印刷页码，以它和页眉页码的对应为准；不用页顶歌名改页码
    # （「堂堂圣体(九首)」这类成组的歌，页顶歌名是组内某一首，会被误改）。
    entries, report = resolve(rows, STEM, to_pdf, None, need=0.0, window=0)
    print("歌曲条目", len(entries), "| 仍无法定位:", report["dropped"])
    out = [{"title": t.replace("(", "（").replace(")", "）"), "printed": p, "page": pdf} for t, p, pdf, r, s in entries if p is not None]
    bad = [(out[i - 1]["title"], out[i]["title"]) for i in range(1, len(out)) if out[i]["printed"] < out[i - 1]["printed"]]
    print("页码倒序处:", bad)
    print("页码范围:", out[0]["printed"], "-", out[-1]["printed"], "| PDF 页范围:", out[0]["page"], "-", out[-1]["page"])
    (HERE / "import_toc").mkdir(exist_ok=True)
    (HERE / "import_toc" / "圣乐集.json").write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    # 每个跨页左半页的印刷页码（供 App 显示「第 n 页」）：
    # 两角页码都认出的跨页直接取小者；只认出一个页码 k 的跨页，k 可能是左页也可能是右页，
    # 按前后跨页的页码趋势在 k 与 k-1 之间取更接近的那个；两角都没认出的按前后插值。
    numbers_on = {}
    for number, page in printed_to_pdf.items():
        numbers_on.setdefault(page, set()).add(number)
    left = [0] * LAST
    singles = {}
    for page in range(FIRST, LAST + 1):
        nums = sorted(numbers_on.get(page, ()))
        if len(nums) >= 2:
            left[page - 1] = nums[0]
        elif len(nums) == 1:
            singles[page] = nums[0]
    for iteration in range(3):
        anchors = [p for p in range(FIRST, LAST + 1) if left[p - 1]]
        for page, k in singles.items():
            before = max([a for a in anchors if a < page], default=None)
            after = min([a for a in anchors if a > page], default=None)
            guesses = []
            if before:
                guesses.append(left[before - 1] + 2 * (page - before))
            if after:
                guesses.append(left[after - 1] - 2 * (after - page))
            estimate = sum(guesses) / len(guesses) if guesses else k
            left[page - 1] = k if abs(k - estimate) <= abs(k - 1 - estimate) else k - 1
    for page in range(FIRST, LAST + 1):
        if left[page - 1]:
            continue
        anchors = [p for p in range(FIRST, LAST + 1) if left[p - 1]]
        before = max([a for a in anchors if a < page], default=None)
        after = min([a for a in anchors if a > page], default=None)
        if before and after:
            share = (page - before) / (after - before)
            left[page - 1] = round(left[before - 1] + share * (left[after - 1] - left[before - 1]))
        elif before:
            left[page - 1] = left[before - 1] + 2 * (page - before)
        elif after:
            left[page - 1] = left[after - 1] - 2 * (after - page)
    if left[FIRST - 1] == 0:  # 首个跨页左半页是扉页，右半页就是第 1 页
        left[FIRST - 1] = 1
    (HERE / "import_toc" / "圣乐集.leftpages.json").write_text(json.dumps(left), encoding="utf-8")
    print("跨页左页码示例:", [(p, left[p - 1]) for p in (7, 9, 10, 13, 18, 63, 118, 155, 204, 207)])
    print("前 6 条:", [(e["title"], e["printed"], e["page"]) for e in out[:6]])
    print("后 4 条:", [(e["title"], e["printed"], e["page"]) for e in out[-4:]])


if __name__ == "__main__":
    main()
