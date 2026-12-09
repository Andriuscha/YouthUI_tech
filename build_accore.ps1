# Rebuilds app\src\main\assets\accore.jar (a raw dex file) from tools\accore\src.
# Gradle does NOT do this: accore.jar is a prebuilt asset, so after editing tools\accore
# run this script (double-click build_accore.bat), then rebuild the app in Android Studio.
#
# Needs: a JDK (javac) and the Android SDK (a platform + build-tools). The SDK path is read
# from local.properties (sdk.dir). The previous accore.jar is saved to build\accore-backup.
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot

function Fail($msg) {
    Write-Host ("ERROR: " + $msg) -ForegroundColor Red
    exit 1
}

# ---- Android SDK
$sdk = $env:ANDROID_HOME
if (-not $sdk) { $sdk = $env:ANDROID_SDK_ROOT }
$lp = Join-Path $root 'local.properties'
if (Test-Path $lp) {
    $line = Get-Content $lp | Where-Object { $_ -match '^\s*sdk\.dir\s*=' } | Select-Object -First 1
    if ($line) {
        $val = $line -replace '^\s*sdk\.dir\s*=\s*', ''
        $sdk = $val.Replace('\:', ':').Replace('\\', '\')
    }
}
if (-not $sdk -or -not (Test-Path $sdk)) { Fail "Android SDK not found. Check sdk.dir in local.properties." }
Write-Host ("SDK:       " + $sdk)

# ---- android.jar (newest installed platform)
$androidJar = $null
$platformsDir = Join-Path $sdk 'platforms'
if (Test-Path $platformsDir) {
    $platforms = Get-ChildItem $platformsDir -Directory |
        Where-Object { $_.Name -match '^android-(\d+)$' } |
        Sort-Object { [int]($_.Name -replace 'android-', '') } -Descending
    foreach ($p in $platforms) {
        $c = Join-Path $p.FullName 'android.jar'
        if (Test-Path $c) { $androidJar = $c; break }
    }
}
if (-not $androidJar) { Fail "No android.jar found in the SDK. Install an Android platform in SDK Manager." }
Write-Host ("android.jar: " + $androidJar)

# ---- d8 (newest build-tools)
$d8 = $null
$btDir = Join-Path $sdk 'build-tools'
if (Test-Path $btDir) {
    $tools = Get-ChildItem $btDir -Directory |
        Sort-Object { try { [version]$_.Name } catch { [version]'0.0' } } -Descending
    foreach ($t in $tools) {
        $c = Join-Path $t.FullName 'd8.bat'
        if (Test-Path $c) { $d8 = $c; break }
    }
}
if (-not $d8) { Fail "d8.bat not found. Install Android SDK Build-Tools in SDK Manager." }
Write-Host ("d8:        " + $d8)

# ---- javac
$javac = $null
if ($env:JAVA_HOME) {
    $c = Join-Path $env:JAVA_HOME 'bin\javac.exe'
    if (Test-Path $c) { $javac = $c }
}
if (-not $javac) {
    $cmd = Get-Command javac -ErrorAction SilentlyContinue
    if ($cmd) { $javac = $cmd.Source }
}
if (-not $javac) {
    $candidates = @(
        (Join-Path $env:ProgramFiles 'Android\Android Studio\jbr'),
        (Join-Path $env:LOCALAPPDATA 'Programs\Android Studio\jbr')
    )
    foreach ($d in $candidates) {
        $c = Join-Path $d 'bin\javac.exe'
        if (Test-Path $c) { $javac = $c; break }
    }
}
if (-not $javac) { Fail "javac not found. Install a JDK or set JAVA_HOME (Android Studio's 'jbr' folder works)." }
Write-Host ("javac:     " + $javac)

# ---- working folders
$work = Join-Path $root 'build\accore-tmp'
if (Test-Path $work) { Remove-Item $work -Recurse -Force }
$stubOut = Join-Path $work 'stub'
$coreOut = Join-Path $work 'core'
$dexOut  = Join-Path $work 'dex'
New-Item -ItemType Directory -Force $stubOut, $coreOut, $dexOut | Out-Null

$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
function Write-ArgFile($srcDir, $argFile) {
    $files = Get-ChildItem $srcDir -Recurse -Filter *.java |
        ForEach-Object { '"' + $_.FullName.Replace('\', '/') + '"' }
    [System.IO.File]::WriteAllLines($argFile, $files, $utf8NoBom)
}

$stubSrc = Join-Path $root 'tools\bydstub\src'
$coreSrc = Join-Path $root 'tools\accore\src'
if (-not (Test-Path $coreSrc)) { Fail "tools\accore\src not found." }
$stubArgs = Join-Path $work 'stub.args'
$coreArgs = Join-Path $work 'core.args'
Write-ArgFile $stubSrc $stubArgs
Write-ArgFile $coreSrc $coreArgs

# ---- 1) BYD firmware stubs (compile-time only, NOT packed into the dex)
Write-Host "Compiling BYD stubs..."
# --release 8 gives javac the real Java 8 library (lambdas need it; android.jar alone lacks it),
# android.jar is used only for the android.* classes.
& $javac --release 8 -Xlint:-options -nowarn -encoding UTF-8 -classpath $androidJar -d $stubOut ("@" + $stubArgs)
if ($LASTEXITCODE -ne 0) { Fail "javac failed on tools\bydstub." }

# ---- 2) the daemon itself
Write-Host "Compiling accore..."
$cp = $androidJar + [System.IO.Path]::PathSeparator + $stubOut
& $javac --release 8 -Xlint:-options -nowarn -encoding UTF-8 -classpath $cp -d $coreOut ("@" + $coreArgs)
if ($LASTEXITCODE -ne 0) { Fail "javac failed on tools\accore." }

# ---- 3) class files -> dex (only our classes, not the stubs)
Write-Host "Converting to dex..."
$classes = Get-ChildItem $coreOut -Recurse -Filter *.class | ForEach-Object { $_.FullName }
if (-not $classes) { Fail "No class files were produced." }
# d8.bat is limited by cmd.exe to 8191 characters per command line, and there are many class
# files, so run d8 through java directly (limit ~32000); fall back to d8.bat if that is not possible.
$d8jar = Join-Path (Split-Path $d8 -Parent) 'lib\d8.jar'
$java = Join-Path (Split-Path $javac -Parent) 'java.exe'
if ((Test-Path $d8jar) -and (Test-Path $java)) {
    & $java -Xmx1024M -Xss1m -cp $d8jar com.android.tools.r8.D8 --release --min-api 24 --lib $androidJar --classpath $stubOut --output $dexOut $classes
} else {
    & $d8 --release --min-api 24 --lib $androidJar --classpath $stubOut --output $dexOut $classes
}
if ($LASTEXITCODE -ne 0) { Fail "d8 failed." }

$dex = Join-Path $dexOut 'classes.dex'
if (-not (Test-Path $dex)) { Fail "d8 produced no classes.dex." }
if (Test-Path (Join-Path $dexOut 'classes2.dex')) { Fail "d8 produced several dex files; accore must fit into one." }

# ---- 4) install into assets (keep a backup of the old one outside assets)
$target = Join-Path $root 'app\src\main\assets\accore.jar'
$bak = Join-Path $root 'build\accore-backup'
New-Item -ItemType Directory -Force $bak | Out-Null
if (Test-Path $target) {
    Copy-Item $target (Join-Path $bak ('accore-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.jar'))
}
Copy-Item $dex $target -Force
$hash = (Get-FileHash $target -Algorithm MD5).Hash
$size = (Get-Item $target).Length
Remove-Item $work -Recurse -Force

Write-Host ""
Write-Host "DONE: app\src\main\assets\accore.jar rebuilt." -ForegroundColor Green
Write-Host ("  size: " + $size + " bytes, md5: " + $hash)
Write-Host "Now rebuild and reinstall the app in Android Studio."
