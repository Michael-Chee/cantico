# -*- coding: utf-8 -*-
"""Contact sheet of selected pages of one PDF, to see where the printed contents ends.
Usage: python pdf_sheet.py <pdf name> <first> <last> <out name>"""
import sys
from pathlib import Path

import pymupdf
from PIL import Image, ImageDraw

sys.stdout.reconfigure(encoding="utf-8")
FOLDER = Path(r"C:\Users\Administrator\Desktop\歌本")
OUT = Path(__file__).resolve().parent / "selfcheck" / "import_books"
name, first, last, tag = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), sys.argv[4]
COLS, CELL_W = 6, 255
doc = pymupdf.open(FOLDER / name)
numbers = list(range(first, last + 1))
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
    draw.text((x + 6, y + 5), "p%d" % number, fill="red")
    sheet.paste(crop, (x + 4, y + 20))
sheet.save(OUT / ("sheet_%s.jpg" % tag), quality=80)
print("saved", tag, sheet.size)
