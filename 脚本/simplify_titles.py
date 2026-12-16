# -*- coding: utf-8 -*-
"""繁简通用：把 books.json 里所有歌名统一成简体显示，并生成 App 内搜索用的繁→简字表（Kotlin）。
字表来自 zhconv 的 zh2Hans（只取单个汉字 → 单个汉字的映射，不含标点）。
Usage: python simplify_titles.py   （会先备份 books.json 到 工程\tmp\backup-before-import\）"""
import json
import shutil
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).resolve().parent
ROOT = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook")
CONFIG = ROOT / "books.json"
KT_DIR = ROOT / "android" / "app" / "src" / "main" / "java" / "com" / "choir" / "songbook"

sys.path.insert(0, str(HERE / "pylib"))
table = json.loads((HERE / "pylib" / "zhconv" / "zhcdict.json").read_text(encoding="utf-8"))["zh2Hans"]
MAP = {k: v for k, v in table.items() if len(k) == 1 and len(v) == 1 and 0x3400 <= ord(k) <= 0x9FFF}
(HERE / "import_toc" / "t2s_map.json").write_text(json.dumps(MAP, ensure_ascii=False), encoding="utf-8")


def simplify(text: str) -> str:
    return "".join(MAP.get(c, c) for c in text)


def main():
    backup = ROOT / "tmp" / "backup-before-import" / "books-before-t2s.json"
    backup.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(CONFIG, backup)
    config = json.loads(CONFIG.read_text(encoding="utf-8"))
    changed = 0
    for book in config["books"]:
        count = 0
        for song in book["songs"]:
            new = simplify(song["title"])
            if new != song["title"]:
                song["title"] = new
                count += 1
        changed += count
        print("%-4s %-14s %4d 条，改为简体 %d 条" % (book["id"], book["title"], len(book["songs"]), count))
    CONFIG.write_text(json.dumps(config, ensure_ascii=False, indent=2).replace("\n", "\r\n"), encoding="utf-8")
    print("共改 %d 条，已备份到 %s" % (changed, backup.name))

    pairs = "".join(k + v for k, v in sorted(MAP.items()))
    kotlin = (
        'package com.choir.songbook\n\n'
        '/** 繁简通用搜索：把繁体字按字表换成简体，再和同样处理过的关键词比较（字表与 books.json 的歌名转换用的是同一份）。 */\n'
        'object Chinese {\n'
        '    private val map: Map<Char, Char> = buildMap {\n'
        '        var i = 0\n'
        '        while (i + 1 < PAIRS.length) {\n'
        '            put(PAIRS[i], PAIRS[i + 1])\n'
        '            i += 2\n'
        '        }\n'
        '    }\n\n'
        '    fun simplify(text: String): String {\n'
        '        val out = StringBuilder(text.length)\n'
        '        for (c in text) out.append(map[c] ?: c)\n'
        '        return out.toString()\n'
        '    }\n\n'
        '    fun matches(title: String, query: String): Boolean =\n'
        '        query.isEmpty() || simplify(title).contains(simplify(query)) || title.contains(query, ignoreCase = true)\n\n'
        '    private const val PAIRS = "' + pairs + '"\n'
        '}\n'
    )
    (KT_DIR / "Chinese.kt").write_text(kotlin, encoding="utf-8")
    print("写出 Chinese.kt，字表 %d 对" % len(MAP))


if __name__ == "__main__":
    main()
