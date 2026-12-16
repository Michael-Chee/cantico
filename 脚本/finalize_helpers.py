# -*- coding: utf-8 -*-
"""Match a scanned songbook's contents rows against the text recognised at the top of each page,
fill in page numbers the contents OCR missed, and write import_toc\<name>.json.
Every function is pure; call from a small per-book driver."""
import re
from scan_helpers import match_on_page, similarity, TOP, load

HEADINGS = re.compile(r"^(目录|目錄|[一二三四五六七八九十壹贰叁]+、|[A-Z]、|[A-Z][、.．]|卷[一二三]|.{1,6}篇$|附录|附錄|經曲|经曲|索引)")


def looks_like_heading(title: str) -> bool:
    return bool(HEADINGS.match(title)) or bool(re.fullmatch(r"弥撒曲[一二三四五六七八九十]+", title))


def resolve(rows, stem, to_pdf, from_pdf=None, need=0.6, window=1):
    """rows: [[title, printed page or None], ...] in contents order.
    to_pdf(printed) -> PDF page holding that printed page; from_pdf(pdf) -> printed page (for corrections).
    Returns (entries, report): entries = [[title, printed or None, pdf, ratio, state]]."""
    entries, report = [], {"corrected": [], "filled": [], "dropped": [], "weak": []}
    for index, (title, printed) in enumerate(rows):
        before = next((e[1] for e in reversed(entries) if e[1] is not None), None)
        after = next((r[1] for r in rows[index + 1:] if r[1] is not None), None)
        if printed is not None:
            pdf = to_pdf(printed)
            ratio, _ = match_on_page(title, stem, pdf)
            state = "ok" if ratio >= need else "weak"
            if ratio < need or ratio < 0.8:
                # 看看前后一页是否明显更像（目录页码被认错时在这里纠正）
                for step in (-window, window):
                    other = pdf + step
                    r2, _ = match_on_page(title, stem, other)
                    if r2 > ratio + 0.15 and r2 >= need:
                        fixed = from_pdf(other) if from_pdf else printed + step
                        if (before is None or fixed >= before) and (after is None or fixed <= after):
                            report["corrected"].append([title, printed, fixed, round(ratio, 2), round(r2, 2)])
                            printed, pdf, ratio, state = fixed, other, r2, "ok"
                        break
            if state == "weak":
                report["weak"].append([title, printed, round(ratio, 2)])
            entries.append([title, printed, pdf, ratio, state])
            continue
        # 目录上没认出页码：在前后两条的页码之间找页顶歌名最像的一页
        low = before if before is not None else (after - 12 if after is not None else 1)
        high = after if after is not None else (low + 12)
        best, best_ratio = None, 0.0
        for candidate in range(low, high + 1):
            ratio, _ = match_on_page(title, stem, to_pdf(candidate))
            if ratio > best_ratio:
                best, best_ratio = candidate, ratio
        if best is not None and best_ratio >= need:
            entries.append([title, best, to_pdf(best), best_ratio, "filled"])
            report["filled"].append([title, best, round(best_ratio, 2)])
        elif looks_like_heading(title):
            report["dropped"].append(title)
        elif best is not None:
            entries.append([title, best, to_pdf(best), best_ratio, "guessed"])
            report["dropped"].append("GUESS " + title + " " + str(best))
        else:
            report["dropped"].append("NO PAGE " + title)
    return entries, report
