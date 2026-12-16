# -*- coding: utf-8 -*-
"""b8/b9/b10 目录歌名 vs 谱面顶部 OCR 比对，输出三档清单（ok/fuzzy/bad）。"""
import json, re, difflib, os
from opencc import OpenCC

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WS = r'C:\Users\Administrator\AppData\Local\Doubao\User Data\Default\.doubao\agent_mode\workspace\.sessions\38458826482916866\agents\m_0cwG8gwfkgc'

cc = OpenCC('t2s')

def norm(s):
    s = cc.convert(s or '')
    return ''.join(ch for ch in s if '\u4e00' <= ch <= '\u9fff' or ch.isalnum())

def core_title(bid, title):
    """从目录歌名里剥掉年段前缀、字母编号、答句尾巴，留核心名。"""
    t = title.strip()
    # b10: · 后是答句 OCR 垃圾，只取前段
    if bid == 'b10':
        t = re.split(r'[·•]', t)[0]
    # 剥 甲年/乙年/丙年
    t = re.sub(r'^[甲乙丙]年\s*', '', t)
    # 剥开头字母+数字编号（A1 / C24 / F10 / H26）
    t = re.sub(r'^[A-Za-z]\d+\s*', '', t)
    return t.strip()

def best_match(core, lines):
    t = norm(core)
    best = (0.0, '')
    if not t:
        return best
    for ln in lines:
        l = norm(ln)
        if not l or len(l) > 40:
            continue
        r = difflib.SequenceMatcher(None, t, l).ratio()
        if t in l or l in t:
            r = max(r, 0.95)
        if r > best[0]:
            best = (r, ln)
    return best

def main():
    cfg = json.load(open(os.path.join(ROOT, 'books.json'), encoding='utf-8'))
    ocr89 = {}
    if os.path.exists(os.path.join(ROOT, 'tmp', 'page_ocr_b8b9.json')):
        ocr89 = json.load(open(os.path.join(ROOT, 'tmp', 'page_ocr_b8b9.json'), encoding='utf-8'))
    b10_titles = json.load(open(os.path.join(WS, 'b10_score_titles.json'), encoding='utf-8'))

    report = {}
    for b in cfg['books']:
        bid = b['id']
        if bid not in ('b8', 'b9', 'b10'):
            continue
        ok, fuzzy, bad = [], [], []
        for i, s in enumerate(b['songs']):
            no = s['no']
            p = s['page']
            core = core_title(bid, s['title'])
            if bid == 'b10':
                lines = b10_titles.get('%04d' % p, []) or []
            else:
                lines = ocr89.get('%s:%d' % (bid, p), []) or []
            r, ln = best_match(core, lines)
            rec = (no, s['title'], core, p, s.get('pages', 1), round(r, 2), ln)
            if r >= 0.75:
                ok.append(rec)
            elif r >= 0.45:
                fuzzy.append(rec)
            else:
                bad.append(rec)
        report[bid] = dict(total=len(b['songs']), ok=ok, fuzzy=fuzzy, bad=bad)
        print('=== %s 共%d | 匹配%d 疑似%d 不符%d ===' %
              (bid, len(b['songs']), len(ok), len(fuzzy), len(bad)))

    json.dump(report, open(os.path.join(ROOT, 'tmp', 'audit_3books.json'), 'w', encoding='utf-8'),
              ensure_ascii=False, indent=1)

    # 文本清单
    lines_out = []
    for bid in ('b8', 'b9', 'b10'):
        r = report[bid]
        lines_out.append('## %s 共%d首 | 匹配%d 疑似%d 不符%d' %
                         (bid, r['total'], len(r['ok']), len(r['fuzzy']), len(r['bad'])))
        for tag, arr in (('不符', r['bad']), ('疑似', r['fuzzy'])):
            lines_out.append('### %s（%d）' % (tag, len(arr)))
            for rec in arr:
                no, title, core, p, pg, ratio, ln = rec
                lines_out.append('- no=%s p%d 目录《%s》 核心《%s》 best=%.2f 谱面=%r' %
                                 (no, p, title, core, ratio, ln))
        lines_out.append('')
    open(os.path.join(ROOT, 'docs', 'audit-3books.md'), 'w', encoding='utf-8').write('\n'.join(lines_out))
    print('WROTE docs/audit-3books.md, tmp/audit_3books.json')

if __name__ == '__main__':
    main()
