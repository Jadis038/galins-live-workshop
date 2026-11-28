# 模拟 App 内 UpdateChecker 的检查逻辑，用于桌面端更新测试
# 用法: .\update_test.ps1 -LocalCode 22 [-Download]

param(
    [int]$LocalCode = 22,
    [switch]$Download
)

$ErrorActionPreference = 'Continue'
$ProgressPreference = 'SilentlyContinue'
$Owner = 'Jadis038'
$Repo = 'galins-live-workshop'
$Branch = 'main'

function Get-ManifestUrls {
    $t = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $q = "?t=$t"
    @(
        "https://raw.githubusercontent.com/$Owner/$Repo/$Branch/version.json$q",
        "https://cdn.jsdelivr.net/gh/$Owner/$Repo@$Branch/version.json$q",
        "https://fastly.jsdelivr.net/gh/$Owner/$Repo@$Branch/version.json$q",
        "https://gh-proxy.com/https://raw.githubusercontent.com/$Owner/$Repo/$Branch/version.json$q",
        "https://ghfast.top/https://raw.githubusercontent.com/$Owner/$Repo/$Branch/version.json$q",
        "https://ghproxy.net/https://raw.githubusercontent.com/$Owner/$Repo/$Branch/version.json$q",
        "https://api.github.com/repos/$Owner/$Repo/releases/latest$q"
    )
}

Write-Host "== 本地版本 versionCode = $LocalCode"
$found = $null
foreach ($u in (Get-ManifestUrls)) {
    try {
        $r = Invoke-WebRequest -Uri $u -TimeoutSec 15 -UseBasicParsing -ErrorAction Stop
        $body = $r.Content
        if ($body -is [byte[]]) { $body = [System.Text.Encoding]::UTF8.GetString($body) }
        $j = $body | ConvertFrom-Json
        $code = 0; $ver = ''; $apk = ''
        if ($u -like '*api.github.com*') {
            $ver = ($j.tag_name -replace '^v', '')
            if ($j.body -match 'versionCode\s*[=:]\s*(\d+)') { $code = [int]$Matches[1] }
            $asset = $j.assets | Where-Object { $_.name -like '*.apk' } | Select-Object -First 1
            if ($asset) { $apk = $asset.browser_download_url }
        } else {
            $code = [int]$j.versionCode
            $ver = $j.versionName
            $apk = $j.apkUrl
        }
        if ($code -le 0 -or -not $apk) { Write-Host "   跳过（数据不全）$u"; continue }
        Write-Host ("   命中 {0}`n        -> code={1} ver={2}" -f $u, $code, $ver)
        $found = [pscustomobject]@{ Code = $code; Ver = $ver; Apk = $apk; Source = $u; Json = $j }
        if ($code -gt $LocalCode) { break }
    } catch {
        Write-Host ("   失败 {0} : {1}" -f $u, $_.Exception.Message.Substring(0, [Math]::Min(50, $_.Exception.Message.Length)))
    }
}

if (-not $found) { Write-Host "结果：检查失败（全部源不可用）"; exit 2 }

if ($found.Code -le $LocalCode) {
    Write-Host "结果：已是最新版本 v$($found.Ver)（code $($found.Code)）"
    exit 0
}

Write-Host "结果：发现新版本 v$($found.Ver)（code $($found.Code) > $LocalCode）"

if ($Download) {
    $urls = @()
    if ($found.Apk) { $urls += $found.Apk }
    if ($found.Json.apkMirror) { $urls += $found.Json.apkMirror }
    if ($found.Apk -like '*github.com/*') {
        $urls += "https://gh-proxy.com/$($found.Apk)"
        $urls += "https://ghfast.top/$($found.Apk)"
        $urls += "https://ghproxy.net/$($found.Apk)"
    }
    $out = Join-Path $env:TEMP "update_test_$($found.Code).apk"
    foreach ($u in $urls) {
        try {
            Invoke-WebRequest -Uri $u -OutFile $out -TimeoutSec 120 -UseBasicParsing -ErrorAction Stop
            $len = (Get-Item $out).Length
            if ($len -gt 102400) {
                Write-Host ("   下载成功 {0:N0} KB  来自 {1}" -f ($len / 1KB), $u)
                Write-Host ("   SHA256 {0}" -f (Get-FileHash $out -Algorithm SHA256).Hash)
                exit 0
            }
        } catch {
            Write-Host ("   下载失败 {0} : {1}" -f $u, $_.Exception.Message.Substring(0, [Math]::Min(50, $_.Exception.Message.Length)))
        }
    }
    Write-Host "结果：所有下载源均失败"
    exit 3
}

exit 0
