# -*- coding: utf-8 -*-
"""Write the two song indexes in one shared schema."""
import os, sys, json
BASE = os.path.dirname(os.path.abspath(__file__))
sys.stdout.reconfigure(encoding="utf-8")
OUT_DIR = r"C:\Users\Administrator\Doubao\chats\2026-12-12\new-chat\歌单数据"
os.makedirs(OUT_DIR, exist_ok=True)

# ---------- 1. 圣教歌选 (converted from the verified table of contents) ----------
raw = json.load(open(os.path.join(OUT_DIR, "songs_shengjiao.json"), encoding="utf-8"))
hymns = []
for s in raw["songs"]:
    cat = s["section"] + ((" › " + s["group"]) if s["group"] else "")
    hymns.append({
        "id": s["id"], "title": s["title"], "category": cat,
        "page": s["page"], "pdfPage": s["pdfPage"], "endPage": s["pdfPage"],
    })
book1 = {
    "book": "圣教歌选",
    "source": "3_圣教歌选.pdf",
    "totalPdfPages": 601,
    "pdfPageOffset": 13,
    "note": "page 为书内印刷页码；pdfPage 为打开 PDF 时跳转的页序号（从 1 开始）= page + 13。",
    "songs": hymns,
}

# ---------- 2. 西安北堂青年合唱团歌页 (title, first PDF page, last PDF page, 编号) ----------
C = [
    ("洒圣水", 1, 1, "1"), ("阿肋路亚", 1, 1, None),
    ("信德的奥迹", 2, 2, None), ("阿来路亚", 2, 2, None),
    ("上主！我在这里", 3, 3, "50"), ("主以真理祝圣他们", 3, 3, "51"),
    ("方济各弥撒（垂怜曲·光荣颂·信经）", 4, 7, "2"), ("欢呼曲·羔羊颂", 8, 8, None),
    ("法版天主经", 9, 9, "2"), ("天主经", 10, 10, None), ("天主经（五）", 11, 11, "4"),
    ("圣枝主日 进堂咏", 12, 12, None), ("请求玛利亚", 13, 13, "6"), ("当你呼召我的时候", 14, 14, None),
    ("全然献上", 15, 15, None), ("上主庭院", 16, 16, "3"), ("我的心只为你而跳动", 17, 17, "5"),
    ("活出基督歌", 18, 18, "7"), ("求主洁净我灵", 19, 19, "7"), ("基督的灵魂", 20, 20, None),
    ("求主洁净我心", 20, 20, None), ("我愿意", 21, 21, "8"), ("充满我", 22, 22, "9"),
    ("教友们来祭献吧", 23, 23, "10"), ("活石", 24, 24, "12"), ("请你牵起我的手", 25, 25, "12"),
    ("爱的真谛", 26, 26, "13"), ("我最爱的你", 27, 27, "15"), ("复活这一天", 28, 28, "17"),
    ("星冠之母", 29, 29, "18"), ("长留圣体中", 30, 30, "19"), ("上主请收纳", 31, 31, "20"),
    ("血染十架", 32, 32, "21"), ("十字架之路", 33, 33, "22"), ("耶稣我爱你", 33, 33, "16"),
    ("是谁", 34, 34, "22"), ("若翰劝世", 35, 35, "23"), ("除你以外", 36, 36, "24"),
    ("唯一最爱是你", 37, 39, "25"), ("主牵我手（与主同行）", 40, 40, None), ("祈求", 41, 41, "30"),
    ("上主是我的善牧", 42, 42, "32"), ("主，你读我心", 43, 43, "33"), ("活祭", 44, 45, "34"),
    ("告诉我", 46, 46, "35"), ("爱，我愿意", 47, 47, "37"), ("醒吧，夜已消逝", 48, 48, "38"),
    ("请来，救主耶稣", 49, 49, "39"), ("有一件礼物", 50, 50, "40"), ("触动我", 51, 51, "28"),
    ("你坐着为王", 51, 51, None), ("加尔瓦略山的爱", 52, 52, "41"), ("紫色的袍", 53, 53, "42"),
    ("如羔羊", 54, 55, "43"), ("当圣神在我心", 56, 56, "44"), ("伏求圣神（一）", 56, 56, None),
    ("献上", 57, 57, "45"), ("单单依靠你", 57, 57, None), ("太阳歌", 58, 58, "47"),
    ("医治的爱", 59, 59, "48"), ("人人都应当知道", 60, 60, "49"), ("爱是全部奉献", 61, 61, "53"),
    ("同声颂主", 62, 62, "54"), ("Anima Christi", 63, 63, None), ("Benedici il Signore", 64, 64, None),
    ("扶助我，耶稣", 65, 65, None), ("祂在这", 65, 65, None), ("跟随耶稣", 66, 66, None),
    ("基督之魂（Anima Christi）", 67, 67, None), ("凯旋歌", 68, 69, None), ("给予和参与", 69, 69, "29"),
    ("你爱之歌", 70, 72, "52"), ("寻找", 73, 73, None), ("天主的凝视", 74, 74, "46"),
    ("直到主耶稣再来时候", 75, 75, None), ("听从祂的声音", 76, 76, None), ("付出的爱", 77, 77, None),
    ("那双看不见的手", 78, 80, "14"), ("贫穷的耶稣", 81, 81, None), ("生命信仰·信仰的恩赐", 82, 82, None),
    ("献上感恩的祭", 83, 83, None), ("去吧！弥撒礼成", 84, 84, None), ("主祷文", 85, 85, None),
    ("主如明亮晨星", 86, 86, None), ("与你同走过", 87, 88, None), ("爱是不保留", 89, 89, None),
    ("渔人的渔夫", 90, 90, None), ("当祢为王", 91, 91, None), ("爱的誓言", 92, 92, None),
    ("你是我的父", 93, 94, None), ("主活在我心中", 95, 95, None), ("赞美之泉", 96, 96, None),
    ("太阳歌（一）", 97, 97, None), ("唤醒", 98, 98, None), ("和平工具", 99, 99, None),
    ("上主的祝福", 100, 100, None), ("方济祷词", 100, 100, None), ("祝福祷词", 101, 101, None),
    ("请你悦纳", 102, 102, None), ("奉献我所有", 103, 103, None), ("医治的神", 104, 104, None),
    ("主我邀请祢", 105, 105, None), ("交付", 106, 106, None), ("唯一的爱慕", 107, 108, None),
    ("一粒麦子", 109, 114, None), ("你们要默观主的谦卑", 115, 115, None), ("若", 116, 116, None),
    ("你是唯一", 117, 117, None), ("这一生最美的祝福", 118, 120, None),
]
choir = []
for i, (t, a, b, no) in enumerate(C, start=1):
    choir.append({"id": i, "title": t, "category": None, "no": no, "page": 0, "pdfPage": a, "endPage": b})
book2 = {
    "book": "西安北堂青年合唱团歌页",
    "source": "西安北堂青年合唱团歌页-20241127-Copy(1).pdf",
    "totalPdfPages": 120,
    "pdfPageOffset": 0,
    "note": "no 为原 PDF 书签中的编号（原书签有缺号，部分书签页码有误，已按页面实际内容校正）；pdfPage 为歌谱起始页，endPage 为结束页。",
    "songs": choir,
}

for s in hymns:
    s.setdefault("no", None)
    s.setdefault("category", s.get("category"))
for name, book in (("songs_shengjiao.json", book1), ("songs_hechangtuan.json", book2)):
    path = os.path.join(OUT_DIR, name)
    json.dump(book, open(path, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
    print(name, "songs:", len(book["songs"]), "bytes:", os.path.getsize(path))

# every PDF page of the choir book should be covered by at least one song
covered = set()
for s in choir:
    covered.update(range(s["pdfPage"], s["endPage"] + 1))
print("choir pages not covered:", sorted(set(range(1, 121)) - covered))
print("hymnal pages out of range:", [s["title"] for s in hymns if not 1 <= s["pdfPage"] <= 601])
