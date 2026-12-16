# -*- coding: utf-8 -*-
"""b8 第一批高置信错字回填：按 no 校验旧标题一致后替换。存疑条目不动。"""
import json, os, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
cfg = json.load(open(os.path.join(ROOT, 'books.json'), encoding='utf-8'))

# no -> (期望旧标题, 新标题)
PATCH = {
    '8027': ('A27 主麒节', 'A27 主显节'),
    '8008': ('A8 耶麒圣容', 'A8 耶稣圣容'),
    '8024': ('A24 耶苏圣诞节天明撒', 'A24 耶稣圣诞节天明弥撒'),
    '8057': ('甲年 C2 蒋期第二主日', '甲年 C2 将临期第二主日'),
    '8058': ('甲年 C3 将期第三主日', '甲年 C3 将临期第三主日'),
    '8059': ('甲年 C4 蒋归期第四主日', '甲年 C4 将临期第四主日'),
    '8061': ('甲年 C6 四旬期第主白', '甲年 C6 四旬期第一主日'),
    '8074': ('甲年 C18 耶圣心节', '甲年 C18 耶稣圣心节'),
    '8113': ('乙年 E1 将归期第主日', '乙年 E1 将临期第一主日'),
    '8114': ('乙年 E2 将归期第二主日', '乙年 E2 将临期第二主日'),
    '8115': ('乙年 E3 蒋归期第三主日', '乙年 E3 将临期第三主日'),
    '8116': ('乙年 E4 蒋跪期第四主', '乙年 E4 将临期第四主日'),
    '8170': ('丙年 G1 蒋归期第主日', '丙年 G1 将临期第一主日'),
    '8171': ('丙年 G2 蒋跪期第二主', '丙年 G2 将临期第二主日'),
    '8173': ('丙年 G4 蒋跪期第四主日', '丙年 G4 将临期第四主日'),
    '8196': ('丙年 常年期第→主日', '丙年 常年期第十一主日'),
    '8199': ('丙年 H7 常年期第十四主白', '丙年 H7 常年期第十四主日'),
}

book = [b for b in cfg['books'] if b['id'] == 'b8'][0]
changed, skipped = [], []
for s in book['songs']:
    no = str(s['no'])
    if no in PATCH:
        old, new = PATCH[no]
        if s['title'] == old:
            s['title'] = new
            changed.append((no, old, new))
        else:
            skipped.append((no, s['title'], old))

if skipped:
    print('!! 旧标题不匹配，未改：')
    for x in skipped:
        print('  ', x)
    sys.exit(1)

json.dump(cfg, open(os.path.join(ROOT, 'books.json'), 'w', encoding='utf-8'),
          ensure_ascii=False, indent=1)
print('已改 %d 条：' % len(changed))
for no, old, new in changed:
    print('  %s 《%s》→《%s》' % (no, old, new))
