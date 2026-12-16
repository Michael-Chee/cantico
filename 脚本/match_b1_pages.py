# -*- coding: utf-8 -*-
"""Match the 120 page images already inside the app (old version) against the 140 pages of the new PDF."""
import os, sys
import numpy as np
import pymupdf
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")
NEW = r"C:\Users\Administrator\Desktop\歌本\西安北堂青年合唱团歌页.pdf"
OLD_DIR = r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\android\app\src\main\assets\scores\b1"
W, H = 40, 56


def sig(img):
    g = img.convert("L").resize((W, H), Image.BILINEAR)
    a = np.asarray(g, dtype=np.float32).ravel()
    a -= a.mean()
    n = np.linalg.norm(a)
    return a / n if n else a


old = []
for i in range(1, 121):
    im = Image.open(os.path.join(OLD_DIR, f"b1_{i:04d}.webp")).convert("RGB")
    old.append(sig(im))
old = np.stack(old)
new = []
with pymupdf.open(NEW) as d:
    for p in d:
        pm = p.get_pixmap(matrix=pymupdf.Matrix(0.35, 0.35), alpha=False)
        new.append(sig(Image.frombytes("RGB", (pm.width, pm.height), pm.samples)))
new = np.stack(new)
sim = old @ new.T  # [120, 140]
best_new = sim.argmax(axis=1) + 1
best_score = sim.max(axis=1)
rev = sim.argmax(axis=0) + 1  # for each new page, the best old page

print("old page -> best new page (score); '+' marks a new page with no old match")
shift_counts = {}
for i in range(120):
    shift_counts[int(best_new[i]) - (i + 1)] = shift_counts.get(int(best_new[i]) - (i + 1), 0) + 1
    flag = "" if best_score[i] > 0.80 else "   << weak match"
    print(f"  old {i+1:>3} -> new {int(best_new[i]):>3}  shift {int(best_new[i]) - (i+1):>3}  score {best_score[i]:.2f}{flag}")
print("shift histogram (new - old -> count):", dict(sorted(shift_counts.items())))
unmatched = [j + 1 for j in range(len(new)) if sim[:, j].max() < 0.80]
print("new pages with no good old match:", unmatched)
print("total new pages:", len(new))
