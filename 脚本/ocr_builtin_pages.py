# -*- coding: utf-8 -*-
"""OCR every page image that is built into the app (b1 and b2) and save the text boxes."""
import json, sys
from multiprocessing import Pool
from pathlib import Path

PYLIB = r"C:\Users\Administrator\AppData\Local\Doubao\User Data\Default\.doubao\agent_mode\workspace\.sessions\38458826482916866\agents\m_0cwG8gwfkgc\pylib"
ASSETS = Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\android\app\src\main\assets\scores")
OUT = Path(__file__).resolve().parent / "ocr_pages"
COUNTS = {"b1": 140, "b2": 601}
_engine = None


def work(job):
    global _engine
    book, page = job
    if _engine is None:
        sys.path.insert(0, PYLIB)
        from rapidocr_onnxruntime import RapidOCR
        _engine = RapidOCR()
    path = str(ASSETS / book / ("%s_%04d.webp" % (book, page)))
    result, _ = _engine(path)
    return job, [[float(v) for v in box[0][0]] + [float(v) for v in box[0][2]] + [box[1], float(box[2])]
                 for box in (result or [])]


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    OUT.mkdir(exist_ok=True)
    jobs = [(book, page) for book, total in COUNTS.items() for page in range(1, total + 1)]
    done = {book: {} for book in COUNTS}
    with Pool(6) as pool:
        for index, ((book, page), boxes) in enumerate(pool.imap_unordered(work, jobs, chunksize=4), start=1):
            done[book][page] = boxes
            if index % 50 == 0 or index == len(jobs):
                print("ocr %d/%d" % (index, len(jobs)), flush=True)
    for book, pages in done.items():
        (OUT / (book + ".json")).write_text(json.dumps(pages, ensure_ascii=False), encoding="utf-8")
        print("saved", book, len(pages), "pages", flush=True)
