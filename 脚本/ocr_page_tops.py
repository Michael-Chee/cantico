# -*- coding: utf-8 -*-
"""OCR the top strip of every song page of a scanned songbook (to check titles against the contents).
Usage: python ocr_page_tops.py <pdf file name> <first page> <last page>
Writes import_top_ocr/<stem>_%04d.json = [x0, y0, x1, y1, text, score]; resumable."""
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE / "pylib"))
sys.stdout.reconfigure(encoding="utf-8")

import pymupdf  # noqa: E402
from rapidocr_onnxruntime import RapidOCR  # noqa: E402

FOLDER = Path(r"C:\Users\Administrator\Desktop\歌本")
OUT = HERE / "import_top_ocr"
name, first, last = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
worker, workers = (int(sys.argv[4]), int(sys.argv[5])) if len(sys.argv) > 5 else (0, 1)
OUT.mkdir(exist_ok=True)
engine = RapidOCR()
doc = pymupdf.open(FOLDER / name)
stem = Path(name).stem
for number in range(first, last + 1):
    if (number - first) % workers != worker:
        continue
    out = OUT / ("%s_%04d.json" % (stem, number))
    if out.is_file():
        continue
    page = doc[number - 1]
    rect = page.rect
    clip = pymupdf.Rect(rect.x0, rect.y0, rect.x1, rect.y0 + rect.height * 0.24)
    zoom = 1500 / clip.width
    pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), clip=clip, alpha=False)
    result, _ = engine(pix.tobytes("png"))
    boxes = [[box[0][0][0], box[0][0][1], box[0][2][0], box[0][2][1], box[1], float(box[2])] for box in (result or [])]
    out.write_text(json.dumps(boxes, ensure_ascii=False), encoding="utf-8")
    if number % 25 == 0:
        print(name, number, "/", last, flush=True)
doc.close()
print("ALL DONE", name, flush=True)
