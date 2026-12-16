# -*- coding: utf-8 -*-
"""b8 样式统一：SAFE 自动转换，其余列 REVIEW。dry-run 不落盘。"""
import json, os, re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
cfg = json.load(open(os.path.join(ROOT, 'books.json'), encoding='utf-8'))
b = [x for x in cfg['books'] if x['id'] == 'b8'][0]

YEAR = re.compile(r'(甲年|乙年|丙年)')
CODE = re.compile(r'^[甲乙丙]年?\s*[A-Z]\d+\s*')
CODE2 = re.compile(r'^[AB]\d+\s*')

def norm(core):
    core = re.sub(r'(?<!复)活期', '复活期', core)
    core = core.replace('将跪期', '降临期').replace('将期', '降临期')
    core = core.replace('主白', '主日')
    return core.strip()

SAFE = [
    re.compile(r'^常年期第.+主日$'),
    re.compile(r'^四旬期第.+主日$'),
    re.compile(r'^降临期第.+主日$'),
    re.compile(r'^复活期第.+主日$'),
    re.compile(r'^圣家节$'),
]

safe, review = [], []
for s in b['songs']:
    t = s['title']
    if '（' in t:
        continue
    year = YEAR.search(t); year = year.group(1) if year else ''
    rest = CODE2.sub('', CODE.sub('', t)).strip()
    rest = rest.replace(year, '').strip() if year else rest
    mver = re.search(r'([ABC])版', rest)
    if mver:
        core = re.sub(r'\s*[ABC]版', '', rest).strip()
        new = '阿肋路亚（%s版）' % mver.group(1) if core == '阿肋路亚' else None
        if new:
            safe.append((s['no'], t, new)); continue
    core = norm(rest)
    if year and any(p.match(core) for p in SAFE):
        new = '%s（答唱咏 %s）' % (core, year)
        safe.append((s['no'], t, new))
    else:
        review.append((s['no'], s['page'], t, core))

print('SAFE 可自动统一 %d 条：' % len(safe))
for no, old, new in safe:
    print('  %s 《%s》 → 《%s》' % (no, old, new))
print('\nREVIEW 待人工核 %d 条：' % len(review))
for no, page, old, core in review:
    print('  %s p%s 《%s》 核心=《%s》' % (no, page, old, core))
