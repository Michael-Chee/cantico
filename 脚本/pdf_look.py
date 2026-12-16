# -*- coding: utf-8 -*-
"""Render whole PDF pages side by side for a quick look.
Usage: python pdf_look.py <pdf name in Desktop\歌本> <out name> <pages, e.g. 9,11,13-14> [zoom=1.2]"""
import sys
from pathlib import Path

import pymupdf
from PIL import Image

doc = pymupdf.open(Path(r"C:\Users\Administrator\Desktop\歌本") / sys.argv[1])
pages = []
for part in sys.argv[3].split(","):
    if "-" in part:
        a, b = part.split("-")
        pages += list(range(int(a), int(b) + 1))
    else:
        pages.append(int(part))
zoom = float(sys.argv[4]) if len(sys.argv) > 4 else 1.2
images = []
for number in pages:
    pix = doc[number - 1].get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), alpha=False)
    images.append(Image.frombytes("RGB", (pix.width, pix.height), pix.samples))
width = sum(i.width for i in images) + 12 * (len(images) - 1)
height = max(i.height for i in images)
sheet = Image.new("RGB", (width, height), (200, 60, 60))
x = 0
for image in images:
    sheet.paste(image, (x, 0))
    x += image.width + 12
sheet.save(Path(__file__).resolve().parent / "selfcheck" / (sys.argv[2] + ".jpg"), quality=80)
print(sheet.size)
