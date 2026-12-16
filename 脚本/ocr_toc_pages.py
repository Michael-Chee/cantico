# -*- coding: utf-8 -*-
"""OCR only the printed table-of-contents pages of the songbooks that have no text layer.
Saves text boxes (x0, y0, x1, y1, text, score) per page as JSON. Sequential, resumable."""
import io
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE / "pylib"))
sys.stdout.reconfigure(encoding="utf-8")

import pymupdf  # noqa: E402
from PIL import Image  # noqa: E402
from rapidocr_onnxruntime import RapidOCR  # noqa: E402

FOLDER = Path(r"C:\Users\Administrator\Desktop\歌本")
OUT = HERE / "import_toc_ocr"
RANGES = {  # book file -> (first, last) PDF pages of the printed table of contents
    "凤翔歌本.pdf": (3, 6),
    "天路妙音.pdf": (2, 14),
    "姜震圣咏曲集.pdf": (3, 10),
    "爱的旋律.pdf": (3, 17),
    "答唱咏--朱健仁.pdf": (9, 18),
}

OUT.mkdir(exist_ok=True)
engine = RapidOCR()
for name, (first, last) in RANGES.items():
    doc = pymupdf.open(FOLDER / name)
    for number in range(first, last + 1):
        out = OUT / ("%s_%03d.json" % (Path(name).stem, number))
        if out.is_file():
            continue
        page = doc[number - 1]
        zoom = 2200 / max(page.rect.width, page.rect.height)
        pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), alpha=False)
        result, _ = engine(pix.tobytes("png"))
        boxes = [[box[0][0][0], box[0][0][1], box[0][2][0], box[0][2][1], box[1], float(box[2])] for box in (result or [])]
        out.write_text(json.dumps(boxes, ensure_ascii=False), encoding="utf-8")
        print("ocr", Path(name).stem, number, len(boxes), flush=True)
    doc.close()
print("ALL DONE", flush=True)
