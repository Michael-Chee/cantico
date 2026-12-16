# -*- coding: utf-8 -*-
"""b9 复核清单：按页码分组，单列页的疑似/不符才是真候选；多曲页多为定位偏移。"""
import json, re, difflib, os, collections
from opencc import OpenCC

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
cc = OpenCC('t2s')

def norm(s):
    s = cc.convert(s or '')
    return ''.join(ch for ch in s if '\u4e00' <= ch <= '\u9fff' or ch.isalnum())

def core(title):
    t = title.strip()
    t = re.sub(r'（.*?）', '', t)          # 剥体裁/编号括号
    t = re.sub(r'^[甲乙丙]年\s*', '', t)
    t = re.sub(r'^[A-Za-z]\d+\s*', '', t)
    return t.strip()

cfg = json.load(open(os.path.join(ROOT, 'books.json'), encoding='utf-8'))
ocr = json.load(open(os.path.join(ROOT, 'tmp', 'page_ocr_b8b9.json'), encoding='utf-8'))
b9 = [x for x in cfg['books'] if x['id'] == 'b9'][0]
by_page = collections.defaultdict(list)
for s in b9['songs']:
    by_page[s['page']].append(s)

real, multi = [], []
for s in b9['songs']:
    p = s['page']
    c = core(s['title'])
    lines = ocr.get('b9:%d' % p, []) or []
    best = (0.0, '')
    for ln in lines:
        l = norm(ln)
        if not l or len(l) > 40:
            continue
        r = difflib.SequenceMatcher(None, norm(c), l).ratio()
        if norm(c) in l or l in norm(c):
            r = max(r, 0.95)
        if r > best[0]:
            best = (r, ln)
    if best[0] >= 0.75:
        continue
    rec = (s['no'], p, s['title'], c, round(best[0], 2), best[1], len(by_page[p]))
    (multi if len(by_page[p]) > 1 else real).append(rec)

print('单列页真候选 %d；多曲页偏移候选 %d' % (len(real), len(multi)))
print('\n=== 单列页（需逐张看谱面）===')
for no, p, t, c, r, ln, n in real:
    print('%s p%d 《%s》 核心《%s》 %.2f 谱面=%r' % (no, p, t, c, r, ln))

json.dump({'real': real, 'multi': multi},
          open(os.path.join(ROOT, 'tmp', 'b9_recheck.json'), 'w', encoding='utf-8'),
          ensure_ascii=False, indent=1)
