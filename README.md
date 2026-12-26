# 同声 · Cantico

合唱团离线歌本 Android 应用（Kotlin）。10 本歌本随安装包内置，其余歌本在应用内商店按需安装/卸载，支持曲目搜索、分册目录、阅读翻页、收藏、曲目计划、礼仪年，以及应用内分段下载更新。

- 应用包名：`com.choir.songbook`
- 当前版本：**2.0.6（versionCode 33）**
- 最低系统：Android 7.0（minSdk 24）；目标 / 编译 SDK 34
- 技术栈：Kotlin 1.9.24、Android Gradle Plugin 8.5.2、Gradle 8.7、JDK 17、ViewBinding

---

## 关于「同声 · Cantico」

「同声 · Cantico」的意思是：让不同的声音，一同赞颂天主。

**「同声」**不是每个人都唱同一个声部。高音和低音可以唱不同的旋律，却在同一首歌里彼此呼应。对合唱团来说，同的是赞颂的心，不是声音。

**「Cantico」**是意大利语的「颂歌」，也呼应亚西西圣方济的《受造物颂歌》（Cantico delle Creature）。圣方济称太阳为弟兄、月亮为姊妹，在万物的不同里，看见它们都能赞颂同一位天主。

---

## 协作分工

- **改代码（开发）**：拉取本仓库，用 Android Studio 打开 `android/` 目录即可修改 Kotlin / XML。纯改逻辑、界面、数据时**不需要谱面大图，也不需要本机出正式包**。
- **编译发布（维护者）**：完整谱面 `scores/`、JDK/Android SDK 与签名都在发布机上，由发布机运行 `打新包.ps1` 出包并上传 Gitee Release。详见 [`docs/构建与发布指南.md`](docs/构建与发布指南.md)。

---

## 一、开发环境（改代码）

1. 安装 **JDK 17** 与 **Android SDK 34**（安装 Android Studio，打开 `android/` 目录后自动同步、下载 SDK）。
2. 若没有自动生成 `android/local.properties`，复制模板并改成你的 SDK 路径：

   ```powershell
   Copy-Item android/local.properties.example android/local.properties
   ```

3. 编译 Debug 包验证改动：

   ```powershell
   cd android
   .\gradlew.bat assembleDebug
   ```

   产物在 `android/app/build/outputs/apk/debug/app-debug.apk`。

> 没有谱面资源时可以正常编译安装，但阅读页不显示歌页图片（不影响逻辑/界面调试）。需要歌页时，向维护者获取 `scores` 资源包，放到 `android/app/src/main/assets/scores/`，结构为 `scores/b1/b1_0001.webp`。

---

## 二、修改曲目数据

`books.json` 是曲目唯一数据源，`Books.kt` 由脚本生成，**不要手改 `Books.kt`**：

```powershell
python 脚本/gen_books_kt.py --config books.json `
  --out android/app/src/main/java/com/choir/songbook/Books.kt
```

生成脚本依赖同目录的 `book_config.py`，请保持 `脚本/` 内文件在一起。

---

## 三、发布新版本（维护者）

完整步骤见 [`docs/构建与发布指南.md`](docs/构建与发布指南.md)。简版：

1. 在发布机（含谱面与 JDK17/SDK）运行 `打新包.ps1`，自动递增版本、编译、切 20MB 分段。
2. 在 Gitee 发行版仓 [`cantico-apk2`](https://gitee.com/michael-chee-battista/cantico-apk2/releases)（2.0.7 起；v2.0.5、v2.0.6 仍留在 [`cantico-apk`](https://gitee.com/michael-chee-battista/cantico-apk/releases)）新建 Release（tag `vX.Y.Z`），按 `part1、part2、…` 顺序上传分段（可用 `脚本/publish_gitee_parts.ps1` 断点续传）。
3. `打新包.ps1` 已自动写回 `apkSize` 与 `apkSha256`；确认分段可匿名下载后，把 `apkParts` 替换为 vX.Y.Z 的直链，**最后**推送 `master`。
4. App 检查更新时拉取：

   ```
   https://gitee.com/michael-chee-battista/choir-songbook/raw/master/update.json
   ```

   顺序不能反：先传附件并验证，再推清单。上一版 Release 建议保留数天，避免旧版 App 已固化的下载地址提前 404。

---

## 四、目录结构

```
choir-songbook/
├── android/                     # Android 工程（Android Studio 打开这里）
│   ├── app/src/main/java/...     # Kotlin 源码（Books.kt 为生成文件）
│   ├── app/src/main/res/         # 布局、图标、主题、文案
│   ├── app/src/main/assets/      # 内置资源；scores/ 谱面已入库（见第五节）
│   ├── gradle/wrapper/           # Gradle Wrapper（含 jar，无需预装 Gradle）
│   └── build.gradle              # versionCode/versionName、SDK 与依赖
├── books.json                   # 曲目数据唯一真相源
├── update.json                  # 线上更新清单（推 master 即生效）
├── 打新包.ps1                    # 递增版本 + 编译 + 切 20MB 分段
├── 脚本/                         # 数据生成、OCR/校对、发布脚本
├── docs/                         # 分册目录校对数据、设计与发布文档
└── 接手说明-先读我.txt            # 接手先读：环境、发布、签名、已知问题
```

---

## 五、不纳入 Git 的内容

见 `.gitignore`。以下内容不提交到公开仓库：

- `android/build/`、`android/app/build/`、`android/.gradle/`、`android/.idea/`
- `android/local.properties`（本机 SDK 路径）
- `tools/`（本机 JDK / SDK / 模拟器 / 便携 Git，约 8GB）
- `安装包/`、`*.apk`、`*.aab`、`*.part*`、`*.zip`（构建产物与分段，走 Release）
- `*.jks`、`*.keystore`、任何令牌文件

例外：`android/app/src/main/assets/scores/` 仍在 `.gitignore` 里，但**已用
`git add -f` 强制入库**（4480 个文件、约 370 MB），这样换台电脑 clone 就能直接
编出带歌页的完整包。以后新增或替换歌页，同样要用：

```powershell
git add -f android/app/src/main/assets/scores
```

---

## 六、签名说明

当前安装包使用 **debug 签名**。覆盖安装要求与已装应用签名一致，否则必须先卸载（会清除本地数据）。多台发布机若要互相覆盖升级，需通过**私下渠道**共享同一 keystore，并在 `build.gradle` 配置签名；**keystore 与密码不得提交到仓库**。

`build.gradle` 已支持从 `android/local.properties` 读取 `RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` / `RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD`；配置后 debug/release 都使用该签名，未配置则回退 debug。
