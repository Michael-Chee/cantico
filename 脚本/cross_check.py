# -*- coding: utf-8 -*-
"""不依赖 OCR：目录原始提取结果 vs books.json 逐条比对。"""
import json, re, difflib
cfg=json.load(open('books.json',encoding='utf-8'))
books={b['id']:b for b in cfg['books']}
snap=json.load(open('tmp/legacy_books_snapshot.json',encoding='utf-8'))
snaps={b['id']:b for b in snap['books']}

def norm(s): return ''.join(c for c in s if '\u4e00'<=c<='\u9fff' or c.isalnum())

print('===== 1. books.json vs v1.8 黄金样本（应完全一致）=====')
for bid,b in books.items():
    ss=snaps[bid]['songs']
    diffs=[]
    for i,(s,o) in enumerate(zip(b['songs'],ss)):
        no=str(i+1).zfill(3) if bid=='b1' else str(2001+i)
        for f in ['no','title','page','pages','scan']:
            got = (no if f=='no' else s.get('page') if f=='page' else s.get('pages',1) if f=='pages' else s.get(f, False if f=='scan' else ''))
            if got!=o[f]: diffs.append((no,s['title'],f,got,o[f]))
    print(bid,'diff条数',len(diffs)); [print('  ',d) for d in diffs[:10]]

print()
print('===== 2. b2 目录OCR原始(b2_toc2.json) vs books.json =====')
toc=json.load(open('tmp/b2_toc2.json',encoding='utf-8'))
b2=books['b2']['songs']
print('目录提取条数',len(toc),'配置条数',len(b2),'offset=',books['b2']['ocr']['offset'])
off=books['b2']['ocr']['offset']
title_diff=[]; page_diff=[]
for i,(t,s) in enumerate(zip(toc,b2)):
    if norm(t['title'])!=norm(s['title']):
        title_diff.append((2001+i,t['title'],s['title']))
    if t['page']+off!=s['page']:
        page_diff.append((2001+i,t['title'],t['page'],t['page']+off,s['page']))
print('歌名不一致:',len(title_diff),' 页码换算不一致:',len(page_diff))
for d in title_diff[:25]: print('  歌名 no=%s 目录原始《%s》 vs 配置《%s》'%d)
for d in page_diff[:25]: print('  页码 no=%s《%s》 目录p%d+13=%d vs 配置p%d'%d)

print()
print('===== 3. b1 书签清洗(songs_clean.json) vs books.json =====')
sc=json.load(open('tmp/songs_clean.json',encoding='utf-8'))
b1=books['b1']['songs']
print('书签条数',len(sc),'配置条数',len(b1))
td=[];pd=[]
for i,(t,s) in enumerate(zip(sc,b1)):
    if norm(t['title'])!=norm(s['title']): td.append((i+1,t['title'],s['title']))
    if t['page']!=s['page']: pd.append((i+1,t['title'],t['page'],s['page']))
print('歌名不一致',len(td),'页码不一致',len(pd))
for d in td[:20]: print('   ',d)
for d in pd[:20]: print('   ',d)
