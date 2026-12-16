# -*- coding: utf-8 -*-
"""Build (title, pdf page) lists for the three songbooks that carry a text layer.

圣歌集 / 天韵 : the printed contents pages give "title …… printed page";
                the offset between printed and PDF page is found by testing which
                offset makes the most song pages contain their own title.
风中传爱       : the contents has no page numbers, but every song page starts with
                "(NN)歌名" in the text layer, so song starts are read from the body.
Writes one JSON per book into import_toc/.
"""
import json
import re
import sys
from pathlib import Path

import pymupdf

sys.stdout.reconfigure(encoding="utf-8")
FOLDER = Path(r"C:\Users\Administrator\Desktop\歌本")
OUT = Path(__file__).resolve().parent / "import_toc"
OUT.mkdir(exist_ok=True)
DOTS = "…·.．。．﹒"


def norm(text: str) -> str:
    return re.sub(r"[\s\u3000]+", "", text)


def lines_of(page) -> list[tuple[float, str]]:
    """Rebuild one string per visual line (words on the same baseline, left to right)."""
    words = page.get_text("words")
    rows: list[list] = []
    for word in sorted(words, key=lambda item: (item[1], item[0])):
        for row in rows:
            if abs(row[0][1] - word[1]) <= 4:
                row.append(word)
                break
        else:
            rows.append([word])
    result = []
    for row in rows:
        row.sort(key=lambda item: item[0])
        text, last = "", None
        for word in row:
            if last is not None and word[0] - last > 18:
                text += "  "
            text += word[4]
            last = word[2]
        result.append((row[0][1], text))
    return result


def parse_toc(doc, first: int, last: int, page_pattern: str, splits: list[int]) -> list[tuple[str, int]]:
    """Read "title …… page" lines; `splits` are the x positions that separate columns."""
    entries: list[tuple[str, int]] = []
    pattern = re.compile(r"^\s*[\d\.]*\s*(.+?)\s*[%s]{2,}\s*(%s)\s*$" % (re.escape(DOTS), page_pattern))
    bounds = [0] + splits + [10 ** 6]
    for number in range(first, last + 1):
        words = doc[number - 1].get_text("words")
        for left, right in zip(bounds, bounds[1:]):
            column = [word for word in words if left <= word[0] < right and word[2] <= right + 2]
            column = sorted(column, key=lambda item: (item[1], item[0]))
            rows: list[list] = []
            for word in column:
                for row in rows:
                    if abs(row[0][1] - word[1]) <= 4:
                        row.append(word)
                        break
                else:
                    rows.append([word])
            for row in rows:
                line = "".join(word[4] for word in sorted(row, key=lambda item: item[0]))
                match = pattern.match(line)
                if match:
                    entries.append((norm(match.group(1)), int(match.group(2))))
    return entries


def best_offset(doc, entries, body_start: int, check) -> tuple[int, int]:
    texts = [norm(page.get_text()) for page in doc]
    best, best_hits = 0, -1
    for offset in range(0, 40):
        hits = sum(1 for title, printed in entries if body_start <= printed + offset <= len(doc) and check(texts[printed + offset - 1], title, printed))
        if hits > best_hits:
            best, best_hits = offset, hits
    return best, best_hits


def finish(name: str, doc, entries: list[tuple[str, int]], body_start: int, offset: int, check) -> None:
    texts = [norm(page.get_text()) for page in doc]
    songs, missed = [], []
    for title, printed in entries:
        page = printed + offset
        ok = body_start <= page <= len(doc) and check(texts[page - 1], title, printed)
        songs.append({"title": title, "printed": printed, "page": page, "verified": ok})
        if not ok:
            missed.append((title, printed))
    (OUT / (name + ".json")).write_text(json.dumps(songs, ensure_ascii=False, indent=1), encoding="utf-8")
    print("%s: entries=%d offset=%d verified=%d missed=%d" % (name, len(songs), offset, len(songs) - len(missed), len(missed)))
    for item in missed[:25]:
        print("   missed:", item)


def has_number(text: str, title: str, printed: int) -> bool:
    """圣歌集 song pages carry only their printed page number in the text layer."""
    return text.startswith("%03d" % printed) or text.startswith(str(printed))


def has_number_and_title(text: str, title: str, printed: int) -> bool:
    return text.startswith(str(printed)) and title[:2] in text[:40]


# ---------- 圣歌集 ----------
doc = pymupdf.open(FOLDER / "圣歌集.pdf")
entries = parse_toc(doc, 5, 12, r"\d{3}", [312])
offset, hits = best_offset(doc, entries, 13, has_number)
print("圣歌集 raw entries", len(entries), "best offset", offset, "hits", hits)
finish("圣歌集", doc, entries, 13, offset, has_number)
doc.close()

# ---------- 天韵 ----------
doc = pymupdf.open(FOLDER / "天韵.pdf")
entries = parse_toc(doc, 1, 10, r"\d{1,3}", [200])
offset, hits = best_offset(doc, entries, 11, has_number_and_title)
print("天韵 raw entries", len(entries), "best offset", offset, "hits", hits)
# 印刷页码与 PDF 页码一致（212 条歌名命中已证实偏移为 0）；其余条目是套曲/章节的起始页，
# 页面上不一定重复标题，因此只核对页码。
finish("天韵", doc, entries, 11, offset, has_number)
doc.close()

# ---------- 风中传爱 ----------
BODY_START = 19
BODY_END = 602  # 第 603 页起是经文索引，同样带有 "(NN)歌名"，不属于歌页
doc = pymupdf.open(FOLDER / "风中传爱（歌本）.pdf")
songs = []
seen = set()
for number in range(BODY_START, BODY_END + 1):
    if any(song["page"] == number for song in songs):
        continue
    for _, line in lines_of(doc[number - 1]):
        match = re.match(r"^\((\d{1,3})\)\s*(.+?)\s*$", line)
        if match and int(match.group(1)) not in seen:
            seen.add(int(match.group(1)))
            songs.append({"title": norm(match.group(2)), "printed": int(match.group(1)), "page": number, "verified": True})
numbers = [song["printed"] for song in songs]
problems = [song for song in songs if numbers.count(song["printed"]) > 1]
missing = sorted(set(range(1, max(numbers) + 1)) - set(numbers)) if numbers else []
(OUT / "风中传爱.json").write_text(json.dumps(songs, ensure_ascii=False, indent=1), encoding="utf-8")
print("风中传爱: songs=%d first=%s last=%s" % (len(songs), numbers[:3], numbers[-3:]))
print("   duplicated numbers:", [(s["printed"], s["title"], s["page"]) for s in problems][:20])
print("   numbers never found:", missing[:40])
doc.close()
