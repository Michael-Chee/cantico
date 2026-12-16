# -*- coding: utf-8 -*-
"""b8 第二轮：结构调整（按谱面/用户拍板）。
- 8108 → 耶稣基督普世君王节（答唱咏 甲年）；8109 插图无谱，删除。
- 8044 用户拍板删除。
- 8045 谱面两首：祝福水（洗礼欢呼）/ 重宣圣洗誓愿（对经），拆成两条。
"""
import json, os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
cfg = json.load(open(os.path.join(ROOT, 'books.json'), encoding='utf-8'))
b = [x for x in cfg['books'] if x['id'] == 'b8'][0]
songs = b['songs']

by = {s['no']: s for s in songs}
assert by['8108']['title'] == '甲年 D27 常年期第三十四主日', by['8108']['title']
assert by['8109']['title'] == '甲年 耶稣基督普世君王节', by['8109']['title']
assert by['8044']['title'] == 'B16 八复活前夕守夜礼', by['8044']['title']
assert by['8045']['title'] == '祝福水欢呼重宣圣洗誓愿对经', by['8045']['title']

# 改名
by['8108']['title'] = '耶稣基督普世君王节（答唱咏 甲年）'
by['8045']['title'] = '复活前夕祝福水（洗礼欢呼）'

# 删除 8044、8109
songs[:] = [s for s in songs if s['no'] not in ('8044', '8109')]

# 8045 后插入第二首
idx = next(i for i, s in enumerate(songs) if s['no'] == '8045')
new_no = str(max(int(s['no']) for s in songs) + 1)
songs.insert(idx + 1, {
    'no': new_no,
    'title': '复活前夕重宣圣洗誓愿（对经）',
    'page': 63,
    'pages': 1,
    'scan': True,
})

json.dump(cfg, open(os.path.join(ROOT, 'books.json'), 'w', encoding='utf-8'),
          ensure_ascii=False, indent=1)
print('b8 现共 %d 首；新增条目 no=%s' % (len(songs), new_no))
for s in songs:
    if s['page'] in (62, 63, 128, 129):
        print(' ', s['no'], 'p%s' % s['page'], '《%s》' % s['title'])
