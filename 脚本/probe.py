# -*- coding: utf-8 -*-
import os, re, sys, json
import pymupdf

sys.stdout.reconfigure(encoding="utf-8")

F1 = r"D:\Documents\xwechat_files\wxid_9uf67znb4ady22_430b\business\favorite\temp\西安北堂青年合唱团歌页-20241127-Copy(1).pdf"
F2 = r"D:\Documents\xwechat_files\wxid_9uf67znb4ady22_430b\business\favorite\temp\3_圣教歌选.pdf"
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "hymn_pages")
os.makedirs(OUT, exist_ok=True)

print("########## FILE 1: full bookmark list")
with pymupdf.open(F1) as d:
    for t in d.get_toc():
        print("TOC", t)

print("########## FILE 1: first lines per page")
with pymupdf.open(F1) as d:
    for i, p in enumerate(d, start=1):
        lines = [l.strip() for l in p.get_text("text", sort=True).splitlines()]
        lines = [re.sub(r"\s+", " ", l) for l in lines]
        # drop lines that are mostly jianpu letters (a-z' ;) 
        keep = [l for l in lines if l and not re.fullmatch(r"[a-zA-Z'’;,.\s\d]+", l)]
        print(f"p{i:>3} imgs={len(p.get_images())} | " + " / ".join(keep[:4])[:110])

print("########## FILE 2: render first pages")
with pymupdf.open(F2) as d:
    for i in range(0, 14):
        pm = d[i].get_pixmap(matrix=pymupdf.Matrix(1.4, 1.4), alpha=False)
        path = os.path.join(OUT, f"hymn_p{i+1:03d}.png")
        pm.save(path)
        print("saved", path, pm.width, pm.height)
