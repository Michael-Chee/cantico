# -*- coding: utf-8 -*-
"""Re-OCR contents pages at higher resolution (boxes are rescaled to the 2200 px basis used elsewhere).
Usage: python ocr_toc_hi.py <pdf name> <first> <last>"""
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE / "pylib"))
sys.stdout.reconfigure(encoding="utf-8")

import pymupdf  # noqa: E402
from rapidocr_onnxruntime import RapidOCR  # noqa: E402

FOLDER = Path(r"C:\Users\Administrator\Desktop\歌本")
OUT = HERE / "import_toc_ocr_hi"
name, first, last = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
OUT.mkdir(exist_ok=True)
engine = RapidOCR()
doc = pymupdf.open(FOLDER / name)
stem = Path(name).stem
for number in range(first, last + 1):
    out = OUT / ("%s_%03d.json" % (stem, number))
    if out.is_file():
        continue
    page = doc[number - 1]
    zoom = 3300 / max(page.rect.width, page.rect.height)
    pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), alpha=False)
    result, _ = engine(pix.tobytes("png"))
    boxes = [[box[0][0][0] / 1.5, box[0][0][1] / 1.5, box[0][2][0] / 1.5, box[0][2][1] / 1.5, box[1], float(box[2])]
             for box in (result or [])]
    out.write_text(json.dumps(boxes, ensure_ascii=False), encoding="utf-8")
    print("ocr", name, number, len(boxes), flush=True)
doc.close()
print("ALL DONE", flush=True)
