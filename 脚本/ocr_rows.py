# -*- coding: utf-8 -*-
"""Print an OCR'd contents page as rows (boxes on the same baseline joined with " | "), for inspection.
Usage: python ocr_rows.py <json name stem> [max rows]"""
import json
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).resolve().parent
name = sys.argv[1]
limit = int(sys.argv[2]) if len(sys.argv) > 2 else 80
boxes = json.loads((HERE / "import_toc_ocr" / (name + ".json")).read_text(encoding="utf-8"))
rows = []
for box in sorted(boxes, key=lambda item: item[1]):
    for row in rows:
        if abs(row[0][1] - box[1]) <= 12:
            row.append(box)
            break
    else:
        rows.append([box])
for row in rows[:limit]:
    row.sort(key=lambda item: item[0])
    print("  ".join("%s@%d" % (item[4], item[0] / 10) for item in row))
