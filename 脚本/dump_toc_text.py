# -*- coding: utf-8 -*-
"""Dump the text layer of the printed contents pages of the three songbooks that have one."""
import sys
from pathlib import Path

import pymupdf

sys.stdout.reconfigure(encoding="utf-8")
FOLDER = Path(r"C:\Users\Administrator\Desktop\歌本")
OUT = Path(__file__).resolve().parent / "import_toc_text"
OUT.mkdir(exist_ok=True)
RANGES = {"圣歌集.pdf": (5, 12), "天韵.pdf": (1, 10), "风中传爱（歌本）.pdf": (10, 18)}
for name, (first, last) in RANGES.items():
    doc = pymupdf.open(FOLDER / name)
    for number in range(first, last + 1):
        words = doc[number - 1].get_text("words")  # x0, y0, x1, y1, word, block, line, wordno
        words.sort(key=lambda item: (round(item[1] / 4), item[0]))
        (OUT / ("%s_%03d.txt" % (Path(name).stem, number))).write_text(
            "\n".join("%5.0f %5.0f %5.0f %5.0f  %s" % (w[0], w[1], w[2], w[3], w[4]) for w in words),
            encoding="utf-8")
    doc.close()
    print("dumped", name)
