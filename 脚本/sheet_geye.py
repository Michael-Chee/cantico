# -*- coding: utf-8 -*-
"""Contact sheets of the choir song-sheet PDF, for reading the title of every page."""
import os, sys
import pymupdf
from PIL import Image, ImageDraw

sys.stdout.reconfigure(encoding="utf-8")
F1 = r"D:\Documents\xwechat_files\wxid_9uf67znb4ady22_430b\business\favorite\temp\西安北堂青年合唱团歌页-20241127-Copy(1).pdf"
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "geye_pages")
os.makedirs(OUT, exist_ok=True)
start, end, per_row, rows, cw = (int(a) for a in sys.argv[1:6])
ch = int(cw * 1.45)
cells = []
with pymupdf.open(F1) as d:
    for i in range(start - 1, min(end, d.page_count)):
        pm = d[i].get_pixmap(matrix=pymupdf.Matrix(1, 1), alpha=False)
        im = Image.frombytes("RGB", (pm.width, pm.height), pm.samples)
        s = min(cw / im.width, (ch - 24) / im.height)
        im = im.resize((max(1, int(im.width * s)), max(1, int(im.height * s))), Image.LANCZOS)
        cell = Image.new("RGB", (cw, ch), "white")
        cell.paste(im, ((cw - im.width) // 2, 24))
        ImageDraw.Draw(cell).rectangle([0, 0, cw - 1, 22], fill="black")
        ImageDraw.Draw(cell).text((6, 5), f"PDF p{i+1}", fill="yellow")
        cells.append(cell)
sheet = Image.new("RGB", (per_row * cw, rows * ch), "#888888")
for k, c in enumerate(cells):
    sheet.paste(c, ((k % per_row) * cw, (k // per_row) * ch))
path = os.path.join(OUT, f"geye_{start:03d}.jpg")
sheet.save(path, quality=85)
print("saved", path, sheet.size)
