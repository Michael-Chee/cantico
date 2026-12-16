# -*- coding: utf-8 -*-
"""Rewrite the b1 (合唱团歌页) directory from the page-by-page review of the newest PDF.

Input : SONGS below (title, first page, page count), read page by page from
        C:\\Users\\Administrator\\Desktop\\歌本\\西安北堂青年合唱团歌页.pdf (140 pages).
Output: docs/b1-reviewed-directory.json (the reviewed source of truth)
        books.json (b1 songs only; other books untouched)
Backups go to tmp/backup-b1-before-rewrite/.
"""
from __future__ import annotations

import json
import shutil
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
ROOT = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook")
CONFIG = ROOT / "books.json"
REVIEWED = ROOT / "docs" / "b1-reviewed-directory.json"
OLD_CORRECTIONS = ROOT / "docs" / "b1-directory-corrections.json"
BOOKS_KT = ROOT / "android/app/src/main/java/com/choir/songbook/Books.kt"
BACKUP = ROOT / "tmp" / "backup-b1-before-rewrite"
TOTAL_PAGES = 140

# (歌名, 起始页, 页数)，按 PDF 页码顺序；同一页有两首时按页面上下顺序排列。
SONGS: list[tuple[str, int, int]] = [
    ("洒圣水", 1, 1), ("阿肋路亚", 1, 1),
    ("信德的奥迹", 2, 1), ("阿来路亚", 2, 1),
    ("上主！我在这里", 3, 1), ("主以真理祝圣他们", 3, 1),
    ("垂怜曲（方济各弥撒）", 4, 1), ("光荣颂", 4, 2), ("信经", 5, 3),
    ("欢呼曲", 8, 1), ("羔羊颂", 8, 1),
    ("法版天主经", 9, 1),
    ("天主经", 10, 1),
    ("天主经（五）", 11, 1), ("Pater Noster（VI）", 11, 1),
    ("圣枝主日进堂咏", 12, 1),
    ("请求玛利亚", 13, 1),
    ("当你呼召我的时候", 14, 1),
    ("全然献上", 15, 1),
    ("上主庭院", 16, 1),
    ("我的心只为你而跳动", 17, 1),
    ("活出基督歌", 18, 1),
    ("求主洁净我灵", 19, 1),
    ("基督的灵魂", 20, 1), ("求主洁净我心", 20, 1),
    ("我愿意", 21, 1),
    ("充满我", 22, 1),
    ("教友们来祭献吧", 23, 1),
    ("活石", 24, 1),
    ("请你牵起我的手", 25, 1),
    ("爱的真谛", 26, 1),
    ("我最爱的你", 27, 1),
    ("复活这一天", 28, 1),
    ("星冠之母", 29, 1),
    ("长留圣体中", 30, 1),
    ("上主请收纳", 31, 1),
    ("血染十架", 32, 1),
    ("十字架之路", 33, 1), ("耶稣我爱你", 33, 1),
    ("是谁", 34, 1),
    ("若翰劝世", 35, 1),
    ("除你以外", 36, 1),
    ("唯一最爱是你", 37, 3),
    ("主牵我手", 40, 1),
    ("祈求", 41, 1),
    ("上主是我的善牧", 42, 1),
    ("主，你读我心", 43, 1),
    ("活祭", 44, 2),
    ("告诉我", 46, 1),
    ("爱，我愿意", 47, 1),
    ("醒吧，夜已消逝", 48, 1),
    ("请来，救主耶稣", 49, 1),
    ("有一件礼物", 50, 1),
    ("触动我", 51, 1), ("你坐着为王", 51, 1),
    ("加尔瓦略山的爱", 52, 1),
    ("紫色的袍", 53, 1),
    ("如羔羊", 54, 2),
    ("当圣神在我心", 56, 1), ("伏求圣神（一）", 56, 1),
    ("献上", 57, 1), ("单单依靠你", 57, 1),
    ("太阳歌", 58, 1),
    ("医治的爱", 59, 1),
    ("人人都应当知道", 60, 1),
    ("爱是全部奉献", 61, 1),
    ("同声颂主", 62, 1),
    ("Anima Christi", 63, 1),
    ("Benedici il Signore", 64, 1),
    ("扶助我，耶稣", 65, 1), ("祂在这", 65, 1),
    ("跟随耶稣", 66, 1),
    ("基督之魂（Anima Christi）", 67, 1),
    ("凯旋曲", 68, 2), ("给予和参与", 69, 1),
    ("你爱之歌", 70, 3),
    ("寻找", 73, 1),
    ("天主的凝视", 74, 1),
    ("直到主耶稣再来时候", 75, 1),
    ("听从祂的声音", 76, 1),
    ("付出的爱", 77, 1),
    ("那双看不见的手", 78, 3),
    ("贫穷的耶稣", 81, 1),
    ("信仰的恩赐", 82, 1),
    ("献上感恩的祭", 83, 1),
    ("去吧！弥撒礼成", 84, 1),
    ("主祷文", 85, 1),
    ("主如明亮晨星", 86, 1),
    ("与你同走过", 87, 2),
    ("爱是不保留", 89, 1),
    ("渔人的渔夫", 90, 1),
    ("当祢为王", 91, 1),
    ("爱的誓言", 92, 1),
    ("你是我的父", 93, 2),
    ("主活在我心中", 95, 1),
    ("赞美之泉", 96, 1),
    ("太阳歌（一）", 97, 1),
    ("唤醒", 98, 1),
    ("和平工具", 99, 1),
    ("上主的祝福", 100, 1), ("方济祷词", 100, 1),
    ("祝福祷词", 101, 1),
    ("请你悦纳", 102, 1),
    ("奉献我所有", 103, 1),
    ("医治的神", 104, 1),
    ("主我邀请祢", 105, 1),
    ("交付", 106, 1),
    ("唯一的爱慕", 107, 6),
    ("一粒麦子", 113, 2),
    ("你们要默观主的谦卑", 115, 1),
    ("若", 116, 1),
    ("你是唯一", 117, 1),
    ("这一生最美的祝福", 118, 3),
    ("希望的朝圣者", 121, 3),
    ("主的圣诞", 124, 1),
    ("为了我", 125, 1),
    ("使命", 126, 3),
    ("最痛的时候", 129, 3),
    ("主，你读我心", 132, 1),
    ("爱，我愿意", 133, 4),
    ("圣方济的祷词", 137, 1),
    ("牵我的手", 138, 3),
]


def dump(data: object) -> str:
    """books.json 的既有写法：indent 2、CRLF、末尾换行。"""
    return json.dumps(data, ensure_ascii=False, indent=2).replace("\n", "\r\n") + "\r\n"


def main() -> None:
    # --- 自检：页码递增、页范围合法、140 页全部被覆盖 ---
    covered: set[int] = set()
    previous = 0
    for title, page, pages in SONGS:
        assert page >= previous, "页码未按顺序：%s p%d" % (title, page)
        previous = page
        assert 1 <= page and page + pages - 1 <= TOTAL_PAGES, title
        assert "|" not in title, title
        covered.update(range(page, page + pages))
    missing = sorted(set(range(1, TOTAL_PAGES + 1)) - covered)
    assert not missing, "未被任何歌曲覆盖的页：%s" % missing

    reviewed_songs = [
        {"no": "%03d" % (index + 1), "title": title, "page": page, "pages": pages, "scan": False}
        for index, (title, page, pages) in enumerate(SONGS)
    ]

    raw = CONFIG.read_bytes()
    config = json.loads(raw.decode("utf-8"))
    assert dump(config).encode("utf-8") == raw, "books.json 的排版与预期不符，已中止（未写入）"

    BACKUP.mkdir(parents=True, exist_ok=True)
    for source in (CONFIG, BOOKS_KT, OLD_CORRECTIONS):
        if source.is_file() and not (BACKUP / source.name).exists():
            shutil.copy2(source, BACKUP / source.name)

    book = next(item for item in config["books"] if item["id"] == "b1")
    book["songs"] = [{"no": s["no"], "title": s["title"], "page": s["page"], "pages": s["pages"], "scan": False} for s in reviewed_songs]
    book["desc"] = "%d 首 · 按最新版 PDF 逐页核对" % len(reviewed_songs)
    book["pages"] = TOTAL_PAGES
    book["dataSource"] = {
        "kind": "page_by_page_reviewed",
        "reviewedFile": "docs/b1-reviewed-directory.json",
    }
    CONFIG.write_bytes(dump(config).encode("utf-8"))

    REVIEWED.write_text(
        json.dumps(
            {
                "book": "b1",
                "source": "西安北堂青年合唱团歌页.pdf（140 页，2026-07 版）",
                "note": "歌名、起始页与页数为按最新版 PDF 逐页（含每页下半页）人工核对的结果；编号 001 起按页码顺序排列。",
                "songs": reviewed_songs,
            },
            ensure_ascii=False,
            indent=2,
        )
        + "\n",
        encoding="utf-8",
    )
    OLD_CORRECTIONS.write_text(
        json.dumps(
            {
                "book": "b1",
                "status": "superseded",
                "note": "原“快照 + 附录”式目录已废弃，b1 目录以 docs/b1-reviewed-directory.json 为准。",
            },
            ensure_ascii=False,
            indent=2,
        )
        + "\n",
        encoding="utf-8",
    )
    starts: dict[int, list[str]] = {}
    for song in reviewed_songs:
        starts.setdefault(song["page"], []).append(song["title"])
    print("b1：%d 首，001–%s" % (len(reviewed_songs), reviewed_songs[-1]["no"]))
    print("一页两首的页：", {page: names for page, names in starts.items() if len(names) > 1})
    print("备份：", BACKUP)


if __name__ == "__main__":
    main()
