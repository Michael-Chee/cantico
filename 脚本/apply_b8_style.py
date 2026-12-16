# -*- coding: utf-8 -*-
"""b8 样式统一落地：仅转换 dry-run 判定 SAFE 的条目；REVIEW 不动并导出清单。"""
import json, os, re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
cfg = json.load(open(os.path.join(ROOT, 'books.json'), encoding='utf-8'))
b = [x for x in cfg['books'] if x['id'] == 'b8'][0]

YEAR = re.compile(r'(甲年|乙年|丙年)')
CODE = re.compile(r'^[甲乙丙]年?\s*[A-Z]\d+\s*')
CODE2 = re.compile(r'^[AB]\d+\s*')
SAFE = [
    re.compile(r'^常年期第.+主日$'), re.compile(r'^四旬期第.+主日$'),
    re.compile(r'^降临期第.+主日$'), re.compile(r'^复活期第.+主日$'),
    re.compile(r'^圣家节$'),
]

def norm(core):
    core = re.sub(r'(?<!复)活期', '复活期', core)
    core = core.replace('将跪期', '降临期').replace('将期', '降临期')
    core = core.replace('主白', '主日')
    return core.strip()

changed, review = [], []
for s in b['songs']:
    t = s['title']
    if '（' in t:
        continue
    year = YEAR.search(t); year = year.group(1) if year else ''
    rest = CODE2.sub('', CODE.sub('', t)).strip()
    rest = rest.replace(year, '').strip() if year else rest
    mver = re.search(r'([ABC])版', rest)
    new = None
    if mver and re.sub(r'\s*[ABC]版', '', rest).strip() == '阿肋路亚':
        new = '阿肋路亚（%s版）' % mver.group(1)
    else:
        core = norm(rest)
        if year and any(p.match(core) for p in SAFE):
            new = '%s（答唱咏 %s）' % (core, year)
    if new:
        if s['title'] != new:
            changed.append((s['no'], s['title'], new))
        s['title'] = new
    else:
        review.append((s['no'], s['page'], t, norm(rest)))

json.dump(cfg, open(os.path.join(ROOT, 'books.json'), 'w', encoding='utf-8'),
          ensure_ascii=False, indent=1)
print('落地 %d 条；REVIEW %d 条' % (len(changed), len(review)))
with open(os.path.join(ROOT, 'docs', 'b8-样式复核清单.md'), 'w', encoding='utf-8') as f:
    f.write('# b8 样式统一复核清单（未自动转换）\n\n')
    for no, page, old, core in review:
        f.write('- %s p%s 《%s》 核心=《%s》\n' % (no, page, old, core))
