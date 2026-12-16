# -*- coding: utf-8 -*-
"""OCR the 140 choir pages built into the app and list the large-print lines on each page."""
import json, statistics, sys
from multiprocessing import Pool
from pathlib import Path

HERE = Path(__file__).resolve().parent
PYLIB = str(HERE / "pylib")
ASSETS = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\android\app\src\main\assets\scores\b1")
OUT = HERE / "ocr_pages" / "b1.json"
_engine = None


def work(page):
    global _engine
    if _engine is None:
        sys.path.insert(0, PYLIB)
        from rapidocr_onnxruntime import RapidOCR
        _engine = RapidOCR()
    result, _ = _engine(str(ASSETS / ("b1_%04d.webp" % page)))
    boxes = []
    for box in (result or []):
        (x1, y1), _, (x2, y2), _ = [tuple(p) for p in box[0]]
        boxes.append([x1, y1, x2, y2, box[1], float(box[2])])
    return page, boxes


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    OUT.parent.mkdir(exist_ok=True)
    with Pool(6) as pool:
        pages = dict(pool.map(work, range(1, 141)))
    OUT.write_text(json.dumps(pages, ensure_ascii=False), encoding="utf-8")
    for page in range(1, 141):
        boxes = pages[page]
        if not boxes:
            print("p%d  (no text)" % page)
            continue
        bottom = max(b[3] for b in boxes)
        heights = [b[3] - b[1] for b in boxes]
        typical = statistics.median(heights)
        lines = []
        for x1, y1, x2, y2, text, score in boxes:
            if y1 < bottom * 0.42 and (y2 - y1) >= typical * 1.25 and len(text.strip()) >= 2:
                lines.append((round(y1), round((y2 - y1) / typical, 1), text.strip()))
        lines.sort()
        print("p%d  %s" % (page, "  |  ".join("%s(x%.1f)" % (t, r) for _, r, t in lines)))
