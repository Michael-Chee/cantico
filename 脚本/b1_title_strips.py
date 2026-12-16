# -*- coding: utf-8 -*-
"""Title strips for choir pages 69-120 (the part that was mostly missing from the directory)."""
import sys
from pathlib import Path

from PIL import Image, ImageDraw

sys.stdout.reconfigure(encoding="utf-8")
ASSETS = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\android\app\src\main\assets\scores\b1")
OUT = Path(__file__).resolve().parent / "selfcheck"
PAGES = list(range(69, 121))

for index in range(0, len(PAGES), 6):
    group = PAGES[index:index + 6]
    cells = []
    for page in group:
        image = Image.open(ASSETS / ("b1_%04d.webp" % page)).convert("RGB")
        image = image.crop((0, 0, image.width, int(image.height * 0.34)))
        scale = 510 / image.width
        image = image.resize((510, int(image.height * scale)))
        cell = Image.new("RGB", (514, image.height + 22), "white")
        cell.paste(image, (2, 20))
        ImageDraw.Draw(cell).text((4, 4), "p%d" % page, fill="red")
        cells.append(cell)
    rows = [cells[:3], cells[3:]]
    height = max(c.height for c in rows[0]) + (max(c.height for c in rows[1]) if rows[1] else 0)
    sheet = Image.new("RGB", (1542, height), "white")
    y = 0
    for row in rows:
        if not row:
            continue
        for column, cell in enumerate(row):
            sheet.paste(cell, (column * 514, y))
        y += max(c.height for c in row)
    name = "b1_t_%03d" % group[0]
    sheet.save(OUT / (name + ".jpg"), quality=82)
    print("saved", name, group, sheet.size)
