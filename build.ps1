# 构建 实况照片工坊 (Live Photo Studio) APK
# 纯命令行：aapt2 + javac + d8 + zipalign + apksigner（不依赖 Gradle）
$ErrorActionPreference = 'Stop'

$SDK      = "D:\DSH工作区\_build\sdk"
$JDK      = "D:\DSH工作区\_build\tools\jdk\jdk-17.0.21+9"
$BT       = Join-Path $SDK "build-tools\36.0.0"
$PLATFORM = Join-Path $SDK "platforms\android-36\android.jar"
$PROJ     = "D:\DSH工作区\LivePhotoStudio"
$MAIN     = Join-Path $PROJ "app\src\main"
$OUT      = Join-Path $PROJ "build"
$KEYSTORE = Join-Path $PROJ "keystore\livephoto.jks"

$env:JAVA_HOME = $JDK
$env:PATH = "$JDK\bin;$BT;$env:PATH"

$MIN_SDK = 21
$TARGET_SDK = 36
$VER_CODE = 25
$VER_NAME = "3.4"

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
    New-Item -ItemType Directory -Force -Path (Split-Path $KEYSTORE) | Out-Null
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    & "$JDK\bin\keytool.exe" -genkeypair `
        -keystore $KEYSTORE -alias livephoto `
        -keyalg RSA -keysize 2048 -validity 10000 `
        -storepass livephoto123 -keypass livephoto123 `
        -dname "CN=LivePhoto Studio, OU=DSH, O=DSH, L=Shanghai, ST=Shanghai, C=CN" 2>$null | Out-Null
    $keytoolExit = $LASTEXITCODE
    $ErrorActionPreference = $prevEap
    if ($keytoolExit -ne 0) { throw "生成签名证书失败" }
}
$APK = "$OUT\LivePhotoStudio-$VER_NAME.apk"
& "$BT\apksigner.bat" sign `
    --ks $KEYSTORE --ks-key-alias livephoto `
    --ks-pass pass:livephoto123 --key-pass pass:livephoto123 `
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true `
    --out $APK "$OUT\app-aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "签名失败" }

Write-Host "== 8. 校验 ==" -ForegroundColor Cyan
& "$BT\apksigner.bat" verify --verbose --print-certs $APK 2>&1 | Select-Object -First 10
Write-Host ""
& "$BT\aapt2.exe" dump badging $APK 2>&1 | Select-Object -First 8
Write-Host ""
Write-Host "APK: $APK" -ForegroundColor Green
Write-Host ("大小: {0:N2} MB" -f ((Get-Item $APK).Length / 1MB)) -ForegroundColor Green
