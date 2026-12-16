"""测试 OCR 从圣教歌选扫描页识别文字，输出所有识别结果及位置。"""
import sys, io
import pymupdf as fitz
from PIL import Image
from rapidocr_onnxruntime import RapidOCR

pdf = sys.argv[1]
pages = [int(x) for x in sys.argv[2:]] or [1, 2, 3]
engine = RapidOCR()
doc = fitz.open(pdf)

for pno in pages:
    if pno > len(doc): continue
    page = doc.load_page(pno - 1)
    pix = page.get_pixmap(matrix=fitz.Matrix(1.5, 1.5), alpha=False, colorspace=fitz.csRGB)
    img = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
    buf = io.BytesIO(); img.save(buf, format="PNG")
    result, _ = engine(buf.getvalue())
    print("=== page %d (h=%d) ===" % (pno, pix.height))
    if not result:
        print("  NO TEXT")
        continue
    items = []
    for box, text, score in result:
        ys = [pt[1] for pt in box]
        xs = [pt[0] for pt in box]
        items.append((round(min(ys)), round(min(xs)), text, float(score)))
    items.sort()
    for y, x, text, score in items[:12]:
        print("  y=%4d x=%4d [%.2f] %s" % (y, x, score, text))
