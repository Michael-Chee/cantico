#!/usr/bin/env python3
"""把 assets/scores/bN 打包成歌本资源包，并生成 books-index.json。

用法：
  python 脚本/pack_books.py --book b1 --version 1
  python 脚本/pack_books.py --books b1,b2,b3 --version 1
  python 脚本/pack_books.py --all --version 1

zip 结构（与 App 的 BookStore 对齐）：
  manifest.json
  bN_0001.webp
  bN_0002.webp
  ...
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
DEFAULT_INDEX = ROOT / "books-index.json"
BOOKS_JSON = ROOT / "books.json"


def load_names() -> dict[str, str]:
    if not BOOKS_JSON.is_file():
        return {}
    try:
        config = json.loads(BOOKS_JSON.read_text(encoding="utf-8"))
    except Exception:
        return {}
    return {book.get("id", ""): book.get("title", "") for book in config.get("books", [])}


def pack(
    book: str,
    version: int,
    scores: Path,
    out: Path,
    repo: str,
    names: dict[str, str],
    tag: str = "",
) -> dict | None:
    src = scores / book
    if not src.is_dir():
        return None
    files = sorted(src.glob("*.webp"))
    if not files:
        return None

    out.mkdir(parents=True, exist_ok=True)
    name = f"{book}-v{version}.zip"
    dest = out / name
    manifest = {"id": book, "version": version, "pages": len(files)}
    with zipfile.ZipFile(dest, "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("manifest.json", json.dumps(manifest, ensure_ascii=False))
        for path in files:
            archive.write(path, path.name)

    data = dest.read_bytes()
    return {
        "id": book,
        "name": names.get(book, book),
        "version": version,
        "bytes": len(data),
        "sha256": hashlib.sha256(data).hexdigest(),
        "url": (
            f"https://gitee.com/michael-chee-battista/{repo}"
            f"/releases/download/{tag or 'v' + str(version)}/{name}"
        ),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--book", help="单本，如 b1")
    parser.add_argument("--books", help="多本，逗号分隔，如 b1,b2")
    parser.add_argument("--all", action="store_true", help="b1..b10")
    parser.add_argument("--version", type=int, default=1)
    parser.add_argument("--scores", type=Path, default=DEFAULT_SCORES)
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT)
    parser.add_argument("--index", type=Path, default=DEFAULT_INDEX)
    parser.add_argument("--repo", default="cantico-books", help="Gitee 资源仓名")
    parser.add_argument("--tag", help="发行版标签，默认 v<version>")
    args = parser.parse_args()

    if args.all:
        books = [f"b{i}" for i in range(1, 11)]
    elif args.books:
        books = [item.strip() for item in args.books.split(",") if item.strip()]
    elif args.book:
        books = [args.book]
    else:
        parser.error("需要 --book、--books 或 --all 之一")

    names = load_names()
    entries: list[dict] = []
    missing: list[str] = []
    for book in books:
        entry = pack(book, args.version, args.scores, args.out, args.repo, names, args.tag)
        if entry is None:
            missing.append(book)
            continue
        entries.append(entry)
        print(json.dumps(entry, ensure_ascii=False))

    if not entries:
        raise SystemExit(f"没有可打包的歌本；缺失：{', '.join(missing) or '全部'}")

    index = {"version": 1, "books": entries}
    args.index.parent.mkdir(parents=True, exist_ok=True)
    args.index.write_text(
        json.dumps(index, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
        newline="\n",
    )
    print(f"索引：{args.index}（{len(entries)} 本）")
    if missing:
        print(f"跳过缺失目录：{', '.join(missing)}")


if __name__ == "__main__":
    main()
