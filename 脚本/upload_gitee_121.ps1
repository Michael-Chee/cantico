param(
  [string]$TokenFile = "",
  [string]$Owner = "michael-chee-battista",
  [string]$Repo = "cantico-apk2",
  [string]$ReleaseId = "1459864",
  [string]$SegDir = "",
  [string]$Version = "1.21",
  [string]$OutJson = "",
  [string]$LogFile = ""
)

$ErrorActionPreference = "Continue"
if (-not $TokenFile) { $TokenFile = Join-Path $env:TEMP "cantico_gitee_tk.txt" }

function Write-Log([string]$m) {
  $line = "{0} {1}" -f (Get-Date -Format "yyyy-MM-dd HH:mm:ss"), $m
  try { Add-Content -LiteralPath $LogFile -Value $line -Encoding utf8 } catch {}
  Write-Output $line
}

$token = (Get-Content -LiteralPath $TokenFile -Raw).Trim()
if (-not $token) { Write-Log "NO_TOKEN"; exit 2 }
if (-not (Test-Path -LiteralPath $SegDir)) { Write-Log "NO_SEGDIR $SegDir"; exit 2 }

if (-not $OutJson) { $OutJson = Join-Path $SegDir "urls.json" }
if (-not $LogFile) { $LogFile = Join-Path $SegDir "upload.log" }

$namePattern = '^cantico-' + [regex]::Escape($Version) + '\.part(\d+)$'
$files = Get-ChildItem -LiteralPath $SegDir -File |
  Where-Object { $_.Name -match $namePattern } |
  Sort-Object { [int]([regex]::Match($_.Name, '(\d+)$').Groups[1].Value) }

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

$uri = "https://gitee.com/api/v5/repos/$Owner/$Repo/releases/$ReleaseId/attach_files?access_token=$token"

foreach ($f in $files) {
  $name = $f.Name
  if ($done.ContainsKey($name) -and $done[$name]) { Write-Log "SKIP $name"; continue }

  $ok = $false; $attempt = 0; $maxAttempt = 6
  while (-not $ok -and $attempt -lt $maxAttempt) {
    $attempt++
    try {
      Write-Log ("UPLOAD {0} ({1} bytes) attempt {2}" -f $name, $f.Length, $attempt)
      $form = @{ file = $f }
      $resp = Invoke-RestMethod -Uri $uri -Method Post -Form $form -TimeoutSec 900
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

$ordered = [ordered]@{}
foreach ($f in $files) { $ordered[$f.Name] = $done[$f.Name] }
($ordered | ConvertTo-Json) | Out-File -LiteralPath $OutJson -Encoding utf8
"ALL_DONE $(Get-Date -Format o)" | Out-File -LiteralPath ($OutJson + ".DONE") -Encoding ascii
Write-Log ("ALL_DONE {0} parts" -f $files.Count)
