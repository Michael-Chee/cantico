#!/usr/bin/env python3
"""旧脚本兼容层：参数已全部配置化，实际实现见 build_book_data.py。

保留原文件名仅为兼容已有命令：
  python 制作工具/build_b2_data.py <toc.json> <out.kt>
转发为：
  python 制作工具/build_book_data.py --book b2 --toc <toc.json> --out <out.kt> --format kt

新流程请直接使用 build_book_data.py，并显式传 --config / --book。
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

from book_config import DEFAULT_CONFIG
from build_book_data import main as build_main
from build_book_data import ROOT as SCRIPT_ROOT

LEGACY_BOOK_ID: str = "b2"


def main() -> None:
    """把旧位置参数转换为新 CLI 后转发。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("toc", help="旧用法：目录 JSON 路径")
    parser.add_argument("out", help="旧用法：输出 Kotlin 常量路径")
    parser.add_argument("--config", default=str(DEFAULT_CONFIG), help="books.json 路径")
    args = parser.parse_args()

    def absolute(value: str) -> str:
        """旧参数是相对路径时相对仓库根解析。"""
        path = Path(value)
        return str(path if path.is_absolute() else SCRIPT_ROOT / path)

    print(
        "[deprecated] build_b2_data.py 已由 build_book_data.py 取代，参数改读 books.json。",
        file=sys.stderr,
    )
    build_main(
        [
            "--config",
            args.config,
            "--book",
            LEGACY_BOOK_ID,
            "--toc",
            absolute(args.toc),
            "--out",
            absolute(args.out),
            "--format",
            "kt",
        ]
    )


if __name__ == "__main__":
    main()
