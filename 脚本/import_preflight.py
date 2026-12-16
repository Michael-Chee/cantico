# -*- coding: utf-8 -*-
"""Pre-flight for importing the songbook folder:
   - APK / page-image weight, free disk space
   - is 圣教歌选.pdf the same as the b2 pages already in the app
   - contact sheet of the first pages of every book (to find its printed table of contents)
"""
import sys
from pathlib import Path

import pymupdf
from PIL import Image, ImageChops, ImageDraw, ImageStat

sys.stdout.reconfigure(encoding="utf-8")
FOLDER = Path(r"C:\Users\Administrator\Desktop\歌本")
APP = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook")
OUT = Path(__file__).resolve().parent / "selfcheck" / "import_books"
OUT.mkdir(parents=True, exist_ok=True)

APK = APP / "android/app/build/outputs/apk/debug/app-debug.apk"
if APK.is_file():
    print("APK now: %.1f MB" % (APK.stat().st_size / 1048576))
for book_id in ("b1", "b2"):
    files = list((APP / "android/app/src/main/assets/scores" / book_id).glob("*.webp"))
    if files:
        print("%s pages=%d avg=%.0f KB" % (book_id, len(files), sum(f.stat().st_size for f in files) / len(files) / 1024))
drive = __import__("shutil").disk_usage(APP)
print("free space on C: %.1f GB" % (drive.free / 1073741824))
drive_d = __import__("shutil").disk_usage("D:\\")
print("free space on D: %.1f GB" % (drive_d.free / 1073741824))

# --- 圣教歌选.pdf vs app b2 pages ---
doc = pymupdf.open(FOLDER / "圣教歌选.pdf")
diffs = []
for number in (1, 61, 138, 204, 333, 488, 601):
    page = doc[number - 1]
    zoom = 300 / page.rect.width
    pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), alpha=False)
    new = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
    old = Image.open(APP / "android/app/src/main/assets/scores/b2" / ("b2_%04d.webp" % number)).convert("RGB")
    old = old.resize(new.size, Image.LANCZOS)
    diffs.append(round(ImageStat.Stat(ImageChops.difference(new, old)).mean[0] + ImageStat.Stat(ImageChops.difference(new, old)).mean[1], 1))
print("圣教歌选.pdf vs app b2, mean channel difference per sample page:", diffs)
doc.close()

# --- first pages of every book ---
COLS, CELL_W, PER = 6, 255, 12
for path in sorted(FOLDER.glob("*.pdf")):
    if path.name in ("圣教歌选.pdf", "西安北堂青年合唱团歌页.pdf"):
        continue
    doc = pymupdf.open(path)
    numbers = list(range(1, min(PER, len(doc)) + 1))
    crops = []
    for number in numbers:
        page = doc[number - 1]
        zoom = (CELL_W - 8) / page.rect.width
        pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), alpha=False)
        crops.append(Image.frombytes("RGB", (pix.width, pix.height), pix.samples))
    doc.close()
    rows = (len(crops) + COLS - 1) // COLS
    cell_h = max(c.height for c in crops) + 22
    sheet = Image.new("RGB", (COLS * CELL_W, rows * cell_h), "white")
    draw = ImageDraw.Draw(sheet)
    for position, (number, crop) in enumerate(zip(numbers, crops)):
        x, y = (position % COLS) * CELL_W, (position // COLS) * cell_h
        draw.text((x + 6, y + 5), "%s p%d" % (path.stem[:6], number), fill="red")
        sheet.paste(crop, (x + 4, y + 20))
    out = OUT / ("first_%s.jpg" % path.stem)
    sheet.save(out, quality=80)
    print("saved", out.name, sheet.size)
