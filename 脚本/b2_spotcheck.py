# -*- coding: utf-8 -*-
"""Spot check: put a few hymnal pages side by side so their printed titles can be read."""
import sys
from pathlib import Path

from PIL import Image, ImageDraw

sys.stdout.reconfigure(encoding="utf-8")
ASSETS = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\android\app\src\main\assets\scores\b2")
OUT = Path(__file__).resolve().parent / "selfcheck" / "b2_spotcheck.png"
PAGES = [204, 561, 272, 138]

cells = []
for page in PAGES:
    image = Image.open(ASSETS / ("b2_%04d.webp" % page)).convert("RGB")
    image = image.crop((0, 0, image.width, int(image.height * 0.46)))
    scale = 760 / image.width
    image = image.resize((760, int(image.height * scale)))
    cell = Image.new("RGB", (770, image.height + 34), "white")
    cell.paste(image, (5, 30))
    ImageDraw.Draw(cell).text((8, 8), "pdf page %d" % page, fill="red")
    cells.append(cell)
top, bottom = cells[:2], cells[2:]
height = max(c.height for c in top) + max(c.height for c in bottom)
sheet = Image.new("RGB", (1540, height), "white")
sheet.paste(top[0], (0, 0))
sheet.paste(top[1], (770, 0))
offset = max(c.height for c in top)
sheet.paste(bottom[0], (0, offset))
sheet.paste(bottom[1], (770, offset))
sheet.save(OUT)
print("saved", OUT, sheet.size)
