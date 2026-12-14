#!/usr/bin/env python3
"""资产核对：books.json 中每个 page 都有对应 WebP，且数量与配置一致。

检查项（每本书）：
  1. assets/scores/<id>/ 目录存在；
  2. 实际 WebP 数量 == book.pages；
  3. 文件名集合严格等于 <id>_0001.webp .. <id>_%04d.webp（无缺失、无多余）；
  4. 每首歌 1 ≤ page ≤ book.pages（保证翻页不会越界）。

用法：
  python 制作工具/check_assets.py [--config books.json] [--assets <assetsDir>]
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path
from typing import Any

ROOT: Path = Path(__file__).resolve().parent.parent
DEFAULT_CONFIG: Path = ROOT / "books.json"
DEFAULT_ASSETS: Path = ROOT / "android/app/src/main/assets"


def main() -> None:
    """CLI 入口；存在缺失或多余资产时退出码 1。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", type=Path, default=DEFAULT_CONFIG)
    parser.add_argument("--assets", type=Path, default=DEFAULT_ASSETS)
    args = parser.parse_args()

    import json

    config: dict[str, Any] = json.loads(args.config.read_text(encoding="utf-8"))
    root: Path = args.assets / "scores"
    errors: list[str] = []
    total_files: int = 0

    for book in config["books"]:
        book_id: str = book["id"]
        expected_pages: int = int(book["pages"])
        directory: Path = root / book_id
        if not directory.is_dir():
            errors.append("%s：资产目录不存在 %s" % (book_id, directory))
            continue

        actual: set[str] = {p.name for p in directory.glob("*.webp")}
        expected: set[str] = {
            "%s_%04d.webp" % (book_id, page) for page in range(1, expected_pages + 1)
        }
        total_files += len(actual)

        missing: list[str] = sorted(expected - actual)
        extra: list[str] = sorted(actual - expected)
        if missing:
            errors.append(
                "%s：缺失 %d 个 WebP（前 5 个：%s）"
                % (book_id, len(missing), ", ".join(missing[:5]))
            )
        if extra:
            errors.append(
                "%s：多余 %d 个 WebP（前 5 个：%s）"
                % (book_id, len(extra), ", ".join(extra[:5]))
            )

        for index, song in enumerate(book["songs"]):
            page: int = int(song["page"])
            pages: int = int(song.get("pages", 1))
            if page < 1 or page + pages - 1 > expected_pages:
                errors.append(
                    "%s 第%d首 %s：page=%d pages=%d 超出总页数 %d"
                    % (book_id, index + 1, song["title"], page, pages, expected_pages)
                )

        print(
            "[%s] 配置页数=%d 实际文件=%d 曲目=%d %s"
            % (
                book_id,
                expected_pages,
                len(actual),
                len(book["songs"]),
                "OK" if not missing and not extra else "FAIL",
            )
        )

    if errors:
        print("\n资产核对 FAIL：", file=sys.stderr)
        for error in errors:
            print("  - " + error, file=sys.stderr)
        sys.exit(1)

    print("\n资产核对 PASS：共 %d 个 WebP，无缺失、无多余、无越界。" % total_files)


if __name__ == "__main__":
    main()
