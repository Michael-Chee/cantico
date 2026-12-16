# 批量接入改造 · 增量架构设计与任务分解

> 性质：增量设计文档，供工程师逐条实现。**本轮不修改 App 源码**（本文档除外）。
> 前置阅读：`docs/architecture-review.md`（现状评审）。
> 改造范围：对应评审 §5.7 演进顺序的 1~3 步（统一编号 + 自检、参数配置化、UI 数据驱动）；第 4 步（资源分包）本轮明确不做。
> 硬约束：兼容真机已有的 `files/annotations.json`；b1/b2 的 `no`、曲目内容、页码换算结果一字不改；保持离线无 INTERNET 权限；versionCode 递增。

---

## 0. 兼容性基线：所有设计的第一前提

改造的成败不取决于"能否接入新书"，而取决于**接入新书后老用户的标注是否原样还在**。以下四条是从现有代码实测得出、不可动摇的基线：

| 基线 | 代码依据 | 改造后必须保持 |
|---|---|---|
| `no` 是持久化主键 | `AnnotationStore` 的 `notes`/`segments`/`favs` 按 `song.no` 存；`AnnotationView` 笔迹按 `${song.no}_${page}` 存（真机已有 `2001_24` 这类 key） | b1 仍为 `001`~`064`，b2 仍为 `2001`~`2430`；**禁止重新编号** |
| b2 的 `page` 已是物理页 | `build_b2_data.py` 在离线阶段算 `目录页码 + 13` 并固化进 `BOOK2_DATA`；运行时 `ReaderActivity` 直接用 `song.page` | 运行时**绝不能再次 +13**，offset 只存在于数据生产阶段 |
| `annotations.json` 结构 | `AnnotationStore.kt` 四顶层键 `strokes`/`notes`/`segments`/`favs`，内存 cache + 全量覆写 | 该文件格式、键名、pageKey 拼接方式**完全不动** |
| 列表下标定位 | 三处入口用 `allSongs.indexOf(song)` → `song_index` → `allSongs[index]` | 本轮保持 `books` 顺序为 b1、b2、新书追加在后，`allSongs` 顺序不变（更安全的 ID 化改造列为可推迟） |

> 结论：所谓"统一编号命名空间"**不是重新分配编号**，而是把已有的分配规则显式写进配置、加入启动自检、并为新书划定专用段位。这是本设计最重要的判断。

---

## 1. 增量设计

### 1.1 总体方案与关键决策

**决策：单一真相源 + 编译期生成，而非运行时解析。**

```
        books.json（仓库根，唯一真相源）
          │
          ├── Python 脚本读取：OCR 参数 / 页码换算 / 渲染参数 / 新书数据生成
          │
          └── gen_books_kt.py 读取 → 生成 Books.kt（Book 元信息 + UI 字段 + 曲目常量）
                                        │
                                        └── Android 运行时只编译期常量（零 IO、零新依赖）
```

理由：曲谱 WebP 必须打进 `assets` 才能离线阅读，**加书必然要重新打包发版**，因此不存在"不发版动态加书"的诉求。既然如此，运行时解析 JSON 没有收益，却要引入启动 IO 和字段容错成本。沿用现有"Kotlin 常量"架构风险最低，也最容易保证 b1/b2 数据逐字不变。

备选（不采用，仅记录）：把 `books.json` 放 `assets/` 运行时用 `org.json`（已内置）解析。优点是不改 Kotlin 常量即可换配置；缺点是与"加书必发版"的现实脱节，且启动多一次 asset IO。

### 1.2 新增 / 修改的数据结构

#### （1）`books.json` 字段设计

| 字段 | 类型 | 作用 | 兼容要点 |
|---|---|---|---|
| `id` | string | 书唯一标识，同时是 `pdfKey` 和资产目录名 | b1/b2 必须保持 `b1`/`b2` |
| `title` / `desc` | string | 书架、阅读器标题 | 可改文案，不影响数据 |
| `pages` | int | 全书总页数 | b1=120、b2=601 保持不变 |
| `legacyNoRule` | object | **只读注释性字段**，记录历史编号规则，禁止被生成器改写 | b1 `{start:1, pad:3}`；b2 `{start:2001, pad:0}` |
| `noNamespace` | object | 新书编号段位：`{start, step, format}` | 新书从 3001 起；生成前校验与保留段位不重叠 |
| `dataSource` | object | `{kind: bookmark\|toc_ocr\|manual, rawDataFile}` | 决定走哪条生产路径 |
| `ocr` | object | `tocPages`, `renderMatrix`, `rowGroupPx`, `offset`, `maxPages`, `totalPages`, `titleMinLen`, `titleMaxLen` | 消除 `range(6,15)`/`13`/`601`/`12` 硬编码 |
| `render` | object | `maxEdge`, `quality`, `method` | 默认 1600/75/4，与现状一致 |
| `ui` | object | `coverText`, `coverColor`, `badgeMode`, `labelTemplate`, `settingsStatus` | 驱动封面/列表/设置页，消除 isB1 与写死文案 |
| `reservedNoSegments` | array | 全局保留段位 `[[1,64],[2001,2430]]` | 自检据此拒绝重叠分配 |

#### （2）一份可直接使用的 `books.json`

```json
{
  "schemaVersion": 1,
  "reservedNoSegments": [[1, 64], [2001, 2430]],
  "defaults": { "render": { "maxEdge": 1600, "quality": 75, "method": 4 } },
  "books": [
    {
      "id": "b1",
      "title": "西安北堂方青合唱团歌页",
      "desc": "64 首 · 真实歌名与页码",
      "pages": 120,
      "legacyNoRule": { "start": 1, "pad": 3, "note": "历史规则，禁止修改：padStart(3,'0') → 001..064" },
      "noNamespace": { "start": 1, "step": 1, "format": "%03d" },
      "dataSource": { "kind": "bookmark", "rawDataFile": "tmp/data/b1_outline.json" },
      "ocr": null,
      "render": { "maxEdge": 1600, "quality": 75, "method": 4 },
      "ui": {
        "coverText": "歌页\n✝",
        "coverColor": "#3F6E5B",
        "badgeMode": "no_last2",
        "labelTemplate": "简谱 · 第 {no} 首",
        "settingsStatus": "pages"
      },
      "songs": [
        { "title": "洒圣水", "page": 1, "pages": 1 },
        { "title": "方济弥撒", "page": 4, "pages": 1 }
      ]
    },
    {
      "id": "b2",
      "title": "圣教歌选（三）",
      "desc": "430 首 · 按目录歌名检索",
      "pages": 601,
      "legacyNoRule": { "start": 2001, "pad": 0, "note": "历史规则，禁止修改：(2000 + index + 1) → 2001..2430" },
      "noNamespace": { "start": 2001, "step": 1, "format": "%d" },
      "dataSource": { "kind": "toc_ocr", "rawDataFile": "tmp/data/b2_toc2.json" },
      "ocr": {
        "tocPages": [6, 14],
        "renderMatrix": 2.0,
        "rowGroupPx": 28,
        "offset": 13,
        "maxPages": 12,
        "totalPages": 601,
        "titleMinLen": 2,
        "titleMaxLen": 20
      },
      "render": { "maxEdge": 1600, "quality": 75, "method": 4 },
      "ui": {
        "coverText": "圣教\n歌选",
        "coverColor": "#8C4A3F",
        "badgeMode": "page",
        "labelTemplate": "圣教歌选 · 第 {page} 页",
        "settingsStatus": "songs"
      },
      "songs": [
        { "title": "圣母弥撒", "page": 24, "pages": 8 },
        { "title": "圣神弥撒", "page": 32, "pages": 9 }
      ]
    },
    {
      "id": "b3",
      "title": "新歌本（模板 · 待替换）",
      "desc": "待填写",
      "pages": 0,
      "legacyNoRule": null,
      "noNamespace": { "start": 3001, "step": 1, "format": "%d" },
      "dataSource": { "kind": "toc_ocr", "rawDataFile": "tmp/data/b3_toc.json" },
      "ocr": {
        "tocPages": [5, 12], "renderMatrix": 2.0, "rowGroupPx": 28,
        "offset": 0, "maxPages": 12, "totalPages": 0,
        "titleMinLen": 2, "titleMaxLen": 20
      },
      "render": { "maxEdge": 1600, "quality": 75, "method": 4 },
      "ui": {
        "coverText": "新歌\n本",
        "coverColor": "#4A5A78",
        "badgeMode": "page",
        "labelTemplate": "新歌本 · 第 {page} 页",
        "settingsStatus": "songs"
      },
      "songs": []
    }
  ]
}
```

> 说明：示例中 b1/b2 的 `songs` 仅列前两首示意，实际生成时必须**逐字搬入**现有 `BOOK1_DATA`/`BOOK2_DATA` 解析后的全部 64/430 首（含重复歌名条目，如"你爱之歌""爱的真谛"在多处出现，不能去重）。`legacyNoRule` 与 `noNamespace` 数值相同是刻意为之：生成器按它产出的 `no` 必须与旧代码逐字一致。

#### （3）Kotlin 侧数据模型（新增/扩展）

```mermaid
classDiagram
    class BookUiMeta {
        +String coverText
        +Int coverColor
        +String badgeMode
        +String labelTemplate
        +String settingsStatus
    }
    class Book {
        +String id
        +String title
        +String desc
        +Int pages
        +String pdfKey
        +List~Song~ songs
        +BookUiMeta ui
    }
    class Song {
        +String no
        +String title
        +Int pages
        +Boolean scan
        +Int page
        +Boolean fav
        +String note
    }
    class BookCatalog {
        +List~Book~ books
        +List~Song~ allSongs
        +Map~String,Book~ bookByNoPrefix
        +validate() ValidationReport
        +bookOf(Song) Book?
        -checkNoUnique() List~String~
        -checkNoSegment() List~String~
        -checkPageRange() List~String~
        -checkPdfKeyUnique() List~String~
    }
    class AnnotationStore {
        +loadFavs(Context) Set~String~
        +loadNote(Context, String) String
    }
    Book "1" *-- "0..*" Song
    Book "1" *-- "1" BookUiMeta
    BookCatalog "1" *-- "0..*" Book
    BookCatalog ..> AnnotationStore : 仅读取，不写格式
```

`Book` 增加 `ui: BookUiMeta` 字段（**新增字段必须给默认值**，见 §1.4 坑 1）；`Song` 字段一字不动。`BookCatalog` 承接原 `SongRepository.books/allSongs/bookOf`，`SongRepository` 保留为门面以少改调用点。

### 1.3 模块职责

| 模块 | 新增/修改 | 职责 |
|---|---|---|
| `books.json` | 新增 | 书单、编号段位、OCR/渲染参数、UI 文案的**唯一真相源** |
| `tmp/gen_books_kt.py` | 新增 | 读 `books.json` → 生成 `Books.kt`（Book 常量 + 曲目常量 + UI 元信息），保证 b1/b2 数据等价 |
| `BookCatalog.kt` | 新增 | 启动自检（no 唯一、段位不重叠、页范围、pdfKey 唯一）+ `bookOf` 按段位索引 |
| `Repository.kt` | 修改 | `SongRepository` 门面转调 `BookCatalog`；保留 `init` 的默认收藏/笔记注入逻辑 |
| Python 生产脚本 | 修改 | 统一从 `books.json` 读取参数，泛化到任意书，移除 b2 专属常量 |
| `MainActivity.kt` / `BookActivity.kt` | 修改 | 封面、列表徽标/文案、设置页状态改为读 `Book.ui` |
| `AnnotationStore.kt` | **不改** | 格式、键名、pageKey 拼接保持原样 |

### 1.4 启动唯一性自检（必须做，前置阻断）

在 `BookCatalog.init` 构建完 `allSongs` 后执行，输出 `ValidationReport`：

1. **no 全局唯一**：`HashSet<String>` 检测重复，重复即判失败（这是防串写的最后一道闸）。
2. **段位不重叠**：每本书实际 no 区间不得与 `reservedNoSegments` 及其他书区间相交；新书必须落在 3001+。
3. **页范围合法**：对每首歌校验 `1 ≤ page` 且 `page + pages - 1 ≤ book.pages`；b1 的 `pages=1`、b2 的推算页数也要过这一关。
4. **pdfKey 唯一且与资产目录同名**：`assets/scores/<pdfKey>/` 必须存在。
5. **失败策略（fail-safe）**：debug 构建抛 `IllegalStateException` 便于开发期暴露；release 构建仅 `Log.e` 并**跳过冲突的那本书**，保证其余书可用；任何情况下都**不得清理或重写 `annotations.json`**。

### 1.5 向后兼容策略（逐条对应 §0 基线）

| 兼容项 | 做法 |
|---|---|
| 旧 `no` 继续有效 | `books.json` 固化 `legacyNoRule`；生成器按 `%03d` / `%d` 产出，与旧 `padStart(3)` / `2000+n` 逐字相同；校验脚本对比新旧常量全字段相等 |
| 旧 `annotations.json` 继续有效 | `AnnotationStore` 一行不改；笔迹 key `${no}_${page}`、notes/favs/segments 键都不变；真机 `2001_24` 仍能命中 |
| 默认收藏/笔记不"看起来丢失" | `Repository.init` 中按 title 注入默认收藏/笔记的逻辑**原样保留**（改造后 `allSongs` 顺序不变，`firstOrNull` 命中同一首歌） |
| b2 页码不二次偏移 | `ocr.offset=13` 只在 `build_book_data.py` 使用；生成物里 `page` 是最终物理页，运行时只读不再换算 |
| 曲目内容不变 | 迁移时保留重复条目与顺序；校验脚本对 b1/b2 输出逐字段 diff，为空方可合并 |
| `allSongs` 顺序不变 | `books` 顺序保持 b1、b2，新书追加末尾；`song_index` 语义延续 |

### 1.6 Python 数据生产脚本配置化

统一入口约定（示例）：

```bash
# 1. 有书签：抽取 → 清洗 → 写入 books.json 的 songs
python tmp/extract_outline.py <pdf> --config books.json --book b1
# 2. 无书签：目录 OCR（参数全部来自 books.json.ocr）
python tmp/extract_toc2.py <pdf> --config books.json --book b3 --out tmp/data/b3_toc.json
python tmp/verify_offset2.py <pdf> --config books.json --book b3   # 抽样校验 offset
python tmp/build_book_data.py --config books.json --book b3        # 换算页码、推页数、分配 no
# 3. 渲染 WebP（遍历 books.json，不再写死两本）
python tmp/render_pages.py --config books.json --pdf-dir <dir> --assets <assetsDir>
# 4. 生成 Kotlin 常量
python tmp/gen_books_kt.py --config books.json --out Books.kt
```

要点：`extract_toc2.py` 的 `range(6,15)`→`ocr.tocPages`、`cy/28`→`rowGroupPx`、矩阵 `2.0`→`renderMatrix`、页码上限 601→`totalPages`、字数 2~20→`titleMinLen/MaxLen`；`build_b2_data.py` 的 `OFFSET/MAX_PAGES/TOTAL_PAGES/2000+` 全部改读配置；`render_pages.py` 从固定两参改为遍历 `books`；`inject_b2.py` 的固定锚点注入被 `gen_books_kt.py` 取代（避免字符串锚点不可重入）。

---

## 2. 任务列表（按依赖排序，供工程师逐条实现）

共 **5 个任务**。T01~T03 为前置阻断，T04 为合入门禁，T05 为发布收尾。

### T01 · 配置基线与数据模型（P0 · 前置阻断 · 无依赖）

- **涉及文件**
  - 新增 `books.json`（仓库根，按 §1.2 示例，songs 填入 b1/b2 全量数据）
  - 新增 `tmp/gen_books_kt.py`
  - 新增 `BookCatalog.kt`（含 §1.4 自检与段位索引）
  - 修改 `Repository.kt`（`Book` 增 `ui` 字段；`SongRepository` 转调 `BookCatalog`；保留 `init` 注入）
- **实现要点**：先把 b1/b2 现有数据**原样**搬入配置与生成物，`no`/`page`/`pages`/顺序逐字不变；自检按 fail-safe 策略接入。
- **验收标准**
  1. 全新构建后 `SongRepository.books.size == 2`，b1=64 首且 no 为 `001..064`，b2=430 首且 no 为 `2001..2430`；
  2. 自检日志无冲突；人为把某首 no 改重复时，debug 构建抛异常、release 构建跳过该书且其余书可用；
  3. 装上真机后旧标注全部命中：笔迹 `2001_24` 正常显示、旧收藏/笔记仍在、默认收藏不受影响。

### T02 · Python 生产脚本配置化（P0 · 前置阻断 · 依赖 T01）

- **涉及文件**：修改 `tmp/extract_toc2.py`、`tmp/verify_offset2.py`、`tmp/build_b2_data.py`（建议更名 `build_book_data.py` 并保留旧名转发）、`tmp/render_pages.py`、`tmp/inject_b2.py`（标记废弃，由生成器取代）
- **实现要点**：所有参数改读 `books.json`；保留 `verify_offset2.py` 的 16 样本抽检逻辑作为新书必跑校验。
- **验收标准**
  1. 用 b1/b2 原 PDF 重跑，产出的 `title/page/pages/no` 与 T01 配置中的 b1/b2 数据逐字段一致（diff 为空）；
  2. 渲染出的 WebP 数量与文件名不变（b1_0001..0120、b2_0001..0601），参数仍为 1600/75/4；
  3. 新增一本假想书只需在 `books.json` 加一段即可跑通全链路，脚本内无 `b1`/`b2` 字面量。

### T03 · UI 数据驱动（P0 · 前置阻断 · 依赖 T01）

- **涉及文件**：修改 `MainActivity.kt`（`BookListAdapter` 封面文本/颜色、`SettingsFragment` 状态与按钮、`ShelfFragment` 计数文案）、`BookActivity.kt`（`SongListAdapter` 的 `badgeMode`/`labelTemplate`）、修改 `res/layout/fragment_settings.xml`（固定 `status_b1/status_b2` 改为动态容器）、核对 `res/values/colors.xml`（色值入配置）
- **实现要点**：`BookListAdapter` 的 `isB1 = b.id == "b1"` 分支删除，改读 `book.ui.coverText/coverColor`；`SongListAdapter` 的 `if (s.scan)` 文案改读 `book.ui`；`SettingsFragment` 遍历 `books` 生成状态行，不再 `books[0]/books[1]` 下标直取。
- **验收标准**
  1. b1/b2 的封面、列表文案、设置页显示与改造前一致（颜色值需与 `cover_b1`/`cover_b2` 原值相同）；
  2. 在配置中加入一本假想 b3 后，**不改任何 Kotlin 代码**，书架第 3 张封面、书内列表文案、设置页第 3 行状态均正确显示；
  3. `SettingsFragment` 在书数变化时无 `IndexOutOfBounds` 风险。

### T04 · 兼容守卫与等价回归（P0 · 合入门禁 · 依赖 T01、T02、T03）

- **涉及文件**：新增 `tmp/verify_compat.py`、新增 `tmp/check_assets.py`、新增 `docs/compat-regression.md`
- **实现要点**：`verify_compat.py` 对 b1/b2 做新旧数据全字段 diff 与 no 段位校验；`check_assets.py` 校验每个 `page` 都有对应 WebP 文件、数量与配置 `pages` 一致、无多余资产；回归清单落到文档。
- **验收标准**
  1. b1/b2 等价 diff 为空，报告可复现；
  2. 资产核对无缺失/无多余；
  3. 回归清单覆盖：书架/书内/全局搜索、翻页到末页、笔迹、笔记、段落、收藏、设置页，真机旧数据用例全部实测通过。

### T05 · 版本发布与回滚预案（P1 · 收尾 · 依赖 T04）

- **涉及文件**：修改 `android/app/build.gradle`（`versionCode 10 → 11`、`versionName 1.8 → 1.9`）、新增 `docs/rollback-plan.md`、核对 `AndroidManifest.xml`（确认无 INTERNET 权限、三个 Activity 声明不变）
- **验收标准**
  1. versionCode 递增，构建通过；
  2. 回滚演练通过（见 §4）；
  3. Manifest 无新增权限。

### 任务依赖图

```mermaid
graph LR
    T01[T01 配置基线与数据模型<br/>P0 前置阻断] --> T02[T02 脚本配置化<br/>P0 前置阻断]
    T01 --> T03[T03 UI 数据驱动<br/>P0 前置阻断]
    T02 --> T04[T04 兼容守卫与回归<br/>P0 合入门禁]
    T03 --> T04
    T04 --> T05[T05 版本与回滚预案<br/>P1 收尾]
```

---

## 3. 必须做（前置阻断） vs 可推迟

### 必须做（否则加新书仍会串数据 / 仍要改代码）

- T01 配置基线 + 编号显式化 + 启动自检 —— 不做就无法保证新书不撞 `no`，串写风险不可控。
- T02 脚本配置化 —— 不做则每本书仍要手改 `range(6,15)`/`OFFSET`/`601`/`2000+`，批量接入无从谈起。
- T03 UI 数据驱动 —— 不做则每加一本都要改 `BookListAdapter`/`SongListAdapter`/`SettingsFragment`。
- T04 等价回归 —— 这是"不改 b1/b2 数据"承诺的唯一验证手段，不能省。
- T05 版本与回滚预案 —— 最低成本的安全网。

### 可推迟（本轮明确不做，记录以免范围蔓延）

- **曲谱资源分包 / 按需下载**：会引入 INTERNET 权限，违反"完全离线"约束；且 APK 体积在 3~5 本内仍可接受。
- **`PdfStore.kt` 死代码清理**：与本期目标无关，低收益。
- **b1 后段 79~120 页及跨页曲目校对**：会改动 b1 曲目内容/页码，违反本轮"不改内容"硬约束，应作为独立需求另行确认。
- **`annotations.json` schema 版本字段与迁移钩子**：本轮刻意保持格式不变以保证兼容；待未来确有格式变更需求时再引入。
- **书籍 ID 化导航**（用 `bookId+no` 替代 `song_index` 下标）：更安全的长期方案，但会触碰所有跳转入口，风险大于本轮收益。
- **设置页"导入"按钮的真实交互**：当前是 toast 占位，与批量内置无冲突。

---

## 4. 风险与回滚点

### 4.1 风险清单

| 风险 | 触发信号 | 缓解 |
|---|---|---|
| 生成器产出 no 与旧规则不一致 | T04 diff 非空 | 合入门禁拦截；生成器必须先过 b1/b2 等价校验再生成新书 |
| 新书段位撞保留段位 | 自检报"段位重叠" | `reservedNoSegments` + 启动自检，release 跳过冲突书 |
| 默认笔记/收藏看起来丢失 | 用户反馈收藏数变化 | 保留 `Repository.init` 按 title 注入；`allSongs` 顺序不变 |
| b2 页码被二次 +13 | 点击歌曲跳到错误页 | offset 只在生产脚本出现；T04 用真机翻页用例验证 |
| 设置页书数变化崩溃 | 新增书后设置页 FC | T03 改动态容器，禁止下标直取 |
| 中途改造出错 | 自检失败 / 回归不过 | 按任务粒度回退，见下 |

### 4.2 回滚点与回退路径

每个任务都是**独立可回退的提交**，严禁把配置、生成物、UI 混在一次提交里：

1. **发布前备份（必做）**：`adb pull /data/data/com.choir.songbook/files/annotations.json <backup>`，作为黄金样本；同时保留 v1.8 签名 APK。
2. **T01 出问题**：git revert T01，恢复原 `Repository.kt`；`AnnotationStore` 从未被改，数据天然兼容。
3. **T02 出问题**：脚本是纯离线工具，revert 后用原脚本重新生成即可，不影响已发布 App。
4. **T03 出问题**：revert UI 三个文件与布局；数据模型兼容旧 UI（新增字段有默认值）。
5. **T04/T05 未通过**：**不发布**，versionCode 不递增。
6. **已发布后发现严重问题**：直接分发 v1.8 APK 覆盖安装。由于 `annotations.json` 格式与所有 key 都没变，v1.8 能原样读取新版本产生的数据；新书的标注在 v1.8 中不被展示但**不会被删除**，后续再升级仍可恢复。唯一禁止的操作是"清除应用数据"。

> 回滚底线：**任何回退路径都不清空、不重写 `annotations.json`**。这是用户真实排练数据的唯一副本。

---

## 5. 给工程师的一句话总结

先把 b1/b2 的数据**一个字不改**地搬进 `books.json` 并让生成器产出与现在完全相同的常量，再让所有脚本和 UI 都从这份配置读；`AnnotationStore` 和 `Song.no` 全程当圣物对待——做到这几点，批量接入新增的每一本书都不会碰到老用户已有的标注。
