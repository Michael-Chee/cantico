# -*- coding: utf-8 -*-
"""OCR the table-of-contents pages of the hymnal and store raw boxes."""
import os, sys, json, time
BASE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(BASE, "pylib"))
sys.stdout.reconfigure(encoding="utf-8")
import pymupdf
import numpy as np
from rapidocr_onnxruntime import RapidOCR

F2 = r"D:\Documents\xwechat_files\wxid_9uf67znb4ady22_430b\business\favorite\temp\3_圣教歌选.pdf"
OUT = os.path.join(BASE, "hymn_pages")
engine = RapidOCR()
result = {}
with pymupdf.open(F2) as d:
    for pno in range(6, 14):
        pm = d[pno - 1].get_pixmap(matrix=pymupdf.Matrix(3, 3), alpha=False)
        img = np.frombuffer(pm.samples, dtype=np.uint8).reshape(pm.height, pm.width, 3)
        t0 = time.time()
        res, _ = engine(img)
        rows = []
        for box, text, score in (res or []):
            xs = [p[0] for p in box]; ys = [p[1] for p in box]
            rows.append([min(xs), min(ys), max(xs), max(ys), text, round(float(score), 3)])
        result[pno] = {"width": pm.width, "height": pm.height, "scale": 3, "rows": rows}
        print(f"PDF p{pno}: {len(rows)} boxes in {time.time()-t0:.1f}s")
with open(os.path.join(OUT, "toc_ocr.json"), "w", encoding="utf-8") as f:
    json.dump(result, f, ensure_ascii=False, indent=0)
print("done")
