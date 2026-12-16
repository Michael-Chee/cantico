# -*- coding: utf-8 -*-
"""从 PDF 书签提取 (标题, 页码)，多路径解析 + 单调性清洗，输出 Kotlin 歌单数据。"""
import sys, json, re
from pypdf import PdfReader
from pypdf.generic import IndirectObject, Destination

PDF = sys.argv[1]

def resolve_page(reader, dest, seen=None):
    """尽力把 destination 解析成 0-based 页码。"""
    if dest is None:
        return None
    if seen is None:
        seen = set()
    # 数组形式 [/Page /Fit]
    try:
        if isinstance(dest, Destination):
            page = dest.page
            if isinstance(page, IndirectObject):
                return page.idnum - 1  # 不可靠，仅兜底
    except Exception:
        pass
    if isinstance(dest, list) and dest:
        first = dest[0]
        if isinstance(first, IndirectObject):
            key = first.idnum
            if key in seen:
                return None
            seen.add(key)
            try:
                for i, p in enumerate(reader.pages):
                    if getattr(p, 'indirect_reference', None) and p.indirect_reference.idnum == key:
                        return i
            except Exception:
                pass
        elif isinstance(first, (int, float)):
            return int(first)
    # 字符串/名字 -> 命名目标
    if isinstance(dest, str):
        try:
            nd = reader.named_destinations.get(dest)
            if nd is not None:
                return resolve_page(reader, nd, seen)
        except Exception:
            pass
    return None

def walk(items, reader, depth=0, out=None):
    if out is None:
        out = []
    for it in items:
        if isinstance(it, list):
            walk(it, reader, depth + 1, out)
        else:
            title = getattr(it, 'title', str(it))
            page = None
            # 路径1: pypdf 官方
            try:
                page = reader.get_destination_page_number(it)
            except Exception:
                pass
            # 路径2: 直接读 /Dest
            if page is None:
                try:
                    raw = it.get_object().get('/Dest')
                    page = resolve_page(reader, raw)
                except Exception:
                    pass
            # 路径3: /A /D
            if page is None:
                try:
                    act = it.get_object().get('/A')
                    if act:
                        d = act.get_object().get('/D')
                        page = resolve_page(reader, d)
                except Exception:
                    pass
            out.append({'depth': depth, 'title': title, 'page': (page + 1) if page is not None else None})
    return out

reader = PdfReader(PDF)
entries = walk(reader.outline, reader)

# 过滤：只取叶子歌曲条目，去掉结构性/乱码条目
def clean_title(t):
    t = t.strip()
    t = re.sub(r'^\d+[\-－.]?\s*', '', t)      # 去前导编号
    t = t.strip('《》"\' ')
    t = re.sub(r'^合并[_－-]?\d+$', '', t).strip()
    return t

skip_words = ['页 1','页 2','页 3','太阳.pdf',' Francis歌谱.pdf','合并_1','合并_2','an','Ben','歌页','西安北堂合唱团歌页']
songs = []
for e in entries:
    t = clean_title(e['title'])
    if not t or t in skip_words:
        continue
    if t.startswith('页面从') or t.startswith('页 '):
        continue
    songs.append({'title': t, 'page': e['page'], 'raw': e['title']})

# 去重（按标题+页）
seen = set(); uniq = []
for s in songs:
    k = (s['title'], s['page'])
    if k in seen: continue
    seen.add(k); uniq.append(s)
songs = uniq

# 单调性修复：页码应递增；坏页码(如 p3)用前后有效值夹逼
valid = [s['page'] for s in songs if s['page'] is not None]
print('total leaf songs:', len(songs), '| with page:', len(valid), file=sys.stderr)

# 先标记异常：若某页码 <= 前一个有效页码，视为可疑
last = 0
for s in songs:
    p = s['page']
    if p is not None and p <= last:
        s['page'] = None
    elif p is not None:
        last = p

# 前向填充 + 后向填充缺失页码
known = [i for i,s in enumerate(songs) if s['page'] is not None]
for i in range(len(songs)):
    if songs[i]['page'] is not None:
        continue
    prev = [k for k in known if k < i]
    nxt = [k for k in known if k > i]
    if prev and nxt:
        a, b = prev[-1], nxt[0]
        pa, pb = songs[a]['page'], songs[b]['page']
        songs[i]['page'] = pa if (b - a) <= 1 else pa + (pb - pa) * (i - a) // (b - a)
    elif prev:
        songs[i]['page'] = songs[prev[-1]]['page']
    elif nxt:
        songs[i]['page'] = songs[nxt[0]]['page']

out = [{'title': s['title'], 'page': s['page']} for s in songs]
print(json.dumps(out, ensure_ascii=False, indent=1))
