# -*- coding: utf-8 -*-
"""目录歌名 vs 歌页实际 OCR 文字 的校对，输出问题清单。"""
import json, re, difflib
BASE='.'
cfg=json.load(open('books.json',encoding='utf-8'))
pageocr=json.load(open('tmp/page_ocr.json',encoding='utf-8'))

def norm(s):
    """只保留中文/字母数字，去掉标点空格与常见调号。"""
    return ''.join(ch for ch in s if '\u4e00'<=ch<='\u9fff' or ch.isalnum())

def score(title, lines):
    """目录歌名与该页 OCR 各行的最佳相似度。"""
    t=norm(title)
    best=(0.0,'')
    for ln in lines:
        l=norm(ln)
        if not l or len(l)>40: continue
        r=difflib.SequenceMatcher(None,t,l).ratio()
        # 歌名被完整包含在某行里，直接判高
        if t and t in l: r=max(r,0.95)
        if r>best[0]: best=(r,ln)
    return best

for b in cfg['books']:
    bid=b['id']; songs=b['songs']
    ok=[]; fuzzy=[]; bad=[]
    for i,s in enumerate(songs):
        no=str(i+1).zfill(3) if bid=='b1' else str(2001+i)
        p=s['page']
        lines=pageocr.get('%s:%d'%(bid,p),[])
        r,ln=score(s['title'],lines)
        rec=(no,s['title'],p,s.get('pages',1),round(r,2),ln)
        if r>=0.75: ok.append(rec)
        elif r>=0.45: fuzzy.append(rec)
        else: bad.append(rec)
    print('=== %s: 共%d首 | 匹配%d 疑似错字/不符%d 完全不符%d ==='%(bid,len(songs),len(ok),len(fuzzy),len(bad)))
    print('  --- 完全不符（目录歌名在该页找不到）---')
    for r in bad[:60]: print('   no=%s p%d pages%d 《%s》 best=%.2f %r'%(r[0],r[2],r[3],r[1],r[4],r[5]))
    print('  --- 疑似错字/部分匹配 ---')
    for r in fuzzy[:60]: print('   no=%s p%d pages%d 《%s》 best=%.2f %r'%(r[0],r[2],r[3],r[1],r[4],r[5]))
