# -*- coding: utf-8 -*-
"""Re-OCR the top strip of pages whose header number was not recognised, at double resolution.
Usage: python ocr_tops_hi.py <pdf name> <first> <last>
Pages = those in range with no digit-only box in the top 20 units of import_top_ocr.
Writes import_top_ocr_hi/<stem>_%04d.json (coordinates halved back to the 1500 px basis)."""
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE / "pylib"))
sys.stdout.reconfigure(encoding="utf-8")

import pymupdf  # noqa: E402
from rapidocr_onnxruntime import RapidOCR  # noqa: E402

FOLDER = Path(r"C:\Users\Administrator\Desktop\歌本")
SRC = HERE / "import_top_ocr"
OUT = HERE / "import_top_ocr_hi"
name, first, last = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
OUT.mkdir(exist_ok=True)
stem = Path(name).stem
engine = RapidOCR()
doc = pymupdf.open(FOLDER / name)
done = 0
for number in range(first, last + 1):
    out = OUT / ("%s_%04d.json" % (stem, number))
    if out.is_file():
        continue
    src = SRC / ("%s_%04d.json" % (stem, number))
    boxes = json.loads(src.read_text(encoding="utf-8")) if src.is_file() else []
    if any(b[1] < 200 and re.fullmatch(r"\d{1,3}", b[4].strip()) for b in boxes):
        continue
    page = doc[number - 1]
    rect = page.rect
    clip = pymupdf.Rect(rect.x0, rect.y0, rect.x1, rect.y0 + rect.height * 0.12)
    zoom = 2 * 1500 / clip.width
    pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), clip=clip, alpha=False)
    result, _ = engine(pix.tobytes("png"))
    hi = [[box[0][0][0] / 2, box[0][0][1] / 2, box[0][2][0] / 2, box[0][2][1] / 2, box[1], float(box[2])]
          for box in (result or [])]
    out.write_text(json.dumps(hi, ensure_ascii=False), encoding="utf-8")
    done += 1
    print("hi", number, [b[4] for b in hi if b[1] < 60], flush=True)
doc.close()
print("DONE", done, flush=True)
