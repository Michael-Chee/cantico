# -*- coding: utf-8 -*-
"""Overwrite book b1 with the 140-page choir PDF.

Pages 1-120 of the new PDF are identical to the pages already in the app, so only
pages 121-140 are rendered and appended. The original 64 songs keep their numbers
and pages; the 9 songs on the appended pages get numbers 065-073.
"""
import json, shutil, sys
from pathlib import Path

import fitz
import numpy as np
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")
ROOT = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook")
NEW_PDF = Path(r"C:\Users\Administrator\Desktop\歌本\西安北堂青年合唱团歌页.pdf")
CONFIG = ROOT / "books.json"
BOOKS_KT = ROOT / "android/app/src/main/java/com/choir/songbook/Books.kt"
ASSETS = ROOT / "android/app/src/main/assets/scores/b1"
BACKUP = ROOT / "tmp/backup-b1-before-140"
REVIEWED = ROOT / "docs/b1-directory-corrections.json"
OLD_PAGES, NEW_PAGES, MAX_EDGE, QUALITY, METHOD = 120, 140, 1600, 75, 4

ADDITIONS = [
    # no, title, first page, page count  (read page by page from the new PDF)
    ("065", "希望的朝圣者", 121, 3),
    ("066", "主的圣诞", 124, 1),
    ("067", "为了我", 125, 1),
    ("068", "使命", 126, 3),
    ("069", "最痛的时候", 129, 3),
    ("070", "主，你读我心", 132, 1),
    ("071", "爱，我愿意", 133, 4),
    ("072", "圣方济的祷词", 137, 1),
    ("073", "牵我的手", 138, 3),
]


def render_page(doc, index: int) -> Image.Image:
    """Same parameters as tmp/render_pages.py."""
    page = doc.load_page(index)
    rect = page.rect
    scale = MAX_EDGE / max(rect.width, rect.height)
    pix = page.get_pixmap(matrix=fitz.Matrix(scale, scale), alpha=False, colorspace=fitz.csRGB)
    return Image.frombytes("RGB", (pix.width, pix.height), pix.samples)


def main() -> None:
    config = json.loads(CONFIG.read_text(encoding="utf-8"))
    book = next(b for b in config["books"] if b["id"] == "b1")
    if int(book["pages"]) != OLD_PAGES or len(book["songs"]) != 64:
        raise SystemExit("unexpected b1 state: pages=%s songs=%d" % (book["pages"], len(book["songs"])))
    for number, _, page, count in ADDITIONS:
        if not (OLD_PAGES < page and page + count - 1 <= NEW_PAGES):
            raise SystemExit("bad page range for %s" % number)
    covered = sorted(p for _, _, page, count in ADDITIONS for p in range(page, page + count))
    if covered != list(range(OLD_PAGES + 1, NEW_PAGES + 1)):
        raise SystemExit("appended pages are not covered exactly once")

    if BACKUP.exists():
        raise SystemExit("backup folder already exists, not overwriting it: %s" % BACKUP)
    (BACKUP / "b1-pages").mkdir(parents=True)
    shutil.copy2(CONFIG, BACKUP / "books.json")
    shutil.copy2(BOOKS_KT, BACKUP / "Books.kt")
    for item in ASSETS.glob("*.webp"):
        shutil.copy2(item, BACKUP / "b1-pages" / item.name)
    print("backup:", BACKUP)

    with fitz.open(NEW_PDF) as doc:
        if doc.page_count != NEW_PAGES:
            raise SystemExit("unexpected PDF page count: %d" % doc.page_count)
        # Sanity check: the same parameters must reproduce an existing page.
        existing = np.asarray(Image.open(ASSETS / "b1_0120.webp").convert("RGB"), dtype=np.float32)
        again = np.asarray(render_page(doc, OLD_PAGES - 1), dtype=np.float32)
        if existing.shape != again.shape:
            raise SystemExit("size mismatch on page 120: %s vs %s" % (existing.shape, again.shape))
        print("page 120 re-render mean abs diff vs app file: %.2f" % float(np.abs(existing - again).mean()))
        for number, _, page, count in ADDITIONS:
            for p in range(page, page + count):
                target = ASSETS / ("b1_%04d.webp" % p)
                if target.exists():
                    raise SystemExit("refusing to overwrite existing page image: %s" % target)
                render_page(doc, p - 1).save(target, "WEBP", quality=QUALITY, method=METHOD)
    print("rendered pages %d-%d" % (OLD_PAGES + 1, NEW_PAGES))

    for index, song in enumerate(book["songs"], start=1):
        song["no"] = "%03d" % index
    for number, title, page, count in ADDITIONS:
        book["songs"].append({"no": number, "title": title, "page": page, "pages": count, "scan": False})
    book["pages"] = NEW_PAGES
    book["desc"] = "%d 首 · 真实歌名与页码" % len(book["songs"])
    book["dataSource"] = {
        "kind": "bookmark_plus_reviewed_appendix",
        "rawDataFile": "tmp/songs_clean.json",
        "appendixFile": "docs/b1-directory-corrections.json",
    }
    text = json.dumps(config, ensure_ascii=False, indent=2).replace("\n", "\r\n") + "\r\n"
    CONFIG.write_bytes(text.encode("utf-8"))

    REVIEWED.write_text(
        json.dumps(
            {
                "book": "b1",
                "source": "西安北堂青年合唱团歌页.pdf（140 页，前 120 页与旧版一致）",
                "note": "第 121-140 页在 PDF 中没有书签，歌名与页数为逐页人工核对结果；原 64 首未改动。",
                "changes": [],
                "additions": [
                    {"no": n, "title": t, "page": p, "pages": c, "scan": False}
                    for n, t, p, c in ADDITIONS
                ],
            },
            ensure_ascii=False,
            indent=2,
        )
        + "\n",
        encoding="utf-8",
    )
    print("b1: %d songs, pages %d, desc %s" % (len(book["songs"]), book["pages"], book["desc"]))


if __name__ == "__main__":
    main()
