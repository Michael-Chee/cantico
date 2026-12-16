# -*- coding: utf-8 -*-
"""Render only the top band of some PDF pages, stacked, for a quick check of page headers and titles.
Usage: python pdf_tops.py <pdf name> <out name> <pages, e.g. 63,118> [fraction=0.22]"""
import sys
from pathlib import Path

import pymupdf
from PIL import Image

HERE = Path(__file__).resolve().parent
doc = pymupdf.open(Path(r"C:\Users\Administrator\Desktop\歌本") / sys.argv[1])
fraction = float(sys.argv[4]) if len(sys.argv) > 4 else 0.22
images = []
for part in sys.argv[3].split(","):
    page = doc[int(part) - 1]
    rect = page.rect
    clip = pymupdf.Rect(rect.x0, rect.y0, rect.x1, rect.y0 + rect.height * fraction)
    zoom = 1800 / clip.width
    pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), clip=clip, alpha=False)
    images.append(Image.frombytes("RGB", (pix.width, pix.height), pix.samples))
width = max(i.width for i in images)
height = sum(i.height for i in images) + 14 * (len(images) - 1)
sheet = Image.new("RGB", (width, height), (200, 60, 60))
y = 0
for image in images:
    sheet.paste(image, (0, y))
    y += image.height + 14
sheet.save(HERE / "selfcheck" / (sys.argv[2] + ".jpg"), quality=85)
print(sheet.size)
