# CI 门禁

## 本地运行

```powershell
python 脚本/ci_check.py
```

检查项：

1. `脚本/*.py` 语法；
2. `Books.kt` 是否等于 `books.json` 的最新生成结果；
3. `songPrinted` 长度必须等于曲目数，`leftPages` 长度必须等于 `pages`；
4. `fix_song_printed.py --dry-run` 幂等。

任一项失败都会返回非 0，适合作为合入门禁。

## Gitee Go

在仓库根新建 `.gitee/workflows/ci.yml`（Gitee Go 语法以其官方文档为准）：

```yaml
name: ci
on: [push, pull_request]
jobs:
  check:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-python@v5
        with:
          python-version: '3.11'
      - run: python 脚本/ci_check.py
```

> Gitee Go 与 GitHub Actions 的 YAML 字段可能不同；如果 Gitee Go 不识别，可在其「流水线」界面添加一个执行 `python 脚本/ci_check.py` 的步骤，效果相同。

## 为什么需要它

`b8/b9/b10` 的目录页码错位就是“长度不匹配但静默通过”造成的：`Song.printedNumber()` 用歌曲下标取 `songPrinted`，数组长度不等时不会抛异常，只会显示错误页码。CI 里的第 3 项检查专门拦截这一类问题。
