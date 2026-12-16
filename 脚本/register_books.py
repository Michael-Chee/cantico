# -*- coding: utf-8 -*-
"""Register songbooks in the app's books.json (re-runnable; replaces a book with the same id).
Usage: python register_books.py b3 b4 b5
Song lists come from import_toc/<source>.json (title, page[, pages]) produced by the parsers."""
import difflib
import json
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CONFIG = ROOT / "books.json"
BACKUP = ROOT / "tmp" / "backup-before-import"
HERE = Path(__file__).resolve().parent
T2S = json.loads((HERE / "import_toc" / "t2s_map.json").read_text(encoding="utf-8")) if (HERE / "import_toc" / "t2s_map.json").is_file() else {}
RENDER = {"maxEdge": 1600, "quality": 75, "method": 4}

# printed = 印刷页码 - 内置页号的差值（列表和阅读页显示印刷页码）
SPECS = {
    "b3": dict(pages=566, title="圣歌集", source="圣歌集", start=3001, cover="圣歌\n集", color="#3C6E8F", printed=-13),
    "b4": dict(pages=436, title="天韵", source="天韵", start=4001, cover="天韵", color="#6A5B8E", printed=0),
    "b5": dict(pages=619, title="风中传爱", source="风中传爱", start=5001, cover="风中\n传爱", color="#4F7A4A", printed=-18),
    "b6": dict(pages=207, title="圣乐集", source="圣乐集", start=6001, cover="圣乐\n集", color="#8A4B2F", printed=0),
    "b7": dict(pages=585, title="天路妙音", source="天路妙音", start=7001, cover="天路\n妙音", color="#2F6B6B", printed=0,
               unit="首", merge=False),
    "b8": dict(pages=262, title="姜震圣咏曲集", source="姜震圣咏曲集", start=8001, cover="姜震\n圣咏", color="#7A5A34", printed=0,
               merge=False),
    "b9": dict(pages=604, title="爱的旋律", source="爱的旋律", start=9001, cover="爱的\n旋律", color="#B0576B", printed=-4,
               merge=False),
    "b10": dict(pages=457, title="答唱咏", source="答唱咏--朱健仁", start=10001, cover="答唱\n咏", color="#44556B", printed=-20),
}
B2_PRINTED_OFFSET = -13  # 圣教歌选：内置页号 = 印刷页码 + 13


def align_printed(rows, songs, fallback_offset):
    """按目录页序列把 printed 对齐到 songs，长度必须等于歌曲数。

    早期实现按目录行索引直接 append，遇到合并/重排后就会与 songs 错位；
    这里用页序列对齐，多一行/少一行都能正确落到对应曲目。
    """
    doc_pages = [int(row["page"]) for row in rows]
    song_pages = [int(song["page"]) for song in songs]
    matcher = difflib.SequenceMatcher(None, doc_pages, song_pages, autojunk=False)
    result = [None] * len(songs)
    for tag, i1, i2, j1, j2 in matcher.get_opcodes():
        if tag in ("equal", "replace"):
            for offset in range(min(i2 - i1, j2 - j1)):
                result[j1 + offset] = int(rows[i1 + offset]["printed"])
    last = None
    for index, value in enumerate(result):
        if value is None:
            result[index] = (
                (last + 1) if last is not None else int(songs[index]["page"]) + fallback_offset
            )
        last = result[index]
    return [int(value) for value in result]


def main() -> None:
    config = json.loads(CONFIG.read_text(encoding="utf-8"))
    BACKUP.mkdir(parents=True, exist_ok=True)
    if not (BACKUP / "books.json").is_file():
        shutil.copy2(CONFIG, BACKUP / "books.json")
    for book_id in sys.argv[1:]:
        spec = SPECS[book_id]
        rows = json.loads((HERE / "import_toc" / (spec["source"] + ".json")).read_text(encoding="utf-8"))
        songs = []
        for row in rows:
            title = " ".join(str(row["title"]).replace("|", "／").split())
            title = "".join(T2S.get(c, c) for c in title)  # 歌名统一简体显示（繁简通用搜索见 App 内 Chinese.kt）
            # “乾”在“乾坤”中读 qián，不能简化成“干”；字表按字无法消歧，这里单独保留。
            title = title.replace("干坤", "乾坤")
            page, span = int(row["page"]), int(row.get("pages", 1))
            # 原书目录按页逐行列出同一首歌（如「垂怜颂 21、21、22…」）：合并成一条，页数取覆盖范围。
            if spec.get("merge", True) and songs and songs[-1]["title"] == title:
                last = songs[-1]
                last["pages"] = max(last["pages"], page + span - last["page"])
                continue
            songs.append({"no": "", "title": title, "page": page, "pages": span, "scan": True})
        for index, song in enumerate(songs):
            song["no"] = "%d" % (spec["start"] + index)
        ui = {"coverText": spec["cover"], "coverColor": spec["color"], "badgeMode": "page",
              "labelTemplate": spec["title"] + " · 第 {page} " + spec.get("unit", "页"), "settingsStatus": "songs",
              "settingsLabel": spec["title"], "printedOffset": spec["printed"]}
        # 目录页码与物理页差值恒定的书（如 b10 恒为 -20）不写 songPrinted，回退 printedPage 更可靠。
        diffs = {
            int(row["printed"]) - int(row["page"])
            for row in rows
            if "printed" in row and "page" in row
        }
        if len(diffs) > 1:
            ui["songPrinted"] = align_printed(rows, songs, spec["printed"])
        sidecar = HERE / "import_toc" / (spec["source"] + ".leftpages.json")
        if sidecar.is_file():  # 跨页歌本：每个内置页左半页的印刷页码
            ui["leftPages"] = json.loads(sidecar.read_text(encoding="utf-8"))
        book = {"title": spec["title"], "desc": "%d 首 · 按原书目录检索" % len(songs),
                "pages": spec["pages"],
                "noNamespace": {"start": spec["start"], "step": 1, "format": "%d"},
                "dataSource": {"kind": "toc_reviewed", "rawDataFile": "docs/%s-directory.json" % book_id},
                "ocr": None, "id": book_id, "render": RENDER, "ui": ui, "songs": songs}
        config["books"] = [b for b in config["books"] if b["id"] != book_id] + [book]
        config["books"].sort(key=lambda b: int(b["id"][1:]))
        (ROOT / "docs" / ("%s-directory.json" % book_id)).write_text(
            json.dumps(rows, ensure_ascii=False, indent=1), encoding="utf-8", newline="\n")
        print(book_id, spec["title"], len(songs), "首, 共", book["pages"], "页")
    for book in config["books"]:
        if book["id"] == "b2":
            book["ui"]["printedOffset"] = B2_PRINTED_OFFSET
    CONFIG.write_text(json.dumps(config, ensure_ascii=False, indent=1), encoding="utf-8", newline="\n")
    print("books.json 已更新:", [b["id"] for b in config["books"]])


if __name__ == "__main__":
    main()
