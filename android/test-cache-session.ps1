# Offline Android cache, main document and switching regressions. No device or gateway needed.
$ErrorActionPreference = 'Stop'
$sdkDir = if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } elseif ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
$androidJar = Join-Path $sdkDir 'platforms/android-36/android.jar'
$exe = if ($env:OS -eq 'Windows_NT') { '.exe' } else { '' }
$javaBin = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin/java$exe" } else { 'java' }
$javacBin = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin/javac$exe" } else { 'javac' }
$classesDir = Join-Path $PSScriptRoot ('test-build/cache-session/' + [guid]::NewGuid().ToString('N'))
$javaSrc = Join-Path $PSScriptRoot 'app/src/main/java/top/d1studio/dshremote'
$testSrc = Join-Path $PSScriptRoot 'tests'
$classPath = $classesDir + [IO.Path]::PathSeparator + $androidJar

& $javacBin -encoding UTF-8 -cp $androidJar -d $classesDir `
    "$testSrc/stubs/android/util/Log.java" "$testSrc/stubs/android/text/TextUtils.java" "$testSrc/stubs/android/net/Uri.java" `
    "$javaSrc/CertPin.java" "$javaSrc/TunnelPath.java" "$javaSrc/ProfileStore.java" "$javaSrc/VisitorConfig.java" "$javaSrc/VisitorFleet.java" `
    "$javaSrc/StaticDiskCache.java" "$javaSrc/AppShellCache.java" "$javaSrc/SessionPage.java" "$testSrc/StaticDiskCacheTest.java" "$testSrc/AppShellCacheTest.java" "$testSrc/SessionPageTest.java"
if ($LASTEXITCODE -ne 0) { throw 'Cache/session test compilation failed' }
& $javaBin -cp $classPath top.d1studio.dshremote.StaticDiskCacheTest $classesDir
if ($LASTEXITCODE -ne 0) { throw 'Disk cache regression failed' }
& $javaBin -cp $classPath top.d1studio.dshremote.AppShellCacheTest $classesDir
if ($LASTEXITCODE -ne 0) { throw 'App shell cache regression failed' }
& $javaBin -cp $classPath top.d1studio.dshremote.SessionPageTest
if ($LASTEXITCODE -ne 0) { throw 'Session/switching regression failed' }
& node "$testSrc/session-page.mjs" $javaBin $classPath
if ($LASTEXITCODE -ne 0) { throw 'DOM probe regression failed' }
