#!/usr/bin/env python3
"""按 docs/<book>-directory.json 修复 books.json 的目录页码。

背景：
  register_books.py 早期按“目录行索引”直接复制 printed 到 songPrinted，
  但 songs 之后经历过合并、重排、按礼仪年细分，两个数组不再一一对应。
  结果 Song.printedNumber() 用歌曲下标去取 songPrinted，从错位点起页码全部错误。

修复原则：
  - b9：按物理页 page 建立 printed 映射，重建 907 项；printedOffset 改为 +4。
  - b8：按物理页重建 224 项，缺失项用前一项 +1 补齐。
  - b10：docs 的 printed-page 恒为 -20，直接移除 songPrinted，回退 printedPage 更可靠。
  - b7：修正繁简转换把“乾坤”误转成“干坤”。

用法：
  python 脚本/fix_song_printed.py [--config books.json] [--dry-run]
"""
from __future__ import annotations

import argparse
import difflib
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_CONFIG = ROOT / "books.json"


def page_map(rows: list[dict]) -> dict[int, int]:
    """物理页 -> 目录上印的页码；同页多曲目取第一条。"""
    result: dict[int, int] = {}
    for row in rows:
        if "printed" in row and "page" in row:
            result.setdefault(int(row["page"]), int(row["printed"]))
    return result


def align_by_pages(book: dict, rows: list[dict], fallback_offset: int) -> list[int]:
    """按目录页序列对齐 songs，而不是用“页->页码”字典。

    同一物理页可能在不同区段出现多次（b8 有 4 段页码），字典会取到错误区段；
    序列对齐能正确处理目录多一行/少一行，未匹配的歌曲再用前一项 +1 补齐。
    """
    songs = book["songs"]
    doc_pages = [int(row["page"]) for row in rows]
    song_pages = [int(song["page"]) for song in songs]
    matcher = difflib.SequenceMatcher(None, doc_pages, song_pages, autojunk=False)
    result: list[int | None] = [None] * len(songs)
    for tag, i1, i2, j1, j2 in matcher.get_opcodes():
        if tag in ("equal", "replace"):
            for offset in range(min(i2 - i1, j2 - j1)):
                result[j1 + offset] = int(rows[i1 + offset]["printed"])
    # 同一物理页的多个曲目共用该页的目录页码，避免补齐值插到中间造成“47→46”回退。
    page_values: dict[int, int] = {}
    for index, value in enumerate(result):
        if value is not None:
            page_values.setdefault(int(songs[index]["page"]), value)
    for index, value in enumerate(result):
        if value is None:
            result[index] = page_values.get(int(songs[index]["page"]))
    last: int | None = None
    for index, value in enumerate(result):
        if value is None:
            result[index] = (last + 1) if last is not None else int(songs[index]["page"]) + fallback_offset
        last = result[index]
    return [int(value) for value in result]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", type=Path, default=DEFAULT_CONFIG)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    config = json.loads(args.config.read_text(encoding="utf-8"))
    for book in config["books"]:
        bid = book["id"]
        directory = ROOT / "docs" / f"{bid}-directory.json"
        rows = json.loads(directory.read_text(encoding="utf-8")) if directory.is_file() else []
        ui = book.setdefault("ui", {})

        if bid == "b9":
            ui["songPrinted"] = align_by_pages(book, rows, 4)
            ui["printedOffset"] = 4
            print("b9 songPrinted:", len(ui["songPrinted"]), "/ songs:", len(book["songs"]))
        elif bid == "b8":
            ui["songPrinted"] = align_by_pages(book, rows, -19)
            print("b8 songPrinted:", len(ui["songPrinted"]), "/ songs:", len(book["songs"]))
        elif bid == "b10":
            ui.pop("songPrinted", None)
            ui["printedOffset"] = -20
            print("b10 songPrinted removed; printedOffset=-20")
        elif bid == "b7":
            changed = 0
            for song in book["songs"]:
                fixed = song["title"].replace("干坤", "乾坤")
                if fixed != song["title"]:
                    song["title"] = fixed
                    changed += 1
            print("b7 title fixed:", changed)

        # 统一守卫：长度必须与曲目数一致，否则拒绝写回。
        printed = ui.get("songPrinted")
        if printed and len(printed) != len(book["songs"]):
            raise SystemExit(
                f"{bid} songPrinted 长度 {len(printed)} != 曲目数 {len(book['songs'])}"
            )

    text = json.dumps(config, ensure_ascii=False, indent=1) + "\n"
    if args.dry_run:
        print("dry-run: 未写入")
        return
    args.config.write_text(text, encoding="utf-8", newline="\n")
    print("written:", args.config)


if __name__ == "__main__":
    main()
