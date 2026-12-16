# 断点续跑 b8/b9 OCR：崩溃自动重启，直到 772 张齐或连续两轮无进展。
$root = "C:\Users\Administrator\WorkBuddy\2026-12-12-09-10-25\ChoirSongbook"
Set-Location $root
$env:PYTHONUTF8 = 1
$env:OMP_NUM_THREADS = 1
$json = "tmp\page_ocr_b8b9.json"

function Count-Keys {
    if (Test-Path $json) {
        try { return (Get-Content $json -Raw -Encoding UTF8 | ConvertFrom-Json).PSObject.Properties.Count }
        catch { return 0 }
    }
    return 0
}

$stall = 0
for ($i = 1; $i -le 15; $i++) {
    $before = Count-Keys
    Write-Host "=== 轮次 $i 缓存 $before ==="
    python tmp\ocr_b8b9.py *>> tmp\ocr_b8b9.log 2>&1
    $after = Count-Keys
    Write-Host "=== 轮次 $i 结束 缓存 $after ==="
    if ($after -ge 772) { Write-Host "ALL DONE"; break }
    if ($after -eq $before) { $stall++ } else { $stall = 0 }
    if ($stall -ge 2) { Write-Host "STALLED at $after"; break }
    Start-Sleep -Seconds 3
}
