"""验证目录页码与 PDF 实际页的偏移量。OCR 若干页首行，对比目录预期歌名。"""
import sys, io
import pymupdf as fitz
from PIL import Image
from rapidocr_onnxruntime import RapidOCR

pdf = sys.argv[1]
engine = RapidOCR()
doc = fitz.open(pdf)

# 目录说: 圣母弥撒 p11, 信友弥撒 p91, 新生王 p148
# OCR 看 PDF 第 11, 91, 148 页及其附近的首行文字
for pno in [11, 12, 13, 91, 92, 148, 149]:
    if pno > len(doc): continue
    page = doc.load_page(pno - 1)
    pix = page.get_pixmap(matrix=fitz.Matrix(1.3, 1.3), alpha=False, colorspace=fitz.csRGB)
    img = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
    buf = io.BytesIO(); img.save(buf, format="PNG")
    res, _ = engine(buf.getvalue())
    lines = []
    if res:
        for box, text, score in res:
            ys = [p[1] for p in box]
            if min(ys) < pix.height * 0.15 and float(score) > 0.6:
                lines.append(text)
    print("PDF p%3d top: %s" % (pno, " / ".join(lines[:4]) or "(none)"))
