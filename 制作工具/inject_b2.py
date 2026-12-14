#!/usr/bin/env python3
"""已废弃：固定字符串锚点注入不可重入，无法承载多本歌本。

替代方案（books.json 为唯一真相源）：
  python 制作工具/gen_books_kt.py --config books.json \
      --out App源代码/app/src/main/java/com/choir/songbook/Books.kt

本文件仅保留说明，拒绝执行任何源码改写，以免误操作破坏现有数据。
"""
from __future__ import annotations

import sys

DEPRECATION_NOTICE: str = """[deprecated] inject_b2.py 已废弃，不会修改任何文件。
请改用可重复执行的生成器：
  python 制作工具/gen_books_kt.py --config books.json \
      --out App源代码/app/src/main/java/com/choir/songbook/Books.kt
新书接入步骤见 docs/incremental-design.md 与 docs/compat-regression.md。
"""


def main() -> None:
    """打印迁移说明并以非零码退出，防止旧流程静默失败。"""
    print(DEPRECATION_NOTICE, file=sys.stderr)
    sys.exit(2)


if __name__ == "__main__":
    main()
