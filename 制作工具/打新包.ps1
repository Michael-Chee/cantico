# 在本机打一个新版本安装包。
# 谱面图只在这台电脑上，所以必须在本机编译，不能放到 Gitee 上自动编。
#
# 用法（在「工程」目录）：
#   powershell -ExecutionPolicy Bypass -File .\打新包.ps1
#   powershell -ExecutionPolicy Bypass -File .\打新包.ps1 -VersionName 1.12 -Notes "修正目录"
#   powershell -ExecutionPolicy Bypass -File .\打新包.ps1 -NoBump
param(
    [string]$VersionName,
    [string]$Notes,
    [string]$ApkUrl,
    [switch]$NoBump
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$android = Join-Path $root "android"
$gradleFile = Join-Path $android "app\build.gradle"
$updateFile = Join-Path $root "update.json"
$propsFile = Join-Path $android "local.properties"

function Find-JavaHome {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
    $candidates += @(
        "C:\Program Files\Android\Android Studio\jbr",
        "$env:LOCALAPPDATA\Programs\Android Studio\jbr",
        "C:\Program Files\Android\Android Studio1\jbr"
    )
    foreach ($home in $candidates) {
        if ($home -and (Test-Path -LiteralPath (Join-Path $home "bin\java.exe"))) { return $home }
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
if ($PSBoundParameters.ContainsKey("ApkUrl")) { $update.apkUrl = $ApkUrl }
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
$out = Join-Path $outDir "同声Cantico-$newName.apk"
Copy-Item -LiteralPath $built -Destination $out -Force
$releaseName = "cantico-$newName.apk"
$releaseFile = Join-Path $outDir $releaseName
Copy-Item -LiteralPath $built -Destination $releaseFile -Force
$apkUrl = "https://github.com/maria-nicholas/choir-songbook/releases/download/v$newName/$releaseName"
Write-Host "安装包：$out"
Write-Host "上传这个文件到 GitHub 发行版：$releaseFile"
Write-Host "这是 debug 签名。要覆盖手机上已安装的包，签名必须和原来那次相同，否则需要先卸载。"

$update = Get-Content -LiteralPath $updateFile -Raw -Encoding UTF8 | ConvertFrom-Json
$update.apkUrl = $apkUrl
$update | Add-Member -NotePropertyName apkParts -NotePropertyValue @() -Force
$updateJson = ($update | ConvertTo-Json -Depth 5) + "`r`n"
[System.IO.File]::WriteAllText($updateFile, $updateJson, $utf8)
Write-Host "发行版标签填 v$newName，附件文件名用 $releaseName。"
Write-Host "上传完成后再推送 update.json。先推送的话，手机会去下载还不存在的文件。"
