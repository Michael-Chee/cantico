#!/usr/bin/env python3
"""把目录 JSON 换算为最终曲目数据：offset 只在这里使用一次。

配置化替换原 build_b2_data.py：
  - ocr.offset / maxPages / totalPages / titleMinLen / titleMaxLen 全部来自 books.json
  - no 由 noNamespace（或历史 legacyNoRule）统一分配，脚本内无书名字面量
  - page 写出的就是最终物理页；生成的 Kotlin/JSON 绝不包含二次偏移逻辑

用法：
  python 制作工具/build_book_data.py --config books.json --book <id> \
      [--toc <toc.json>] [--out <file>] [--format json|kt] [--write-config]
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path
from typing import Any

from book_config import DEFAULT_CONFIG, assign_no, get_book, load_config, ocr_of

ROOT: Path = Path(__file__).resolve().parent.parent
DEFAULT_CONFIG_PATH: Path = DEFAULT_CONFIG


def build_songs(book: dict[str, Any], toc: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """清洗目录、换算物理页、推算页数并分配 no。"""
    ocr: dict[str, Any] = ocr_of(book)
    offset: int = int(ocr.get("offset", 0))
    max_pages: int = int(ocr.get("maxPages", 12))
    total_pages: int = int(ocr.get("totalPages") or book.get("pages") or 0)
    title_min: int = int(ocr.get("titleMinLen", 2))
    title_max: int = int(ocr.get("titleMaxLen", 20))

    items: list[dict[str, Any]] = []
    for entry in toc:
        title: str = re.sub(r"[<>*_\r\n\t]", "", str(entry["title"])).strip()
        page: int = int(entry["page"]) + offset
        if not (1 <= page <= total_pages) or not (title_min <= len(title) <= title_max):
            continue
        items.append({"title": title, "page": page})

    # 去重 (title, page) 后按物理页排序，顺序与旧脚本一致
    seen: set[tuple[str, int]] = set()
    unique: list[dict[str, Any]] = []
    for item in items:
        key = (item["title"], item["page"])
        if key in seen:
            continue
        seen.add(key)
        unique.append(item)
    unique.sort(key=lambda x: x["page"])

    for index, item in enumerate(unique):
        next_page: int = unique[index + 1]["page"] if index + 1 < len(unique) else total_pages + 1
        item["pages"] = max(1, min(max_pages, next_page - item["page"]))

    numbers: list[str] = assign_no(book, len(unique))
    scan: bool = book.get("dataSource", {}).get("kind") == "toc_ocr"
    songs: list[dict[str, Any]] = []
    for item, no in zip(unique, numbers):
        songs.append(
            {
                "no": no,
                "title": item["title"],
                "page": item["page"],
                "pages": item["pages"],
                "scan": scan,
            }
        )
    return songs


def to_kt(book_id: str, songs: list[dict[str, Any]]) -> str:
    """生成旧式 Kotlin 常量文本（歌名|起始页|页数|），供迁移比对使用。"""
    const_name: str = "BOOK%s_DATA" % book_id.lstrip("b").upper()
    segments: list[str] = [
        "%s|%d|%d|" % (song["title"], song["page"], song["pages"]) for song in songs
    ]
    chunks: list[str] = []
    current: str = ""
    for segment in segments:
        if len(current) + len(segment) > 600 and current:
            chunks.append(current)
            current = ""
        current += segment
    if current:
        chunks.append(current)
    lines: list[str] = ["    private const val %s =" % const_name]
    for index, chunk in enumerate(chunks):
        suffix: str = "" if index == len(chunks) - 1 else " +"
        lines.append('        "%s"%s' % (chunk, suffix))
    return "\n".join(lines) + "\n"


def write_config(config_path: Path, config: dict[str, Any], book_id: str, songs: list[dict[str, Any]]) -> None:
    """把生成结果写回指定书的 songs 字段，其他书与字段保持原样。"""
    for book in config["books"]:
        if book["id"] == book_id:
            book["songs"] = [
                {
                    "title": song["title"],
                    "page": song["page"],
                    "pages": song["pages"],
                    "scan": song["scan"],
                }
                for song in songs
            ]
            break
    config_path.write_text(
        json.dumps(config, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )


def main(argv: list[str] | None = None) -> None:
    """CLI 入口；旧脚本 build_b2_data.py 通过 argv 转发调用。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", default=str(DEFAULT_CONFIG_PATH), help="books.json 路径")
    parser.add_argument("--book", help="书 id；省略时取配置中第一本书")
    parser.add_argument("--toc", help="目录 JSON 路径，默认取 dataSource.rawDataFile")
    parser.add_argument("--out", help="输出文件路径；省略时打印到 stdout")
    parser.add_argument("--format", choices=("json", "kt"), default="json", help="输出格式")
    parser.add_argument("--write-config", action="store_true", help="写回 books.json 的 songs 字段")
    args = parser.parse_args(argv)

    config_path: Path = Path(args.config)
    config: dict[str, Any] = load_config(config_path)
    book_id: str = args.book or str(config["books"][0]["id"])
    book: dict[str, Any] = get_book(config, book_id)

    toc_raw: str | None = args.toc or book.get("dataSource", {}).get("rawDataFile")
    if not toc_raw:
        parser.error("缺少目录 JSON：请传 --toc 或在 dataSource.rawDataFile 中配置")
    toc_path: Path = Path(toc_raw)
    if not toc_path.is_absolute():
        toc_path = (config_path.parent / toc_path).resolve()
    toc: list[dict[str, Any]] = json.loads(toc_path.read_text(encoding="utf-8"))

    songs: list[dict[str, Any]] = build_songs(book, toc)
    if args.format == "kt":
        payload: str = to_kt(book_id, songs)
    else:
        payload = json.dumps(songs, ensure_ascii=False, indent=1) + "\n"

    if args.out:
        out_path: Path = Path(args.out)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        out_path.write_text(payload, encoding="utf-8")
    else:
        print(payload, end="")

    if args.write_config:
        write_config(config_path, config, book_id, songs)
        print("已写回 books.json 的 %s.songs" % book_id, flush=True)

    print(
        "book=%s entries=%d no=%s..%s page=%d..%d (offset applied once)"
        % (
            book_id,
            len(songs),
            songs[0]["no"] if songs else "-",
            songs[-1]["no"] if songs else "-",
            min(s["page"] for s in songs) if songs else 0,
            max(s["page"] for s in songs) if songs else 0,
        ),
        file=sys.stderr,
    )


if __name__ == "__main__":
    main()
