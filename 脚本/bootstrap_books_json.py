#!/usr/bin/env python3
"""从 v1.8 Repository.kt 的 Kotlin 常量引导生成 books.json 与兼容基线快照。

用途（一次性迁移工具，保留以便复现）：
  1. 读取改造前 Repository.kt 中的 BOOK1_DATA / BOOK2_DATA 字符串常量；
  2. 按旧 parseBook1()/parseBook2() 的完全相同的规则还原 Song 列表
     （no、title、page、pages、scan、顺序，含重复歌名条目，绝不去重）；
  3. 写入仓库根 books.json（唯一真相源）与 tmp/legacy_books_snapshot.json
     （v1.8 黄金样本，供 tmp/verify_compat.py 做全字段 diff）。

产出后禁止再手工改动 songs 数组：新书通过 books.json 追加，
旧书数据任何改动都会被 T04 的等价守卫拦截。
"""
from __future__ import annotations

import argparse
import ast
import json
import re
from pathlib import Path
from typing import Any

ROOT: Path = Path(__file__).resolve().parent.parent
DEFAULT_REPO: Path = ROOT / "android/app/src/main/java/com/choir/songbook/Repository.kt"
DEFAULT_CONFIG: Path = ROOT / "books.json"
DEFAULT_SNAPSHOT: Path = ROOT / "tmp/legacy_books_snapshot.json"

# v1.8 实际颜色取自 res/values/colors.xml（cover_b1 / cover_b2），
# 与设计文档示例色值不同，以真实代码为准，保证 UI 视觉零变化。
UI_META: dict[str, dict[str, Any]] = {
    "b1": {
        "coverText": "歌页\n✝",
        "coverColor": "#2F4858",
        "badgeMode": "no_last2",
        "labelTemplate": "简谱 · 第 {no} 首",
        "settingsStatus": "pages",
        "settingsLabel": "合唱团歌页",
    },
    "b2": {
        "coverText": "圣教\n歌选",
        "coverColor": "#7A5A34",
        "badgeMode": "page",
        "labelTemplate": "圣教歌选 · 第 {page} 页",
        "settingsStatus": "songs",
        "settingsLabel": "圣教歌选（三）",
    },
}

BOOK_COMMON: dict[str, dict[str, Any]] = {
    "b1": {
        "title": "西安北堂方青合唱团歌页",
        "desc": "64 首 · 真实歌名与页码",
        "pages": 120,
        "legacyNoRule": {
            "start": 1,
            "pad": 3,
            "note": "历史规则，禁止修改：padStart(3,'0') → 001..064",
        },
        "noNamespace": {"start": 1, "step": 1, "format": "%03d"},
        "dataSource": {"kind": "bookmark", "rawDataFile": "tmp/songs_clean.json"},
        "ocr": None,
    },
    "b2": {
        "title": "圣教歌选（三）",
        "desc": "430 首 · 按目录歌名检索",
        "pages": 601,
        "legacyNoRule": {
            "start": 2001,
            "pad": 0,
            "note": "历史规则，禁止修改：(2000 + index + 1) → 2001..2430",
        },
        "noNamespace": {"start": 2001, "step": 1, "format": "%d"},
        "dataSource": {"kind": "toc_ocr", "rawDataFile": "tmp/b2_toc2.json"},
        "ocr": {
            "tocPages": [6, 14],
            "renderMatrix": 2.0,
            "rowGroupPx": 28,
            "offset": 13,
            "maxPages": 12,
            "totalPages": 601,
            "titleMinLen": 2,
            "titleMaxLen": 20,
        },
    },
}

RENDER: dict[str, int] = {"maxEdge": 1600, "quality": 75, "method": 4}


def read_kotlin_const(source: str, name: str) -> str:
    """提取 Kotlin `private const val NAME = "a" + "b"` 拼接后的字符串。"""
    pattern = re.compile(
        r"private\s+const\s+val\s+" + re.escape(name) + r"\s*=\s*"
        r"((?:\s*\"[^\"]*\"\s*\+?\s*)+)",
        re.MULTILINE,
    )
    match = pattern.search(source)
    if match is None:
        raise ValueError("未找到 Kotlin 常量: " + name)
    chunks: list[str] = re.findall(r'"([^"]*)"', match.group(1))
    if not chunks:
        raise ValueError("Kotlin 常量为空: " + name)
    # Kotlin 与 Python 的字符串转义对本数据集完全兼容（无反斜杠特殊序列）。
    return "".join(ast.literal_eval('"' + chunk + '"') for chunk in chunks)


def parse_book1(data: str) -> list[dict[str, Any]]:
    """按 v1.8 parseBook1() 的 step(2) 规则还原 64 首。"""
    parts: list[str] = data.split("|")
    songs: list[dict[str, Any]] = []
    index: int = 0
    while index + 1 < len(parts):
        songs.append(
            {
                "no": str(index // 2 + 1).zfill(3),
                "title": parts[index],
                "page": int(parts[index + 1]),
                "pages": 1,
                "scan": False,
            }
        )
        index += 2
    return songs


def parse_book2(data: str) -> list[dict[str, Any]]:
    """按 v1.8 parseBook2() 的三元组循环还原 430 首。"""
    parts: list[str] = data.split("|")
    songs: list[dict[str, Any]] = []
    index: int = 0
    while index + 2 < len(parts):
        songs.append(
            {
                "no": str(2000 + len(songs) + 1),
                "title": parts[index],
                "page": int(parts[index + 1]),
                "pages": int(parts[index + 2]),
                "scan": True,
            }
        )
        index += 3
    return songs


def build_books(legacy: dict[str, list[dict[str, Any]]]) -> list[dict[str, Any]]:
    """组装 books.json 的 books 数组（顺序固定 b1、b2）。"""
    books: list[dict[str, Any]] = []
    for book_id in ("b1", "b2"):
        common: dict[str, Any] = json.loads(json.dumps(BOOK_COMMON[book_id]))
        common["id"] = book_id
        common["render"] = dict(RENDER)
        common["ui"] = dict(UI_META[book_id])
        # 配置中只存 title/page/pages/scan；no 由 legacyNoRule 现场生成。
        common["songs"] = [
            {
                "title": song["title"],
                "page": song["page"],
                "pages": song["pages"],
                "scan": song["scan"],
            }
            for song in legacy[book_id]
        ]
        books.append(common)
    return books


def write_json(path: Path, payload: Any) -> None:
    """以稳定格式写出 UTF-8 JSON。"""
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps(payload, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )


def main() -> None:
    """CLI 入口。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, default=DEFAULT_REPO, help="v1.8 Repository.kt 路径")
    parser.add_argument("--config", type=Path, default=DEFAULT_CONFIG, help="输出 books.json 路径")
    parser.add_argument("--snapshot", type=Path, default=DEFAULT_SNAPSHOT, help="输出兼容基线快照路径")
    args = parser.parse_args()

    source: str = args.repo.read_text(encoding="utf-8")
    legacy: dict[str, list[dict[str, Any]]] = {
        "b1": parse_book1(read_kotlin_const(source, "BOOK1_DATA")),
        "b2": parse_book2(read_kotlin_const(source, "BOOK2_DATA")),
    }

    config: dict[str, Any] = {
        "schemaVersion": 1,
        "reservedNoSegments": [[1, 64], [2001, 2430]],
        "defaults": {"render": dict(RENDER)},
        "books": build_books(legacy),
    }
    write_json(args.config, config)

    snapshot: dict[str, Any] = {
        "source": "v1.8 Repository.kt BOOK1_DATA / BOOK2_DATA",
        "note": "黄金样本：字段与旧 parseBook1()/parseBook2() 完全一致，含重复歌名条目，禁止修改",
        "books": [
            {
                "id": book_id,
                "pages": BOOK_COMMON[book_id]["pages"],
                "songs": legacy[book_id],
            }
            for book_id in ("b1", "b2")
        ],
    }
    write_json(args.snapshot, snapshot)

    for book_id in ("b1", "b2"):
        songs: list[dict[str, Any]] = legacy[book_id]
        print(
            "%s: %d songs, no %s..%s, page %d..%d"
            % (
                book_id,
                len(songs),
                songs[0]["no"],
                songs[-1]["no"],
                min(s["page"] for s in songs),
                max(s["page"] for s in songs),
            )
        )
    print("written:", args.config)
    print("written:", args.snapshot)


if __name__ == "__main__":
    main()
