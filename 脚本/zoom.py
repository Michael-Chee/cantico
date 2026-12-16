# -*- coding: utf-8 -*-
"""Zoom into a few hard-to-read spots for confirmation."""
import os, sys
import pymupdf
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")
F2 = r"D:\Documents\xwechat_files\wxid_9uf67znb4ady22_430b\business\favorite\temp\3_圣教歌选.pdf"
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "hymn_pages")

# (pdf page, zoom, clip rect in points or None, name)
jobs = [
    (6, 5, (40, 320, 290, 365), "zoom_kang"),
    (6, 4, (285, 510, 550, 545), "zoom_ti"),
    (6, 4, (285, 522, 550, 560), "zoom_yue"),
    (59, 1.6, None, "check_p046"),
    (599, 1.3, None, "check_p586"),
    (601, 1.3, None, "check_last"),
]
with pymupdf.open(F2) as d:
    for pno, z, clip, name in jobs:
        page = d[pno - 1]
        pm = page.get_pixmap(matrix=pymupdf.Matrix(z, z), alpha=False, clip=clip)
        path = os.path.join(OUT, name + ".png")
        pm.save(path)
        print("saved", path, pm.width, pm.height)
