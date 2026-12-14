#!/usr/bin/env python3
"""从扫描版目录页 OCR 提取 歌名|目录页码（行尾数字 cell 合并版）。

所有书专属参数（目录页范围、缩放矩阵、行聚类像素、页码上限、歌名长度）
均来自 books.json 的 ocr 配置，脚本内不含任何书名字面量。

用法：
  python 制作工具/extract_toc2.py <pdf> --config books.json --book <id> --out <toc.json>
兼容旧用法（参数取配置中第一本书）：
  python 制作工具/extract_toc2.py <pdf> <toc.json>
"""
from __future__ import annotations

import argparse
import io
import json
import re
import sys
from pathlib import Path
from typing import Any

import pymupdf as fitz
from PIL import Image
from rapidocr_onnxruntime import RapidOCR

from book_config import DEFAULT_CONFIG, get_book, load_config, ocr_of


def extract(pdf: str, book: dict[str, Any], out: Path) -> list[dict[str, Any]]:
    """OCR 目录页并输出清洗后的 {title, page, toc} 条目列表。"""
    ocr: dict[str, Any] = ocr_of(book)
    toc_pages: list[int] = [int(x) for x in ocr.get("tocPages", [6, 14])]
    first_page: int = toc_pages[0]
    last_page: int = toc_pages[1] if len(toc_pages) > 1 else toc_pages[0]
    matrix: float = float(ocr.get("renderMatrix", 2.0))
    row_group: int = int(ocr.get("rowGroupPx", 28))
    total_pages: int = int(ocr.get("totalPages") or book.get("pages") or 0)
    title_min: int = int(ocr.get("titleMinLen", 2))
    title_max: int = int(ocr.get("titleMaxLen", 20))

    engine = RapidOCR()
    doc = fitz.open(pdf)
    all_items: list[dict[str, Any]] = []

    for pno in range(first_page, last_page + 1):
        page = doc.load_page(pno - 1)
        pix = page.get_pixmap(
            matrix=fitz.Matrix(matrix, matrix), alpha=False, colorspace=fitz.csRGB
        )
        img = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
        buf = io.BytesIO()
        img.save(buf, format="PNG")
        result, _ = engine(buf.getvalue())
        if not result:
            continue
        rows: dict[int, list[tuple[float, str, float]]] = {}
        for box, text, score in result:
            cx: float = sum(p[0] for p in box) / len(box)
            cy: float = sum(p[1] for p in box) / len(box)
            rows.setdefault(round(cy / row_group), []).append((cx, text.strip(), float(score)))

        mid: float = pix.width / 2
        for row_key in sorted(rows):
            cells = sorted(rows[row_key])
            for _col, low, high in (("L", 0, mid), ("R", mid, pix.width)):
                line = [c for c in cells if low <= c[0] < high]
                if len(line) < 2:
                    continue
                # 行尾连续数字 cell 合并成页码
                max_text_x: float = max(
                    (c[0] for c in line if not re.fullmatch(r"\d+", c[1])), default=0
                )
                tail_nums = [
                    c for c in line
                    if c[0] > max_text_x and re.fullmatch(r"\d+", c[1])
                ]
                name_cells = [
                    c for c in line
                    if not (c[0] > max_text_x and re.fullmatch(r"\d+", c[1]))
                ]
                if not tail_nums or not name_cells:
                    continue
                pageno: int = int("".join(c[1] for c in sorted(tail_nums)))
                title: str = "".join(c[1] for c in sorted(name_cells))
                title = re.sub(r"[·•\-—\s\d]+", "", title)
                if 1 <= pageno <= total_pages and title_min <= len(title) <= title_max:
                    all_items.append({"title": title, "page": pageno, "toc": pno})

    doc.close()

    # 按目录页分组：目录里页码应单调不减，剔除异常跳变
    by_toc: dict[int, list[dict[str, Any]]] = {}
    for item in all_items:
        by_toc.setdefault(item["toc"], []).append(item)

    clean: list[dict[str, Any]] = []
    for toc_page in sorted(by_toc):
        prev: int = 0
        for item in sorted(by_toc[toc_page], key=lambda x: x["page"]):
            if item["page"] < prev:  # 页回退通常是 OCR 拆错
                continue
            clean.append({"title": item["title"], "page": item["page"]})
            prev = item["page"]

    seen: set[tuple[str, int]] = set()
    unique: list[dict[str, Any]] = []
    for item in clean:
        key = (item["title"], item["page"])
        if key in seen:
            continue
        seen.add(key)
        unique.append(item)

    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(unique, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")

    print("book=%s extracted %d entries -> %s" % (book.get("id"), len(unique), out))
    if unique:
        pages = [x["page"] for x in unique]
        print("page range: %d - %d" % (min(pages), max(pages)))
        for item in unique[:40]:
            print("  p%3d %s" % (item["page"], item["title"]))
    return unique


def main() -> None:
    """CLI 入口。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pdf", help="待 OCR 的 PDF 路径")
    parser.add_argument("out_positional", nargs="?", help="旧用法：输出 toc.json 路径")
    parser.add_argument("--config", default=str(DEFAULT_CONFIG), help="books.json 路径")
    parser.add_argument("--book", help="书 id；省略时取配置中第一本书")
    parser.add_argument("--out", help="输出 toc.json 路径（优先于旧位置参数）")
    args = parser.parse_args()

    config: dict[str, Any] = load_config(args.config)
    book_id: str = args.book or str(config["books"][0]["id"])
    book: dict[str, Any] = get_book(config, book_id)
    out_raw: str | None = args.out or args.out_positional
    if not out_raw:
        raw_file: str | None = book.get("dataSource", {}).get("rawDataFile")
        if not raw_file:
            parser.error("缺少输出路径：请传 --out 或在 dataSource.rawDataFile 中配置")
        out_raw = raw_file
    out: Path = Path(out_raw)
    if not out.is_absolute():
        out = Path(__file__).resolve().parent.parent / out

    extract(args.pdf, book, out)


if __name__ == "__main__":
    main()
