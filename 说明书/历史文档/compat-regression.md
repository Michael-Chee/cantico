# 兼容回归清单（批量接入改造 · v1.8 → v1.9）

> 目的：证明改造没有改变 b1/b2 的任何曲目数据，且真机已有的 `annotations.json` 原样命中。
> 本清单是合入门禁：自动化守卫任一失败则**不发布**。

---

## 1. 自动化守卫（每次改配置或生成物后必跑）

| # | 命令 | 通过标准 | 本次结果 |
|---|---|---|---|
| 1 | `python tmp/verify_compat.py` | b1/b2 的 `no/title/page/pages/scan/顺序` 对 v1.8 黄金快照 diff 为空 | PASS：b1=64、b2=430，diff 空 |
| 2 | `python tmp/check_assets.py` | 每首歌的 page 都有 WebP，数量与配置一致，无缺失/多余/越界 | PASS：b1=120、b2=601，共 721 张 |
| 3 | `python tmp/gen_books_kt.py` | 段位不重叠、页范围合法，生成物可重建 | PASS：001..064 / 2001..2430 |
| 4 | `sha256sum android/app/src/main/java/com/choir/songbook/AnnotationStore.kt` | 与基线 `db08e319df56124e7a8da83c72eb74db795814c586512f0090778bc33311326b` 一致 | PASS：未修改 |
| 5 | `grep -i INTERNET android/app/src/main/AndroidManifest.xml` | 无匹配（完全离线） | PASS：无权限声明 |
| 6 | `bash tools/build.sh` | BUILD SUCCESSFUL | PASS（见发布记录） |

黄金快照来源：`tmp/legacy_books_snapshot.json`，由 `tmp/bootstrap_books_json.py` 从改造前
`Repository.kt` 的 `BOOK1_DATA` / `BOOK2_DATA` 机械提取，含"你爱之歌""爱的真谛""那双看不见的手"
等重复歌名条目，`no` 不同、顺序原样保留。

---

## 2. 真机功能回归（升级安装后逐项实测）

前置：先用 v1.8 产生真实标注样本并备份：

```bash
adb pull /data/data/com.choir.songbook/files/annotations.json <backup>/annotations_v18.json
```

| 场景 | 操作 | 通过标准 |
|---|---|---|
| 书架 | 打开 App 看书架 | 2 本书；b1 封面「歌页 ✝」深蓝 `#2F4858`，b2 封面「圣教 歌选」棕 `#7A5A34`；计数文案不变 |
| 书内列表 | 分别进入 b1 / b2 | b1 徽标显示编号后两位、文案「简谱 · 第 X 首」；b2 徽标「页」、文案「圣教歌选 · 第 X 页」 |
| 全局搜索 | 搜「爱的真谛」「2001」「你爱之歌」 | b1/b2 命中数与改造前一致；点击跳到正确的歌（含重复歌名不同页） |
| 书内搜索 | 在 b2 搜「圣母弥撒」 | 命中 no=2001、page=24，点开显示第 24 页；**不得出现二次 +13** |
| 翻页到末页 | 打开 b2 最后一首「圣咏八调式」(no=2430, page=599, pages=3) | 可翻到 601 页，不越界、不空白 |
| 笔迹兼容 | 打开 no=2001 第 24 页 | 真机旧 key `2001_24` 的笔迹原样显示；新画一笔后重载仍在 |
| 笔记兼容 | 打开 b1「爱的真谛」(no=015) | 默认排练笔记仍在；修改后重载正常 |
| 段落兼容 | 打开有段落标签的旧歌 | 段落列表与跳转页位置不变（`page` 仍是物理页） |
| 收藏兼容 | 看收藏 Tab | 旧 `favs` 数组中的 no 全部命中；b1/b2 收藏数不变 |
| 设置页 | 打开设置 | 状态行两行：「合唱团歌页 120 页」「圣教歌选（三）430 首」；歌本管理 toast 正常 |
| 离线 | 关闭网络/无 INTERNET 权限 | 全部功能可用，无联网请求 |

---

## 3. 边界用例（改造引入的新机制）

| 用例 | 预期 |
|---|---|
| 人为把某首 no 改成与其他书重复 | debug 构建启动抛 `IllegalStateException`；release 构建 `Log.e` 并跳过冲突书，其余书可用 |
| 人为把新书 no 段设为 2500（撞保留段位） | `gen_books_kt.py` 生成期直接拒绝，无法产出 Kotlin |
| 配置追加一本假想书（songs 为空、pages=0） | 书架第 3 张封面、书内文案、设置页第 3 行状态均由 `ui` 驱动；无 `IndexOutOfBounds` |
| 升级安装覆盖 v1.8 | `annotations.json` 不被清理/重写；新书标注 v1.8 不展示但保留 |

---

## 4. 新书接入流程（本轮不执行，供后续 8 本使用）

1. 在 `books.json` 追加一段配置：`id/title/desc/pages`、`noNamespace`（3001+）、
   `dataSource.kind`（`bookmark` / `toc_ocr`）、`ocr` 参数、`render`、`ui` 元信息。
2. 按数据来源跑：`extract_toc2.py` → `verify_offset2.py` → `build_book_data.py`（offset 只用一次）。
3. 渲染：`render_pages.py --config books.json --pdf-dir <dir> --assets <assetsDir>`。
4. 生成：`python tmp/gen_books_kt.py --config books.json --out <Books.kt>`。
5. 门禁：`verify_compat.py`（b1/b2 仍须空 diff）+ `check_assets.py` + 构建 + 真机回归。
6. 版本递增后发布。任何一步失败按 `docs/rollback-plan.md` 回退。

> 硬底线：任何回退路径都不得清空或重写 `annotations.json`。
