# -*- coding: utf-8 -*-
"""并行 OCR：只处理目录里各首歌的起始页，提取页图上方实际印的文字。"""
import json, os, sys
from multiprocessing import Pool
from PIL import Image
import numpy as np

BASE = 'android/app/src/main/assets/scores'
_ocr = None

def init_worker():
    global _ocr
    from rapidocr_onnxruntime import RapidOCR
    _ocr = RapidOCR()

def work(item):
    prefix, page = item
    f = '%s/%s/%s_%04d.webp' % (BASE, prefix, prefix, page)
    try:
        im = Image.open(f).convert('RGB')
        w, h = im.size
        top = im.crop((0, 0, w, min(460, h)))
        res, _ = _ocr(np.array(top))
        return '%s:%d' % (prefix, page), [r[1] for r in (res or [])]
    except Exception as e:
        return '%s:%d' % (prefix, page), []

def main():
    cfg = json.load(open('books.json', encoding='utf-8'))
    pages = set()
    for b in cfg['books']:
        for s in b['songs']:
            pages.add((b['id'], s['page']))
    items = sorted(pages)
    print('pages to OCR:', len(items), flush=True)
    out = {}
    with Pool(processes=8, initializer=init_worker) as pool:
        for i, (k, lines) in enumerate(pool.imap_unordered(work, items, chunksize=4), 1):
            out[k] = lines
            if i % 50 == 0: print('done', i, flush=True)
    json.dump(out, open('tmp/page_ocr.json', 'w', encoding='utf-8'), ensure_ascii=False)
    print('DONE', len(out), flush=True)

if __name__ == '__main__':
    main()
