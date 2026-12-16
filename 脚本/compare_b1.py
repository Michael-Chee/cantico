# -*- coding: utf-8 -*-
"""Compare the new choir PDF on the Desktop with the version used before."""
import sys, hashlib, os
import pymupdf

sys.stdout.reconfigure(encoding="utf-8")
NEW = r"C:\Users\Administrator\Desktop\歌本\西安北堂青年合唱团歌页.pdf"
OLD = r"D:\Documents\xwechat_files\wxid_9uf67znb4ady22_430b\business\favorite\temp\西安北堂青年合唱团歌页-20241127-Copy(1).pdf"

for label, path in (("NEW", NEW), ("OLD", OLD)):
    if not os.path.exists(path):
        print(label, "MISSING", path)
        continue
    with open(path, "rb") as f:
        head = f.read(8)
    print(f"===== {label}: {path}")
    print("  size MB:", round(os.path.getsize(path) / 1048576, 2), "| header:", head)
    try:
        d = pymupdf.open(path)
    except Exception as e:
        print("  OPEN FAILED:", e)
        continue
    print("  pages:", d.page_count, "| encrypted:", d.is_encrypted)
    print("  metadata:", {k: v for k, v in d.metadata.items() if v})
    toc = d.get_toc()
    print("  bookmarks:", len(toc))
    for t in toc:
        print("     ", t)
    empty = 0
    sizes = {}
    chars = 0
    for p in d:
        n = len(p.get_text().strip())
        chars += n
        empty += n == 0
        r = (round(p.rect.width), round(p.rect.height))
        sizes[r] = sizes.get(r, 0) + 1
    print("  pages without text:", empty, "| text chars:", chars)
    print("  page sizes:", sizes)
    d.close()

if os.path.exists(NEW) and os.path.exists(OLD):
    a, b = pymupdf.open(NEW), pymupdf.open(OLD)
    n = min(a.page_count, b.page_count)
    same = 0
    diffs = []
    for i in range(n):
        ra = a[i].get_pixmap(matrix=pymupdf.Matrix(0.5, 0.5), alpha=False).samples
        rb = b[i].get_pixmap(matrix=pymupdf.Matrix(0.5, 0.5), alpha=False).samples
        if len(ra) == len(rb) and hashlib.md5(ra).hexdigest() == hashlib.md5(rb).hexdigest():
            same += 1
        else:
            diffs.append(i + 1)
    print("===== comparison on the first", n, "pages")
    print("  identical pages:", same, "| different pages:", len(diffs))
    print("  different page numbers:", diffs)
