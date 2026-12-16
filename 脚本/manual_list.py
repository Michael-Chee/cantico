# -*- coding: utf-8 -*-
"""生成需人工对照谱面原图核对的清单 docs/人工核对清单.md。"""
import json, os
from collections import Counter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
cfg = json.load(open(os.path.join(ROOT, 'books.json'), encoding='utf-8'))
rep = json.load(open(os.path.join(ROOT, 'tmp', 'audit_3books.json'), encoding='utf-8'))
ocr = json.load(open(os.path.join(ROOT, 'tmp', 'page_ocr_b8b9.json'), encoding='utf-8'))

NAME = {'b8': 'b8 姜震圣咏曲集', 'b9': 'b9 爱的旋律', 'b10': 'b10 答唱咏'}

def img(bid, p):
    return os.path.join(ROOT, 'android/app/src/main/assets/scores/%s/%s_%04d.webp' % (bid, bid, p))

out = ['# 需人工对照谱面原图核对的清单', '']
out.append('> 用法：每条给出目录现用名、谱面顶部 OCR（参考）和谱面图路径；请打开谱面图确认正确歌名后再回填 books.json。')
out.append('> b9 已剔除「一页多曲」造成的定位假不符；b10 存在页码串位，谱面图可能对不上，需结合页底年度编号定位。')
out.append('')

for bid in ('b8', 'b9', 'b10'):
    b = [x for x in cfg['books'] if x['id'] == bid][0]
    pc = Counter(s['page'] for s in b['songs'])
    r = rep[bid]
    out.append('## %s' % NAME[bid])

    def row(rec, tag):
        no, title, core, p, pg, ratio, ln = rec
        return '  - [%s] no=%s p%d 目录《%s》｜谱面OCR=%r\n    图：%s' % (tag, no, p, title, ln, img(bid, p))

    # 重点：不符
    bad = r['bad']
    if bid == 'b9':
        bad = [x for x in bad if pc[x[3]] == 1]
    out.append('### 重点：对不上（%d）' % len(bad))
    for rec in bad:
        out.append(row(rec, '不符'))
    out.append('')
    out.append('### 可能错字/部分匹配（%d）' % len(r['fuzzy']))
    for rec in r['fuzzy']:
        out.append(row(rec, '疑似'))
    out.append('')

open(os.path.join(ROOT, 'docs', '人工核对清单.md'), 'w', encoding='utf-8').write('\n'.join(out))
print('WROTE docs/人工核对清单.md')
for bid in ('b8', 'b9', 'b10'):
    b = [x for x in cfg['books'] if x['id'] == bid][0]
    pc = Counter(s['page'] for s in b['songs'])
    bad = rep[bid]['bad']
    if bid == 'b9':
        bad = [x for x in bad if pc[x[3]] == 1]
    print(bid, '重点不符', len(bad), '疑似', len(rep[bid]['fuzzy']))
