# -*- coding: utf-8 -*-
"""Contact sheet of the appended pages of the new choir PDF (for reading titles only)."""
import os, sys
import pymupdf

sys.stdout.reconfigure(encoding="utf-8")
NEW = r"C:\Users\Administrator\Desktop\歌本\西安北堂青年合唱团歌页.pdf"
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "b1_new_pages")
os.makedirs(OUT, exist_ok=True)
with pymupdf.open(NEW) as d:
    print("bookmarks on pages >= 99:")
    for lvl, title, page in d.get_toc():
        if page >= 99:
            print("   ", lvl, title, page)
    for n in range(121, 141):
        p = d[n - 1]
        pm = p.get_pixmap(matrix=pymupdf.Matrix(1.2, 1.2), alpha=False)
        pm.save(os.path.join(OUT, f"p{n:03d}.png"))
        print(n, "text:", " ".join(p.get_text().split())[:60])
print("saved to", OUT)
