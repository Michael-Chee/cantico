#!/usr/bin/env python3
"""把配置的每本 PDF 逐页渲染为 WebP，输出到 Android assets。

渲染参数（maxEdge/quality/method）来自 books.json 的 render 配置，
书单与资产目录来自 books["id"]，脚本内不写死任何书名或页数。

用法：
  python 制作工具/render_pages.py --config books.json --pdf-dir <dir> --assets <assetsDir>
  python 制作工具/render_pages.py --config books.json --pdf-dir <dir> --assets <assetsDir> --book <id>
兼容旧用法（PDF 顺序对应配置中前两本书）：
  python 制作工具/render_pages.py <pdf1> <pdf2> <assetsDir>
"""
from __future__ import annotations

import argparse
import io
import os
import time
from pathlib import Path
from typing import Any

import fitz
from PIL import Image

from book_config import DEFAULT_CONFIG, get_book, load_config, render_of


def render(
    pdf_path: str,
    out_dir: str,
    prefix: str,
    max_edge: int,
    quality: int,
    method: int,
) -> tuple[int, int]:
    """渲染单本 PDF，返回（页数, 总字节数）。"""
    os.makedirs(out_dir, exist_ok=True)
    doc = fitz.open(pdf_path)
    total: int = len(doc)
    started: float = time.time()
    written: int = 0
    total_bytes: int = 0
    for index in range(total):
        page = doc.load_page(index)
        rect = page.rect
        scale: float = max_edge / max(rect.width, rect.height)
        pix = page.get_pixmap(
            matrix=fitz.Matrix(scale, scale), alpha=False, colorspace=fitz.csRGB
        )
        img = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
        buf = io.BytesIO()
        img.save(buf, "WEBP", quality=quality, method=method)
        data: bytes = buf.getvalue()
        out_path: str = os.path.join(out_dir, "%s_%04d.webp" % (prefix, index + 1))
        with open(out_path, "wb") as handle:
            handle.write(data)
        written += 1
        total_bytes += len(data)
        if (index + 1) % 100 == 0 or index + 1 == total:
            print(
                "  %s: %d/%d pages, %.1f MB, %.0fs"
                % (
                    prefix,
                    index + 1,
                    total,
                    total_bytes / 1024 / 1024,
                    time.time() - started,
                ),
                flush=True,
            )
    doc.close()
    return written, total_bytes


def resolve_pdf(book: dict[str, Any], pdf_dir: str, config_dir: Path) -> str:
    """优先用 dataSource.pdfFile，其次用 <pdf-dir>/<id>.pdf。"""
    explicit: str | None = book.get("dataSource", {}).get("pdfFile")
    if explicit:
        path = Path(explicit)
        return str(path if path.is_absolute() else (config_dir / path).resolve())
    return os.path.join(pdf_dir, str(book["id"]) + ".pdf")


def main() -> None:
    """CLI 入口。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", default=str(DEFAULT_CONFIG), help="books.json 路径")
    parser.add_argument("--pdf-dir", help="PDF 所在目录")
    parser.add_argument("--assets", help="Android assets 目录")
    parser.add_argument("--book", action="append", help="只渲染指定书（可重复）")
    parser.add_argument("legacy", nargs="*", help="旧用法：pdf1 pdf2 assetsDir")
    args = parser.parse_args()

    config_path: Path = Path(args.config)
    config: dict[str, Any] = load_config(config_path)
    assets_root: str | None = args.assets or (args.legacy[2] if len(args.legacy) == 3 else None)
    if not assets_root:
        parser.error("缺少 --assets（或旧用法的第三个位置参数）")

    ids: list[str] = [str(book["id"]) for book in config["books"]]
    selected: list[str] = args.book or ids
    targets: list[tuple[str, str]] = []
    if len(args.legacy) == 3:
        # 旧两本调用：PDF 路径显式给出，书 id 从配置顺序动态取。
        if len(ids) < 2:
            parser.error("旧用法要求配置中至少有两本书")
        targets = [(args.legacy[0], ids[0]), (args.legacy[1], ids[1])]
        selected = [ids[0], ids[1]]
    else:
        if not args.pdf_dir:
            parser.error("缺少 --pdf-dir")
        targets = [
            (resolve_pdf(get_book(config, book_id), args.pdf_dir, config_path.parent), book_id)
            for book_id in selected
        ]

    base: str = os.path.join(assets_root, "scores")
    totals: list[tuple[str, int, float]] = []
    for pdf_path, book_id in targets:
        if not os.path.isfile(pdf_path):
            raise FileNotFoundError("找不到 PDF: %s" % pdf_path)
        book: dict[str, Any] = get_book(config, book_id)
        params: dict[str, Any] = render_of(book, config)
        print(
            "rendering %s (maxEdge=%s quality=%s method=%s) ..."
            % (book_id, params.get("maxEdge"), params.get("quality"), params.get("method")),
            flush=True,
        )
        written, size = render(
            pdf_path,
            os.path.join(base, book_id),
            book_id,
            int(params.get("maxEdge", 1600)),
            int(params.get("quality", 75)),
            int(params.get("method", 4)),
        )
        totals.append((book_id, written, size))

    print(
        "DONE: %s | total %.1f MB"
        % (
            " | ".join("%s=%d pages %.1fMB" % (i, n, b / 1024 / 1024) for i, n, b in totals),
            sum(b for _, _, b in totals) / 1024 / 1024,
        )
    )


if __name__ == "__main__":
    main()
