import sys, io
from pypdf import PdfReader
from PIL import Image

SAMPLE = 8
MAX_EDGE = 1600

for path in sys.argv[1:]:
    r = PdfReader(path)
    orig_total = 0
    webp_total = 0
    jpeg_total = 0
    n = 0
    for pg in r.pages[:SAMPLE]:
        for im in pg.images:
            try:
                raw = im.data
                orig_total += len(raw)
                img = Image.open(io.BytesIO(raw)).convert("RGB")
                img.thumbnail((MAX_EDGE, MAX_EDGE), Image.LANCZOS)
                b = io.BytesIO(); img.save(b, "WEBP", quality=75, method=4)
                webp_total += len(b.getvalue())
                b2 = io.BytesIO(); img.save(b2, "JPEG", quality=75, optimize=True)
                jpeg_total += len(b2.getvalue())
                n += 1
            except Exception:
                pass
    mb = lambda x: x / 1024 / 1024
    print("=== %s (%d pages, %d images sampled) ===" % (path.split("/")[-1], SAMPLE, n))
    if n:
        print("  original : %.2f MB" % mb(orig_total))
        print("  webp q75 : %.2f MB  -> %.0f%% of original" % (mb(webp_total), 100 * webp_total / orig_total))
        print("  jpeg q75 : %.2f MB  -> %.0f%% of original" % (mb(jpeg_total), 100 * jpeg_total / orig_total))
    # 整本体积外推（按样本页均摊）
    if n:
        pages = len(r.pages)
        per_page = webp_total / SAMPLE
        print("  est. whole book as webp: %.1f MB (over %d pages)" % (mb(per_page * pages), pages))
