param([switch]$Candidate, [switch]$Offline, [switch]$Checks, [switch]$Package,
      [string]$ToolRoot = (Join-Path (Split-Path $PSScriptRoot -Parent) 'android-tools'))
$ErrorActionPreference = 'Stop'
$env:JAVA_HOME = Join-Path $ToolRoot 'jdk-17'
$env:ANDROID_HOME = Join-Path $ToolRoot 'sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$gradle = Join-Path $ToolRoot 'gradle-8.10.2'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
Push-Location $PSScriptRoot
try {
    $options = @('--max-workers=3','--no-build-cache')
    if ($Offline) { $options += '--offline' }
    $variant = if ($Candidate) { 'release' } else { 'debug' }
    if ($Candidate) { $options += '-PlocalCandidate=true' }
    & "$gradle\bin\gradle.bat" @options clean ":app:assemble$variant"
    if ($LASTEXITCODE) { throw 'Gradle build failed' }
    $apk = "app/build/outputs/apk/$variant/app-$variant.apk"
    & "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify --print-certs $apk
    if ($LASTEXITCODE) { throw 'APK verification failed' }
    if ($Checks) {
        $src = 'app/src/main/java/com/mototube/app'
        $lib = "$gradle\lib"
        $jar = 'build/checks.jar'
        New-Item -ItemType Directory -Force build | Out-Null
        & java -cp "$lib\*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$lib\kotlin-stdlib-1.9.24.jar" -d $jar checks/MediaChecks.kt "$src/stream/MediaHealth.kt" checks/PerformanceChecks.kt "$src/stream/Performance.kt" checks/RecoveryChecks.kt "$src/stream/Recovery.kt" checks/SessionChecks.kt "$src/stream/SessionGate.kt" checks/LikeChecks.kt checks/WatchChecks.kt checks/StudioChecks.kt "$src/stream/StreamHealth.kt" "$src/stream/LikeQueue.kt" "$src/data/StudioRules.kt"
        if ($LASTEXITCODE) { throw 'Kotlin check compilation failed' }
        foreach ($suite in 'MediaChecksKt','PerformanceChecksKt','RecoveryChecksKt','SessionChecksKt','LikeChecksKt','WatchChecksKt','StudioChecksKt') {
            & java -cp "$jar;$lib\kotlin-stdlib-1.9.24.jar" $suite
            if ($LASTEXITCODE) { throw $suite }
        }
        & ./native.ps1 -Verify
        & python tests.py
        if ($LASTEXITCODE) { throw 'Rust host tests failed' }
    }
    if ($Package) {
        & python tools/package.py $variant
        if ($LASTEXITCODE) { throw 'Packaging failed' }
    }
} finally { Pop-Location }
