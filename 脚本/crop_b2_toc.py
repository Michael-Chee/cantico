# -*- coding: utf-8 -*-
"""Crop the printed table-of-contents rows where the app's title differs, into one image."""
import json, sys
from pathlib import Path

sys.path.insert(0, r"C:\Users\Administrator\AppData\Local\Doubao\User Data\Default\.doubao\agent_mode\workspace\.sessions\38458826482916866\agents\m_0cwG8gwfkgc\pylib")
from PIL import Image, ImageDraw
from rapidocr_onnxruntime import RapidOCR

sys.stdout.reconfigure(encoding="utf-8")
ASSETS = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\android\app\src\main\assets\scores\b2")
OUT = Path(__file__).resolve().parent / "selfcheck" / "b2_toc_rows.png"
TARGETS = [  # (printed page in the contents, app title)
    (161, "白冷效外 / 白冷郊外"), (174, "耶稣玛利亚若瑟"), (191, "建定 / 建立圣体大礼"),
    (244, "我的生命、吾主、献给你"), (293, "我要 / 我愿永远赞美你"), (294, "谢主须 / 谢主颂"),
    (296, "爱美主 / 赞美主"), (300, "于 / 吁耶稣圣心"), (309, "于 / 吁隐藏着的天主"),
    (375, "补辱 / 补偿圣母圣心"), (516, "恩曲不休 / 恩典不休"), (548, "当祢呼唤我的时候"),
    (559, "劳菩 / 劳苦负重担的人"), (567, "不高不弃 / 不离不弃"), (568, "费美 / 赞美你"),
]
engine = RapidOCR()
rows = []
for page in range(6, 14):
    path = str(ASSETS / ("b2_%04d.webp" % page))
    image = Image.open(path).convert("RGB")
    result, _ = engine(path)
    for box in (result or []):
        (x1, y1), _, (x2, y2), _ = [tuple(p) for p in box[0]]
        text = box[1].replace(" ", "")
        for printed, label in TARGETS:
            if str(printed) == text or text.endswith(str(printed)) and len(text) <= len(str(printed)) + 3:
                rows.append((page, printed, label, image, (x1, y1, x2, y2)))
            else:
                # number printed as a separate box right after the title box
                pass
    result2 = result
    for i, box in enumerate(result2 or []):
        (x1, y1), _, (x2, y2), _ = [tuple(p) for p in box[0]]
        text = box[1].replace(" ", "")
        if text.isdigit():
            for printed, label in TARGETS:
                if int(text) == printed:
                    # title box: nearest text box to the left on the same line
                    best = None
                    for other in result2:
                        (a1, b1), _, (a2, b2), _ = [tuple(p) for p in other[0]]
                        if other is box or abs((b1 + b2) / 2 - (y1 + y2) / 2) > (y2 - y1) * 0.6 or a2 > x1:
                            continue
                        if best is None or a2 > best[0][0][1][0]:
                            best = other
                    left = best[0][0][0][0] - 30 if best else max(0, x1 - 420)
                    rows.append((page, printed, label, image, (max(0, left), y1 - 14, x2 + 14, y2 + 14)))

seen, strips = set(), []
for page, printed, label, image, (x1, y1, x2, y2) in sorted(rows, key=lambda r: (r[1], r[0])):
    key = (printed, int(y1))
    if key in seen:
        continue
    seen.add(key)
    crop = image.crop((int(x1), int(y1), int(x2), int(y2)))
    scale = 1100 / crop.width
    crop = crop.resize((1100, max(30, int(crop.height * scale))))
    strip = Image.new("RGB", (1500, crop.height + 8), "white")
    strip.paste(crop, (400, 4))
    ImageDraw.Draw(strip).text((8, 8), "printed p%d  %s" % (printed, label), fill="red")
    strips.append(strip)
    print("toc pdf page %d, printed %d: %s" % (page, printed, label))

sheet = Image.new("RGB", (1500, sum(s.height for s in strips) + 10), "white")
y = 0
for s in strips:
    sheet.paste(s, (0, y))
    y += s.height
sheet.save(OUT)
print("rows found:", len(strips), "of", len(TARGETS), "->", OUT)

check = Image.open(ASSETS / "b2_0138.webp").convert("RGB")
check.thumbnail((900, 1300))
check.save(OUT.parent / "b2_p138.png")
