# -*- coding: utf-8 -*-
"""统计 OMR 识别结果里需要人工校对的问题点。"""
import sys, re

for path in sys.argv[1:]:
    text = open(path, encoding='utf-8').read()
    lines = text.splitlines()

    title = next((l[2:] for l in lines if l.startswith('T:')), '?')
    empty_voices = 0      # x x x 空声部小节行
    uncertain_lyrics = 0  # 含 / 的不确定歌词
    junk_meta = 0         # N:/I: 里的乱码字段
    voices = set()
    music_lines = 0

    for l in lines:
        m = re.match(r'V:(\d+)', l)
        if m: voices.add(m.group(1))
        if re.fullmatch(r'\s*(x\s+)+x\s*\|\s*\$', l) or l.strip().startswith('x x x'):
            empty_voices += 1
        if l.startswith('w:') and '/' in l:
            uncertain_lyrics += len(re.findall(r'/', l))
        if l.startswith(('N:', 'I:')) and re.search(r'[a-z]{3,}', l):
            junk_meta += 1
        if l and not l.startswith(('V:', 'w:', 'T:', 'C:', 'K:', 'M:', 'N:', 'I:', '%', 'X:')):
            music_lines += 1

    print('=== %s ===' % path.split('/')[-1])
    print('  识别歌名: %s' % title)
    print('  声部数: %s' % ','.join(sorted(voices)))
    print('  空声部小节行 (x x x): %d' % empty_voices)
    print('  不确定歌词标记 (/): %d' % uncertain_lyrics)
    print('  乱码元信息行 (N:/I:): %d' % junk_meta)
    print('  音乐行总数: %d' % music_lines)
    print()
