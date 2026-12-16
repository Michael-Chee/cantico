# -*- coding: utf-8 -*-
"""OCR only the page-number strip of a contents column at high zoom (for 2-digit numbers the wide
pass missed). Coordinates are returned on the 1500 px-wide basis (UNIT = 10 px).
Usage: python ocr_toc_strip.py <pdf> <out json> <pages a-b,c> <x0 fraction> <x1 fraction>"""
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE / "pylib"))
sys.stdout.reconfigure(encoding="utf-8")

import pymupdf  # noqa: E402
from rapidocr_onnxruntime import RapidOCR  # noqa: E402

FOLDER = Path(r"C:\Users\Administrator\Desktop\歌本")
name, out_name, spec = sys.argv[1], sys.argv[2], sys.argv[3]
x0, x1 = float(sys.argv[4]), float(sys.argv[5])
pages = []
for part in spec.split(","):
    if "-" in part:
        a, b = part.split("-")
        pages += list(range(int(a), int(b) + 1))
    else:
        pages.append(int(part))
engine = RapidOCR()
doc = pymupdf.open(FOLDER / name)
result_all = {}
for number in pages:
    page = doc[number - 1]
    rect = page.rect
    clip = pymupdf.Rect(rect.x0 + rect.width * x0, rect.y0, rect.x0 + rect.width * x1, rect.y1)
    zoom = 4.0
    pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), clip=clip, alpha=False)
    result, _ = engine(pix.tobytes("png"))
    basis = 1500 / rect.width  # px per point on the 1500 px-wide basis
    rows = [[(clip.x0 + box[0][0][0] / zoom) * basis, (clip.x0 + box[0][2][0] / zoom) * basis,
             box[0][0][1] / zoom * basis, box[0][2][1] / zoom * basis, box[1]] for box in (result or [])]
    result_all[number] = rows
    print(number, [(round(r[2] / 10), r[4]) for r in rows if r[4].strip().isdigit()][:60], flush=True)
(Path(HERE) / out_name).write_text(json.dumps(result_all, ensure_ascii=False), encoding="utf-8")
doc.close()
