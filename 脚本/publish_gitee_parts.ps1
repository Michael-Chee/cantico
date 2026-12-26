# 上传 APK 分段到 Gitee Release 附件（支持断点续传 / 失败重试）。
# 令牌来源（优先级）：环境变量 GITEE_TOKEN，或 -TokenFile（默认 %TEMP%\cantico_gitee_tk.txt）。
# 令牌只通过 URL query 传递，不要写进仓库或本脚本。
#
# 示例：
#   $env:GITEE_TOKEN = "xxxx"
#   powershell -ExecutionPolicy Bypass -File .\publish_gitee_parts.ps1 `
#     -Version 1.22 -ReleaseId 12345678 `
#     -SegDir "..\安装包\分段-1.22" -Repo cantico-apk2
param(
  [string]$TokenFile = "",
  [string]$Owner = "michael-chee-battista",
  [string]$Repo = "cantico-apk2",
  [Parameter(Mandatory = $true)][string]$ReleaseId,
  [Parameter(Mandatory = $true)][string]$SegDir,
  [Parameter(Mandatory = $true)][string]$Version,
  [string]$OutJson = "",
  [string]$LogFile = ""
)

$ErrorActionPreference = "Continue"
if (-not $TokenFile) { $TokenFile = Join-Path $env:TEMP "cantico_gitee_tk.txt" }

function Get-Token {
  if ($env:GITEE_TOKEN) { return $env:GITEE_TOKEN.Trim() }
  if (Test-Path -LiteralPath $TokenFile) { return (Get-Content -LiteralPath $TokenFile -Raw).Trim() }
  return ""
}

function Write-Log([string]$m) {
  $line = "{0} {1}" -f (Get-Date -Format "yyyy-MM-dd HH:mm:ss"), $m
  if ($LogFile) {
    try { Add-Content -LiteralPath $LogFile -Value $line -Encoding utf8 } catch {}
  }
  Write-Output $line
}

function Upload-File([string]$Uri, [string]$Path) {
  # Windows PowerShell 5.1 的 Invoke-RestMethod 没有 -Form 参数，这里统一用 .NET HttpClient 发 multipart。
  Add-Type -AssemblyName System.Net.Http
  $client = New-Object System.Net.Http.HttpClient
  $client.Timeout = [TimeSpan]::FromMinutes(30)
  $content = New-Object System.Net.Http.MultipartFormDataContent
  $stream = [System.IO.File]::OpenRead($Path)
  $fileContent = New-Object System.Net.Http.StreamContent($stream)
  $fileContent.Headers.ContentType = [System.Net.Http.Headers.MediaTypeHeaderValue]::Parse("application/octet-stream")
  [void]$content.Add($fileContent, "file", [System.IO.Path]::GetFileName($Path))
  try {
    $resp = $client.PostAsync($Uri, $content).GetAwaiter().GetResult()
    $body = $resp.Content.ReadAsStringAsync().GetAwaiter().GetResult()
    if (-not $resp.IsSuccessStatusCode) {
      throw ("HTTP " + [int]$resp.StatusCode + ": " + $body)
    }
    return $body | ConvertFrom-Json
  } finally {
    $stream.Dispose()
    $content.Dispose()
    $client.Dispose()
  }
}

$token = Get-Token
if (-not $token) { Write-Log "NO_TOKEN：请设置 `$env:GITEE_TOKEN 或写入 $TokenFile"; exit 2 }
if (-not (Test-Path -LiteralPath $SegDir)) { Write-Log "NO_SEGDIR $SegDir"; exit 2 }

if (-not $OutJson) { $OutJson = Join-Path $SegDir "urls.json" }
if (-not $LogFile) { $LogFile = Join-Path $SegDir "upload.log" }

$namePattern = '^cantico-' + [regex]::Escape($Version) + '\.part(\d+)$'
$files = Get-ChildItem -LiteralPath $SegDir -File |
  Where-Object { $_.Name -match $namePattern } |
  Sort-Object { [int]([regex]::Match($_.Name, '(\d+)$').Groups[1].Value) }

if (-not $files -or $files.Count -eq 0) {
  Write-Log "NO_PARTS：在 $SegDir 没找到 cantico-$Version.partN"
  exit 2
}
Write-Log ("FOUND {0} parts in {1}" -f $files.Count, $SegDir)

$ckpt = $OutJson + ".ckpt.json"
$done = @{}
if (Test-Path -LiteralPath $ckpt) {
  try {
    $o = Get-Content -LiteralPath $ckpt -Raw | ConvertFrom-Json
    foreach ($p in $o.PSObject.Properties) { $done[$p.Name] = [string]$p.Value }
    Write-Log ("RESUME checkpoint with {0} urls" -f $done.Count)
  } catch { Write-Log "BAD_CKPT start fresh" }
}

# 关键：Gitee 附件上传鉴权要求 access_token 放在 query string，放表单会 401。
$uri = "https://gitee.com/api/v5/repos/$Owner/$Repo/releases/$ReleaseId/attach_files?access_token=$token"

foreach ($f in $files) {
  $name = $f.Name
  if ($done.ContainsKey($name) -and $done[$name]) { Write-Log "SKIP $name"; continue }

  $ok = $false; $attempt = 0; $maxAttempt = 6
  while (-not $ok -and $attempt -lt $maxAttempt) {
    $attempt++
    try {
      Write-Log ("UPLOAD {0} ({1} bytes) attempt {2}" -f $name, $f.Length, $attempt)
      $resp = Upload-File -Uri $uri -Path $f.FullName
      $url = $resp.browser_download_url
      if (-not $url) { $url = $resp.url }
      if (-not $url -and $resp.attach) { $url = $resp.attach.browser_download_url }
      if ($url) {
        $done[$name] = [string]$url
        ($done | ConvertTo-Json) | Out-File -LiteralPath $ckpt -Encoding utf8
        Write-Log ("OK {0} -> {1}" -f $name, $url)
        $ok = $true
      } else {
        throw ("no download url: " + ($resp | ConvertTo-Json -Compress -Depth 5))
      }
    } catch {
      $msg = $_.Exception.Message
      Write-Log ("FAIL {0} attempt {1}: {2}" -f $name, $attempt, $msg)
      if ($_.ErrorDetails -and $_.ErrorDetails.Message) { Write-Log $_.ErrorDetails.Message }
      if ($attempt -lt $maxAttempt) {
        $wait = [math]::Min(40, 3 * $attempt)
        Write-Log ("WAIT {0}s before retry" -f $wait)
        Start-Sleep -Seconds $wait
      }
    }
  }
  if (-not $ok) {
    Write-Log ("GIVEUP {0}" -f $name)
    "FAILED at $name" | Out-File -LiteralPath ($OutJson + ".FAILED") -Encoding ascii
    exit 1
  }
}

# 按 part 序号有序输出，避免 JSON 哈希表乱序。
$ordered = [ordered]@{}
foreach ($f in $files) { $ordered[$f.Name] = $done[$f.Name] }
($ordered | ConvertTo-Json) | Out-File -LiteralPath $OutJson -Encoding utf8
"ALL_DONE $(Get-Date -Format o)" | Out-File -LiteralPath ($OutJson + ".DONE") -Encoding ascii
Write-Log ("ALL_DONE {0} parts -> {1}" -f $files.Count, $OutJson)
Write-Log "下一步：核对 urls.json 链接可匿名下载，再把 URL 按序填入 update.json 的 apkParts，最后推送 master。"
