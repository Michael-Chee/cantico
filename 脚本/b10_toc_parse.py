# -*- coding: utf-8 -*-
"""解析 b10 目录页 OCR：按 y 聚类成行，按 x 分列（节日/咏号/答句/页码）。"""
import json, os, sys

WS = r'C:\Users\Administrator\AppData\Local\Doubao\User Data\Default\.doubao\agent_mode\workspace\.sessions\38458826482916866\agents\m_0cwG8gwfkgc'

def cluster_rows(boxes, tol=18):
    boxes = sorted(boxes, key=lambda b: (b['y'], b['x']))
    rows = []
    for b in boxes:
        placed = False
        for row in rows:
            if abs(row['y'] - b['y']) <= tol:
                row['items'].append(b)
                row['y'] = (row['y'] * (len(row['items']) - 1) + b['y']) / len(row['items'])
                placed = True
                break
        if not placed:
            rows.append({'y': b['y'], 'items': [b]})
    rows.sort(key=lambda r: r['y'])
    return rows

def col(x):
    if x < 500: return 'name'
    if x < 680: return 'psalm'
    if x < 1200: return 'answer'
    return 'page'

def main():
    toc = json.load(open(os.path.join(WS, 'toc_ocr.json'), encoding='utf-8'))
    pages = sorted(toc.keys(), key=lambda p: int(p[1:]))
    for pg in pages:
        rows = cluster_rows(toc[pg])
        print('==== %s (%d 行) ====' % (pg, len(rows)))
        for r in rows:
            cells = {'name': [], 'psalm': [], 'answer': [], 'page': []}
            for b in sorted(r['items'], key=lambda z: z['x']):
                cells[col(b['x'])].append(b['t'])
            line = ' | '.join('%s=%s' % (k, ' '.join(v)) for k, v in cells.items() if v)
            print('  y%4d  %s' % (round(r['y']), line))

if __name__ == '__main__':
    main()
