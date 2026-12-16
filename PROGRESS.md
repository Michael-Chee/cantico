# 进度记录（应用内更新，更新于 2026-12-14 10:30）

## 12-14 应用内更新（代码已写入，本机未打包）
- 版本改为 versionCode 12 / versionName 1.10。
- 打开应用（冷启动）自动向 Gitee 上的 `update.json` 查一次；设置页新增「检查更新」。
- 远程 versionCode 更高时弹出说明，可下载 apk 并调起安装。歌页仍在本地。
- 更新地址已改到 GitHub：`https://raw.githubusercontent.com/maria-nicholas/choir-songbook/master/update.json`，仓库须公开。安装包上传到 GitHub 发行版，地址写入 `apkUrl`。
- `update.json` 当前 versionCode 也是 12，和这个包相同，装上后会显示已是最新。下一版要把两边的 versionCode 一起加 1，并填 apkUrl。
- 本机没有 Android SDK，没有重新编译。已安装的歌本05（1.9）没有这个按钮，要先手动装一次 1.10。
- 详细步骤见 `D:\me\个人玩耍\ChoirSongbook\记录\2026-12-14-应用内更新.md`。

# 进度记录（歌本导入，更新于 2026-12-14 09:45）

## 12-14 09:45 「轻玻璃」控件样式 + 交互动效改造（已完成，交付 歌本05）
- **最新安装包：`C:\Users\Administrator\Desktop\歌本\同声Cantico-歌本05.apk`**（366 MB）。不新增功能、不改布局/文案/内容。
- 新增 `Motion.kt`（时长 100/200/250ms、翻页 180ms，ease-out；pressBind 按压回弹且超过触摸阈值取消、staggerIn、
  starBounce 0.7→1.18→1.0、halo 淡金光晕、goldFlash 页码闪、push/pop 转场、snapshot）。
- 资源：colors 新增 glass_88/90/94、lilac #8E7CC3、gold_dark #B8963E、deep_blue #2F4A5E、star_idle；drawable
  bg_glass_card/row/chip、bg_search（聚焦淡紫描边+3dp 外圈）、bg_tab_bar、bg_tab_pill、bg_star_button、bg_page_button、
  bg_page_pill(+gold)、bg_tag_page、bg_segment_tab、ripple_lilac(+circle)、ripple_dark；color/nav_icon、nav_text_color；
  anim slide_in_right/slide_hold/slide_in_left/slide_out_right/fade_in_150/fade_out_150；ic_shelf/ic_fav/ic_settings 改线性 2pt。
- 布局：activity_main 底部改为悬浮 Tab 条（边距 18/22、高 64、elevation）+ tab_pill 滑动胶囊（MainActivity.movePill）；
  item_book/item_song 玻璃卡片 + elevation；song_star 40dp 圆按钮；fragment_favorites TabLayout 淡紫底块+暗金下划线；
  activity_reader 顶/底栏 glass_88，prev/next 白胶囊 46dp 深蓝字，page_count 胶囊，star 圆按钮；settings 三卡 bg_glass_card，
  「曲谱（已内置）」改 bg_glass_chip 胶囊。
- 行为：Tab 切换淡紫胶囊 200ms 移动 + 图标上浮 2px + 内容淡入 150ms + 触觉；书架卡片逐张 30ms 淡入上移 8px、按压缩放 0.98；
  歌选前 10 行 20ms 淡入、按行 ripple 淡紫、星弹跳+光晕；阅读页推入 250ms（Motion.push / finish 覆盖）、翻页旧页快照缩小
  0.96 淡出/新页 1.03→1 淡入 180ms、连点 120ms 内只翻一次、页码胶囊淡金闪、横滑 >40dp 回弹时强制翻页；
  竖屏轻点谱面：首次显示工具行，再点上下栏 200ms 滑出 + 底部 6dp 淡灰圆点（root overlay），再点恢复；横屏沿用原逻辑。
- 模拟器已验证：书架/设置/歌夹/歌选/阅读页截图、翻页 2/140、隐藏/恢复、横滑、书架滑动不再误开书（selfcheck\ui2_*.png）。

# 进度记录（歌本导入，更新于 2026-12-14 09:10）

App「同声 · Cantico」/ ChoirSongbook（包名 com.choir.songbook）。用户要求：桌面 `歌本` 文件夹全部歌本内置进离线 App，
目录页码与歌曲必须对应；《凤翔歌本》在 App 内显示为《圣乐集》；「所有的加完再验证」——已于 12-14 全部完成并验证。

## 当前状态：10 本书全部登记、校验通过、已构建并在模拟器验证
- **最新安装包：`C:\Users\Administrator\Desktop\歌本\同声Cantico-歌本04.apk`**（2026-12-14 09:16 构建）
  04 = 03 + 段落标记可删除（修复：原「清除本曲段落」只是把名称改空再存一遍，记录从未删除，且单个段落没有删除入口；
  现在 AnnotationStore 有 deleteSegment/clearSegments，段落列表点某一条 → 「跳到这一页 / 删除这个段落」，模拟器已验证删除后列表和文件都清掉）。
  用户已明确：安装包体积无所谓，曲目不要错。01（12-12）、02、03 可删。
- 繁简通用：`simplify_titles.py` 把 books.json 歌名按 zhconv zh2Hans 单字表（`import_toc\t2s_map.json`，7081 对）转成简体
  （共改 362 条，主要在姜震 198、答唱咏 158；转换前备份在 `工程\tmp\backup-before-import\books-before-t2s.json`），
  并生成 `android\...\Chinese.kt`（同一份字表，`Chinese.matches(title, query)` 两边都转简体再比对）；
  BookActivity / MainActivity 的搜索都已改用它。以后新书由 register_books.py 登记时自动转简体。
- books.json 含 b1–b10；`tmp\gen_books_kt.py` 已重新生成 Books.kt；`verify_compat.py` PASS；`check_assets.py` PASS（4477 个 WebP）。
- 模拟器 choir_preview 已安装 09:08 版本并抽查：姜震列表显示简体（献耶稣于圣殿…）；B3 圣周星期二 → PDF 49（页脚 32）；
  答唱咏 甲年常年期第十主日 → 甲 167。

## 各书（PDF 均在桌面 `C:\Users\Administrator\Desktop\歌本\`）
| 书 | bookId | 条目 | 页码规则 |
|---|---|---|---|
| 西安北堂青年合唱团歌页 | b1 | 122 | 第一批 |
| 圣教歌选 | b2 | 482 | 第一批 |
| 圣歌集 | b3 | 326 | PDF = 印刷页 + 13 |
| 天韵 | b4 | 381 | 偏移 0 |
| 风中传爱 | b5 | 499 | page 即 PDF 页 |
| 圣乐集（=凤翔歌本） | b6 | 321 | 跨页；`import_toc\圣乐集.leftpages.json`（207 个左页码，PDF 7→1 … 207→400） |
| 天路妙音 | b7 | 672 | 目录右列是歌曲编号 1–672（不是页码），标签显示「第 n 首」 |
| 姜震圣咏曲集 | b8 | 223 | 四段目录各自编号：共有 頁次1–56→PDF+17；甲年 57–114→+19；乙年 →+79；丙年 →+139（丙年目录在 PDF p9–10） |
| 爱的旋律 | b9 | 910 | 目录号 ≥40 → PDF = 号 − 4；弥撒经曲 1–4、13 套按整页 OCR 定位 |
| 答唱咏（朱健仁） | b10 | 236 | PDF = 印刷页 + 20；标签「主日名 · 答句」 |

## 已知残留（已告知用户）
- 《爱的旋律》扫描件缺「弥撒经曲」第 5–12 套（目录号 19–32）约 20 页，未收录；第 13 套的「光荣颂13/信经13/羔羊颂13」未收录；少数套歌 ±1 页。
- 《姜震》约 8 行目录因 OCR 缺行/缺号无法确定页码，未收（共有缺 12；乙年缺 77；丙年缺 61/63/64/78；甲年 114）；附录 117/121/123/127 页无法定位未收。
- 《答唱咏》第 14 页上半是「同一答句甲乙丙三年页码」对照表，未收（正式条目已在各年列表里）。
- 歌名来自扫描件 OCR，个别字有误（如「献耶稣於聖殿」「洗者聖若翰诞辰本白」）。

## 工程
- 根：`C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook\`；链路 books.json → `tmp\gen_books_kt.py` → `Books.kt`（勿手改）
- 构建：`$env:JAVA_HOME=<根>\tools\buildenv\jdk-17.0.21.1+2`；`tools\buildenv\gradle-8.7\bin\gradle.bat -p android --offline assembleDebug -q`
- 安装：`tools\buildenv\sdk\platform-tools\adb.exe -s emulator-5554 install -r <apk>`；启动 `am start -W -n com.choir.songbook/.MainActivity`
- 校验：在 `<根>\tmp` 运行 `python -B -X utf8 verify_compat.py`（已修正：支持 Books.kt 里的 `\"` 转义）、`check_assets.py`
- 模拟器：`C:\Users\Administrator\AppData\Local\Android\Sdk\emulator\emulator.exe -avd choir_preview -no-snapshot-save -no-boot-anim`

## 工作区脚本（本文件夹）
- 工作区脚本：`register_books.py b8`（登记新书，自动简体化）、`simplify_titles.py`（歌名简体化 + 生成 Chinese.kt）、
  `build_shengyue.py`(b6)、`build_tianlu.py`(b7)、`build_ailove.py`(b9)、`build_dachang.py`(b10)、`build_jiangzhen.py`(b8)
- 目录解析：`build_shengyue.py`(b6)、`build_tianlu.py`(b7)、`build_ailove.py`(b9)、`build_dachang.py`(b10，高分辨率目录 OCR + 第 9 页前 5 行/第 14 页末尾人工页码)、`build_jiangzhen.py`(b8，四段 offset + 缺号按序补)
- OCR/看图：`ocr_toc_hi.py <pdf> <first> <last>`、`ocr_tops_hi.py`、`ocr_full_pages.py`、`ocr_toc_strip.py`、`pdf_look.py`、`pdf_grid.py`、`pdf_tops.py`
- 数据：`import_toc\*.json`（成品目录）、`import_toc_ocr_hi\`、`import_top_ocr\`、`import_full_ocr\`、`selfcheck\`（核对图、App 截图）
