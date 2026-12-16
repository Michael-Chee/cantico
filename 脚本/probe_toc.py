# -*- coding: utf-8 -*-
"""Probe contents-page OCR boxes: python probe_toc.py <stem> <first> <last> [dump first N boxes of first page]"""
import sys
from scan_helpers import load, parse_columns, UNIT

sys.stdout.reconfigure(encoding="utf-8")
stem, first, last = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
dump = int(sys.argv[4]) if len(sys.argv) > 4 else 0
for number in range(first, last + 1):
    boxes = load(stem, number)
    if dump and number == first:
        for b in sorted(boxes, key=lambda b: (b[1], b[0]))[:dump]:
            print("  x=%5.1f..%5.1f y=%5.1f  %s" % (b[0] / UNIT, b[2] / UNIT, b[1] / UNIT, b[4]))
    xs = sorted({round(b[0] / UNIT / 10) * 10 for b in boxes})
    print(number, len(boxes), "x-buckets:", xs[:16])
