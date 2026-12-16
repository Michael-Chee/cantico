# -*- coding: utf-8 -*-
"""OCR whole pages (for books whose pages hold several songs and have no page numbers).
Usage: python ocr_full_pages.py <pdf name> <first> <last> [zoom=2.0]
Writes import_full_ocr/<stem>_%04d.json = [x0, y0, x1, y1, text, score] in page points; resumable."""
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE / "pylib"))
sys.stdout.reconfigure(encoding="utf-8")

import pymupdf  # noqa: E402
from rapidocr_onnxruntime import RapidOCR  # noqa: E402

FOLDER = Path(r"C:\Users\Administrator\Desktop\歌本")
OUT = HERE / "import_full_ocr"
name, first, last = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
zoom = float(sys.argv[4]) if len(sys.argv) > 4 else 2.0
OUT.mkdir(exist_ok=True)
stem = Path(name).stem
engine = RapidOCR()
doc = pymupdf.open(FOLDER / name)
for number in range(first, last + 1):
    out = OUT / ("%s_%04d.json" % (stem, number))
    if out.is_file():
        continue
    page = doc[number - 1]
    pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), alpha=False)
    result, _ = engine(pix.tobytes("png"))
    boxes = [[box[0][0][0] / zoom, box[0][0][1] / zoom, box[0][2][0] / zoom, box[0][2][1] / zoom, box[1], float(box[2])]
             for box in (result or [])]
    out.write_text(json.dumps(boxes, ensure_ascii=False), encoding="utf-8")
    print("full", number, len(boxes), flush=True)
doc.close()
print("ALL DONE", flush=True)
