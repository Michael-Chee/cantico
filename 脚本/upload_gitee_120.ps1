param(
    [Parameter(Mandatory=$true)][string]$SegDir,
    [Parameter(Mandatory=$true)][string]$ReleaseId,
    [Parameter(Mandatory=$true)][string]$OutJson,
    [Parameter(Mandatory=$true)][string]$LogFile,
    [string]$Owner = "michael-chee-battista",
    [string]$Repo  = "cantico-apk"
)
$ErrorActionPreference = "Continue"
$tk = (Get-Content "$env:TEMP\cantico_gitee_tk.txt" -Raw).Trim()
$api = "https://gitee.com/api/v5/repos/$Owner/$Repo/releases"

function Log($m) {
    $line = "[{0}] {1}" -f (Get-Date -Format "HH:mm:ss"), $m
    Add-Content -Path $LogFile -Value $line -Encoding UTF8
}

Log "=== upload start release=$ReleaseId ==="

# 已有附件（支持重跑跳过）
$existing = @{}
try {
    $rel = Invoke-RestMethod -Uri "$api/$ReleaseId`?access_token=$tk" -TimeoutSec 30
    foreach ($a in $rel.assets) {
        if ($a.browser_download_url) { $existing[$a.name] = $a.browser_download_url }
    }
    Log "existing assets: $($existing.Count)"
} catch {
    Log "query existing failed: $($_.Exception.Message)"
}

$files = Get-ChildItem $SegDir -Filter "cantico-1.20.part*" |
    Sort-Object { [int]($_.Name -replace '.*part', '') }
Log "local parts: $($files.Count)"

$urls = New-Object System.Collections.Generic.List[string]
$failed = New-Object System.Collections.Generic.List[string]

foreach ($f in $files) {
    $name = $f.Name
    if ($existing.ContainsKey($name)) {
        Log "SKIP $name (already uploaded)"
        $urls.Add($existing[$name])
        continue
    }

    $done = $false
    for ($attempt = 1; $attempt -le 3 -and -not $done; $attempt++) {
        try {
            Log "UPLOAD $name attempt $attempt size=$($f.Length)"
            $raw = & curl.exe -sS --connect-timeout 20 --max-time 900 -X POST `
                -F "access_token=$tk" `
                -F "file=@$($f.FullName)" `
                "$api/$ReleaseId/attach_files"
            $j = $raw | ConvertFrom-Json
            if ($j.browser_download_url) {
                $urls.Add($j.browser_download_url)
                $existing[$name] = $j.browser_download_url
                $done = $true
                Log "OK $name"
            } else {
                Log "BADRESP $name : $($raw.Substring(0, [Math]::Min(300, $raw.Length)))"
            }
        } catch {
            Log "ERR $name attempt $attempt : $($_.Exception.Message)"
        }
        if (-not $done) { Start-Sleep -Seconds 5 }
    }
    if (-not $done) { $failed.Add($name) }

    $checkpoint = [ordered]@{
        total = $files.Count
        urlsCount = $urls.Count
        failed = $failed
        urls = $urls
    }
    $checkpoint | ConvertTo-Json -Depth 5 | Set-Content $OutJson -Encoding UTF8
}

$result = [ordered]@{
    total = $files.Count
    urlsCount = $urls.Count
    failed = $failed
    urls = $urls
}
$result | ConvertTo-Json -Depth 5 | Set-Content $OutJson -Encoding UTF8
Log "=== DONE urls=$($urls.Count)/$($files.Count) failed=$($failed.Count) [$($failed -join ',')] ==="
