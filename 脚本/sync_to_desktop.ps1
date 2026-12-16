# Sync latest source/data/scripts from WorkBuddy project to desktop archive.
# Excludes: score assets, build outputs, .gradle/.idea caches, local.properties,
# SDK/emulator zips, old root APKs. Copy-overwrite only; does not delete archive-only files.
$ErrorActionPreference = "Stop"
$WB = "C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook"
$DP = "C:\Users\Administrator\Desktop\歌本\cantico-源码仓库"

function Copy-Dir($src, $dst, $filter) {
    if (-not (Test-Path $src)) { Write-Host "SKIP missing: $src"; return }
    $rc = @($src, $dst, "/E", "/NFL", "/NDL", "/NJH", "/NJS",
              "/XD", "build", ".gradle", ".idea", "assets", "scores",
              "/XF", "local.properties", "*.apk", "*.zip", "*.img")
    if ($filter) { $rc += "/IF", $filter }
    & robocopy @rc | Out-Null
    $code = $LASTEXITCODE
    if ($code -ge 8) { throw "robocopy failed $src rc=$code" }
    Write-Host "DIR  $src -> $dst (rc=$code)"
}

function Copy-File($rel) {
    $s = Join-Path $WB $rel
    $d = Join-Path $DP $rel
    if (Test-Path -LiteralPath $s) {
        New-Item -ItemType Directory -Force -Path (Split-Path $d) | Out-Null
        Copy-Item -LiteralPath $s -Destination $d -Force
        Write-Host "FILE $rel"
    }
}

Copy-Dir "$WB\android\app\src\main\java" "$DP\App源代码\app\src\main\java"
Copy-Dir "$WB\android\app\src\main\res"  "$DP\App源代码\app\src\main\res"
Copy-File "android\app\src\main\AndroidManifest.xml"
Copy-File "android\app\build.gradle"
Copy-File "android\app\proguard-rules.pro"
Copy-File "android\build.gradle"
Copy-File "android\settings.gradle"
Copy-File "android\gradle.properties"
Copy-File "android\gradle.properties.bak"
Copy-File "android\gradlew"
Copy-File "android\gradlew.bat"
Copy-Dir "$WB\android\gradle" "$DP\App源代码\gradle"

Copy-Dir "$WB\tmp" "$DP\制作工具" "*.py"

New-Item -ItemType Directory -Force -Path "$DP\歌本数据\目录校对记录" | Out-Null
Get-ChildItem "$WB\docs" -Filter *.json | ForEach-Object {
    Copy-Item $_.FullName (Join-Path "$DP\歌本数据\目录校对记录" $_.Name) -Force
    Write-Host "DATA $($_.Name)"
}

New-Item -ItemType Directory -Force -Path "$DP\说明书\历史文档" | Out-Null
Get-ChildItem "$WB\docs" -Filter *.md | ForEach-Object {
    Copy-Item $_.FullName (Join-Path "$DP\说明书\历史文档" $_.Name) -Force
    Write-Host "DOC  $($_.Name)"
}

Copy-File "books.json"
Copy-File "update.json"
Copy-File "打新包.ps1"
Copy-File "README.md"
Copy-File "HANDOFF.md"
Copy-File "PROGRESS.md"
Copy-File ".gitignore"
Copy-File "交接说明-先读我.txt"

Write-Host "DONE"
