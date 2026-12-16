# -*- coding: utf-8 -*-
"""Start page-title recognition workers in parallel (run from this folder)."""
import os
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
JOBS = [("天路妙音.pdf", 16, 585, 3), ("凤翔歌本.pdf", 7, 207, 1), ("爱的旋律.pdf", 18, 604, 2),
        ("姜震圣咏曲集.pdf", 11, 262, 1), ("答唱咏--朱健仁.pdf", 21, 457, 1)]
env = dict(os.environ, OMP_NUM_THREADS="2", PYTHONIOENCODING="utf-8")
pids = []
for name, first, last, count in JOBS:
    for index in range(count):
        log = open(HERE / ("top_run_%s_%d.txt" % (Path(name).stem[:3], index)), "w", encoding="utf-8")
        pids.append(subprocess.Popen([sys.executable, "-B", "-X", "utf8", "ocr_page_tops.py", name,
                                      str(first), str(last), str(index), str(count)],
                                     cwd=str(HERE), env=env, stdout=log, stderr=subprocess.STDOUT).pid)
print("started", pids)
