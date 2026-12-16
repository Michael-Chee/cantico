# -*- coding: utf-8 -*-
"""b8 第三轮：已看谱面核实的改名（单括号规则）。"""
import json, os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
cfg = json.load(open(os.path.join(ROOT, 'books.json'), encoding='utf-8'))
b = [x for x in cfg['books'] if x['id'] == 'b8'][0]

# no: (旧标题校验, 新标题)
plan = {
    '8027': ('A27 主显节', '主显节（三王来朝 · 答唱咏）'),
    '8053': ('B24 中华殉道诺圣节', '圣赵荣司铎及同伴殉道（答唱咏）'),
    '8132': ('乙年 E20 常年期第一主日', '主受洗日（答唱咏 乙年）'),
    '8187': ('丙年 G19 常年期第主日', '主受洗日（答唱咏 丙年）'),
    '8219': ('丙年 H25 常年期第三十四主日', '基督普世君王节（答唱咏 丙年）'),
    '8165': ('乙年 F24 常年期第三十四主日耶基督普世君王节', '基督普世君王节（答唱咏 乙年）'),
    '8209': ('丙年 H15 常年期第三十四主日', '常年期第二十四主日（答唱咏 丙年）'),
    '8050': ('B21 圣神降本日', '圣神降临（答唱咏）'),
    '8051': ('B22 圣神降临缝抒', '圣神降临（继抒咏）'),
    '8052': ('B23 基督圣体圣血节缝抒', '基督圣体圣血节（继抒咏）'),
    '8145': ('乙年 E2 常年期第十五1主日', '常年期第十五主日（答唱咏 乙年 · 1）'),
    '8146': ('乙年 F17 常年期第十五2主日', '常年期第十五主日（答唱咏 乙年 · 2）'),
}

by = {s['no']: s for s in b['songs']}
for no, (old, new) in plan.items():
    cur = by[no]['title']
    assert cur == old, '%s 标题不符：现《%s》，预期《%s》' % (no, cur, old)
    by[no]['title'] = new

json.dump(cfg, open(os.path.join(ROOT, 'books.json'), 'w', encoding='utf-8'),
          ensure_ascii=False, indent=1)
print('b8 第三轮改名 %d 条' % len(plan))
for no, (_, new) in plan.items():
    print(' ', no, '《%s》' % new)
