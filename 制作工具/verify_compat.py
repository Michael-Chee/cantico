#!/usr/bin/env python3
"""兼容守卫：v1.8 黄金样本 vs 改造后数据源的全字段等价 diff。

对比三条链路，全部与快照一致才算通过：
  1. 歌本数据/legacy_books_snapshot.json（v1.8 Repository.kt 常量机械提取的黄金样本）
  2. books.json（唯一真相源，按 legacyNoRule 现场生成 no）
  3. Books.kt（生成器产出，运行时真正编译的常量）

对 b1/b2 逐条比较 no / title / page / pages / scan（含顺序、含重复歌名条目），
diff 为空才返回 0；任何差异都返回 1，作为合入门禁。

用法：
  python 制作工具/verify_compat.py [--config books.json] [--snapshot 歌本数据/legacy_books_snapshot.json]
                              [--books-kt <path>] [--verbose]
"""
from __future__ import annotations

import argparse
import ast
import json
import re
import sys
from pathlib import Path
from typing import Any

from book_config import assign_no

ROOT: Path = Path(__file__).resolve().parent.parent
DEFAULT_CONFIG: Path = ROOT / "books.json"
DEFAULT_SNAPSHOT: Path = ROOT / "歌本数据/legacy_books_snapshot.json"
DEFAULT_BOOKS_KT: Path = ROOT / "App源代码/app/src/main/java/com/choir/songbook/Books.kt"
FIELDS: tuple[str, ...] = ("no", "title", "page", "pages", "scan")


def songs_from_config(config: dict[str, Any], book: dict[str, Any]) -> list[dict[str, Any]]:
    """按配置与历史编号规则还原运行时 Song 列表。"""
    numbers: list[str] = assign_no(book)
    songs: list[dict[str, Any]] = []
    for song, no in zip(book["songs"], numbers):
        songs.append(
            {
                "no": no,
                "title": song["title"],
                "page": int(song["page"]),
                "pages": int(song.get("pages", 1)),
                "scan": bool(song.get("scan", False)),
            }
        )
    return songs


def songs_from_kt(path: Path) -> dict[str, list[dict[str, Any]]]:
    """解析 Books.kt 的 5 段常量，得到运行时实际编译的曲目列表。"""
    source: str = path.read_text(encoding="utf-8")
    pattern = re.compile(
        r"private const val SONGS_([A-Za-z0-9_]+)\s*=\s*"
        r"((?:\s*\"(?:[^\"\\]|\\.)*\"\s*\+?\s*)+)",
        re.MULTILINE,
    )
    result: dict[str, list[dict[str, Any]]] = {}
    for match in pattern.finditer(source):
        raw_name: str = match.group(1)
        # 生成器以大写 id 命名常量；小写还原得到 book id。
        book_id: str = raw_name.lower()
        chunks: list[str] = re.findall(r'"((?:[^"\\]|\\.)*)"', match.group(2))
        data: str = "".join(ast.literal_eval('"' + chunk + '"') for chunk in chunks)
        parts: list[str] = data.split("|")
        songs: list[dict[str, Any]] = []
        index: int = 0
        while index + 4 < len(parts):
            songs.append(
                {
                    "no": parts[index],
                    "title": parts[index + 1],
                    "page": int(parts[index + 2]),
                    "pages": int(parts[index + 3]),
                    "scan": parts[index + 4] == "1",
                }
            )
            index += 5
        result[book_id] = songs
    return result


def diff_songs(
    book_id: str,
    label: str,
    old: list[dict[str, Any]],
    new: list[dict[str, Any]],
    verbose: bool,
) -> list[str]:
    """逐字段逐条 diff；返回人类可读的差异列表（空表示等价）。"""
    errors: list[str] = []
    if len(old) != len(new):
        errors.append("%s / %s：条数不一致 old=%d new=%d" % (book_id, label, len(old), len(new)))
    for index, (a, b) in enumerate(zip(old, new)):
        for field in FIELDS:
            if a.get(field) != b.get(field):
                errors.append(
                    "%s / %s 第%d条 %s：old=%r new=%r"
                    % (book_id, label, index + 1, field, a.get(field), b.get(field))
                )
                if not verbose and len(errors) >= 20:
                    return errors
    return errors


def main() -> None:
    """CLI 入口；diff 非空时退出码 1。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", type=Path, default=DEFAULT_CONFIG)
    parser.add_argument("--snapshot", type=Path, default=DEFAULT_SNAPSHOT)
    parser.add_argument("--books-kt", type=Path, default=DEFAULT_BOOKS_KT)
    parser.add_argument("--verbose", action="store_true", help="打印全部差异（默认最多 20 条）")
    args = parser.parse_args()

    config: dict[str, Any] = json.loads(args.config.read_text(encoding="utf-8"))
    snapshot: dict[str, Any] = json.loads(args.snapshot.read_text(encoding="utf-8"))
    generated: dict[str, list[dict[str, Any]]] = songs_from_kt(args.books_kt)

    old_by_id: dict[str, list[dict[str, Any]]] = {
        book["id"]: book["songs"] for book in snapshot["books"]
    }
    all_errors: list[str] = []

    for book in config["books"]:
        book_id: str = book["id"]
        if book_id not in old_by_id:
            # 新书没有 v1.8 快照，不属于等价 diff 范围（由启动自检与资产脚本把关）。
            print("[%s] 新书：跳过 v1.8 等价 diff" % book_id)
            continue
        old: list[dict[str, Any]] = old_by_id[book_id]
        # b1：目录已按最新版 PDF（140 页）逐页重做，对照人工核对文件，不再对照 v1.8 快照。
        b1_file = ROOT / "歌本数据/目录校对记录/b1-reviewed-directory.json"
        if book_id == "b1" and b1_file.is_file():
            reviewed_b1 = json.loads(b1_file.read_text(encoding="utf-8"))
            old = [{field: song[field] for field in FIELDS} for song in reviewed_b1["songs"]]
        correction_file = ROOT / "歌本数据/目录校对记录/b2-directory-corrections.json"
        if book_id == "b2" and correction_file.is_file():
            reviewed = json.loads(correction_file.read_text(encoding="utf-8"))
            by_no = {song["no"]: dict(song) for song in old}
            for change in reviewed["changes"]:
                no = change["no"]
                before = change["before"]
                if by_no.get(no) != before:
                    raise ValueError("目录校正的历史基线不匹配：" + no)
                by_no[no] = change["after"]
            old = sorted(by_no.values(), key=lambda song: song["page"])
        from_config: list[dict[str, Any]] = songs_from_config(config, book)
        from_kt: list[dict[str, Any]] = generated.get(book_id, [])

        all_errors.extend(diff_songs(book_id, "books.json", old, from_config, args.verbose))
        all_errors.extend(diff_songs(book_id, "Books.kt", old, from_kt, args.verbose))

        numbers: list[str] = [song["no"] for song in from_kt]
        print(
            "[%s] snapshot=%d books.json=%d Books.kt=%d | no=%s..%s | page=%d..%d"
            % (
                book_id,
                len(old),
                len(from_config),
                len(from_kt),
                numbers[0] if numbers else "-",
                numbers[-1] if numbers else "-",
                min((s["page"] for s in from_kt), default=0),
                max((s["page"] for s in from_kt), default=0),
            )
        )

    if all_errors:
        print("\n等价 diff 非空（FAIL），共 %d 处：" % len(all_errors), file=sys.stderr)
        for error in all_errors[: 999 if args.verbose else 20]:
            print("  - " + error, file=sys.stderr)
        sys.exit(1)

    print("\n校验 PASS：b1 对照逐页核对目录，b2 对照历史快照与原书目录校正记录")
    print("重复歌名条目已保留，未被去重。")


if __name__ == "__main__":
    main()
