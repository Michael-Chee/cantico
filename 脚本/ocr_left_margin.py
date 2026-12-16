# -*- coding: utf-8 -*-
"""OCR the left margin strip of every page to collect the song numbers printed there (天路妙音).
Usage: python ocr_left_margin.py <pdf name> <first> <last> [fraction=0.14]
Writes import_margin_ocr/<stem>_%04d.json = [[y0, text, score], ...]; resumable."""
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE / "pylib"))
sys.stdout.reconfigure(encoding="utf-8")

import pymupdf  # noqa: E402
from rapidocr_onnxruntime import RapidOCR  # noqa: E402

FOLDER = Path(r"C:\Users\Administrator\Desktop\歌本")
OUT = HERE / "import_margin_ocr"
name, first, last = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
fraction = float(sys.argv[4]) if len(sys.argv) > 4 else 0.14
OUT.mkdir(exist_ok=True)
stem = Path(name).stem
engine = RapidOCR()
doc = pymupdf.open(FOLDER / name)
for number in range(first, last + 1):
    out = OUT / ("%s_%04d.json" % (stem, number))
    if out.is_file():
        continue
    page = doc[number - 1]
    rect = page.rect
    clip = pymupdf.Rect(rect.x0, rect.y0, rect.x0 + rect.width * fraction, rect.y1)
    zoom = 3.0
    pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), clip=clip, alpha=False)
    result, _ = engine(pix.tobytes("png"))
    rows = [[box[0][0][1] / zoom, box[1], float(box[2])] for box in (result or [])]
    out.write_text(json.dumps(rows, ensure_ascii=False), encoding="utf-8")
    if number % 50 == 0:
        print(number, "/", last, flush=True)
doc.close()
print("ALL DONE", flush=True)
