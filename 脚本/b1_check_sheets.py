# -*- coding: utf-8 -*-
"""Contact sheets of the choir pages whose song layout needs a second look."""
import sys
from pathlib import Path

from PIL import Image, ImageDraw

sys.stdout.reconfigure(encoding="utf-8")
ASSETS = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\android\app\src\main\assets\scores\b1")
OUT = Path(__file__).resolve().parent / "selfcheck"
SHEETS = {"b1_check_1": [3, 4, 5, 6], "b1_check_2": [7, 10, 11, 40], "b1_check_3": [63, 64, 65, 66], "b1_check_4": [67, 68, 69, 100]}

for name, pages in SHEETS.items():
    cells = []
    for page in pages:
        image = Image.open(ASSETS / ("b1_%04d.webp" % page)).convert("RGB")
        image = image.crop((0, 0, image.width, int(image.height * 0.62)))
        scale = 760 / image.width
        image = image.resize((760, int(image.height * scale)))
        cell = Image.new("RGB", (770, image.height + 30), "white")
        cell.paste(image, (5, 28))
        ImageDraw.Draw(cell).text((8, 8), "page %d" % page, fill="red")
        cells.append(cell)
    top, bottom = cells[:2], cells[2:]
    offset = max(c.height for c in top)
    sheet = Image.new("RGB", (1540, offset + max(c.height for c in bottom)), "white")
    sheet.paste(top[0], (0, 0))
    sheet.paste(top[1], (770, 0))
    sheet.paste(bottom[0], (0, offset))
    sheet.paste(bottom[1], (770, offset))
    sheet.save(OUT / (name + ".jpg"), quality=85)
    print("saved", name, sheet.size)
