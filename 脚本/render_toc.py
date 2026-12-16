# -*- coding: utf-8 -*-
"""Render table-of-contents pages as top / bottom halves for visual checking."""
import os, sys
import pymupdf
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")
F2 = r"D:\Documents\xwechat_files\wxid_9uf67znb4ady22_430b\business\favorite\temp\3_圣教歌选.pdf"
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "hymn_pages")
a, b = int(sys.argv[1]), int(sys.argv[2])
zoom = float(sys.argv[3]) if len(sys.argv) > 3 else 2.0
with pymupdf.open(F2) as d:
    for pno in range(a, b + 1):
        pm = d[pno - 1].get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), alpha=False)
        im = Image.frombytes("RGB", (pm.width, pm.height), pm.samples)
        h = im.height
        mid = h // 2
        for tag, box in (("a", (0, int(h * 0.05), im.width, mid + 60)), ("b", (0, mid - 60, im.width, int(h * 0.97)))):
            path = os.path.join(OUT, f"toc_{pno:03d}{tag}.png")
            im.crop(box).save(path)
            print("saved", path, box)
