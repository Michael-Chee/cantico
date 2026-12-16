# -*- coding: utf-8 -*-
"""汇总 audit_3books.json，按可信度分层输出核对报告 docs/核对报告.md。"""
import json, os, re
from collections import Counter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
cfg = json.load(open(os.path.join(ROOT, 'books.json'), encoding='utf-8'))
rep = json.load(open(os.path.join(ROOT, 'tmp', 'audit_3books.json'), encoding='utf-8'))
ocr = json.load(open(os.path.join(ROOT, 'tmp', 'page_ocr_b8b9.json'), encoding='utf-8'))

BOOK_NAME = {'b8': 'b8 姜震圣咏曲集', 'b9': 'b9 爱的旋律', 'b10': 'b10 答唱咏'}

lines = ['# 三本歌本 歌名核对报告（谱面 vs 目录 books.json）', '']
lines.append('> 方法：谱面顶部 OCR 与目录歌名做简繁归一化相似度匹配。≥0.75 匹配，0.45–0.75 疑似，<0.45 不符。')
lines.append('> 注意：OCR 与扫描件均有噪音，下列「疑似/不符」均需对照谱面原图逐条确认后再改 books.json。')
lines.append('')

for bid in ('b8', 'b9', 'b10'):
    b = [x for x in cfg['books'] if x['id'] == bid][0]
    songs = b['songs']
    page_count = Counter(s['page'] for s in songs)
    r = rep[bid]
    lines.append('## %s（共 %d 首）' % (BOOK_NAME[bid], len(songs)))
    lines.append('- 匹配 %d ｜ 疑似错字 %d ｜ 不符 %d' % (len(r['ok']), len(r['fuzzy']), len(r['bad'])))

    # 不符再分层
    empty, single, multi = [], [], []
    for rec in r['bad']:
        no, title, core, p, pg, ratio, ln = rec
        key = '%s:%d' % (bid, p)
        if bid in ('b8', 'b9') and not ocr.get(key):
            empty.append(rec)
        elif page_count[p] > 1:
            multi.append(rec)
        else:
            single.append(rec)
    lines.append('- 不符分层：单曲页真不符 %d ｜ 同页多曲（多为定位/假不符）%d ｜ 顶部未取到歌名 %d' % (len(single), len(multi), len(empty)))
    lines.append('')

    def fmt(rec):
        no, title, core, p, pg, ratio, ln = rec
        return '  - no=%s p%d 目录《%s》 best=%.2f 谱面=%r' % (no, p, title, ratio, ln)

    lines.append('### 疑似错字/部分匹配（优先对照原图）')
    for rec in r['fuzzy']:
        lines.append(fmt(rec))
    lines.append('')
    lines.append('### 单曲页不符（重点核对）')
    for rec in single:
        lines.append(fmt(rec))
    lines.append('')
    lines.append('### 同页多曲 / 未取到歌名（定位问题为主，暂缓）')
    for rec in multi[:80]:
        lines.append(fmt(rec))
    for rec in empty[:80]:
        lines.append(fmt(rec))
    lines.append('')

open(os.path.join(ROOT, 'docs', '核对报告.md'), 'w', encoding='utf-8').write('\n'.join(lines))
print('WROTE docs/核对报告.md, 行数', len(lines))
for bid in ('b8', 'b9', 'b10'):
    print(bid, 'ok/fuzzy/bad =', len(rep[bid]['ok']), len(rep[bid]['fuzzy']), len(rep[bid]['bad']))
