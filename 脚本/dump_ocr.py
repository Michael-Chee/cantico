# -*- coding: utf-8 -*-
import os, sys, json, re
BASE = os.path.dirname(os.path.abspath(__file__))
sys.stdout.reconfigure(encoding="utf-8")
data = json.load(open(os.path.join(BASE, "hymn_pages", "toc_ocr.json"), encoding="utf-8"))
for pno in sorted(data, key=int):
    print("=========== PDF page", pno, data[pno]["width"], data[pno]["height"])
    for r in sorted(data[pno]["rows"], key=lambda r: (round(r[1] / 25), r[0])):
        print(f"  y={r[1]:>5.0f} x={r[0]:>5.0f}-{r[2]:>5.0f} s={r[5]:<5} {r[4]}")
