# -*- coding: utf-8 -*-
import os, sys
import pymupdf
sys.stdout.reconfigure(encoding="utf-8")
F1 = r"D:\Documents\xwechat_files\wxid_9uf67znb4ady22_430b\business\favorite\temp\西安北堂青年合唱团歌页-20241127-Copy(1).pdf"
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "geye_pages")
with pymupdf.open(F1) as d:
    for pno, name in ((20, "z_p020"), (64, "z_p064")):
        page = d[pno - 1]
        r = page.rect
        pm = page.get_pixmap(matrix=pymupdf.Matrix(2.4, 2.4), alpha=False,
                             clip=(0, r.height * 0.52, r.width, r.height * 0.80))
        pm.save(os.path.join(OUT, name + ".png"))
        print("saved", name, pm.width, pm.height)
