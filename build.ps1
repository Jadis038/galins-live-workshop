# 构建 实况照片工坊 (Live Photo Studio) APK
# 纯命令行：aapt2 + javac + d8 + zipalign + apksigner（不依赖 Gradle）
$ErrorActionPreference = 'Stop'

$SDK      = if ($env:ANDROID_HOME -and (Test-Path $env:ANDROID_HOME)) { $env:ANDROID_HOME } else { "C:\dev\android-sdk" }
$JDK      = if ($env:JAVA_HOME -and (Test-Path $env:JAVA_HOME)) { $env:JAVA_HOME } else { "C:\dev\jdk21\jdk-21.0.2" }
$BT       = Join-Path $SDK "build-tools\36.0.0"
$PLATFORM = Join-Path $SDK "platforms\android-36\android.jar"
$PROJ     = $PSScriptRoot
$FINAL_OUT = Join-Path $PROJ "build"
$KEYSTORE_SRC = Join-Path $PROJ "keystore\livephoto.jks"

$env:JAVA_HOME = $JDK
$env:PATH = "$JDK\bin;$BT;$env:PATH"

$MIN_SDK = 21
$TARGET_SDK = 36
$VER_CODE = 29
$VER_NAME = "3.8"

# 若项目路径含非 ASCII 字符（西里尔/中文），在纯 ASCII 临时目录构建以避开 aapt2/javac 路径兼容性问题
$hasNonAscii = $PROJ -match '[^\x00-\x7F]'
if ($hasNonAscii) {
    $WORK = Join-Path ([System.IO.Path]::GetTempPath()) "lp_build_stage"
    if (Test-Path $WORK) { Remove-Item -Recurse -Force $WORK }
    New-Item -ItemType Directory -Force -Path "$WORK\app\src\main","$WORK\keystore","$WORK\build" | Out-Null
    Copy-Item -Path "$PROJ\app\src\main\*" -Destination "$WORK\app\src\main" -Recurse -Force
    Copy-Item -Path $KEYSTORE_SRC -Destination "$WORK\keystore\livephoto.jks" -Force
    $MAIN = "$WORK\app\src\main"
    $OUT  = "$WORK\build"
    $KEYSTORE = "$WORK\keystore\livephoto.jks"
} else {
    $MAIN = Join-Path $PROJ "app\src\main"
    $OUT  = $FINAL_OUT
    $KEYSTORE = $KEYSTORE_SRC
}

Write-Host "== 0. 清理 ==" -ForegroundColor Cyan
if (Test-Path $OUT) { Remove-Item -Recurse -Force $OUT }
New-Item -ItemType Directory -Force -Path "$OUT\gen","$OUT\classes","$OUT\dex","$OUT\flats" | Out-Null

Write-Host "== 1. aapt2 compile ==" -ForegroundColor Cyan
$resFiles = @(Get-ChildItem -Path "$MAIN\res" -Recurse -File | ForEach-Object { $_.FullName })
Write-Host "   资源文件: $($resFiles.Count)"
$compileArgs = @('compile') + $resFiles + @('-o', "$OUT\flats")
& "$BT\aapt2.exe" $compileArgs
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile 失败" }

Write-Host "== 2. aapt2 link ==" -ForegroundColor Cyan
$flatFiles = @(Get-ChildItem -Path "$OUT\flats" -Recurse -File | ForEach-Object { $_.FullName })
$linkArgs = @('link',
    '-o', "$OUT\app-res.apk",
    '-I', $PLATFORM,
    '--manifest', "$MAIN\AndroidManifest.xml",
    '--java', "$OUT\gen",
    '--min-sdk-version', "$MIN_SDK",
    '--target-sdk-version', "$TARGET_SDK",
    '--version-code', "$VER_CODE",
    '--version-name', $VER_NAME,
    '--auto-add-overlay')
foreach ($f in $flatFiles) { $linkArgs += '-R'; $linkArgs += $f }
& "$BT\aapt2.exe" $linkArgs
if ($LASTEXITCODE -ne 0) { throw "aapt2 link 失败" }

Write-Host "== 3. javac ==" -ForegroundColor Cyan
$sources = @(Get-ChildItem -Path "$MAIN\java" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
$sources += @(Get-ChildItem -Path "$OUT\gen" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
Write-Host "   源文件: $($sources.Count)"
$javacArgs = @('-d', "$OUT\classes", '-classpath', $PLATFORM, '-source', '8', '-target', '8',
               '-encoding', 'UTF-8', '-nowarn', '-Xlint:none') + $sources
& "$JDK\bin\javac.exe" $javacArgs
if ($LASTEXITCODE -ne 0) { throw "javac 失败" }

Write-Host "== 4. jar + d8 ==" -ForegroundColor Cyan
Push-Location "$OUT\classes"
& "$JDK\bin\jar.exe" cf "$OUT\classes.jar" .
Pop-Location
if ($LASTEXITCODE -ne 0) { throw "jar 失败" }
& "$BT\d8.bat" --min-api $MIN_SDK --lib $PLATFORM --release --output "$OUT\dex" "$OUT\classes.jar"
if ($LASTEXITCODE -ne 0) { throw "d8 失败" }
if (-not (Test-Path "$OUT\dex\classes.dex")) { throw "没有生成 classes.dex" }

Write-Host "== 5. 打包 dex ==" -ForegroundColor Cyan
Copy-Item "$OUT\app-res.apk" "$OUT\app-dex.apk" -Force
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$OUT\app-dex.apk", [System.IO.Compression.ZipArchiveMode]::Update)
try {
    $entry = $zip.CreateEntry("classes.dex", [System.IO.Compression.CompressionLevel]::NoCompression)
    $es = $entry.Open()
    $fs = [System.IO.File]::OpenRead("$OUT\dex\classes.dex")
    try { $fs.CopyTo($es) } finally { $fs.Dispose(); $es.Dispose() }
} finally { $zip.Dispose() }

Write-Host "== 6. zipalign ==" -ForegroundColor Cyan
& "$BT\zipalign.exe" -p -f 4 "$OUT\app-dex.apk" "$OUT\app-aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign 失败" }

Write-Host "== 7. 签名 ==" -ForegroundColor Cyan
if (-not (Test-Path $KEYSTORE)) {
    throw "未找到签名密钥: $KEYSTORE"
}
$APK = "$OUT\LivePhotoStudio-$VER_NAME.apk"
& "$BT\apksigner.bat" sign `
    --ks $KEYSTORE --ks-key-alias livephoto `
    --ks-pass pass:livephoto123 --key-pass pass:livephoto123 `
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true `
    --out $APK "$OUT\app-aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "签名失败" }

if ($hasNonAscii) {
    if (-not (Test-Path $FINAL_OUT)) { New-Item -ItemType Directory -Force -Path $FINAL_OUT | Out-Null }
    $FINAL_APK = Join-Path $FINAL_OUT "LivePhotoStudio-$VER_NAME.apk"
    Copy-Item -LiteralPath $APK -Destination $FINAL_APK -Force
    $APK = $FINAL_APK
}

Write-Host "== 8. 校验 ==" -ForegroundColor Cyan
& "$BT\apksigner.bat" verify --verbose --print-certs $APK 2>&1 | Select-Object -First 12
Write-Host ""
& "$BT\aapt2.exe" dump badging $APK 2>&1 | Select-Object -First 8
Write-Host ""
Write-Host "APK: $APK" -ForegroundColor Green
Write-Host ("大小: {0:N2} MB ({1} bytes)" -f ((Get-Item $APK).Length / 1MB), (Get-Item $APK).Length) -ForegroundColor Green