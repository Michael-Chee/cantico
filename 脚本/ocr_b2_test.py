"""测试 OCR 能否从圣教歌选扫描页识别歌名标题。"""
import sys, io
import pymupdf as fitz
from PIL import Image
from rapidocr_onnxruntime import RapidOCR

pdf = sys.argv[1]
pages = [int(x) for x in sys.argv[2:]] or [1, 2, 3, 10, 50, 100]
engine = RapidOCR()
doc = fitz.open(pdf)

for pno in pages:
    if pno > len(doc): continue
    page = doc.load_page(pno - 1)
    pix = page.get_pixmap(matrix=fitz.Matrix(1.5, 1.5), alpha=False, colorspace=fitz.csRGB)
    img = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
    buf = io.BytesIO(); img.save(buf, format="PNG")
    result, _ = engine(buf.getvalue())
    # 取页面上方 20% 区域内的文字（标题通常在顶部）
    tops = []
    if result:
        for box, text, score in result:
            ys = [pt[1] for pt in box]
            if min(ys) < pix.height * 0.22 and score > 0.5:
                tops.append((round(min(ys)), text, round(score, 2)))
        tops.sort()
    print("page %3d: %s" % (pno, " | ".join(t[1] for t in tops[:8]) or "(no top text)"))
