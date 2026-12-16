# -*- coding: utf-8 -*-
"""对全部内置页图 OCR 顶部区域，提取每页实际印的文字，供目录校对。"""
from rapidocr_onnxruntime import RapidOCR
from PIL import Image
import numpy as np, json, os, sys
ocr = RapidOCR()
BASE = 'android/app/src/main/assets/scores'
OUT = 'tmp/page_ocr.json'
data = {}
for prefix, total in [('b1', 120), ('b2', 601)]:
    for p in range(1, total + 1):
        f = '%s/%s/%s_%04d.webp' % (BASE, prefix, prefix, p)
        im = Image.open(f).convert('RGB')
        w, h = im.size
        # 歌名通常在页面上方；取上部 460px 兼顾一页多曲时靠下的第二个歌名
        top = im.crop((0, 0, w, min(460, h)))
        res, _ = ocr(np.array(top))
        lines = [r[1] for r in (res or [])]
        data['%s:%d' % (prefix, p)] = lines
        if p % 50 == 0:
            print('%s %d/%d' % (prefix, p, total), flush=True)
json.dump(data, open(OUT, 'w', encoding='utf-8'), ensure_ascii=False)
print('DONE', len(data), flush=True)
