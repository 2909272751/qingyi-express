# QingYi Express - Android APK build script (ASCII only: PS 5.1 reads BOM-less scripts as ANSI)
# Usage: powershell -ExecutionPolicy Bypass -File .\build_release.ps1 [-Debug]
# Requires: JDK 17+, Android SDK (platforms;android-34, build-tools;34.0.0), Gradle 8.x
# Tip: set JAVA_HOME / ANDROID_HOME / GRADLE_HOME, or pass -GradleHome.
param([switch]$Debug, [string]$GradleHome = "")

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root

$buildTmp = Join-Path $root ".build-tmp"
if (-not (Test-Path $buildTmp)) { New-Item -ItemType Directory -Force -Path $buildTmp | Out-Null }

function Find-First([string[]]$candidates) {
    foreach ($c in $candidates) {
        if ($c -and (Test-Path -LiteralPath $c)) { return $c }
    }
    return $null
}

$jdk = Find-First @($env:JAVA_HOME, "C:\Program Files\Java\jdk-17", "C:\Program Files\Eclipse Adoptium\jdk-17*")
$sdk = Find-First @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA "Android\Sdk"))
$gradleHome = Find-First @($GradleHome, $env:GRADLE_HOME, (Join-Path $root "gradle-8.9"))
if (-not $gradleHome) {
    $cmd = Get-Command gradle -ErrorAction SilentlyContinue
    if ($cmd) { $gradleHome = Split-Path -Parent (Split-Path -Parent $cmd.Source) }
}
$gradleUserHome = Find-First @($env:GRADLE_USER_HOME)

if (-not $jdk) { throw "JDK not found. Set JAVA_HOME to a JDK 17+ installation." }
if (-not $sdk) { throw "Android SDK not found. Set ANDROID_HOME / ANDROID_SDK_ROOT." }
if (-not $gradleHome) { throw "Gradle not found. Set GRADLE_HOME or pass -GradleHome." }

$env:JAVA_HOME = $jdk
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
if ($gradleUserHome) { $env:GRADLE_USER_HOME = $gradleUserHome }
$env:PATH = "$jdk\bin;$env:PATH"
Remove-Item Env:JAVA_TOOL_OPTIONS -ErrorAction SilentlyContinue
# Use project-local temp dir: some Windows setups have a non-writable system TEMP for Java
$env:TEMP = $buildTmp
$env:TMP = $buildTmp

$sdkProp = $sdk -replace '\\', '\\' -replace ':', '\:'
Set-Content -Path (Join-Path $root "local.properties") -Value "sdk.dir=$sdkProp" -Encoding ASCII

$gradle = Join-Path $gradleHome "bin\gradle.bat"
if (-not (Test-Path -LiteralPath $gradle)) { throw "gradle.bat not found under $gradleHome" }
$task = "assembleRelease"
if ($Debug) { $task = "assembleDebug" }
$log = Join-Path $root "build-release.log"
$prevEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
& $gradle --no-daemon --no-watch-fs --console=plain $task 2>&1 | Tee-Object -FilePath $log | Select-Object -Last 30 | Out-Host
$gradleExit = $LASTEXITCODE
$ErrorActionPreference = $prevEap
if ($gradleExit -ne 0) { throw "APK build failed (exit $gradleExit), see $log" }

if ($Debug) {
    $apk = Join-Path $root "app\build\outputs\apk\debug\app-debug.apk"
} else {
    $apk = Join-Path $root "app\build\outputs\apk\release\app-release.apk"
}
if (-not (Test-Path -LiteralPath $apk)) { throw "build succeeded but APK missing: $apk" }
$version = (Select-String -Path (Join-Path $root "app\build.gradle") -Pattern 'versionName\s+"([^"]+)"').Matches[0].Groups[1].Value
$dist = Join-Path $root "dist"
New-Item -ItemType Directory -Force -Path $dist | Out-Null
$suffix = ""
if ($Debug) { $suffix = "-debug" }
$final = Join-Path $dist ("qingyi-express-v$version$suffix.apk")
Copy-Item -LiteralPath $apk -Destination $final -Force
$sizeMb = [math]::Round((Get-Item $final).Length / 1MB, 2)
Write-Host "APK: $final ($sizeMb MB)" -ForegroundColor Green
