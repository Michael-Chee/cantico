# -*- coding: utf-8 -*-
"""b9 系列编号括号化：同一基础名出现多个编号才算系列，"X n" → "X（n）"。单首带数字不动。"""
import json, os, re
from collections import defaultdict

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
cfg = json.load(open(os.path.join(ROOT, 'books.json'), encoding='utf-8'))
b = [x for x in cfg['books'] if x['id'] == 'b9'][0]

groups = defaultdict(list)
for s in b['songs']:
    m = re.match(r'^(.*?)\s*(\d+)\s*$', s['title'])
    if m:
        groups[m.group(1).strip()].append(s)
multi = {k for k, v in groups.items() if len(v) > 1}

changed = []
for s in b['songs']:
    m = re.match(r'^(.*?)\s*(\d+)\s*$', s['title'])
    if not m:
        continue
    base, dig = m.group(1).strip(), m.group(2)
    if base not in multi:
        continue
    new = '%s（%s）' % (base, dig)
    if s['title'] != new:
        changed.append((s['no'], s['title'], new))
        s['title'] = new

json.dump(cfg, open(os.path.join(ROOT, 'books.json'), 'w', encoding='utf-8'),
          ensure_ascii=False, indent=1)
print('b9 系列括号化 %d 条：' % len(changed))
for no, old, new in changed:
    print('  %s 《%s》→《%s》' % (no, old, new))
