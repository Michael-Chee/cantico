# -*- coding: utf-8 -*-
"""Compare the b2 directory in the app with the book's own table of contents."""
import json, re, sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
toc = json.loads(Path(r"C:\Users\Administrator\Doubao\chats\2026-12-12\new-chat\歌单数据\songs_shengjiao.json").read_text(encoding="utf-8"))["songs"]
config = json.loads(Path(r"C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\books.json").read_text(encoding="utf-8"))
app = next(b for b in config["books"] if b["id"] == "b2")["songs"]
app_sorted = sorted(app, key=lambda s: (s["page"], s["no"]))
print("table of contents rows:", len(toc), "| app entries:", len(app))


def norm(text):
    return re.sub(r"[\s，,。．.！!？?、：:；;（）()「」《》—\-–·…]+$|^[（(]", "", text.strip())


by_page = {}
for s in app:
    by_page.setdefault(s["page"], []).append(s)

page_mismatch, unmatched = [], []
for row in toc:
    candidates = by_page.get(row["pdfPage"], [])
    hit = [c for c in candidates if norm(c["title"]) == norm(row["title"])]
    if not hit:
        loose = [c for c in app_sorted if norm(c["title"]) == norm(row["title"])]
        if loose:
            page_mismatch.append((row["title"], row["pdfPage"], [c["page"] for c in loose]))
        else:
            unmatched.append((row["title"], row["pdfPage"], [c["title"] for c in candidates]))
print("rows whose title is on a different page in the app:", len(page_mismatch))
for item in page_mismatch:
    print("   %s  toc p%d  app p%s" % item)
print("rows with no entry on that page and no same-title entry:", len(unmatched))
for item in unmatched:
    print("   %s  toc p%d  app has on that page: %s" % item)

toc_keys = {(norm(r["title"]), r["pdfPage"]) for r in toc}
extra = [s for s in app if (norm(s["title"]), s["page"]) not in toc_keys]
print("app entries that are not in the table of contents at that page:", len(extra))
for s in extra:
    print("   %s《%s》p%d" % (s["no"], s["title"], s["page"]))

shared = {p: v for p, v in by_page.items() if len(v) > 1}
print("pages where 2+ songs start: %d pages, %d songs" % (len(shared), sum(len(v) for v in shared.values())))
multi = [s for s in app if s.get("pages", 1) > 1]
print("multi-page entries:", len(multi), "| total pages", next(b for b in config["books"] if b["id"] == "b2")["pages"])
covered = set()
for s in app:
    covered.update(range(s["page"], s["page"] + s.get("pages", 1)))
print("pages not covered by any entry:", [p for p in range(1, 602) if p not in covered][:80])
