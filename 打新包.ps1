# 在本机打一个新版本安装包。
# 谱面图只在这台电脑上，所以必须在本机编译，不能放到 Gitee 上自动编。
#
# 用法（在「工程」目录）：
#   powershell -ExecutionPolicy Bypass -File .\打新包.ps1
#   powershell -ExecutionPolicy Bypass -File .\打新包.ps1 -VersionName 1.17 -Notes "修正目录"
#   powershell -ExecutionPolicy Bypass -File .\打新包.ps1 -NoBump
#
# 流程：编译出整包 -> 切成 20MB 分段 -> 先把分段上传到 Gitee 发行版，
# 附件可下载后，再把各段直链填进 update.json 的 apkParts 并推送清单。
param(
    [string]$VersionName,
    [string]$Notes,
    [string[]]$Parts,
    [switch]$NoBump
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$android = Join-Path $root "android"
$gradleFile = Join-Path $android "app\build.gradle"
$updateFile = Join-Path $root "update.json"
$propsFile = Join-Path $android "local.properties"

# Gitee 仓库信息（国内更新源；GitHub 仅留给有代理的人）
$giteeOwner = "michael-chee-battista"
$giteeRepo  = "choir-songbook"
$giteeReleasePage = "https://gitee.com/$giteeOwner/$giteeRepo/releases"

# 分段大小：Gitee 单个附件上限 100MB，但附件 CDN 不支持 Range 断点续传，
# 一段下失败只能从头重下。取 20MB 小段，弱网下重试代价小、成功率高。
$segBytes = 20 * 1024 * 1024

function Find-JavaHome {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
    $candidates += @(
        "C:\Program Files\Android\Android Studio\jbr",
        "$env:LOCALAPPDATA\Programs\Android Studio\jbr",
        "C:\Program Files\Android\Android Studio1\jbr"
    )
    foreach ($jdkDir in $candidates) {
        if ($jdkDir -and (Test-Path -LiteralPath (Join-Path $jdkDir "bin\java.exe"))) { return $jdkDir }
    }
    return $null
}

function Find-Sdk {
    $candidates = @()
    if ($env:ANDROID_HOME) { $candidates += $env:ANDROID_HOME }
    if ($env:ANDROID_SDK_ROOT) { $candidates += $env:ANDROID_SDK_ROOT }
    $candidates += "$env:LOCALAPPDATA\Android\Sdk"
    foreach ($sdk in $candidates) {
        if ($sdk -and (Test-Path -LiteralPath $sdk)) { return $sdk }
    }
    return $null
}

$javaHome = Find-JavaHome
$sdk = Find-Sdk
if (-not $javaHome -or -not $sdk) {
    Write-Host "还不能编译。这台电脑缺少："
    if (-not $javaHome) { Write-Host "  - JDK 17（安装 Android Studio 后会自带，路径一般是 Android Studio\jbr）" }
    if (-not $sdk) { Write-Host "  - Android SDK（用 Android Studio 打开 android 文件夹，等它下载完 SDK）" }
    Write-Host "装好后重新运行这条命令。"
    exit 1
}

$gradleText = Get-Content -LiteralPath $gradleFile -Raw -Encoding UTF8
if ($gradleText -notmatch 'versionCode\s+(\d+)') { throw "build.gradle 里没有 versionCode" }
$oldCode = [int]$Matches[1]
if ($gradleText -notmatch 'versionName\s+"([^"]+)"') { throw "build.gradle 里没有 versionName" }
$oldName = $Matches[1]

if ($NoBump) {
    $newCode = $oldCode
    $newName = if ($VersionName) { $VersionName } else { $oldName }
} else {
    $newCode = $oldCode + 1
    if ($VersionName) {
        $newName = $VersionName
    } elseif ($oldName -match '^(\d+)\.(\d+)$') {
        $newName = "{0}.{1}" -f $Matches[1], ([int]$Matches[2] + 1)
    } else {
        $newName = "$oldName.$newCode"
    }
}

$gradleBackup = Get-Content -LiteralPath $gradleFile -Raw -Encoding UTF8
$updateBackup = Get-Content -LiteralPath $updateFile -Raw -Encoding UTF8

$gradleText = $gradleText -replace 'versionCode\s+\d+', "versionCode $newCode"
$gradleText = $gradleText -replace 'versionName\s+"[^"]+"', "versionName `"$newName`""
[System.IO.File]::WriteAllText($gradleFile, $gradleText.Replace("`r`n", "`n").Replace("`n", "`r`n"))

$update = $updateBackup | ConvertFrom-Json
$update.versionCode = $newCode
$update.versionName = $newName
if ($Notes) { $update.notes = $Notes }
$update.apkUrl = ""
if ($Parts) { $update.apkParts = @($Parts) } else { $update.apkParts = @() }
$updateJson = ($update | ConvertTo-Json -Depth 5) + "`r`n"
$utf8 = New-Object System.Text.UTF8Encoding $false
[System.IO.File]::WriteAllText($updateFile, $updateJson, $utf8)

$sdkLine = "sdk.dir=" + $sdk.Replace('\', '\\')
[System.IO.File]::WriteAllText($propsFile, $sdkLine + "`r`n", $utf8)

Write-Host "版本 $oldName ($oldCode) -> $newName ($newCode)"
Write-Host "JAVA_HOME=$javaHome"
Write-Host "SDK=$sdk"
$env:JAVA_HOME = $javaHome
$env:ANDROID_HOME = $sdk

Push-Location $android
try {
    & .\gradlew.bat assembleDebug --stacktrace
    if ($LASTEXITCODE -ne 0) { throw "Gradle 编译失败，退出码 $LASTEXITCODE" }
} catch {
    [System.IO.File]::WriteAllText($gradleFile, $gradleBackup)
    [System.IO.File]::WriteAllText($updateFile, $updateBackup)
    throw
} finally {
    Pop-Location
}

$built = Join-Path $android "app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path -LiteralPath $built)) { throw "没有找到 $built" }

$outDir = Join-Path $root "安装包"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

# 1) 整包本地留档（不上传）
$whole = Join-Path $outDir "同声Cantico-$newName.apk"
Copy-Item -LiteralPath $built -Destination $whole -Force

# 2) 切成 90MB 分段，输出到 安装包/分段-版本号/
$segDir = Join-Path $outDir "分段-$newName"
New-Item -ItemType Directory -Force -Path $segDir | Out-Null
Get-ChildItem -LiteralPath $segDir -Filter "cantico-$newName.part*" | Remove-Item -Force

$partFiles = @()
$fs = [System.IO.File]::OpenRead($built)
try {
    $buf = New-Object byte[] $segBytes
    $index = 1
    while (($read = $fs.Read($buf, 0, $buf.Length)) -gt 0) {
        $part = Join-Path $segDir ("cantico-$newName.part$index")
        $out = [System.IO.File]::Create($part)
        try { $out.Write($buf, 0, $read) } finally { $out.Close() }
        $partFiles += $part
        $index++
    }
} finally {
    $fs.Close()
}

# 3) 生成分段清单（上传顺序务必保持 part1、part2、…）
$manifest = @()
$manifest += "# 版本 $newName（versionCode $newCode）分段清单"
$manifest += "# 1) 到 $giteeReleasePage 新建/打开发行版，标签填 v$newName"
$manifest += "# 2) 按下面顺序上传全部分段附件（文件名保持不变）"
$manifest += "# 3) 附件可下载后，把每个附件的下载直链按顺序填进 update.json 的 apkParts"
$manifest += "# 4) 最后再推送 update.json；先推清单会导致手机去下还不存在的文件"
$manifest += ""
for ($i = 0; $i -lt $partFiles.Count; $i++) {
    $name = Split-Path -Leaf $partFiles[$i]
    $sizeMB = "{0:N1}" -f ((Get-Item -LiteralPath $partFiles[$i]).Length / 1MB)
    $manifest += "part$($i + 1)  $name  ($sizeMB MB)  ->  附件直链：（上传后复制）"
}
$manifestFile = Join-Path $segDir "分段清单.txt"
[System.IO.File]::WriteAllText($manifestFile, ($manifest -join "`r`n") + "`r`n", $utf8)

Write-Host ""
Write-Host "整包留档：$whole"
Write-Host "分段目录：$segDir（共 $($partFiles.Count) 段，每段 20MB 以内）"
Write-Host "分段清单：$manifestFile"
Write-Host ""
Write-Host "下一步："
Write-Host "  1. 到 $giteeReleasePage 打开发行版，标签 v$newName"
Write-Host "  2. 上传 分段-$newName 里的全部附件"
Write-Host "  3. 把各段直链按顺序填入 update.json 的 apkParts"
Write-Host "  4. 确认附件可下载后，再推送 update.json"
Write-Host ""
Write-Host "这是 debug 签名。要覆盖手机上已安装的包，签名必须和原来那次相同，否则需要先卸载。"
