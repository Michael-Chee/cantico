# -*- coding: utf-8 -*-
"""Inventory of the songbook PDFs: pages, bookmarks, text layer, page images."""
import sys
from pathlib import Path

import pymupdf

sys.stdout.reconfigure(encoding="utf-8")
FOLDER = Path(r"C:\Users\Administrator\Desktop\歌本")

for path in sorted(FOLDER.glob("*.pdf")):
    doc = pymupdf.open(path)
    toc = doc.get_toc()
    text_pages = 0
    text_chars = 0
    scanned = 0
    for page in doc:
        chars = len(page.get_text().strip())
        if chars:
            text_pages += 1
            text_chars += chars
        elif page.get_images():
            scanned += 1
    first = doc[0].rect
    print(
        "%s | pages=%d | toc=%d | textPages=%d chars=%d | imageOnlyPages=%d | %.0fx%.0f | encrypted=%s"
        % (path.name, len(doc), len(toc), text_pages, text_chars, scanned, first.width, first.height, doc.is_encrypted)
    )
    for item in toc[:6]:
        print("    toc:", item)
    if len(toc) > 6:
        print("    toc: ...", toc[-1])
    sample = ""
    for page in doc:
        sample = page.get_text().strip()
        if sample:
            break
    if sample:
        print("    sample text:", repr(sample[:80]))
    doc.close()
