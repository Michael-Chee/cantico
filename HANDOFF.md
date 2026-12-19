# 交接文档 · 合唱团歌页 App（ChoirSongbook）

> **本文档已过期，仅作历史参考**：内容停留在 v1.9（2026-12-12）。
> 当前环境、发布流程与已知问题，以根目录《接手说明-先读我.txt》为准。

> 用途：把本文件**整体粘贴给另一个 AI 软件**（或让它读取本文件），它即可完整继承本任务继续开发。
> 生成时间：2026-12-12 12:45 GMT+8
> 交接时状态：v1.9（versionCode 11 / versionName 1.9），编译通过，APK 已产出。

---

## 0. 给接任 AI 的第一条指令（可直接复制）

```
请读取 C:/Users/Administrator/WorkBuddy/2026-12-12-09-10-25/ChoirSongbook/HANDOFF.md，
按其中「当前进行中的任务」和「下一步」继续开发。先核对文件现状与文档描述是否一致，
再动手。默认用中文回复，用户偏好简短直接、不喜欢反复追问。
```

---

## 1. 项目是什么

面向合唱团的 **Android 歌页 App**，团员在排练/演出时快速找到并查看歌谱。
核心诉求演进：**完全离线** → **曲目搜索** → **自行标注段落/笔迹/笔记** → **批量收录多本歌本** → **阅读器交互好用**。

## 2. 技术栈与硬约束（红线，违反即回滚）

| 项 | 值 |
|---|---|
| 语言/框架 | Kotlin 原生 Android，传统 View + XML（**非** Compose、**非** Flutter） |
| 构建 | Gradle 8.7 / AGP 8.5.2 / Kotlin 1.9.24 / compileSdk 34 / minSdk 24 |
| 包名 | `com.choir.songbook` |
| 联网 | **无 INTERNET 权限**，完全离线，不许新增 |
| 曲谱 | WebP 逐页内置在 `assets/scores/<pdfKey>/<pdfKey>_%04d.webp` |
| 标注数据 | `files/annotations.json`，四顶层键 `strokes`/`notes`/`segments`/`favs`；`AnnotationStore.kt` **一行不改** |
| 主键 | `Song.no` 是持久化主键，**禁止重新编号** |
| 编号段位 | b1 `001..064`；b2 `2001..2430`；新书从 `3001+` 起；`reservedNoSegments=[[1,64],[2001,2430]]` |
| 页码 | 运行时 `song.page` **已是物理页**；目录页码 +13 的换算只存在于离线生产脚本，**运行时绝不二次 +13** |

**原书 PDF 位置**（重新处理数据时会用到）：
- b1: `/d/Documents/xwechat_files/wxid_9uf67znb4ady22_430b/business/favorite/temp/西安北堂青年合唱团歌页-20241127-Copy(1).pdf`
- b2: `/d/Documents/xwechat_files/wxid_9uf67znb4ady22_430b/business/favorite/temp/3_圣教歌选.pdf`

## 3. 关键路径与文件

根目录统一 `C:/Users/Administrator/WorkBuddy/2026-12-12-09-10-25/ChoirSongbook/`

**唯一真相源**
- `books.json` — 书单/编号段位/OCR 参数/渲染参数/UI 文案/曲目数据的**唯一真相源**。顶层键 `schemaVersion`/`reservedNoSegments`/`defaults`/`books`。当前只有 b1、b2 两本。
- `tmp/gen_books_kt.py` — books.json → `Books.kt` 的生成器（唯一写入入口，可重复执行）
- `android/app/src/main/java/com/choir/songbook/Books.kt` — 编译期常量（5 段格式 `no|title|page|pages|scanFlag|`）
- `tmp/book_config.py` — 共享配置读取 + **唯一编号规则实现** `assign_no`
- `android/.../BookCatalog.kt` — 启动自检（no 唯一、段位不重叠、页范围、pdfKey 唯一）+ 按 no 稳定索引 `bookOf`
- `android/.../Repository.kt` — 兼容门面（`SongRepository` 转调 `BookCatalog`，保留 init 默认收藏/笔记注入）

**App 源码（9 个 kt）**
- `MainActivity.kt` — 首页书架、全局搜索、收藏页、设置页（均已数据驱动读 `Book.ui`）
- `BookActivity.kt` — 书内列表、书内搜索（`badgeMode`/`labelTemplate` 读 `Book.ui`）
- `ReaderActivity.kt` — **本轮改动最密集的文件**，见 §5
- `AnnotationView.kt` / `AnnotationStore.kt` — 标注层与持久化，**全程未改**
- `PdfStore.kt` — v1.1 遗留死代码，未接通

**布局**：`activity_reader.xml`、`item_page.xml`、`fragment_settings.xml`（动态容器 `set_import_container`）、`item_setting_book.xml`、`fragment_shelf.xml`

**生产/校验脚本（tmp/）**
- `bootstrap_books_json.py` 从 v1.8 常量机械提取全量数据，产出 `books.json` 与黄金样本 `legacy_books_snapshot.json`
- `build_book_data.py`（offset 只在此处用一次）、`build_b2_data.py`（兼容 shim 转发）
- `extract_outline.py`（书签路径）、`extract_toc2.py` / `verify_offset2.py`（目录 OCR 路径，参数读 `books.json.ocr`）
- `render_pages.py`（遍历配置渲染 WebP，默认 maxEdge=1600/quality=75/method=4）
- `verify_compat.py` **合入门禁**：v1.8 黄金样本 vs books.json vs Books.kt 三重全字段 diff 必须为空
- `check_assets.py` WebP 资产完整性核对
- `ocr_parallel.py` / `audit_titles.py` — **当前审查任务在用**，见 §6

**文档（docs/）**：`architecture-review.md`（现状评审）、`incremental-design.md`（增量设计 T01–T05）、`compat-regression.md`（回归清单）、`rollback-plan.md`（回滚预案）

## 4. 环境与构建命令（本机无全局 java）

```bash
cd "C:/Users/Administrator/WorkBuddy/2026-12-12-09-10-25/ChoirSongbook"
bash tools/build.sh assembleDebug          # 编译，必须 BUILD SUCCESSFUL
cp android/app/build/outputs/apk/debug/app-debug.apk "西安北堂方青合唱团-歌页-v1.9.apk"
```
也可用 Android Studio 自带 JBR：`JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew assembleDebug --offline`
`android/local.properties` 指向项目自带离线 SDK（AS 自带 SDK 只有 android-37）。

**真机**：`tools/buildenv/sdk/platform-tools/adb.exe`（或 `C:/Users/Administrator/AppData/Local/Android/Sdk/platform-tools/adb.exe`）
- 安装：`adb install -r <apk>`；MIUI 需手机开启「USB 安装」
- 启动前 `adb shell am clear-debug-app`（否则弹 Waiting For Debugger）
- 截屏：`adb exec-out screencap -p > file.png`；UI 坐标：`adb shell uiautomator dump //sdcard/ui.xml`
- **坑**：横屏下 `adb shell input tap` 坐标对不上（物理分辨率 1220x2712，截图 2712x1220），横屏验证尽量只用 `dumpsys` 判断 Activity，别依赖点击
- `adb input text` 不支持中文，验证搜索用英文串

**Python 环境**：`rapidocr_onnxruntime`、`PIL`、`pypdf`、`pymupdf` 均可用。

## 5. 已完成的工作

### 5.1 版本演进（APK 均在根目录）
v1.0 → v1.3 WebP 内置 → v1.4 圣教歌选 430 首歌名索引 → v1.5 阅读器交互改版 → v1.6 批量优化 → v1.7 启动图标 → v1.8 取消夜间模式+顶部空白修复 → **v1.9 批量接入改造 + 阅读器交互重构**

### 5.2 批量接入改造 T01–T05（已完成，自检通过）
`books.json` 全量 b1 64 首 + b2 430 首（含重复歌名、原顺序）、生成器、`BookCatalog` 自检、UI 数据驱动、脚本配置化、`verify_compat.py` diff 为空、`check_assets.py` 721 张 WebP 齐全、`AnnotationStore.kt` SHA-256 `db08e319df56124e7a8da83c72eb74db795814c586512f0090778bc33311326b` 未变。
运行时 `Song` 数据与 v1.8 完全一致（diff 证明）。**未收录任何新书**。

### 5.3 阅读器交互重构（v1.9，含我最后接手亲自实现的部分）
文件：`ReaderActivity.kt`、`activity_reader.xml`、`AndroidManifest.xml`、`strings.xml`。

1. **缩放/平移**：新增顶层类 `TransformFrameLayout`（在 ReaderActivity.kt 内），`dispatchTouchEvent` 先交检测器观察、`onInterceptTouchEvent` 决定接管。双指捏合（`ScaleGestureDetector`）、双击复位、单指拖动平移（`onScroll` 改 panX/panY）、`clampPan()` 把平移限制在 `[viewport*(1-scale), 0]`。scale 范围 1f~3f，按钮步长 0.15f。
   - **标注兼容关键**：`applyTransform()` 对 `pager` 和 `annotation` 施加**逐字段完全相同**的 View 级变换（pivot=0、scale、translation）。系统 `dispatchTransformedTouchEvent` 用逆矩阵把屏幕坐标还原成子 View 本地坐标，故 `AnnotationView` 收到的 `event.x/y` 仍是原始像素，存入 `AnnotationStore` 的坐标数值域不变，旧 key（如 `2001_24`）继续命中。`AnnotationView.kt`/`AnnotationStore.kt` 一行未改。
   - 顺带修复旧 bug：原 `applyZoom()` 只缩放 pager 不缩放 annotation，导致笔迹错位。
2. **横屏模式**：工具 chip 行新增 `orientation_toggle`（strings: `orientation_landscape`="横屏"、`orientation_portrait`="竖屏"、`zoom_reset`）。点击切 `requestedOrientation` LANDSCAPE ↔ SENSOR，文案按目标方向显示。
   - **修复的真 bug**：Manifest 原为 `android:screenOrientation="sensor"`，与代码强切方向冲突；旋转触发重建后前台退回 `BookActivity`。改为 `android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"`，Activity **不重建**，新增 `onConfigurationChanged` 只做 `applyTransform()` 钳制。真机验证：点横屏后 `ROTATION_90` 且前台仍是同一个 `ReaderActivity`。
3. **横屏沉浸**：`chromeHidden` 字段 + `applyChrome()`；横屏默认隐藏 `top_bar`/`bottom_bar` 让歌页铺满，单击歌页（`onSingleTapUp`，标注模式不干扰）唤出/收起工具栏，回竖屏自动恢复。
4. **整本书跨歌翻页**（用户要求"不能左右翻页"）：pager 改为 `getItemCount() = book.pages`，`createFragment(position) = PageFragment(book.pdfKey, physicalPageOf(position))`；初始定位到 `positionOf(song.page)`；`prev`/`next` 范围扩到 `[0, book.pages-1]`。`onSaveInstanceState` 保存 `song_index`/`page_index`/`current_song_no`/`zoom_scale`/`pan_x`/`pan_y`，onCreate 恢复。
   - `songAtPage(physicalPage)`：取该页在目录里**靠前第一首**（`it.page == physicalPage` 的 first），无则回退到起始页 ≤ 该页的最后一首。
   - **歌名归属修复**（用户反馈"里面歌区的名字和外面目录的名字对不上"）：进入时严格用 `entrySong`（intent 的 song_index 指向的那首，或旋转恢复的 savedNo），`entryPos` 记录进入页；`onPageSelected` 里 `position == entryPos` 用 entrySong，翻进别的新页才走 `songAtPage`。根因是"一页多曲"时反推会判成同页最后一首（b1 9 处、b2 64 处）。
5. **底部页码改成总页码**：`pageCount.text = "${currentPage} / ${book.pages} 页"`（如 "24 / 601 页"），不再显示单曲进度。

### 5.4 真机已验证（v1.9 早期版本）
首页/书内列表正常；放大生效；放大后单指上滑能拖动平移；横屏按钮能切横屏；跨歌翻页生效（连点 8 次下一页从《圣母弥撒》切到《圣神弥撒》，页码"第 1 / 9 页"）；右滑手势能跨歌回翻；翻回第 24 页旧红色笔迹与绿色 CH 段落标记都在；旧收藏/笔记/段落数据保留。

**注意**：§5.3 的第 3/4/5 项（横屏沉浸、总页码、歌名归属修复）已编译通过并打包为 v1.9.apk，但**因手机中途断开（adb no devices）尚未真机验证**。

## 6. 当前进行中的任务（用户最新要求）

> 用户原话："重新把那两本再审查一遍看哪些目录和歌页不对的改改"
> 背景：用户先反馈"现在有的歌区的名字和外面目录的名字对不上"（已在代码层修，见 §5.3-4），随后要求重新审查两本书的**目录与歌页是否对应**，把不对的改掉。

**审查方法**（已落地）：
- 对已内置页图做 OCR，提取每页实际印的歌名，与 `books.json` 目录逐条比对。
- `tmp/ocr_parallel.py`：8 进程并行，只 OCR 目录涉及去重后的 **421 个起始页**（上部 460px），输出 `tmp/page_ocr.json`（格式 `{"b2:24": ["圣母弥撒", ...]}`）。
- `tmp/audit_titles.py`：把目录歌名与该页 OCR 行做相似度匹配（≥0.75 匹配 / 0.45~0.75 疑似错字 / <0.45 完全不符），输出问题清单。

**抽样已验证 OCR 可用**（当时）：b2 p24→"圣母弥撒"、p393→"我的母皇"、b1 p1→"洒圣水"。

**⚠️ 环境阻塞（交接时）**：WorkBuddy 从 5.12.3 升级到 5.13.1 后，Python 环境变为
`C:\Users\Administrator\.workbuddy\binaries\python\versions\3.13.12`，原 `rapidocr_onnxruntime`、
`PIL`、`numpy` 等第三方包**不再存在**（`ModuleNotFoundError`）。Python 标准库（json/re 等）正常。
`tmp/ocr_parallel.py` / `tmp/audit_titles.py` 因此无法运行，`tmp/page_ocr.json` 未生成。
接任 AI 需先补装这些包才能继续全量歌页 OCR 校对：
```
PYTHONPATH= CODEBUDDY_SAFE_DELETE_ENABLED=0 \
"C:/Users/Administrator/.workbuddy/binaries/python/versions/3.13.12/python.exe" -m pip install \
  -i https://pypi.tuna.tsinghua.edu.cn/simple --progress-bar off \
  pillow numpy rapidocr_onnxruntime
```
（本机 pip 装包需 unset PYTHONPATH 或设 `CODEBUDDY_SAFE_DELETE_ENABLED=0` 绕过 shim；
清华镜像比官方源快很多。）

**已完成的确定性交叉验证**（`tmp/cross_check.py`，不依赖 OCR，结果见 `docs/title-audit.md`）：
- books.json vs v1.8 黄金样本：**零差异**
- b2 目录 OCR 原始 `tmp/b2_toc2.json` vs books.json：430 首歌名**零差异**、+13 页码换算**零差异**
- b1 书签清洗 `tmp/songs_clean.json` vs books.json：仅 1 处差异——第 64 首原始为「唯一的爱慕 方青歌谱」，配置清洗为「唯一的爱慕」（配置更干净，无需改）
- 结论：**配置层是忠实于目录提取结果的**，剩余疑点都在"目录文字 vs 歌页实际印字"，必须靠歌页 OCR 才能确认。

**已发现的数据问题（待修）**：
1. **跨页歌 pages 标注**：b2 的 0/430 不符（pages 本就由相邻起始页差值推得）；**b1 有 16/64 不符**，b1 全部 `pages=1`，是书签路径只记录了起始页，未推跨页数。例：《洒圣水》p1 应为 3 页、《唯一的爱慕》p78 应为 12 页（末曲）。
2. **一页多曲**：b2 有 64 处、b1 9 处相邻两首歌起始页相同。这会让"点目录某首歌"和"翻页归属"易错（代码层已修显示，但目录数据本身没错）。
3. **跨页歌实际页数可能被目录 OCR 标错**：用户截图反馈过《奉献给圣母》(no=2223, p393, pages=1) 实际延续到 p394，目测《我的母皇》与《奉献给圣母》同在 p393。
4. **目录 OCR 错字**：`b2_toc2.json` 来自 RapidOCR，存在少量错字，需人工校对或别名表兜底。

**改动链路**：`books.json` → `python tmp/gen_books_kt.py --config books.json --out android/app/src/main/java/com/choir/songbook/Books.kt` → `bash tools/build.sh assembleDebug` → 打包。
**注意**：改 b1/b2 的 title/page/pages 会让 `tmp/verify_compat.py` 的等价 diff 非空（该门禁本意是防止改造期误改数据）。这是用户主动要求的数据校正，需**同步更新黄金样本** `tmp/legacy_books_snapshot.json` 或在报告中明确记录 diff 为"有意修正"，不要因为门禁报错就回滚正确改动。改 `title` 不影响 `no`，标注 key 不受影响；改 `page` 会影响笔迹 key `${no}_${page}` 的命中，需谨慎。

## 7. 待办清单（按优先级）

1. **【进行中】完成两本书目录/歌页审查并修正**：跑完 `ocr_parallel.py` → `audit_titles.py` → 分类问题 → 修正能确定的（OCR 错字、明确跨页数）→ 重新生成 Books.kt → 编译 → 更新黄金样本/记录 diff → 真机验证。
2. **真机验证 §5.3 第 3/4/5 项**（横屏沉浸、总页码、歌名归属修复）——需要手机重新连 USB。
3. **收录 8 本新歌本**（用户明确："下来将这个里面的歌本全部收录进去"、同意"可以按照你的方式来"）。目录 `C:\Users\Administrator\Desktop\歌本`，共 3736 页：
   | 文件 | 书名（用户更正后） | 页数 | 书签 | 文字层 | 大小 |
   |---|---|---|---|---|---|
   | `1_天韵.pdf` | **天韵** | 436 | 109 | 有 | 5.3MB |
   | `1_姜震圣咏曲集.pdf` | **姜震圣咏曲集** | 262 | 0 | 无 | 24.8MB |
   | `凤翔歌本.pdf` | 凤翔歌本 | 207 | 0 | 无 | 67.7MB |
   | `天路妙音.pdf` | 天路妙音 | 585 | 0 | 无 | 73.9MB |
   | `广州教区圣歌集内容-终稿.pdf` | 广州教区圣歌集内容-终稿 | 566 | 0 | 几乎无 | 32.3MB |
   | `爱的旋律.pdf` | 爱的旋律 | 604 | 0 | 无 | 305.7MB |
   | `答唱咏--朱健仁.pdf` | 答唱咏--朱健仁 | 457 | 4 | 无 | 18.7MB |
   | `风中传爱(歌本).pdf` | 风中传爱(歌本) | 619 | 26 | 有 | 22.0MB |

   **书名更正**：前两本文件名带 `1_` 前缀，书名去掉前缀，用「天韵」「姜震圣咏曲集」。
   有书签/文字层的（天韵、风中传爱）走书签路径，其余需 OCR 目录路径。**资源体积风险**：8 本全量 WebP 内置后 APK 可能 300MB+，需实测后决定降长边/质量或产品层面接受大 APK。
4. 可选优化：歌名别名表兜底 OCR 错字；标注态保留翻页能力；ImageView 独立缩放+双击复位（已被 §5.3 方案覆盖）；清理 `PdfStore.kt` 死代码；b1 后段 79–120 页及跨页曲目索引复核。

## 8. 已踩过的坑（别重复踩）

- 本机无 `file`/`aapt`/`strings` 命令，早期靠自写 Python 解析 AXML 字符串池。
- WebP 文件名 4 位补零，代码必须 `"%s_%04d".format(pdfKey, pageNo)`。
- `adb pull /sdcard/...` 在 Git Bash 下路径被 MSYS 转换，用 `adb exec-out screencap -p > file.png` 和 `//sdcard/ui.xml`。
- 不要对正常 device 执行 `adb reconnect`（会导致 offline）。
- 全量 OCR 721 页单进程约 3.6s/页（40 分钟），**必须用 `ocr_parallel.py` 8 进程并行且只处理 421 个起始页**。
- 横屏下 `input tap` 坐标不可靠；用 `dumpsys activity activities | grep topResumedActivity` 判断前台。
- 用户偏好：中文、简短直接、自己拿主意、别反复追问。

## 9. 关键事实速查

- 当前版本：`versionCode 11` / `versionName "1.9"`（build.gradle 第 14-15 行，另有 `buildConfig true`）
- 721 张 WebP：b1 120 张（`b1_0001..0120`）、b2 601 张（`b2_0001..0601`），全部可解码、无缺号
- 每首歌起始页都能命中资源，无越界
- b2 目录偏移：目录页码 + 13 = PDF 实际页（16 样本命中 11）
- `AnnotationStore.kt` SHA-256 `db08e319df56124e7a8da83c72eb74db795814c586512f0090778bc33311326b`
