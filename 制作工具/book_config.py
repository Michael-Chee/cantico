"""books.json 配置读取工具（T02 所有生产脚本共用）。

集中处理配置路径与字段默认值，使脚本内不再散落任何具体书名、页码偏移或 OCR 常量。
"""
from __future__ import annotations

import json
from pathlib import Path
from typing import Any

ROOT: Path = Path(__file__).resolve().parent.parent
DEFAULT_CONFIG: Path = ROOT / "books.json"


def load_config(path: str | Path | None = None) -> dict[str, Any]:
    """读取并做基本结构校验的 books.json。"""
    target: Path = Path(path) if path else DEFAULT_CONFIG
    if not target.is_file():
        raise FileNotFoundError("找不到配置文件: %s" % target)
    config: dict[str, Any] = json.loads(target.read_text(encoding="utf-8"))
    if config.get("schemaVersion") != 1:
        raise ValueError("不支持的 schemaVersion: %s" % config.get("schemaVersion"))
    if not isinstance(config.get("books"), list) or not config["books"]:
        raise ValueError("配置中 books 必须是非空数组")
    return config


def get_book(config: dict[str, Any], book_id: str) -> dict[str, Any]:
    """按 id 精确取书配置；找不到时给出可选 id 列表。"""
    for book in config["books"]:
        if book.get("id") == book_id:
            return book
    available: str = ", ".join(str(b.get("id")) for b in config["books"])
    raise KeyError("配置中不存在 book id=%s（可选：%s）" % (book_id, available))


def ocr_of(book: dict[str, Any]) -> dict[str, Any]:
    """安全取 ocr 配置；非 OCR 书返回空字典，由调用方用默认值处理。"""
    value: Any = book.get("ocr")
    return value if isinstance(value, dict) else {}


def render_of(book: dict[str, Any], config: dict[str, Any]) -> dict[str, Any]:
    """渲染参数：book 级覆盖 defaults.render。"""
    merged: dict[str, Any] = dict(config.get("defaults", {}).get("render", {}))
    value: Any = book.get("render")
    if isinstance(value, dict):
        merged.update(value)
    return merged


def assign_no(book: dict[str, Any], count: int | None = None) -> list[str]:
    """分配 no：历史书用 legacyNoRule，新书用 noNamespace。

    这是全仓库唯一的编号规则实现，生成器、数据生产脚本、兼容守卫共用，
    确保 b1 的 001..064、b2 的 2001..2430 在任何链路都不会漂移。
    """
    if count is None and any("no" in song for song in book["songs"]):
        numbers = [str(song["no"]) for song in book["songs"]]
        if len(numbers) != len(set(numbers)):
            raise ValueError("曲目编号重复")
        return numbers
    rule: dict[str, Any] | None = book.get("legacyNoRule")
    if rule is None:
        rule = book["noNamespace"]
    start: int = int(rule["start"])
    step: int = int(rule.get("step", 1))
    pad: int = int(rule.get("pad", 0))
    fmt: str = str(rule.get("format") or (("%%0%dd" % pad) if pad > 0 else "%d"))
    total: int = len(book["songs"]) if count is None else count
    return [fmt % (start + step * index) for index in range(total)]
