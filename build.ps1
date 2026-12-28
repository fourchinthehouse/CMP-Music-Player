param([switch]$Offline, [switch]$SkipLint, [switch]$Optimized, [switch]$Release, [switch]$Probe)
$ErrorActionPreference = 'Stop'
$previousJavaHome = $env:JAVA_HOME
$previousGradleHome = $env:GRADLE_USER_HOME
$previousAndroidUser = $env:ANDROID_USER_HOME
Push-Location $PSScriptRoot
try {
    $bundledJdk = Join-Path $PSScriptRoot '.tools/jdk'
    if (Test-Path -LiteralPath $bundledJdk) {
        $jdkDirectory = Get-ChildItem -LiteralPath $bundledJdk -Directory | Select-Object -First 1
        if ($jdkDirectory) { $env:JAVA_HOME = $jdkDirectory.FullName }
    }
    $env:GRADLE_USER_HOME = Join-Path $PSScriptRoot '.tools/gradle-home'
    $env:ANDROID_USER_HOME = Join-Path $PSScriptRoot '.tools/android-user'
    New-Item -ItemType Directory -Force -Path $env:ANDROID_USER_HOME | Out-Null
    $gradleExecutable = Join-Path $PSScriptRoot '.tools/gradle-8.9/bin/gradle.bat'
    if (!(Test-Path -LiteralPath $gradleExecutable)) { $gradleExecutable = Join-Path $PSScriptRoot 'gradlew.bat' }
    $buildArguments = @(':app:checkAudioDsp', '--console=plain')
    if ($Release) {
        if (!(Test-Path -LiteralPath 'private-signing/signing.properties')) { throw 'Release signing configuration is missing.' }
        $buildArguments += ':app:assembleRelease'
        if ($Probe) { $buildArguments += ':app:assembleReleaseProbe' }
    } elseif ($Optimized) { $buildArguments += ':app:assemblePreview' } else { $buildArguments += ':app:assembleDebug' }
    if (!$SkipLint) {
        if ($Release) { $buildArguments += ':app:lintRelease' } elseif ($Optimized) { $buildArguments += ':app:lintPreview' } else { $buildArguments += ':app:lintDebug' }
    } elseif ($Release -or $Optimized) {
        $cmpVariant=if($Release) { 'Release' } else { 'Preview' }
        $buildArguments += @('-x', ":app:lintVitalAnalyze$cmpVariant", '-x', ":app:lintVitalReport$cmpVariant", '-x', ":app:lintVital$cmpVariant")
        if($Probe) { $buildArguments += @('-x', ':app:lintVitalAnalyzeReleaseProbe', '-x', ':app:lintVitalReportReleaseProbe', '-x', ':app:lintVitalReleaseProbe') }
    }
    if ($Offline) { $buildArguments += '--offline' }
    & $gradleExecutable @buildArguments
    if ($LASTEXITCODE -ne 0) { throw "Build failed: $LASTEXITCODE" }
} finally {
    $env:JAVA_HOME = $previousJavaHome
    $env:GRADLE_USER_HOME = $previousGradleHome
    $env:ANDROID_USER_HOME = $previousAndroidUser
    Pop-Location
}
