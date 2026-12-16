# -*- coding: utf-8 -*-
"""Title strips for every page of the newest choir PDF, rendered from the PDF itself."""
import sys
from pathlib import Path

import pymupdf
from PIL import Image, ImageDraw

sys.stdout.reconfigure(encoding="utf-8")
PDF = r"C:\Users\Administrator\Desktop\歌本\西安北堂青年合唱团歌页.pdf"
OUT = Path(__file__).resolve().parent / "selfcheck" / "latest_pdf"
OUT.mkdir(parents=True, exist_ok=True)
PER_SHEET, COLS, CELL_W = 9, 3, 510

doc = pymupdf.open(PDF)
strips = []
for index in range(doc.page_count):
    page = doc.load_page(index)
    zoom = (CELL_W * 2) / page.rect.width
    pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), alpha=False)
    image = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
    image = image.crop((0, 0, image.width, int(image.height * 0.36)))
    image = image.resize((CELL_W, max(1, int(image.height / 2))))
    cell = Image.new("RGB", (CELL_W + 4, image.height + 22), "white")
    cell.paste(image, (2, 20))
    ImageDraw.Draw(cell).text((4, 4), "p%d" % (index + 1), fill="red")
    strips.append(cell)
doc.close()

for start in range(0, len(strips), PER_SHEET):
    group = strips[start:start + PER_SHEET]
    rows = [group[i:i + COLS] for i in range(0, len(group), COLS)]
    height = sum(max(c.height for c in row) for row in rows)
    sheet = Image.new("RGB", ((CELL_W + 4) * COLS, height), "white")
    y = 0
    for row in rows:
        for column, cell in enumerate(row):
            sheet.paste(cell, (column * (CELL_W + 4), y))
        y += max(c.height for c in row)
    name = "latest_%03d" % (start + 1)
    sheet.save(OUT / (name + ".jpg"), quality=84)
    print("saved", name, "pages %d-%d" % (start + 1, start + len(group)), sheet.size)
print("pdf pages:", len(strips))
