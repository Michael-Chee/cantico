# -*- coding: utf-8 -*-
"""Lower 66% of pages 73-120 of the newest PDF, 8 pages per sheet."""
import sys
from pathlib import Path

import pymupdf
from PIL import Image, ImageDraw

sys.stdout.reconfigure(encoding="utf-8")
PDF = r"C:\Users\Administrator\Desktop\歌本\西安北堂青年合唱团歌页.pdf"
OUT_DIR = Path(__file__).resolve().parent / "selfcheck" / "latest_pdf"
START, END = (int(sys.argv[1]), int(sys.argv[2])) if len(sys.argv) > 2 else (73, 120)
TAG = sys.argv[3] if len(sys.argv) > 3 else "lower"
PER_SHEET, COLS, CELL_W = 8, 4, 385

doc = pymupdf.open(PDF)
index = START
while index <= END:
    numbers = list(range(index, min(index + PER_SHEET, END + 1)))
    crops = []
    for number in numbers:
        page = doc.load_page(number - 1)
        rect = page.rect
        clip = pymupdf.Rect(rect.x0, rect.y0 + rect.height * 0.34, rect.x1, rect.y1)
        zoom = (CELL_W - 8) / clip.width
        pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), clip=clip, alpha=False)
        crops.append(Image.frombytes("RGB", (pix.width, pix.height), pix.samples))
    rows = (len(crops) + COLS - 1) // COLS
    cell_h = max(c.height for c in crops) + 24
    sheet = Image.new("RGB", (COLS * CELL_W, rows * cell_h), "white")
    draw = ImageDraw.Draw(sheet)
    for position, (number, crop) in enumerate(zip(numbers, crops)):
        x = (position % COLS) * CELL_W
        y = (position // COLS) * cell_h
        draw.text((x + 6, y + 6), "page %d" % number, fill="red")
        sheet.paste(crop, (x + 4, y + 22))
    out = OUT_DIR / ("%s_%03d.jpg" % (TAG, numbers[0]))
    sheet.save(out, quality=82)
    print("saved", out.name, sheet.size)
    index += PER_SHEET
