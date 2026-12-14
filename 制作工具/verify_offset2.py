#!/usr/bin/env python3
"""抽检 offset：目录页码 + ocr.offset = PDF 实际物理页。

从目录挑歌名独特且足够长的条目，OCR 其换算后的页首行比对歌名前缀。
保留原有 16 样本抽检逻辑；offset 与样本数都来自 books.json 配置。

用法：
  python 制作工具/verify_offset2.py <pdf> --config books.json --book <id> [--toc <json>]
兼容旧用法（位置二参数为 toc.json，offset 取配置中第一本书）：
  python 制作工具/verify_offset2.py <pdf> <toc.json>
"""
from __future__ import annotations

import argparse
import io
import json
from collections import Counter
from pathlib import Path
from typing import Any

import pymupdf as fitz
from PIL import Image
from rapidocr_onnxruntime import RapidOCR

from book_config import DEFAULT_CONFIG, get_book, load_config, ocr_of

# 抽检页首行的渲染缩放：属于校验参数，不属于数据生产参数，故保留为脚本常量。
VERIFY_MATRIX: float = 1.3
SAMPLE_COUNT: int = 16
HEAD_RATIO: float = 0.18
MIN_SCORE: float = 0.55
MIN_PREFIX: int = 3


def verify(pdf: str, toc: list[dict[str, Any]], book: dict[str, Any], sample_count: int) -> int:
    """执行抽检，返回命中数。"""
    ocr: dict[str, Any] = ocr_of(book)
    offset: int = int(ocr.get("offset", 0))
    engine = RapidOCR()
    doc = fitz.open(pdf)

    counter: Counter[str] = Counter(x["title"] for x in toc)
    candidates: list[dict[str, Any]] = [
        x for x in toc if counter[x["title"]] == 1 and len(x["title"]) >= 4
    ]
    step: int = max(1, len(candidates) // max(1, sample_count))
    samples: list[dict[str, Any]] = candidates[::step][:sample_count]

    hit: int = 0
    for item in samples:
        title: str = item["title"]
        physical_page: int = int(item["page"]) + offset
        if physical_page > len(doc):
            continue
        page = doc.load_page(physical_page - 1)
        pix = page.get_pixmap(
            matrix=fitz.Matrix(VERIFY_MATRIX, VERIFY_MATRIX),
            alpha=False,
            colorspace=fitz.csRGB,
        )
        img = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
        buf = io.BytesIO()
        img.save(buf, format="PNG")
        res, _ = engine(buf.getvalue())
        head: list[str] = []
        if res:
            for box, text, score in res:
                ys = [q[1] for q in box]
                if min(ys) < pix.height * HEAD_RATIO and float(score) > MIN_SCORE:
                    head.append(text.strip())
        top: str = " / ".join(head[:5]) or "(none)"
        ok: bool = any(
            title[:MIN_PREFIX] in text or text[:MIN_PREFIX] in title for text in head
        )
        hit += 1 if ok else 0
        print(
            "dir p%3d -> pdf p%3d [%s] %-14s | %s"
            % (item["page"], physical_page, "OK" if ok else "??", title, top)
        )

    doc.close()
    print("\nbook=%s matched %d/%d (offset=%d)" % (book.get("id"), hit, len(samples), offset))
    return hit


def main() -> None:
    """CLI 入口。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pdf", help="PDF 路径")
    parser.add_argument("toc_positional", nargs="?", help="旧用法：toc.json 路径")
    parser.add_argument("--config", default=str(DEFAULT_CONFIG), help="books.json 路径")
    parser.add_argument("--book", help="书 id；省略时取配置中第一本书")
    parser.add_argument("--toc", help="目录 JSON 路径")
    parser.add_argument("--samples", type=int, default=SAMPLE_COUNT, help="抽检样本数")
    args = parser.parse_args()

    config: dict[str, Any] = load_config(args.config)
    book_id: str = args.book or str(config["books"][0]["id"])
    book: dict[str, Any] = get_book(config, book_id)
    toc_raw: str | None = args.toc or args.toc_positional
    if not toc_raw:
        toc_raw = book.get("dataSource", {}).get("rawDataFile")
    if not toc_raw:
        parser.error("缺少目录 JSON：请传 --toc 或在 dataSource.rawDataFile 中配置")
    toc_path: Path = Path(toc_raw)
    if not toc_path.is_absolute():
        toc_path = Path(__file__).resolve().parent.parent / toc_path
    toc: list[dict[str, Any]] = json.loads(toc_path.read_text(encoding="utf-8"))

    verify(args.pdf, toc, book, args.samples)


if __name__ == "__main__":
    main()
