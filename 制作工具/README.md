# 制作工具说明

这里的东西是「做歌本」时用的小程序，**不参与 App 运行**，只在改目录、加新书、发版时用。

Python 脚本用 Python 3 直接跑，没有第三方依赖。OCR 那几个要装 tesseract，文件开头有说明。

## 每次改目录都要跑的三个（顺序不能反）

| 脚本 | 干什么 |
| --- | --- |
| `gen_books_kt.py` | 把 `books.json` 生成 `Books.kt`（生成文件，别手改） |
| `check_assets.py` | 核对每本书的谱面图齐不齐、页码有没有断号 |
| `verify_compat.py` | 核对 `Books.kt` 和 `books.json` 一不一致，防漏生成 |

```bash
python 制作工具/gen_books_kt.py
python 制作工具/check_assets.py
python 制作工具/verify_compat.py
```

## 打新包 / 发版

| 脚本 | 干什么 |
| --- | --- |
| `打新包.ps1` | 本地一键编译出安装包 |
| `发版.ps1` | 建 GitHub 发行版、传安装包、改 `update.json`，一条命令发完 |

用法见 `说明书/02-怎么发新版.md`。

## 目录数据

| 脚本 | 干什么 |
| --- | --- |
| `book_config.py` | 各本书的配置常量，其他脚本都从这读 |
| `bootstrap_books_json.py` | 从零生成 `books.json` 骨架 |
| `build_book_data.py` / `build_b2_data.py` | 把提取出的目录合成书条目 |
| `inject_b2.py` | 把某本书的条目塞进现有的 `books.json` |

## 目录提取 / OCR

| 脚本 | 干什么 |
| --- | --- |
| `extract_toc.py` / `extract_toc2.py` | 从 PDF 文字层抓目录（有文字层的书用这个，最快） |
| `extract_outline.py` | 读 PDF 自带的书签（不准，一般不用） |
| `ocr_all_pages.py` / `ocr_parallel.py` | 扫描版整本 OCR |
| `ocr_probe.py` / `ocr_b2_test.py` / `ocr_b2_test2.py` | 小样试跑，调 OCR 参数 |
| `audit_titles.py` / `audit_omr.py` | 抽查歌名和页码对不对 |
| `cross_check.py` | 目录和谱面交叉比对 |
| `verify_offset.py` / `verify_offset2.py` | 算「目录页码 → 实际第几页」的偏移量 |
| `inspect_pdf.py` | 看 PDF 页数、有没有文字层、图片怎么分布 |

## 页图渲染

| 脚本 | 干什么 |
| --- | --- |
| `render_pages.py` | PDF 逐页渲染成 WebP，按 `<编号>_0001.webp` 命名 |
| `compress_probe.py` | 试不同压缩参数，权衡清晰度和体积 |
| `make_icon.py` | 生成 App 图标各尺寸 |
| `make_samples.py` / `probe_*.py` | 抽样和探针，当时排查用，日常不用 |

> 带 `probe` 字样的一次性脚本留着只为可追溯，可以不管。

## 注意

脚本里的路径已经按新目录改好（`App源代码/`）。如果在别的机器上跑，`book_config.py` 是靠「脚本上一级目录」定位 `books.json` 的，把整个仓库结构保持原样即可。