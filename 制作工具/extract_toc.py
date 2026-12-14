"""从圣教歌选目录页(6-14) OCR 提取 歌名|页码 表。"""
import sys, io, json, re
import pymupdf as fitz
from PIL import Image
from rapidocr_onnxruntime import RapidOCR

pdf = sys.argv[1]
out = sys.argv[2]
engine = RapidOCR()
doc = fitz.open(pdf)

all_items = []
for pno in range(6, 15):  # 目录页
    page = doc.load_page(pno - 1)
    pix = page.get_pixmap(matrix=fitz.Matrix(1.8, 1.8), alpha=False, colorspace=fitz.csRGB)
    img = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
    buf = io.BytesIO(); img.save(buf, format="PNG")
    result, _ = engine(buf.getvalue())
    if not result:
        continue
    # 按行聚类：y 相近的归为一行
    rows = {}
    for box, text, score in result:
        xs = [p[0] for p in box]; ys = [p[1] for p in box]
        cx = sum(xs) / len(xs); cy = sum(ys) / len(ys)
        row_key = round(cy / 25)  # 25px 一行
        rows.setdefault(row_key, []).append((cx, text, float(score), min(ys)))

    for rk in sorted(rows):
        cells = sorted(rows[rk])
        # 左栏 x<一半, 右栏 x>=一半；每栏内 "歌名 页码"
        mid = pix.width / 2
        for col, lo, hi in [("L", 0, mid), ("R", mid, pix.width)]:
            line = [c for c in cells if lo <= c[0] < hi]
            if len(line) < 2:
                continue
            # 页码通常是纯数字，且在行尾（x 最大）
            nums = [c for c in line if re.fullmatch(r'\d{1,3}', c[1].strip())]
            names = [c for c in line if not re.fullmatch(r'\d{1,3}', c[1].strip())]
            if not nums or not names:
                continue
            pageno = int(nums[-1][1].strip())
            title = ''.join(c[1].strip() for c in sorted(names))
            title = re.sub(r'[·•\-—\s]+', '', title)
            if 1 <= pageno <= 601 and 1 <= len(title) <= 20:
                all_items.append({"title": title, "page": pageno})

# 去重（按标题+页）
seen = set(); uniq = []
for it in all_items:
    k = (it["title"], it["page"])
    if k in seen: continue
    seen.add(k); uniq.append(it)

json.dump(uniq, open(out, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print("extracted %d entries" % len(uniq))
for it in uniq[:30]:
    print("  p%3d %s" % (it["page"], it["title"]))
