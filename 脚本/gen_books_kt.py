#!/usr/bin/env python3
"""读取 books.json，生成 Kotlin 编译期常量 Books.kt。

设计要点：
  - books.json 是唯一真相源；本生成器是唯一写入 Books.kt 的入口，可重复执行。
  - 曲目常量采用统一 5 段格式：no|title|page|pages|scanFlag|，
    运行时 parseSongs() 按 5 段切分，因此新书只需在配置中追加，无需改 Kotlin。
  - no 由 legacyNoRule（b1/b2，历史规则）或 noNamespace（新书）现场分配；
    生成前校验各书 no 段位两两不相交，且不侵占 reservedNoSegments。
  - 不修改 b1/b2 的 title/page/pages/scan/顺序；重复歌名条目原样保留。

用法：
  python tmp/gen_books_kt.py --config books.json \
      --out android/app/src/main/java/com/choir/songbook/Books.kt
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any

from book_config import assign_no

ROOT: Path = Path(__file__).resolve().parent.parent
DEFAULT_CONFIG: Path = ROOT / "books.json"
DEFAULT_OUT: Path = ROOT / "android/app/src/main/java/com/choir/songbook/Books.kt"
CHUNK_LIMIT: int = 600

KOTLIN_HEADER: str = """package com.choir.songbook

/**
 * 由 books.json 自动生成，请勿手工修改。
 * 重新生成：python tmp/gen_books_kt.py --config books.json --out <本文件>
 *
 * 曲目常量为 5 段格式：no|title|page|pages|scanFlag|。
 * page 已是最终物理页，offset 仅在离线生产脚本中使用，运行时绝不再换算。
 */
object BooksData {

"""


def no_value(no: str) -> int:
    """把 no 转为整数以便段位校验（b1 的 '001' → 1）。"""
    return int(no)


def validate_segments(config: dict[str, Any], assigned: dict[str, list[str]]) -> None:
    """生成前阻断：任意两本书的 no 区间不得相交，新书不得侵占保留段位。"""
    reserved: list[tuple[int, int]] = [
        (int(pair[0]), int(pair[1])) for pair in config.get("reservedNoSegments", [])
    ]
    ranges: list[tuple[str, int, int, bool]] = []
    for book in config["books"]:
        numbers: list[str] = assigned[book["id"]]
        if not numbers:
            continue
        low: int = min(no_value(n) for n in numbers)
        high: int = max(no_value(n) for n in numbers)
        is_legacy: bool = book.get("legacyNoRule") is not None
        ranges.append((book["id"], low, high, is_legacy))
        if not is_legacy:
            for start, end in reserved:
                if low <= end and start <= high:
                    raise ValueError(
                        "新书 %s 的 no 区间 [%d,%d] 与保留段位 [%d,%d] 重叠"
                        % (book["id"], low, high, start, end)
                    )

    for i, (id_a, low_a, high_a, _) in enumerate(ranges):
        for id_b, low_b, high_b, _ in ranges[i + 1 :]:
            if low_a <= high_b and low_b <= high_a:
                raise ValueError(
                    "no 段位重叠：%s [%d,%d] vs %s [%d,%d]"
                    % (id_a, low_a, high_a, id_b, low_b, high_b)
                )


def validate_pages(config: dict[str, Any]) -> None:
    """生成前阻断：1 ≤ page 且 page + pages - 1 ≤ book.pages。"""
    for book in config["books"]:
        total: int = int(book["pages"])
        for index, song in enumerate(book["songs"]):
            page: int = int(song["page"])
            pages: int = int(song.get("pages", 1))
            if page < 1 or page + pages - 1 > total:
                raise ValueError(
                    "%s 第 %d 首 %s 页范围非法：page=%d pages=%d total=%d"
                    % (book["id"], index + 1, song["title"], page, pages, total)
                )


def validate_ui(config: dict[str, Any]) -> None:
    """生成前阻断：songPrinted 必须与曲目一一对应，leftPages 必须覆盖每一页。

    这两条是 b8/b9/b10 目录页码错位的直接防线：长度不等时 Song.printedNumber()
    会用错位的下标取值，且不会抛异常，只会在列表里静默显示错误页码。
    """
    for book in config["books"]:
        ui: dict[str, Any] = book.get("ui", {})
        printed = ui.get("songPrinted") or []
        if printed and len(printed) != len(book["songs"]):
            raise ValueError(
                "%s songPrinted 长度 %d != 曲目数 %d"
                % (book["id"], len(printed), len(book["songs"]))
            )
        left = ui.get("leftPages") or []
        if left and len(left) != int(book["pages"]):
            raise ValueError(
                "%s leftPages 长度 %d != pages %d"
                % (book["id"], len(left), int(book["pages"]))
            )


def kotlin_string(text: str) -> str:
    """把 Python 字符串转成 Kotlin 字符串字面量（json 转义规则兼容）。"""
    return json.dumps(text, ensure_ascii=False)


def build_song_const(book: dict[str, Any], numbers: list[str]) -> str:
    """生成单本书的曲目字符串常量（分片拼接，与旧代码风格一致）。"""
    segments: list[str] = []
    for song, no in zip(book["songs"], numbers):
        flag: int = 1 if song.get("scan", False) else 0
        segments.append(
            "%s|%s|%d|%d|%d|" % (no, song["title"], song["page"], song.get("pages", 1), flag)
        )
    chunks: list[str] = []
    current: str = ""
    for segment in segments:
        if len(current) + len(segment) > CHUNK_LIMIT and current:
            chunks.append(current)
            current = ""
        current += segment
    if current:
        chunks.append(current)

    name: str = "SONGS_" + book["id"].upper().replace("-", "_")
    lines: list[str] = ["    private const val %s =" % name]
    for index, chunk in enumerate(chunks):
        suffix: str = "" if index == len(chunks) - 1 else " +"
        lines.append("        %s%s" % (kotlin_string(chunk), suffix))
    return "\n".join(lines) + "\n"


def build_ui_ctor(ui: dict[str, Any]) -> str:
    """生成 BookUiMeta 构造表达式；coverColor 由 #RRGGBB 转为 0xAARRGGBB。"""
    color: str = str(ui.get("coverColor", "#2F4858")).lstrip("#")
    argb: int = int("FF" + color, 16)
    fields: list[str] = [
        "coverText = %s" % kotlin_string(str(ui.get("coverText", ""))),
        "coverColor = 0x%08X.toInt()" % argb,
        "badgeMode = %s" % kotlin_string(str(ui.get("badgeMode", "no_last2"))),
        "labelTemplate = %s" % kotlin_string(str(ui.get("labelTemplate", ""))),
        "settingsStatus = %s" % kotlin_string(str(ui.get("settingsStatus", "songs"))),
        "settingsLabel = %s" % kotlin_string(str(ui.get("settingsLabel", ""))),
    ]
    if ui.get("printedOffset") is not None:
        fields.append("printedOffset = %d" % int(ui["printedOffset"]))
    if ui.get("leftPages"):
        fields.append("leftPages = listOf(%s)" % ", ".join(str(int(v)) for v in ui["leftPages"]))
    if ui.get("songPrinted"):
        fields.append("songPrinted = listOf(%s)" % ", ".join(str(int(v)) for v in ui["songPrinted"]))
    return "BookUiMeta(\n                " + ",\n                ".join(fields) + ",\n            )"


def build_books_kt(config: dict[str, Any], assigned: dict[str, list[str]]) -> str:
    """拼装完整 Books.kt 文本。"""
    parts: list[str] = [KOTLIN_HEADER]
    reserved: list[str] = [
        "%d to %d" % (int(pair[0]), int(pair[1]))
        for pair in config.get("reservedNoSegments", [])
    ]
    parts.append(
        "    /** 全局保留编号段位：历史书专用，新书不得侵占。 */\n"
        "    val reservedNoSegments: List<Pair<Int, Int>> = listOf(%s)\n\n" % ", ".join(reserved)
    )

    for book in config["books"]:
        parts.append(build_song_const(book, assigned[book["id"]]))
        parts.append("\n")

    parts.append(
        """    /** 统一解析 5 段曲目常量；no/page/pages/scan 原样还原，不做任何换算。 */
    private fun parseSongs(data: String): List<Song> {
        val parts = data.split("|")
        val out = mutableListOf<Song>()
        var i = 0
        while (i + 4 < parts.size) {
            out.add(
                Song(
                    no = parts[i],
                    title = parts[i + 1],
                    page = parts[i + 2].toIntOrNull() ?: 1,
                    pages = parts[i + 3].toIntOrNull() ?: 1,
                    scan = parts[i + 4] == "1"
                )
            )
            i += 5
        }
        return out
    }

    val books: List<Book> = listOf(
"""
    )
    for book in config["books"]:
        const_name: str = "SONGS_" + book["id"].upper().replace("-", "_")
        parts.append(
            """        Book(
            id = %s,
            title = %s,
            desc = %s,
            pages = %d,
            pdfKey = %s,
            ui = %s,
            songs = parseSongs(%s)
        ),
"""
            % (
                kotlin_string(book["id"]),
                kotlin_string(book["title"]),
                kotlin_string(book["desc"]),
                int(book["pages"]),
                kotlin_string(book.get("pdfKey", book["id"])),
                build_ui_ctor(book.get("ui", {})),
                const_name,
            )
        )
        parish = (book.get("parish") or "").strip()
        if parish:
            parts[-1] = parts[-1].replace(
                "            ui = ",
                "            parish = %s,\n            ui = " % kotlin_string(parish),
                1,
            )
    parts.append("    )\n}\n")
    return "".join(parts)


def main() -> None:
    """CLI 入口。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", type=Path, default=DEFAULT_CONFIG, help="books.json 路径")
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT, help="输出 Books.kt 路径")
    args = parser.parse_args()

    config: dict[str, Any] = json.loads(args.config.read_text(encoding="utf-8"))
    if config.get("schemaVersion") != 1:
        raise ValueError("不支持的 schemaVersion: %s" % config.get("schemaVersion"))

    assigned: dict[str, list[str]] = {
        book["id"]: assign_no(book) for book in config["books"]
    }
    validate_segments(config, assigned)
    validate_pages(config)
    validate_ui(config)

    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(build_books_kt(config, assigned), encoding="utf-8", newline="\n")

    for book in config["books"]:
        numbers: list[str] = assigned[book["id"]]
        print(
            "%s: %d songs, no %s..%s"
            % (book["id"], len(numbers), numbers[0] if numbers else "-", numbers[-1] if numbers else "-")
        )
    print("written:", args.out)


if __name__ == "__main__":
    main()
