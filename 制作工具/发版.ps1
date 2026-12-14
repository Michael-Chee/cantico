# 一键发版：建 GitHub 发行版 → 上传安装包 → 改写 update.json
#
# 用法：
#   $env:GH_TOKEN = "ghp_xxx"
#   .\发版.ps1 -VersionName "1.14" -VersionCode 16 -Apk "C:\...\app-debug.apk"
#
# 只建发行版、先不改线上清单（让人先试装）：
#   .\发版.ps1 -VersionName "1.14" -VersionCode 16 -Apk "..." -NoManifest
param(
    [Parameter(Mandatory = $true)][string]$VersionName,
    [Parameter(Mandatory = $true)][int]$VersionCode,
    [Parameter(Mandatory = $true)][string]$Apk,
    [string]$Notes = "",
    [string]$Repo = "Michael-Chee/cantico",
    [string]$Branch = "main",
    [switch]$NoManifest
)

$ErrorActionPreference = "Stop"
$tok = $env:GH_TOKEN
if (-not $tok) { throw "请先设置环境变量 GH_TOKEN（GitHub classic token，勾 public_repo 即可）" }
if (-not (Test-Path -LiteralPath $Apk)) { throw "找不到安装包：$Apk" }

$tag = "v$VersionName"
$assetName = "cantico-$VersionName.apk"
$headers = @{ Authorization = "Bearer $tok"; "User-Agent" = "cantico-release"; Accept = "application/vnd.github+json" }
$sizeMB = [math]::Round((Get-Item -LiteralPath $Apk).Length / 1MB, 1)
Write-Host "==> 目标：$Repo   版本 $VersionName (vc$VersionCode)   包 $sizeMB MB"

# 1) 建发行版
$body = @{
    tag_name         = $tag
    target_commitish = $Branch
    name             = $VersionName
    body             = $(if ($Notes) { $Notes } else { "同声 · Cantico $VersionName（versionCode $VersionCode）" })
    draft            = $false
    prerelease       = $false
} | ConvertTo-Json
$rel = Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases" -Headers $headers -Method Post -Body $body -ContentType "application/json" -TimeoutSec 60
Write-Host "==> 发行版已建：$($rel.id)  $tag"

# 2) 流式上传（单文件，最大 2GB）
$client = [System.Net.Http.HttpClient]::new()
$client.Timeout = [TimeSpan]::FromMinutes(30)
$client.DefaultRequestHeaders.Add("Authorization", "Bearer $tok")
$client.DefaultRequestHeaders.Add("User-Agent", "cantico-release")
$fs = [System.IO.File]::OpenRead($Apk)
try {
    $content = [System.Net.Http.StreamContent]::new($fs)
    $content.Headers.ContentType = [System.Net.Http.Headers.MediaTypeHeaderValue]::new("application/vnd.android.package-archive")
    $url = "https://uploads.github.com/repos/$Repo/releases/$($rel.id)/assets?name=$assetName"
    $sw = [Diagnostics.Stopwatch]::StartNew()
    $resp = $client.PostAsync($url, $content).Result
    $txt = $resp.Content.ReadAsStringAsync().Result
} finally {
    $fs.Dispose()
}
if (-not $resp.IsSuccessStatusCode) { throw "上传失败：$($resp.StatusCode) $txt" }
$asset = $txt | ConvertFrom-Json
Write-Host "==> 上传完成：$($asset.name)  $([math]::Round($asset.size/1MB,1)) MB  用时 $([int]$sw.Elapsed.TotalSeconds)s"

$apkUrl = "https://github.com/$Repo/releases/download/$tag/$assetName"

if ($NoManifest) {
    Write-Host "==> 已跳过 update.json。安装包直链：$apkUrl"
    return
}

# 3) 改写 update.json
$manifestUrl = "https://api.github.com/repos/$Repo/contents/update.json"
$cur = Invoke-RestMethod -Uri $manifestUrl -Headers $headers -TimeoutSec 40
$json = @{
    versionCode = $VersionCode
    versionName = $VersionName
    notes       = $(if ($Notes) { $Notes } else { "更新到 $VersionName" })
    apkUrl      = $apkUrl
    apkParts    = @()
    force       = $false
} | ConvertTo-Json -Compress
$put = @{
    message = "update.json -> $VersionName"
    content = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($json))
    sha     = $cur.sha
    branch  = $Branch
} | ConvertTo-Json -Compress
$r = Invoke-RestMethod -Uri $manifestUrl -Headers $headers -Method Put -Body $put -ContentType "application/json" -TimeoutSec 60
Write-Host "==> update.json 已更新（commit $($r.commit.sha.Substring(0,8))）"

# 4) 等缓存刷新后自检
Write-Host "==> 等 120 秒让 raw.githubusercontent.com 缓存刷新……"
Start-Sleep -Seconds 120
$live = Invoke-WebRequest -Uri "https://raw.githubusercontent.com/$Repo/$Branch/update.json?t=$(Get-Random)" -TimeoutSec 40
Write-Host "==> 线上清单：$($live.Content)"
Write-Host "完成。打开 App 应该提示发现新版本 $VersionName。"