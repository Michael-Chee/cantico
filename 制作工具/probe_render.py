import sys, io, time
import pymupdf as fitz
from PIL import Image

p = sys.argv[1]
d = fitz.open(p)
pg = d.load_page(0)
r = pg.rect
print('page rect: %.0f x %.0f' % (r.width, r.height))
scale = 1600 / max(r.width, r.height)
t = time.time()
pix = pg.get_pixmap(matrix=fitz.Matrix(scale, scale), alpha=False, colorspace=fitz.csRGB)
print('render size: %d x %d, time %.1fs' % (pix.width, pix.height, time.time() - t))
img = Image.frombytes('RGB', (pix.width, pix.height), pix.samples)
for q in [70, 75, 80]:
    b = io.BytesIO()
    img.save(b, 'WEBP', quality=q, method=4)
    print('q%d: %.0f KB' % (q, len(b.getvalue()) / 1024))
