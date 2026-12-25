param(
    [string]$SdkDir = 'D:\Android SDK\Sdk',
    [string]$JavaHome = 'D:\Program Files\Android\Android Studio\jbr',
    [string]$GradlePath,
    [switch]$Online,
    [string[]]$Tasks = @('assembleDebug', 'testDebugUnitTest', 'lintDebug')
)
$ErrorActionPreference = 'Stop'
if (-not $GradlePath) {
    $cached = Get-ChildItem (Join-Path $env:USERPROFILE '.gradle\wrapper\dists\gradle-8.11.1-bin') -Filter gradle.bat -Recurse -ErrorAction SilentlyContinue | Sort-Object FullName | Select-Object -First 1
    if (-not $cached) { throw '未找到 Gradle 8.11.1，请通过 -GradlePath 指定已有 Gradle。' }
    $GradlePath = $cached.FullName
}
if (-not (Test-Path (Join-Path $JavaHome 'bin\java.exe'))) { throw '请通过 -JavaHome 指定 Java 17 或更高版本。' }
if (-not (Test-Path (Join-Path $SdkDir 'platforms\android-34\android.jar'))) { throw '缺少 Android API 34 SDK。' }
$previousJava = $env:JAVA_HOME
$previousSdk = $env:ANDROID_HOME
$previousSdkRoot = $env:ANDROID_SDK_ROOT
try {
    $env:JAVA_HOME = $JavaHome
    $env:ANDROID_HOME = $SdkDir
    $env:ANDROID_SDK_ROOT = $SdkDir
    $arguments = @('-p', $PSScriptRoot, '--no-daemon', '--console=plain')
    if (-not $Online) { $arguments += '--offline' }
    $arguments += $Tasks
    & $GradlePath @arguments
    $buildExit = $LASTEXITCODE
} finally {
    $env:JAVA_HOME = $previousJava
    $env:ANDROID_HOME = $previousSdk
    $env:ANDROID_SDK_ROOT = $previousSdkRoot
}
exit $buildExit
