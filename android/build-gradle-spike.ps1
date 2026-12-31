#requires -Version 5.1
<#
Gradle/AGP wrapper used by android/build.ps1 and available for standalone spikes.

- Uses Gradle 8.11.1 from DSH_GRADLE_8_11_1_BIN, the existing local wrapper cache,
  or PATH (the CI fallback provided by gradle/actions/setup-gradle@v4).
- Uses an isolated Gradle user home in %TEMP% by default (never touches ~/.gradle config).
- Standalone use defaults to unsigned outputs under android/build/gradle-spike/ (never android/dist).
- Signing defaults to unsigned so no real user keystore is read or written.
  Use -Variant debug -SigningMode isolated for the fixed top.d1studio.dshremote.debug
  package and persistent scratch-only test certificate. -SigningMode legacy opts into
  the build.ps1 keystore semantics and must not be used against real keys in experiments.
- Use -UnitTests with -Variant debug/all to run :app:testDebugUnitTest through the same
  isolated Java/SDK/Gradle environment and absolute project-cache path.
- android/build.ps1 delegates one variant with -SigningMode legacy, then copies the
  selected signed APK to its longstanding android/dist (or DSHR_ANDROID_DIST_DIR) name.
#>
[CmdletBinding()]
param(
	[ValidateSet("release", "debug", "debugSamePackage", "all")]
	[string]$Variant = "all",
	[ValidateSet("unsigned", "legacy", "isolated")]
	[string]$SigningMode = "unsigned",
	[string]$GradleUserHome = "",
	[string]$JavaHome = "",
	[switch]$UnitTests
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$androidRoot = $PSScriptRoot
$repoRoot = [IO.Path]::GetFullPath((Join-Path $androidRoot ".."))
# Use a script-owned name: PowerShell variables are case-insensitive, and the
# automatic $IsWindows is absent in Windows PowerShell 5.1 under StrictMode.
$dshRunningOnWindowsNt = ($env:OS -like "*NT*")
$javaExecutableName = if ($dshRunningOnWindowsNt) { "java.exe" } else { "java" }
$effectiveSigningMode = $SigningMode
$isolatedKeystore = ""
if ($SigningMode -eq "isolated") {
	if ($Variant -ne "debug") {
		throw "Isolated test signing is restricted to -Variant debug; release/same-package outputs cannot use a test key."
	}
	$effectiveSigningMode = "legacy"
	$isolatedKeystore = Join-Path $repoRoot "scratch/android-test-signing/dsh-remote-test.jks"
}
$userHome = [Environment]::GetFolderPath([Environment+SpecialFolder]::UserProfile)
if (-not $userHome) {
	$userHome = if ($env:USERPROFILE) { $env:USERPROFILE } else { $env:HOME }
}
if (-not $userHome) { throw "Could not determine the user home for the read-only Gradle cache." }
$userHome = [IO.Path]::GetFullPath($userHome)
$tempBase = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())

if (-not $GradleUserHome) {
	$GradleUserHome = Join-Path $tempBase "dsh-remote-gradle-spike/gradle-home"
}
$resolvedGradleHome = [IO.Path]::GetFullPath($GradleUserHome)
$userGradleHome = [IO.Path]::GetFullPath((Join-Path $userHome ".gradle")).TrimEnd('\', '/')
if ($resolvedGradleHome.TrimEnd('\', '/') -ieq $userGradleHome) {
	throw "Refusing to use the user's global Gradle home ($userGradleHome); pass an isolated -GradleUserHome."
}
New-Item -ItemType Directory -Force -Path $resolvedGradleHome | Out-Null
$env:GRADLE_USER_HOME = $resolvedGradleHome

# Reuse the existing local dependency cache read-only when present.
if (-not $env:GRADLE_RO_DEP_CACHE) {
	$roCache = Join-Path $userHome ".gradle/caches"
	if (Test-Path -LiteralPath $roCache) { $env:GRADLE_RO_DEP_CACHE = $roCache }
}

if (-not (Get-Command node -ErrorAction SilentlyContinue)) {
	throw "node >= 24 is required for scripts/version.mjs and android/sync-sw-asset.mjs"
}

# The build requires JDK 17/21; on Windows prefer Android Studio JBR 21 even if an
# ambient JAVA_HOME points at a newer JDK that Kotlin/AGP do not support yet.
if (-not $JavaHome) {
	if ($dshRunningOnWindowsNt) {
		$jbr = Join-Path ${env:ProgramFiles} "Android/Android Studio/jbr"
		if (Test-Path -LiteralPath (Join-Path $jbr "bin/$javaExecutableName")) {
			$JavaHome = $jbr
		}
	}
	if (-not $JavaHome -and $env:JAVA_HOME) {
		$JavaHome = $env:JAVA_HOME
	}
}
if (-not $JavaHome -or -not (Test-Path -LiteralPath (Join-Path $JavaHome "bin/$javaExecutableName"))) {
	throw "JDK 17/21 not found; install JDK 17 or Android Studio JBR, set JAVA_HOME, or pass -JavaHome."
}
$env:JAVA_HOME = [IO.Path]::GetFullPath($JavaHome)
if (-not $env:ANDROID_SDK_ROOT -and $env:ANDROID_HOME) {
	$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
}
if (-not $env:ANDROID_SDK_ROOT) {
	$sdk = if ($dshRunningOnWindowsNt) { Join-Path $env:LOCALAPPDATA "Android/Sdk" } else { "/opt/android-sdk" }
	if (-not (Test-Path -LiteralPath (Join-Path $sdk "platforms/android-36/android.jar"))) {
		throw "Android SDK with platforms;android-36 not found; set ANDROID_SDK_ROOT (checked $sdk)"
	}
	$env:ANDROID_SDK_ROOT = $sdk
}
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = $env:ANDROID_SDK_ROOT }

$gradle = $null
if ($env:DSH_GRADLE_8_11_1_BIN -and (Test-Path -LiteralPath $env:DSH_GRADLE_8_11_1_BIN)) {
	$gradle = $env:DSH_GRADLE_8_11_1_BIN
}
if (-not $gradle) {
	$distRoot = Join-Path $userHome ".gradle/wrapper/dists/gradle-8.11.1-bin"
	$gradleBinaryName = if ($dshRunningOnWindowsNt) { "gradle.bat" } else { "gradle" }
	if (Test-Path -LiteralPath $distRoot) {
		$candidates = @(
			Get-ChildItem -LiteralPath $distRoot -Directory |
				ForEach-Object { Join-Path $_.FullName "gradle-8.11.1/bin/$gradleBinaryName" } |
				Where-Object { Test-Path -LiteralPath $_ }
		)
		if ($candidates.Count -gt 0) { $gradle = $candidates[0] }
	}
}
if (-not $gradle) {
	# CI: gradle/actions/setup-gradle@v4 puts the requested distribution on PATH.
	$pathGradle = Get-Command gradle -ErrorAction SilentlyContinue
	if ($pathGradle) { $gradle = $pathGradle.Source }
}
if (-not $gradle) {
	throw "Gradle 8.11.1 was not found; set DSH_GRADLE_8_11_1_BIN, populate the local wrapper cache, or put Gradle 8.11.1 on PATH."
}

# Never trust a path/name alone: an ambient or explicitly supplied Gradle must be
# exactly 8.11.1 before it can configure AGP/Kotlin or touch signing inputs.
$gradleVersionOutput = @(& $gradle --version 2>&1 | ForEach-Object { [string]$_ })
$gradleVersionExit = $LASTEXITCODE
$gradleVersionText = $gradleVersionOutput -join [Environment]::NewLine
if ($gradleVersionExit -ne 0) {
	throw "Unable to execute Gradle version check ($gradle): $gradleVersionText"
}
$gradleVersionMatch = [regex]::Match($gradleVersionText, '(?m)^\s*Gradle\s+(\S+)\s*$')
if (-not $gradleVersionMatch.Success -or $gradleVersionMatch.Groups[1].Value -cne "8.11.1") {
	throw "Gradle 8.11.1 is required; version check for $gradle returned: $gradleVersionText"
}
Write-Host "== Gradle version verified: $($gradleVersionMatch.Groups[1].Value) ($gradle) =="

$taskMap = @{
	release = "assembleRelease"
	debug = "assembleDebug"
	debugSamePackage = "assembleDebugSamePackage"
}
$variants = if ($Variant -eq "all") { @("release", "debug", "debugSamePackage") } else { @($Variant) }
if ($UnitTests -and $Variant -notin @("debug", "all")) {
	throw "-UnitTests requires -Variant debug or all so the debug Native test sources are selected explicitly."
}

$gradleArgs = @(
	"-p", $androidRoot,
	"--console=plain",
	"--no-daemon",
	"--project-cache-dir", (Join-Path $androidRoot "build/gradle-spike/project-cache"),
	"-PdshSigningMode=$effectiveSigningMode"
)
if ($isolatedKeystore) {
	$gradleArgs += "-PdshKeystorePath=$isolatedKeystore"
	$gradleArgs += "-PdshKeyAlias=dshremote"
}
foreach ($v in $variants) {
	$gradleArgs += ":app:$($taskMap[$v])"
}
if ($UnitTests) { $gradleArgs += ":app:testDebugUnitTest" }

Write-Host "== Gradle spike: $($variants -join ', ') (signing=$SigningMode) =="
Write-Host "== JAVA_HOME=$env:JAVA_HOME =="
Write-Host "== GRADLE_USER_HOME=$resolvedGradleHome =="
& $gradle @gradleArgs | ForEach-Object { Write-Host $_ }
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed (exit $LASTEXITCODE)" }

$outputRoot = Join-Path $androidRoot "build/gradle-spike/app/outputs/apk"
$distDir = Join-Path $androidRoot "build/gradle-spike/dist"
New-Item -ItemType Directory -Force -Path $distDir | Out-Null
$suffix = if ($SigningMode -eq "unsigned") { "-unsigned" } else { "" }
$distNames = @{
	release = "dsh-remote-release$suffix.apk"
	debug = "dsh-remote-debug$suffix.apk"
	debugSamePackage = "dsh-remote-debug-samepkg$suffix.apk"
}
foreach ($v in $variants) {
	$dir = Join-Path $outputRoot $v
	$apk = @(Get-ChildItem -LiteralPath $dir -Filter *.apk | Sort-Object Name)
	if ($apk.Count -eq 0) { throw "No APK produced for variant $v in $dir" }
	$dst = Join-Path $distDir $distNames[$v]
	Copy-Item -LiteralPath $apk[0].FullName -Destination $dst -Force
	$hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $dst).Hash
	Write-Host "OUT $v -> $dst ($((Get-Item -LiteralPath $dst).Length) bytes, sha256 $hash)"
}
Write-Host "OK: Gradle spike outputs are under $distDir"
