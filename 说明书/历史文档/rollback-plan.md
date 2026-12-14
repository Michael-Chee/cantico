# 回滚预案（v1.9 批量接入基础工程）

> 适用范围：T01~T05 改造及后续逐本新书接入。
> 核心原则：**任何回退路径都不清空、不重写 `annotations.json`**。该文件是用户排练数据的唯一副本。

---

## 1. 发布前必做

1. 备份黄金样本：

   ```bash
   adb pull /data/data/com.choir.songbook/files/annotations.json <backup>/annotations_v18.json
   ```

2. 保留 v1.8 签名 APK（可直接覆盖安装的基线包）。
3. 记录基线哈希（本轮实测值）：

   ```
   db08e319df56124e7a8da83c72eb74db795814c586512f0090778bc33311326b  AnnotationStore.kt
   ```

4. 逐项通过 `docs/compat-regression.md` §1 自动化守卫后再打包发布。

---

## 2. 按任务粒度的回退路径

每个任务是独立可回退单元，严禁把配置、生成物、UI 混在一次回退里。

| 任务 | 触发信号 | 回退动作 | 对标注的影响 |
|---|---|---|---|
| T01 配置基线与数据模型 | 启动自检失败、`verify_compat.py` diff 非空 | 恢复原 `Repository.kt`（旧 `BOOK1_DATA`/`BOOK2_DATA` + 原 `SongRepository`），移除 `Books.kt`/`BookCatalog.kt`/`books.json` 及生成器 | 无：`AnnotationStore` 从未改动，`no` 与 pageKey 原样 |
| T02 生产脚本配置化 | 用原 PDF 重跑产出与配置不一致 | 脚本是离线工具，不进入 APK；恢复旧脚本即可，不影响已发布版本 | 无 |
| T03 UI 数据驱动 | 封面/文案错位、设置页崩溃 | 恢复 `MainActivity.kt`、`BookActivity.kt`、`fragment_settings.xml`，删除 `item_setting_book.xml`；新增字段有默认值，数据层无需回退 | 无 |
| T04 兼容守卫 | diff 非空 / 资产缺失 | **不发布**；先修数据再重跑门禁 | 无 |
| T05 版本与回滚预案 | 构建失败 / Manifest 变更 | versionCode 不递增，恢复 `build.gradle`；Manifest 本轮从未改动 | 无 |
| 后续某本新书 | 该书串数据/页越界 | 从 `books.json` 删除该书配置 → 重新 `gen_books_kt.py` → 重新发布；其余书不受影响 | 该书的标注保留在 JSON 中，不被删除；再次上架仍可命中 |

---

## 3. 已发布后发现严重问题

1. 直接分发 **v1.8 APK** 覆盖安装（versionCode 10 低于 11，需开启 `adb install -r -d` 或应用市场降级通道；优先用同签名包覆盖）。
2. 因 `annotations.json` 的格式、四个顶层键、`${no}_${page}` 页 key 全部未变，v1.8 能原样读取新版本产生的 b1/b2 数据。
3. 新书的标注在 v1.8 中不展示，但**不会被删除**；重新升级到 v1.9+ 后自动恢复可见。
4. **严禁**执行 `adb shell pm clear com.choir.songbook` 或 App 内「清除数据」。

---

## 4. 发布信息与核对

- 当前版本：`versionCode 11` / `versionName 1.9`（由 10 / 1.8 递增）。
- 权限核对：`AndroidManifest.xml` 无 `INTERNET`，三个 Activity（`MainActivity` / `BookActivity` / `ReaderActivity`）声明保持不变。
- 构建命令：项目根执行 `bash tools/build.sh`（内建 JDK 17 / Gradle 8.7 / SDK）。
- 门禁命令：`python tmp/verify_compat.py`、`python tmp/check_assets.py`。

> 回滚底线再次强调：不清除应用数据、不重写 `annotations.json`、不改动 `AnnotationStore.kt`。
