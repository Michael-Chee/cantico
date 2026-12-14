# 合唱团歌页 App 现状架构梳理（Architecture Review）

> 评审性质：纯现状梳理 / 代码评审，**不涉及任何源码修改**。
> 目标：为"批量上传多本歌本"提供一份可靠的现状基线与接入地图。
> 版本基线：v1.8（versionCode 10），Kotlin 原生 Android，传统 View 体系（非 Compose），完全离线。
> 评审依据：逐一读取 `android/app/src/main/java/com/choir/songbook/` 下全部 7 个 Kotlin 文件、`AndroidManifest.xml`、`app/build.gradle`、`tmp/` 下数据准备脚本，并核验 `assets/scores` 资产实际数量。

---

## 1. 架构概览

### 1.1 技术栈

| 维度 | 选型 | 来源佐证 |
|---|---|---|
| 语言 / 构建 | Kotlin 1.9.24 + AGP 8.5.2 + Gradle 8.7 | 项目基线（team-lead 提供） |
| SDK | compileSdk 34 / targetSdk 34 / minSdk 24 | `app/build.gradle:8,12-13` |
| JVM 目标 | Java 17（`sourceCompatibility`/`jvmTarget = '17'`） | `app/build.gradle:25-30` |
| UI 体系 | 传统 View + XML 布局 + `AppCompatActivity` + `Fragment` | 全部 Activity/Fragment 源码 |
| 核心 UI 组件 | RecyclerView 1.3.2、ViewPager2 1.1.0、Material 1.12.0、ConstraintLayout | `app/build.gradle:37-45` |
| 异步 | kotlinx-coroutines-android 1.7.3（依赖已引入，但**当前源码中未见实际使用**） | `app/build.gradle:45` |
| 图片 | 逐页 WebP 存于 `assets`，`BitmapFactory` 解码 + `LruCache(12)` | `ReaderActivity.kt:187-221` |
| 持久化 | 单个 JSON 文件 `files/annotations.json`（`org.json`），无数据库 | `AnnotationStore.kt:13-44` |
| 网络 | **无 INTERNET 权限**，Manifest 未声明任何 uses-permission | `AndroidManifest.xml` 全文 |
| 数据准备（离线 Python） | pypdf（书签）、PyMuPDF/fitz（渲染 + 目录 OCR）、Pillow、RapidOCR-ONNXRuntime | `tmp/*.py` |

### 1.2 分层结构

```
┌─────────────────────────────────────────────────────────────┐
│ 表现层 (UI)                                                  │
│  MainActivity ─┬─ ShelfFragment（书架 + 全局搜索）            │
│                ├─ FavoritesFragment（收藏 / 笔记两个 Tab）     │
│                └─ SettingsFragment（状态展示 / 关于）          │
│  BookActivity（书内列表 + 书内搜索）                           │
│  ReaderActivity（阅读器 / 翻页 / 缩放 / 标注开关 / 笔记 / 段落） │
│  PageFragment（单页 WebP 加载 + LruCache）                     │
│  Adapters: BookListAdapter / SongListAdapter                   │
├─────────────────────────────────────────────────────────────┤
│ 领域/数据层                                                   │
│  SongRepository（单一数据源：books / allSongs / bookOf）       │
│  data class Song / Book                                       │
├─────────────────────────────────────────────────────────────┤
│ 持久化层                                                      │
│  AnnotationStore（strokes / notes / segments / favs 四类）     │
│  AnnotationView（手写采集与绘制，按页 key 绑定）                │
│  PdfStore（导入 PDF 到 files/pdfs/<id>.pdf —— 当前为死代码，见 5.5）│
├─────────────────────────────────────────────────────────────┤
│ 资产层                                                        │
│  assets/scores/b1/b1_0001.webp … b2_0601.webp（721 张）        │
└─────────────────────────────────────────────────────────────┘
```

### 1.3 关键类关系（Mermaid 类图）

```mermaid
classDiagram
    class Song {
        +String no
        +String title
        +Int pages = 1
        +Boolean scan = false
        +Int page = 1
        +Boolean fav = false
        +String note = ""
    }
    class Book {
        +String id
        +String title
        +String desc
        +Int pages
        +String pdfKey
        +List~Song~ songs
    }
    class SongRepository {
        -String BOOK1_DATA
        -String BOOK2_DATA
        +List~Book~ books
        +List~Song~ allSongs
        -parseBook1() List~Song~
        -parseBook2() List~Song~
        +bookOf(Song) Book?
        +init()
    }
    class AnnotationStore {
        -JSONObject? cache
        -file(Context) File
        -load(Context) JSONObject
        -save(Context) Unit
        +saveStrokes(Context, String, List~StrokeDto~)
        +loadStrokes(Context, String) List~StrokeDto~
        +saveNote(Context, String, String)
        +loadNote(Context, String) String
        +saveSegment(Context, String, Segment)
        +loadSegments(Context, String) List~Segment~
        +loadFavs(Context) Set~String~
        +saveFav(Context, String, Boolean)
        +clearAll(Context)
    }
    class AnnotationView {
        +String pageKey
        +String songNo
        +Int penColor
        +Boolean segmentMode
        +Function2 onSegmentAdded
        +bindPage(String, String)
        +persist()
        +clearCurrentPage()
        -onTouchEvent(MotionEvent) Boolean
        -onDraw(Canvas)
    }
    class ReaderActivity {
        -Song song
        -Book book
        -Float zoom
        -Boolean annotating
        +onCreate(Bundle)
        -showSegmentsDialog(ViewPager2, AnnotationView)
        -promptSegmentName(Float, Float, Int, AnnotationView)
        -applyZoom(ViewPager2)
        -showNoteDialog()
    }
    class PageFragment {
        -String pdfKey
        -Int pageNo
        -LruCache~String,Bitmap~ cache$
        +onViewCreated(View, Bundle?)
        -loadFromAssets(String) Bitmap?
    }
    class MainActivity
    class ShelfFragment
    class FavoritesFragment
    class SettingsFragment
    class BookActivity
    class BookListAdapter
    class SongListAdapter
    class PdfStore

    Book "1" *-- "0..*" Song : songs (含)
    SongRepository "1" *-- "0..*" Book : books (全局单例)
    SongRepository ..> AnnotationStore : init 注入默认收藏/笔记
    MainActivity *-- ShelfFragment
    MainActivity *-- FavoritesFragment
    MainActivity *-- SettingsFragment
    MainActivity ..> SongRepository : 恢复 fav/note
    ShelfFragment ..> BookListAdapter
    ShelfFragment ..> SongListAdapter
    BookActivity ..> SongListAdapter
    BookActivity ..> ReaderActivity : song_index
    ShelfFragment ..> BookActivity : book_index
    FavoritesFragment ..> ReaderActivity : song_index
    ReaderActivity ..> SongRepository : bookOf / allSongs
    ReaderActivity *-- PageFragment : ViewPager2
    ReaderActivity ..> AnnotationView : bindPage
    ReaderActivity ..> AnnotationStore : 笔记/收藏/段落
    PageFragment ..> SongRepository : pdfKey 反查 title
    AnnotationView ..> AnnotationStore : 读写笔迹/段落
    BookListAdapter ..> SongRepository
    SongListAdapter ..> AnnotationStore : saveFav
    PdfStore ..> AnnotationStore : 同处 files 私有目录
```

---

## 2. 数据模型与数据流

### 2.1 Song / Book 结构（`Repository.kt:7-24`）

**Song**（`data class`，是可变对象——`fav`/`note` 为 `var`）：

| 字段 | 类型 | 含义 | 关键约束 |
|---|---|---|---|
| `no` | String | 歌曲编号 | **全局持久化主键**：笔记、收藏、段落、笔迹页 key 全部依赖它，必须全 App 唯一 |
| `title` | String | 歌名 | 搜索的主字段；b2 来自 OCR，存在识别误差 |
| `pages` | Int | 本曲占用页数 | b1 恒为 1；b2 由相邻目录项页差推算（上限 12） |
| `scan` | Boolean | 是否扫描版 | true=b2；影响列表号显示（显示"页"而非编号）与文案 |
| `page` | Int | **起始物理页**（1-based，对应 WebP 文件序号） | b2 已把目录页码 +13 固化在此字段，运行时无偏移逻辑 |
| `fav` | Boolean | 收藏 | 可变；由 `AnnotationStore.favs` 恢复 |
| `note` | String | 排练笔记 | 可变；由 `AnnotationStore.notes` 恢复 |

**Book**：`id`（如 `b1`）、`title`、`desc`、`pages`（总页数）、`pdfKey`（对应 `assets/scores/` 子目录名）、`songs`。

### 2.2 编号命名空间（关键，接入新书必须先规划）

| 歌本 | `no` 生成规则 | 实际范围 | 来源 |
|---|---|---|---|
| b1 | `(i/2+1).toString().padStart(3,'0')` | `001` ~ `064` | `Repository.kt:65` |
| b2 | `(2000 + out.size + 1).toString()` | `2001` ~ `2430` | `Repository.kt:82` |

两套编号位数不同（3 位 vs 4 位），靠**人工约定段位**避免冲突。`no` 一旦重复，两本书的笔记/收藏/笔迹会互相串写，且不会报错。

### 2.3 曲谱资产命名规则

- 目录约定：`assets/scores/<pdfKey>/<pdfKey>_<4位页号>.webp`
- 加载逻辑（`ReaderActivity.kt:205,216`）：
  - `key = "%s_%04d".format(pdfKey, pageNo)` → 如 `b2_0024.webp`
  - `assets.open("scores/$pdfKey/$key.webp")`
- 生产逻辑（`render_pages.py:28`）：`"%s_%04d.webp" % (prefix, i+1)`，长边缩放至 1600px、WebP quality=75、method=4。
- **两条 key 格式不同，勿混淆**：资产文件名页号是 4 位补零；笔迹页 key 是 `${no}_${page}`（`page` 不补零，如 `2001_24`）。

### 2.4 搜索链路

```
全局搜索（ShelfFragment.showResults, MainActivity.kt:94-104）
  allSongs.filter { title.contains(q, ignoreCase=true) || no.contains(q) }
  → songAdapter.submit(list) → 点击 → allSongs.indexOf(song) 得 index
  → Intent(ReaderActivity, "song_index"=index)

书内搜索（BookActivity.kt:47-59）
  book.songs.filter { q.isEmpty() || title.contains(q, true) || no.contains(q) }
  → 点击 → allSongs.indexOf(song) → ReaderActivity("song_index")

收藏/笔记页（FavoritesFragment.update, MainActivity.kt:166-173）
  tab0: allSongs.filter{ fav }   tab1: allSongs.filter{ note.isNotBlank() }
  → 点击 → ReaderActivity("song_index")
```

**打开一首歌到翻页的完整链**（`ReaderActivity.kt:26-64, 187-221`）：

```mermaid
sequenceDiagram
    participant U as 用户
    participant L as 列表/搜索 Fragment
    participant R as ReaderActivity
    participant Repo as SongRepository
    participant AS as AnnotationStore
    participant P as PageFragment
    participant AV as AnnotationView

    U->>L: 点击歌曲
    L->>L: index = allSongs.indexOf(song)
    L->>R: startActivity(song_index=index)
    R->>Repo: allSongs[index]
    Repo-->>R: Song
    R->>Repo: bookOf(song)
    Repo-->>R: Book (pdfKey)
    R->>AS: loadNote(song.no)
    AS-->>R: 持久化笔记（覆盖内存默认值）
    R->>AV: bindPage("${no}_${page}", no)
    AV->>AS: loadStrokes(pageKey) / loadSegments(no)
    R->>P: ViewPager2 adapter: PageFragment(pdfKey, page+position)
    P->>P: key = pdfKey_%04d(page+pos)
    P->>P: assets.open(scores/pdfKey/key.webp) → LruCache
    U->>R: 翻页
    R->>AV: bindPage(newPageKey)（重新载入该页笔迹）
    U->>R: 切换标注/笔记/收藏/段落
    R->>AS: saveStrokes / saveNote / saveFav / saveSegment
```

> ⚠️ 脆弱点：跨界面定位歌曲靠 `allSongs.indexOf(song)` 得到的**整数下标**，而非稳定的 `no` 或 `bookId+songId`。`Song` 是含可变字段的 `data class`，`indexOf`/`contains` 依赖全字段 `equals`；任何改变列表顺序或制造"全字段相同"实例的重构都可能跳错歌。（见 5.4）

### 2.5 标注持久化格式（`AnnotationStore.kt`）

单一文件 `files/annotations.json`，UTF-8，四个顶层键：

```jsonc
{
  "strokes": {                        // 笔迹：按 "no_物理页" 分组
    "2001_24": [ {"c": -5761001, "p": [[x1,y1],[x2,y2], ...]}, ... ]
  },
  "notes":   { "001": "排练笔记文本", ... },        // 按 song.no
  "segments":{ "2001": [ {"label":"副歌","x":..,"y":..,"page":24}, ... ] },
  "favs":    [ "001", "2001", ... ]                 // song.no 数组
}
```

- 进程内 `cache: JSONObject` 单例，首次 `load` 后常驻内存；每次 `save` **全量覆写**整个 JSON（`AnnotationStore.kt:42-44`）。
- 段落的 `page` 存的是**物理页**，`bindPage` 用 `key.substringAfterLast('_')` 解析页号来过滤当前页段落（`AnnotationView.kt:59-60`）。
- 手写笔迹在 `ACTION_UP` 时 `persist()`（`AnnotationView.kt:93-95`），切页时 `bindPage` 重新载入。
- 定位跳转：段落的 `page - song.page` 得到 ViewPager 位置（`ReaderActivity.kt:106`）。

---

## 3. 曲谱数据生产链路：一本 PDF → 可搜索曲目

两条路径取决于 PDF **有无书签**，随后汇入同一条"渲染 + 注入"链路。全部脚本位于 `tmp/`，为一次性离线工具，不进 APK。

### 3.1 链路总览

```
                    ┌─ 有书签 ─→ extract_outline.py ─→ (人工整理) ─┐
用户给的 PDF ──┤                                                  ├─→ Kotlin 曲目常量 ─→ inject_b2.py 思路注入 Repository.kt
                    └─ 无书签 ─→ extract_toc2.py ─→ verify_offset2.py ─→ build_b2_data.py ─┘
                                                                                              │
                          render_pages.py ─→ assets/scores/<key>/<key>_%04d.webp ────────────┘
```

### 3.2 路径 A：有书签（b1 案例，"西安北堂方青合唱团歌页"，120 页）

1. **探查**：`python tmp/inspect_pdf.py <pdf>` / `probe_b2_pages.py` 看页数、有无文字层。
2. **提取书签**：`python tmp/extract_outline.py <pdf>`（输出到 stdout JSON）。
   - `resolve_page()` 三条解析路径兜底：`get_destination_page_number` → 直接读 `/Dest` → 读 `/A /D`（`extract_outline.py:48-79`）。
   - 清洗：去前导编号/书名号、跳过结构性条目（`"歌页"`、`"页面从"` 等）、按 `(title,page)` 去重。
   - **单调性修复**：页码非递增的判为坏值置空，再用前后有效页夹逼线性插值填充（`extract_outline.py:110-137`）。
   - 结果：b1 得到 64 首。
3. **整理成 Kotlin 常量**：人工把 JSON 拼成 `BOOK1_DATA` 字符串（`歌名|起始页|` 交替，每行约 600 字节用 `+` 拼接，见 `Repository.kt:29-45`）。
4. **解析入模型**：`parseBook1()` 用 `split("|")` + `indices.step(2)`，每首 `pages=1`、`scan=false`、`no=001..064`（`Repository.kt:59-71`）。

> 注意：`pages` 恒为 1 且起始页最大只到 78，而 `Book.pages=120`（`Repository.kt:97-100`）——b1 只索引到书签覆盖的页，后段页面与跨页曲目未被建模（见 5.6）。

### 3.3 路径 B：无书签扫描版（b2 案例，"圣教歌选（三）"，601 页）

1. **确认无文字层**：`probe_b2_pages.py` 显示 `text_len=0`。
2. **目录 OCR**：`python tmp/extract_toc2.py <pdf> <b2_toc2.json>`（改进版；初版为 `extract_toc.py`）。
   - RapidOCR 逐页识别目录页 `pno in range(6,15)`（第 6~14 页），2.0 倍缩放。
   - 按 `cy/28` 行聚类 + 左右分栏；**行尾连续数字 cell 合并成页码**（改进点，见 `extract_toc2.py:31-37`）；
   - 歌名去除 `·•-—` 与数字，限定 `1 ≤ 页码 ≤ 601` 且 `2 ≤ 字数 ≤ 20`；
   - 按目录页分组剔除页码回退（OCR 拆错）、按 `(title,page)` 去重 → 输出 430 首。
3. **校验页码偏移**：`python tmp/verify_offset2.py <pdf> <toc.json>`。
   - 挑 16 个歌名独特且 ≥4 字的样本，OCR 其 `page + OFFSET(13)` 页首行，比对歌名前缀 → `matched N/16`。
   - **换算规律：目录页码 + 13 = PDF 实际物理页**（= WebP 文件序号）。该偏移在 `build_b2_data.py:10` 与 `verify_offset2.py:9` 两处硬编码。
4. **生成 Kotlin 常量**：`python tmp/build_b2_data.py <toc.json> <b2_kt.txt>`。
   - 清洗歌名、`p = 目录页码 + 13`、过滤越界与过短、去重、按页排序；
   - `pages = clamp(相邻项页差, 1, 12)`（`MAX_PAGES=12`，`TOTAL_PAGES=601`）；
   - 输出 `歌名|起始页|页数|...` 的 `BOOK2_DATA` 常量文本（`build_b2_data.py:41-55`）。
5. **注入 Repository**：`tmp/inject_b2.py <Repository.kt> <b2_kt.txt> <out.kt>`——用字符串锚点把常量、`parseBook2()` 插入，替换 b2 的占位 songs，并改 `desc`（`inject_b2.py:8-49`）。
6. **解析入模型**：`parseBook2()` 每 3 段一组，`no=2001..`、`scan=true`、`pages` 取推算值（`Repository.kt:73-91`）。

### 3.4 WebP 渲染（两本共用）

`python tmp/render_pages.py <pdf1> <pdf2> <assetsDir>`：
- PyMuPDF 逐页渲染 → Pillow → WebP（长边 1600、`quality=75`、`method=4`）→ `assets/scores/<prefix>/<prefix>_%04d.webp`。
- 脚本签名**固定只处理两本**（`pdf1/pdf2` + prefix 硬编码 `b1`/`b2`，`render_pages.py:39-47`）。
- 实测资产：b1 120 张、b2 601 张、共 721 张，磁盘占用约 51MB（team-lead 口径约 48.7MB），APK 合计约 56MB。

---

## 4.【重点】新增一本歌本接入清单

以下以新增 `b3` 为例，按**必须执行的顺序**排列。

### 4.1 步骤清单

| # | 操作 | 涉及文件 / 命令 | 要点 |
|---|---|---|---|
| 1 | 规划编号命名空间 | 设计文档（无代码） | 为 b3 分配**不冲突的 `no` 段**（建议 `3001+`，沿用 b2 的 4 位风格）。这是最高优先级约束，决定后续所有持久化数据是否串味 |
| 2 | 探查 PDF | `tmp/inspect_pdf.py` / `tmp/probe_b2_pages.py` | 确认页数、有无文字层/书签，决定走路径 A 还是 B |
| 3 | 渲染 WebP | **需改** `tmp/render_pages.py`（当前硬编码两本）→ `assets/scores/b3/b3_0001.webp … b3_N.webp` | 目录名必须 = `pdfKey` = `b3`；命名 `%04d`；确认长边/质量策略 |
| 4a | 提取曲目（有书签） | `tmp/extract_outline.py <pdf>` → 人工整理成 `BOOK3_DATA`（`歌名\|起始页\|`） | 复用路径 A |
| 4b | 提取曲目（无书签） | `tmp/extract_toc2.py` → `tmp/verify_offset2.py`（**改 OFFSET 常量**）→ `tmp/build_b2_data.py`（**改 OFFSET / TOTAL_PAGES / 命名空间 2000→3000**） | 目录页范围 `range(6,15)`、页长上限 601、偏移 13 均是按 b2 定制的，换书必须重调并重新校验 |
| 5 | 注入数据模型 | **`Repository.kt`**：新增 `BOOK3_DATA` 常量 + `parseBook3()`（或让通用 parser 支持 2/3 段格式）+ 在 `books = listOf(...)` 追加 `Book(id="b3", pdfKey="b3", pages=N, songs=parseBook3())` | 修改解析函数时勿破坏 b1/b2；`no` 用新段位 |
| 6 | 书架封面 | **`MainActivity.kt` → `BookListAdapter.onBindViewHolder:124-127`**：`isB1 = b.id == "b1"` 二选一，非 b1 全部显示"圣教歌选"封面与 `cover_b2` 色 | 新增第三本会错误复用 b2 封面，需扩展为按 id 分支或数据驱动 |
| 7 | 书内列表文案 | **`BookActivity.kt` → `SongListAdapter.onBindViewHolder:85-88`**：`scan=true` 显示"页"与写死的"圣教歌选 · 第 X 页" | 若 b3 也是扫描版，列表文案会错标为"圣教歌选" |
| 8 | 设置页状态 | **`MainActivity.kt` → `SettingsFragment.onViewCreated:186-198`** 及对应 `fragment_settings.xml`：状态/导入按钮全部硬编码 `books[0]`/`books[1]` | 第三本无从展示；"导入"按钮只是 toast 文案，需决定如何处理 |
| 9 | 版本与验证 | `app/build.gradle`（`versionCode++`）、全量回归 | 重点验证：页 key 无碰撞、翻页边界（末首 `page+pages-1 ≤ N`）、收藏/笔记/笔迹互不串、APK 体积 |

### 4.2 当前架构对"批量接入多本"的承载能力评估

| 层 | 承载能力 | 主要瓶颈 |
|---|---|---|
| 数据模型层 | **中** | `books` 是列表可扩展，但每本需手写常量 + 手写/复制 parser；`no` 命名空间靠人工约定，无集中注册表与编译期校验 |
| 数据生产层 | **弱** | 每本都要手工跑 4~6 个脚本并改脚本内常量（目录页范围、OFFSET、TOTAL_PAGES、命名空间）；缺统一 CLI/配置化流水线；`inject_b2.py` 用固定字符串锚点，不可重入、换书需重写 |
| 资产层 | **弱** | WebP 全量打进 `assets`，无按需下载/分包；`render_pages.py` 写死两本；每加一本 APK 线性增长约 20~40MB |
| UI 层 | **弱** | 封面、列表文案、设置页状态都硬编码"两本书 / b1 vs 非 b1"，新增书必须改多处 Kotlin + XML |
| 持久化层 | **中** | 以 `no` 为键，只要命名空间不冲突即安全；但无 schema 版本、无单书清理、全量覆写（`clearAll` 一次清空全部） |
| 导航层 | **弱** | 用 `allSongs.indexOf(song)` 的整数下标跨界面传参，隐含"列表顺序稳定"契约，书越多越脆弱 |

**结论**：当前架构是**"单本手工定制"模式**，可支撑再接入 1~3 本（靠人工小心操作），但不具备开箱即用的批量接入能力；书数上到 5~10 本时，硬编码与人工校验会成为主要成本与出错来源。

---

## 5. 扩展性风险与建议（仅建议，不改代码）

### 5.1 【风险 1】编号命名空间与页 key 无集中管理 —— 静默数据串味

- **现状**：`no` 是笔记/收藏/段落/笔迹的持久化主键，b1 用 `padStart(3)`、b2 用 `2000+`，规则散落在两个 parser 里；笔迹 key 又叠了 `${no}_${page}`。
- **风险**：新增书若 `no` 段位与既有书重叠（例如误用 3 位编号或又从 2001 起），旧书的标注会被读到新书上，**不报错、难排查**；`bookOf()` 用 `songs.contains(song)` 按全字段相等反查，若两首歌 `no/page/pages/...` 全同会判给第一本。
- **建议**：把 `no` 升级为显式复合 ID（如 `<bookId>:<localNo>`）并集中注册；或在 `Book` 上增加 `noPrefix` 字段由 parser 统一生成；启动时加一段唯一性自检（重复 `no` 直接抛错/日志告警）。

### 5.2 【风险 2】assets 全量内置导致 APK 体积线性膨胀

- **现状**：721 张 WebP 全打进 APK（约 49~51MB，APK 约 56MB），`minSdk 24` 下还受历史安装体积与 `LruCache(12)`（注释称约 108~150MB 位图内存）约束。
- **风险**：每加一本 500~600 页的书约 +20~40MB；三五本后 APK 逼近甚至超过 100MB，安装/分发/低端机内存都会吃紧；而应用**无网络权限**，无法走按需下载分流。
- **建议**：中短期——评估降长边（1600→1200）或 quality 的画质/体积权衡、按书拆分资源包；长期——若产品允许，引入"书单可下载"机制并放开对应权限，把 assets 从"全内置"改为"内置 + 可扩展包"。

### 5.3 【风险 3】OCR 目录准确性与页码推算的先天误差

- **现状**：b2 的 430 首来自 RapidOCR，清洗规则是启发式（行聚类阈值 28px、行尾数字合并、字数 2~20、去数字与标点）；`pages` 用相邻页差推算并截断到 12；偏移 13 由 16 个样本验证。
- **风险**（常量中已可见疑似残留错字，如"睡吧！别递哭！"、"茉福的圣若瑟"、"主的怜焖慈爱"、"我……费美你"等）：歌名错字会降低搜索命中率；页数推算是近似值，可能导致翻页越界或漏页；**换一本新书时，目录页范围、_OFFSET、总页数_全部要重调，OCR 参数不通用**。
- **建议**：为 OCR 结果增加"抽检 + 人工校对"环节并沉淀校对清单；把目录页范围/OFFSET/总页数抽成每本书的配置文件由脚本读取，而非散落的硬编码；对推算页数增加"≤ 下一首起始页"的一致性校验。

### 5.4 【风险 4】跨界面定位依赖数组下标 + data class 全字段相等

- **现状**：`song_index = allSongs.indexOf(song)`，再用 `allSongs.getOrElse(index)` 取回；`bookOf()` 用 `contains(song)`。
- **风险**：`Song.fav/note` 是可变字段，`equals` 含这些字段；一旦引入重复曲目（b1/b2 本就有"爱的真谛""我愿意"等同名歌）或重排 `books`，下标定位存在跳错歌隐患；`init` 块（`Repository.kt:117-122`）用歌名设默认收藏/笔记，本就依赖 `firstOrNull`，同名时只命中第一本，且随后被 `MainActivity` 的持久化恢复覆盖。
- **建议**：改用稳定 ID 传参（Intent 传 `no` 或 `bookId+no`），并用 `Map<no, Song>` 索引替代线性 `indexOf`；`bookOf` 改为按 `bookId` 直接关联而非值相等反查。

### 5.5 【风险 5】PdfStore 是未接通的死代码

- **现状**：`PdfStore.kt` 提供导入 PDF 到 `files/pdfs/<id>.pdf` 的完整能力，但全项目无调用方；设置页的"导入"按钮只弹 toast"已内置，无需导入"（`MainActivity.kt:190-195`）；阅读器只从 assets 读 WebP，不读 PDF。
- **建议**：明确产品决策——若坚持"完全离线内置"，删除死代码以免误导；若规划"用户自助导入新歌本"，则 `PdfStore` 是可复用底座，但需补齐运行时 PDF→图片渲染与目录提取（当前 OCR 均在 Python 侧，Android 端无对应能力），这是比"批量内置"更大的工程。

### 5.6 【风险 6】b1 数据覆盖不完整、无 schema 迁移与单书清理

- **现状**：b1 的 64 首 `pages` 恒为 1、起始页最大 78，而书共 120 页——后段页面与跨页曲目未被索引；`AnnotationStore` 无版本号，`clearAll` 会一次清空所有书的标注。
- **建议**：为 b1 补一次页码/页数校对（可用 b2 的相邻页差推算思路）；给 JSON 增加 `version` 字段与迁移钩子；提供按 `bookId` 清理单书标注的能力，为"下架/替换某本歌本"留后路。

### 5.7 建议的演进顺序（不改代码的前提下给出路线）

1. **先立规矩**：统一 `no` 命名空间 + 启动唯一性自检（对应风险 1，接入多本的前置条件）。
2. **再配置化**：把每本书的目录页范围、OFFSET、总页数、编号段位抽成 per-book 配置，脚本统一读取（对应风险 3）。
3. **然后解耦 UI**：封面/列表文案/设置页从"两本书硬编码"改为数据驱动（对应 4.1 步骤 6~8）。
4. **最后解决体积**：资源分包或按需下载（对应风险 2），并视产品决策处理 `PdfStore`（风险 5）。

---

## 附录 A：本次评审读取的文件清单

- Kotlin（全量）：`Repository.kt`、`ReaderActivity.kt`、`MainActivity.kt`、`BookActivity.kt`、`AnnotationStore.kt`、`AnnotationView.kt`、`PdfStore.kt`
- 配置：`android/app/build.gradle`、`android/app/src/main/AndroidManifest.xml`
- 离线脚本（`tmp/`）：`extract_outline.py`、`extract_toc.py`、`extract_toc2.py`、`verify_offset2.py`、`build_b2_data.py`、`inject_b2.py`、`render_pages.py`、`probe_b2_pages.py`、`inspect_pdf.py`（引用）、`audit_omr.py`（引用）
- 资产核验：`assets/scores/b1`（120 张）、`assets/scores/b2`（601 张）

> 说明：文中所有行数引用均基于评审时点的源码；所有"风险与建议"均为分析结论，未对任何源码或资产做出修改。
