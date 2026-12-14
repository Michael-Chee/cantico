"""探查圣教歌选前若干页：是否有文字层，图像尺寸，页数规律。"""
import sys
import pymupdf as fitz

doc = fitz.open(sys.argv[1])
print('total pages:', len(doc))
for i in [0, 1, 2, 3, 4, 9, 49, 99, 299, 599]:
    if i >= len(doc): continue
    p = doc.load_page(i)
    txt = p.get_text().strip()
    imgs = p.get_images(full=True)
    print('page %3d: text_len=%d imgs=%d  text=%r' %
          (i + 1, len(txt), len(imgs), txt[:80]))
