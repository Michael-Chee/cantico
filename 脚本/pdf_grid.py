# -*- coding: utf-8 -*-
"""Grid montage of the top part of several pages: python pdf_grid.py <pdf> <out> <pages a-b,c> [fraction=0.45] [cols=3] [width=600]"""
import sys
from pathlib import Path

import pymupdf
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
doc = pymupdf.open(Path(r"C:\Users\Administrator\Desktop\歌本") / sys.argv[1])
pages = []
for part in sys.argv[3].split(","):
    if "-" in part:
        a, b = part.split("-")
        pages += list(range(int(a), int(b) + 1))
    else:
        pages.append(int(part))
fraction = float(sys.argv[4]) if len(sys.argv) > 4 else 0.45
cols = int(sys.argv[5]) if len(sys.argv) > 5 else 3
width = int(sys.argv[6]) if len(sys.argv) > 6 else 600
tiles = []
for number in pages:
    page = doc[number - 1]
    rect = page.rect
    clip = pymupdf.Rect(rect.x0, rect.y0, rect.x1, rect.y0 + rect.height * fraction)
    zoom = width / clip.width
    pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), clip=clip, alpha=False)
    image = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
    ImageDraw.Draw(image).rectangle([0, 0, 70, 22], fill=(200, 40, 40))
    ImageDraw.Draw(image).text((4, 4), str(number), fill=(255, 255, 255))
    tiles.append(image)
rows = (len(tiles) + cols - 1) // cols
h = max(t.height for t in tiles)
sheet = Image.new("RGB", (cols * (width + 8), rows * (h + 8)), (120, 120, 120))
for index, tile in enumerate(tiles):
    sheet.paste(tile, ((index % cols) * (width + 8), (index // cols) * (h + 8)))
sheet.save(HERE / "selfcheck" / (sys.argv[2] + ".jpg"), quality=85)
print(sheet.size)
