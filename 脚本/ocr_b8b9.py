# -*- coding: utf-8 -*-
"""只对 b8/b9 目录起始页做顶部 OCR；增量断点存档，输出 tmp/page_ocr_b8b9.json。"""
import os
os.environ.setdefault('OMP_NUM_THREADS', '1')
os.environ.setdefault('OMP_WAIT_POLICY', 'PASSIVE')
import json
from multiprocessing import Pool
from PIL import Image
import numpy as np

BASE = 'android/app/src/main/assets/scores'
BOOKS = ('b8', 'b9')
OUT = 'tmp/page_ocr_b8b9.json'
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
        if b['id'] in BOOKS:
            for s in b['songs']:
                pages.add((b['id'], s['page']))
    pages = sorted(pages)

    out = {}
    if os.path.exists(OUT):
        try:
            out = json.load(open(OUT, encoding='utf-8'))
            print('resume, cached:', len(out), flush=True)
        except Exception:
            out = {}
    todo = [p for p in pages if '%s:%d' % p not in out]
    print('total:', len(pages), 'todo:', len(todo), flush=True)

    done = 0
    with Pool(processes=2, initializer=init_worker) as pool:
        for k, lines in pool.imap_unordered(work, todo, chunksize=2):
            out[k] = lines
            done += 1
            if done % 10 == 0:
                json.dump(out, open(OUT, 'w', encoding='utf-8'), ensure_ascii=False)
                print('done', done, '/', len(todo), flush=True)
    json.dump(out, open(OUT, 'w', encoding='utf-8'), ensure_ascii=False)
    print('DONE', len(out), flush=True)

if __name__ == '__main__':
    main()
