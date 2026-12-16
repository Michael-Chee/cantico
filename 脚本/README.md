# 脚本目录

## 生产脚本（保留）

| 脚本 | 用途 |
|---|---|
| `gen_books_kt.py` | 由 `books.json` 生成 `Books.kt`，含 `songPrinted`/`leftPages` 长度门禁 |
| `book_config.py` | 配置读取与编号规则 |
| `register_books.py` | 从 `import_toc/*.json` 注册歌本，目录页码按页序列对齐 |
| `verify_compat.py` | b1/b2 与 v1.8 黄金样本的兼容守卫 |
| `fix_song_printed.py` | 按 `docs/*-directory.json` 重建/校正 `songPrinted` |
| `check_apk_version.py` | 校验 APK 的 `versionCode/versionName` 与 `build.gradle` 一致 |
| `ci_check.py` | CI 门禁：语法、生成一致性、长度、幂等 |
| `publish_gitee_parts.ps1` | 上传分段到 Gitee Release，兼容 PowerShell 5.1 |

## 一次性脚本

其余 `ocr_*`、`patch_b*`、`probe_*`、`render_*`、`extract_*`、`match_*`、`zoom_*` 等，是目录校对、OCR、渲染阶段的一次性工具，保留仅作追溯。

建议后续移到 `脚本/archive/` 或单独分支，主仓库只保留上表的生产脚本；移动时注意 `docs/` 中的旧引用。
