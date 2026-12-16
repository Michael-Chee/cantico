# -*- coding: utf-8 -*-
"""Shared helpers for reading the OCR'd contents pages and checking them against song pages."""
import json
import re
from difflib import SequenceMatcher
from pathlib import Path

HERE = Path(__file__).resolve().parent
TOC = HERE / "import_toc_ocr"
TOP = HERE / "import_top_ocr"
DOTS = "…·.．。﹒:：、,，;；"
UNIT = 10.0  # OCR boxes of contents pages are stored in pixels of a 2200 px render


def load(stem: str, number: int, folder: Path = TOC) -> list:
    path = folder / ("%s_%03d.json" % (stem, number)) if folder == TOC else folder / ("%s_%04d.json" % (stem, number))
    return json.loads(path.read_text(encoding="utf-8")) if path.is_file() else []


def clean_title(text: str) -> str:
    text = re.sub(r"[%s]+$" % re.escape(DOTS), "", text.strip())
    return re.sub(r"[\s\u3000]+", "", text)


def parse_columns(boxes: list, columns: list, tolerance: float = 7.0) -> list:
    """columns: (title x range, page-number x range) per column, in units of UNIT px."""
    entries = []
    for (t_lo, t_hi), (p_lo, p_hi) in columns:
        titles = [b for b in boxes if t_lo <= (b[0] + b[2]) / 2 / UNIT <= t_hi and not re.fullmatch(r"[\d\s]+", b[4])]
        numbers = [b for b in boxes if p_lo <= (b[0] + b[2]) / 2 / UNIT <= p_hi and re.fullmatch(r"\d{1,4}", b[4].strip())]
        used = set()
        for title in sorted(titles, key=lambda b: b[1]):
            center = (title[1] + title[3]) / 2 / UNIT
            best, best_distance = None, tolerance
            for index, number in enumerate(numbers):
                if index in used:
                    continue
                distance = abs((number[1] + number[3]) / 2 / UNIT - center)
                if distance <= best_distance:
                    best, best_distance = index, distance
            text = clean_title(title[4])
            if best is not None:
                used.add(best)
                entries.append([title[1], text, int(numbers[best][4])])
            elif text:
                entries.append([title[1], text, None])
    return entries


def parse_split(boxes: list, columns: list, tolerance: float) -> list:
    """Contents where the page number follows the title in the same column.
    columns: (title x range, number x range) per column, in units of UNIT px.
    Boxes that swallow the number (e.g. '歌名···183') are split.
    Returns [column, y, title, page or None] per row."""
    rows = []
    for index, ((t_lo, t_hi), (p_lo, p_hi)) in enumerate(columns):
        titles, numbers = [], []
        for box in boxes:
            cx = (box[0] + box[2]) / 2 / UNIT
            text = box[4].strip()
            if re.fullmatch(r"[:：.\s]*\d{1,4}", text) and p_lo <= cx <= p_hi:
                numbers.append(box)
                continue
            if not (t_lo <= cx <= t_hi):
                continue
            match = re.search(r"^(.*?)[·.\s:：]*(\d{1,4})$", text)
            if match and box[2] / UNIT >= p_lo - 2 and not re.search(r"[（(]\d", text):
                titles.append([box[0], box[1], box[2], box[3], match.group(1), box[5]])
                numbers.append([box[0], box[1], box[2], box[3], match.group(2), box[5]])
            else:
                titles.append(box)
        used = set()
        for title in titles:
            center = (title[1] + title[3]) / 2 / UNIT
            best, best_distance = None, tolerance
            for n_index, number in enumerate(numbers):
                if n_index in used or number is title:
                    continue
                distance = abs((number[1] + number[3]) / 2 / UNIT - center)
                if distance <= best_distance:
                    best, best_distance = n_index, distance
            text = clean_title(title[4])
            if not text:
                continue
            page = int(re.sub(r"\D", "", numbers[best][4])) if best is not None else None
            rows.append([index, title[1], text, page, title[0] / UNIT])
    rows.sort(key=lambda r: (r[0], r[1]))
    return rows


def norm_text(text: str) -> str:
    """Drop the song number in front of a title and all punctuation/space, for title comparison."""
    text = re.sub(r"^\d{1,3}[.．、·:：]+", "", clean_title(text))
    return re.sub(r"[\s\u3000()（）\[\]【】·.．,，、:：;；!！?？\-—－－\"'“”‘’《》<>]", "", text)


def top_texts(stem: str, page: int) -> list:
    return [norm_text(box[4]) for box in load(stem, page, TOP)]


def similarity(left: str, right: str) -> float:
    return SequenceMatcher(None, left, right).ratio()


def match_on_page(title: str, stem: str, page: int) -> tuple:
    """Best (ratio, text on the song page) between a contents title and the top of a page."""
    title = norm_text(title)
    best, best_text = 0.0, ""
    for text in top_texts(stem, page):
        if not text:
            continue
        ratio = similarity(title, text)
        if len(text) >= 4 and len(text) >= 0.6 * len(title) and (text in title or title in text):
            ratio = max(ratio, 0.9)
        if ratio > best:
            best, best_text = ratio, text
    return best, best_text
