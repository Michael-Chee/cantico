#!/usr/bin/env python3
"""CI 门禁：Python 语法、Books.kt 生成一致性、目录页码长度、幂等性。

用法：
  python 脚本/ci_check.py
退出码 0 表示通过，非 0 表示有阻断项。
"""
from __future__ import annotations

import json
import py_compile
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SCRIPT_DIR = ROOT / "脚本"
CONFIG = ROOT / "books.json"
BOOKS_KT = ROOT / "android/app/src/main/java/com/choir/songbook/Books.kt"


def run(cmd: list[str]) -> None:
    result = subprocess.run(cmd, cwd=ROOT, capture_output=True, text=True)
    if result.returncode != 0:
        print(result.stdout)
        print(result.stderr)
        raise SystemExit("失败：" + " ".join(str(item) for item in cmd))


def check_python_syntax(tmp: Path) -> None:
    for path in sorted(SCRIPT_DIR.glob("*.py")):
        py_compile.compile(str(path), cfile=str(tmp / (path.stem + ".pyc")), doraise=True)
    print("1/4 Python 语法 OK")


def check_generated_kt(tmp: Path) -> None:
    out = tmp / "Books.kt"
    run([sys.executable, "脚本/gen_books_kt.py", "--config", str(CONFIG), "--out", str(out)])
    if out.read_text(encoding="utf-8") != BOOKS_KT.read_text(encoding="utf-8"):
        raise SystemExit("Books.kt 不是最新生成结果，请运行 脚本/gen_books_kt.py")
    print("2/4 Books.kt 与 books.json 一致")


def check_lengths() -> None:
    config = json.loads(CONFIG.read_text(encoding="utf-8"))
    for book in config["books"]:
        ui = book.get("ui", {})
        printed = ui.get("songPrinted") or []
        if printed and len(printed) != len(book["songs"]):
            raise SystemExit(
                f"{book['id']} songPrinted 长度 {len(printed)} != 曲目数 {len(book['songs'])}"
            )
        left = ui.get("leftPages") or []
        if left and len(left) != int(book["pages"]):
            raise SystemExit(f"{book['id']} leftPages 长度 {len(left)} != pages {book['pages']}")
    print("3/4 songPrinted/leftPages 长度 OK")


def check_idempotent() -> None:
    run([sys.executable, "脚本/fix_song_printed.py", "--dry-run"])
    print("4/4 fix_song_printed 幂等 OK")


def main() -> None:
    with tempfile.TemporaryDirectory() as folder:
        tmp = Path(folder)
        check_python_syntax(tmp)
        check_generated_kt(tmp)
    check_lengths()
    check_idempotent()
    print("CI 检查通过")


if __name__ == "__main__":
    main()
