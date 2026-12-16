# -*- coding: utf-8 -*-
import os, sys
import pymupdf
from PIL import Image, ImageDraw

sys.stdout.reconfigure(encoding="utf-8")
F2 = r"D:\Documents\xwechat_files\wxid_9uf67znb4ady22_430b\business\favorite\temp\3_圣教歌选.pdf"
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "hymn_pages")
os.makedirs(OUT, exist_ok=True)

start, end = int(sys.argv[1]), int(sys.argv[2])
cols, tw = 5, 300
thumbs = []
with pymupdf.open(F2) as d:
    for i in range(start - 1, min(end, d.page_count)):
        pm = d[i].get_pixmap(matrix=pymupdf.Matrix(0.5, 0.5), alpha=False)
        im = Image.frombytes("RGB", (pm.width, pm.height), pm.samples)
        th = int(im.height * tw / im.width)
        im = im.resize((tw, th))
        canvas = Image.new("RGB", (tw, th + 22), "white")
        canvas.paste(im, (0, 22))
        ImageDraw.Draw(canvas).text((4, 4), f"PDF p{i+1}", fill="red")
        thumbs.append(canvas)
rows = (len(thumbs) + cols - 1) // cols
th = max(t.height for t in thumbs)
sheet = Image.new("RGB", (cols * tw, rows * th), "white")
for k, t in enumerate(thumbs):
    sheet.paste(t, ((k % cols) * tw, (k // cols) * th))
path = os.path.join(OUT, f"sheet_{start}_{end}.jpg")
sheet.save(path, quality=80)
print("saved", path, sheet.size)
