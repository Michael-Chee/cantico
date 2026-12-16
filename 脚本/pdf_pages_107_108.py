# -*- coding: utf-8 -*-
"""Full view of two pages of the newest PDF where a song boundary is unclear."""
import sys
from pathlib import Path

import pymupdf
from PIL import Image, ImageDraw

sys.stdout.reconfigure(encoding="utf-8")
PDF = r"C:\Users\Administrator\Desktop\歌本\西安北堂青年合唱团歌页.pdf"
OUT = Path(__file__).resolve().parent / "selfcheck" / "latest_pdf" / "pages_107_108.jpg"
doc = pymupdf.open(PDF)
cells = []
for number in (107, 108):
    page = doc.load_page(number - 1)
    zoom = 760 / page.rect.width
    pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), alpha=False)
    image = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
    cell = Image.new("RGB", (770, image.height + 26), "white")
    cell.paste(image, (5, 24))
    ImageDraw.Draw(cell).text((8, 6), "page %d" % number, fill="red")
    cells.append(cell)
doc.close()
sheet = Image.new("RGB", (1540, max(c.height for c in cells)), "white")
sheet.paste(cells[0], (0, 0))
sheet.paste(cells[1], (770, 0))
sheet.save(OUT, quality=85)
print("saved", OUT, sheet.size)
