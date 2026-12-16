#!/usr/bin/env python3
"""把 assets/scores/bN 打包成歌本资源包，并输出 books-index.json 条目。

zip 结构（与 App 的 BookStore 对齐）：
  manifest.json
  bN_0001.webp
  bN_0002.webp
  ...

用法：
  python 脚本/pack_books.py --book b1 --version 1
  python 脚本/pack_books.py --book b1 --version 1 --scores android/app/src/main/assets/scores --out 安装包/歌本包
"""
from __future__ import annotations

import argparse
import hashlib
import json
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_SCORES = ROOT / "android/app/src/main/assets/scores"
DEFAULT_OUT = ROOT / "安装包/歌本包"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--book", required=True, help="b1..b10")
    parser.add_argument("--version", type=int, default=1)
    parser.add_argument("--scores", type=Path, default=DEFAULT_SCORES)
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT)
    parser.add_argument("--repo", default="cantico-books", help="Gitee 资源仓名")
    args = parser.parse_args()

    book = args.book
    src = args.scores / book
    if not src.is_dir():
        raise SystemExit(f"找不到 {src}")
    files = sorted(src.glob("*.webp"))
    if not files:
        raise SystemExit(f"{src} 里没有 webp")

    args.out.mkdir(parents=True, exist_ok=True)
    name = f"{book}-v{args.version}.zip"
    dest = args.out / name
    manifest = {"id": book, "version": args.version, "pages": len(files)}
    with zipfile.ZipFile(dest, "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("manifest.json", json.dumps(manifest, ensure_ascii=False))
        for path in files:
            archive.write(path, path.name)

    data = dest.read_bytes()
    entry = {
        "id": book,
        "name": book,
        "version": args.version,
        "bytes": len(data),
        "sha256": hashlib.sha256(data).hexdigest(),
        "url": (
            f"https://gitee.com/michael-chee-battista/{args.repo}"
            f"/releases/download/v{args.version}/{name}"
        ),
    }
    print(json.dumps(entry, ensure_ascii=False, indent=2))
    print("written:", dest)


if __name__ == "__main__":
    main()
