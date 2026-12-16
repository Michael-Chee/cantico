# -*- coding: utf-8 -*-
"""Render every page of a songbook PDF to WebP for the app.
Same settings as the pages already in the app: longest edge 1600 px, quality 75, method 4.
Usage: python render_book_pages.py <bookId> <pdf file name> [<bookId> <pdf file name> ...]
Skips pages that already exist, so it can be re-run."""
import sys
from pathlib import Path

import pymupdf
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")
FOLDER = Path(r"C:\Users\Administrator\Desktop\歌本")
ASSETS = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\android\app\src\main\assets\scores")
MAX_EDGE, QUALITY = 1600, 75

arguments = sys.argv[1:]
for book_id, file_name in zip(arguments[0::2], arguments[1::2]):
    target = ASSETS / book_id
    target.mkdir(parents=True, exist_ok=True)
    doc = pymupdf.open(FOLDER / file_name)
    done = 0
    for number in range(1, len(doc) + 1):
        out = target / ("%s_%04d.webp" % (book_id, number))
        if out.is_file() and out.stat().st_size > 0:
            continue
        page = doc[number - 1]
        zoom = MAX_EDGE / max(page.rect.width, page.rect.height)
        pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), alpha=False)
        image = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
        image.save(out, "WEBP", quality=QUALITY, method=4)
        done += 1
        if done % 100 == 0:
            print(book_id, number, "/", len(doc), flush=True)
    doc.close()
    total = sum(1 for _ in target.glob("*.webp"))
    size = sum(f.stat().st_size for f in target.glob("*.webp")) / 1048576
    print("DONE %s: pages=%d rendered now=%d total=%.0f MB" % (book_id, total, done, size), flush=True)
print("ALL DONE", flush=True)
