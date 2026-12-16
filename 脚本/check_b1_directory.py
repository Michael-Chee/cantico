# -*- coding: utf-8 -*-
"""Check the b1 directory against the titles read page by page from the PDF."""
import json, re, sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
config = json.loads(Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\books.json").read_text(encoding="utf-8"))
book = next(b for b in config["books"] if b["id"] == "b1")

PAGES = {
    1: "洒圣水/阿肋路亚", 2: "信德的奥迹/阿来路亚", 3: "上主我在这里/主以真理祝圣他们",
    4: "方济各弥撒/垂怜曲", 5: "", 6: "", 7: "", 8: "欢呼曲/羔羊颂", 9: "法版天主经", 10: "天主经",
    11: "天主经五/Pater Noster VI", 12: "圣枝主日进堂咏", 13: "请求玛利亚", 14: "当你呼召我的时候",
    15: "全然献上", 16: "上主庭院", 17: "我的心只为你而跳动", 18: "活出基督歌", 19: "求主洁净我灵",
    20: "基督的灵魂/求主洁净我心", 21: "我愿意", 22: "充满我", 23: "教友们来祭献吧", 24: "活石",
    25: "请你牵起我的手", 26: "爱的真谛", 27: "我最爱的你", 28: "复活这一天", 29: "星冠之母",
    30: "长留圣体中", 31: "上主请收纳", 32: "血染十架", 33: "十字架之路/耶稣我爱你", 34: "是谁",
    35: "若翰劝世", 36: "除你以外", 37: "唯一最爱是你", 38: "", 39: "", 40: "主牵我手/与主同行",
    41: "祈求", 42: "上主是我的善牧", 43: "主你读我心", 44: "活祭", 45: "", 46: "告诉我", 47: "爱我愿意",
    48: "醒吧夜已消逝", 49: "请来救主耶稣", 50: "有一件礼物", 51: "触动我/你坐着为王", 52: "加尔瓦略山的爱",
    53: "紫色的袍", 54: "如羔羊", 55: "", 56: "当圣神在我心/伏求圣神一", 57: "献上/单单依靠你", 58: "太阳歌",
    59: "医治的爱", 60: "人人都应当知道", 61: "爱是全部奉献", 62: "同声颂主", 63: "Anima Christi",
    64: "Benedici il Signore", 65: "扶助我耶稣/祂在这", 66: "跟随耶稣", 67: "基督之魂", 68: "凯旋歌",
    69: "给予和参与", 70: "你爱之歌", 71: "", 72: "", 73: "寻找", 74: "天主的凝视", 75: "直到主耶稣再来时候",
    76: "听从祂的声音", 77: "付出的爱", 78: "那双看不见的手", 79: "", 80: "", 81: "贫穷的耶稣",
    82: "生命信仰信仰的恩赐", 83: "献上感恩的祭", 84: "去吧弥撒礼成", 85: "主祷文", 86: "主如明亮晨星",
    87: "与你同走过", 88: "", 89: "爱是不保留", 90: "渔人的渔夫", 91: "当祢为王", 92: "爱的誓言",
    93: "你是我的父", 94: "", 95: "主活在我心中", 96: "赞美之泉", 97: "太阳歌一", 98: "唤醒", 99: "和平工具",
    100: "上主的祝福/方济祷词", 101: "祝福祷词", 102: "请你悦纳", 103: "奉献我所有", 104: "医治的神",
    105: "主我邀请祢", 106: "交付", 107: "唯一的爱慕", 108: "", 109: "一粒麦子", 110: "", 111: "", 112: "",
    113: "", 114: "", 115: "你们要默观主的谦卑", 116: "若", 117: "你是唯一", 118: "这一生最美的祝福",
    119: "", 120: "", 121: "希望的朝圣者", 122: "", 123: "", 124: "主的圣诞", 125: "为了我", 126: "使命",
    127: "", 128: "", 129: "最痛的时候", 130: "", 131: "", 132: "主你读我心", 133: "爱我愿意", 134: "",
    135: "", 136: "", 137: "圣方济的祷词", 138: "牵我的手", 139: "", 140: "",
}


def norm(text):
    return re.sub(r"[^0-9A-Za-z\u4e00-\u9fff]", "", text).lower()


print("== 1. 每首目录条目的起始页上是否印着这首歌名")
listed_on = {}
for song in book["songs"]:
    titles = [norm(t) for t in PAGES[song["page"]].split("/") if t]
    name = norm(song["title"])
    hit = any(name == t or (len(name) >= 2 and (name in t or t in name)) for t in titles)
    listed_on.setdefault(song["page"], []).append(song["title"])
    if not hit:
        print("  NOT ON ITS PAGE  %s %s -> p%d, page has: %s" % (song["no"], song["title"], song["page"], PAGES[song["page"]]))

print("== 2. 页上印着、但目录里没有以该页起始的歌")
for page, text in PAGES.items():
    for title in [t for t in text.split("/") if t]:
        if not any(norm(title) in norm(x) or norm(x) in norm(title) for x in listed_on.get(page, [])):
            print("  p%d  %s  (directory starts here: %s)" % (page, title, listed_on.get(page, [])))

print("== 3. 一页两首（同一页起始的目录条目）")
for page, titles in sorted(listed_on.items()):
    if len(titles) > 1:
        print("  p%d  %s" % (page, " + ".join(titles)))

print("== 4. 目录里没有被任何歌覆盖的页")
covered = set()
for song in book["songs"]:
    covered.update(range(song["page"], song["page"] + song["pages"]))
print("  ", [p for p in range(1, book["pages"] + 1) if p not in covered] or "none")

print("== 5. 歌名相同的不同条目")
seen = {}
for song in book["songs"]:
    seen.setdefault(song["title"], []).append((song["no"], song["page"]))
for title, items in seen.items():
    if len(items) > 1:
        print("  %s  %s" % (title, items))
