# -*- coding: utf-8 -*-
"""Turn raw OCR boxes of the table of contents into draft rows (left / right column)."""
import os, sys, json, re
BASE = os.path.dirname(os.path.abspath(__file__))
sys.stdout.reconfigure(encoding="utf-8")
data = json.load(open(os.path.join(BASE, "hymn_pages", "toc_ocr.json"), encoding="utf-8"))

NUM = re.compile(r"^[^\d]*?(\d{1,3})\s*$")


def is_num(t):
    return bool(NUM.match(t)) and not re.search(r"[\u4e00-\u9fff]", t)


def group_rows(boxes):
    rows = []
    for b in sorted(boxes, key=lambda r: r[1]):
        yc = (b[1] + b[3]) / 2
        for r in rows:
            if abs(r["yc"] - yc) <= 16:
                r["boxes"].append(b)
                r["yc"] = sum((x[1] + x[3]) / 2 for x in r["boxes"]) / len(r["boxes"])
                break
        else:
            rows.append({"yc": yc, "boxes": [b]})
    for r in rows:
        r["boxes"].sort(key=lambda x: x[0])
    return sorted(rows, key=lambda r: r["yc"])


def clean(t):
    t = re.sub(r"[·•…\.。\s]+$", "", t)
    t = t.replace("…", "").replace(".", "").replace("。", "")
    return t.strip()


draft = {}
for pno in sorted(data, key=int):
    H = data[pno]["height"]
    boxes = [r for r in data[pno]["rows"] if r[1] < H - 120]
    nums = [r for r in boxes if is_num(r[4])]
    centers = sorted((r[0] + r[2]) / 2 for r in nums)
    gaps = [(centers[i + 1] - centers[i], i) for i in range(len(centers) - 1)]
    gi = max(gaps)[1]
    split_c = (centers[gi] + centers[gi + 1]) / 2
    left_nums = [r for r in nums if (r[0] + r[2]) / 2 < split_c]
    boundary = max(r[2] for r in left_nums) + 22
    cols = {"L": [r for r in boxes if r[0] < boundary], "R": [r for r in boxes if r[0] >= boundary]}
    out = {}
    for c, bl in cols.items():
        out[c] = []
        for r in group_rows(bl):
            title = ""
            page = ""
            for b in r["boxes"]:
                if is_num(b[4]):
                    page = NUM.match(b[4]).group(1)
                else:
                    t = clean(b[4])
                    m = re.search(r"(\d{1,3})$", t)
                    if m and not page:
                        page = m.group(1)
                        t = t[: m.start()]
                    title += t
            out[c].append({"y": round(r["yc"]), "title": title, "page": page})
    draft[pno] = {"boundary": round(boundary), "cols": out}

json.dump(draft, open(os.path.join(BASE, "hymn_pages", "toc_draft.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)

for pno in sorted(draft, key=int):
    print(f"=========== PDF p{pno}  boundary={draft[pno]['boundary']}")
    for c in "LR":
        for e in draft[pno]["cols"][c]:
            flag = "" if e["page"] else "  <<NO-NUM>>"
            print(f"  {c} {e['y']:>4} | {e['title'] or '(空)'} | {e['page']}{flag}")
