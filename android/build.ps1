# DSH Remote Android APK 正式构建入口（默认委托已验证的 Gradle/AGP 路径）。
#
# 依赖：
#   - JDK 17+：缺省用 Android Studio 自带 JBR（Windows）；CI 上走 JAVA_HOME
#   - Android SDK：ANDROID_SDK_ROOT 或 %LOCALAPPDATA%\Android\Sdk
#     （需要 build-tools 35.0.0 + platforms;android-36）
#   - Gradle 8.11.1：DSH_GRADLE_8_11_1_BIN、本地 wrapper cache 或 PATH
#     （CI 由 gradle/actions/setup-gradle@v4 提供）
# 输出：android/dist/dsh-remote.apk（已签名，可直接侧载安装）
# 紧急回退：显式传 -LegacyManual 才走下方原手工 AAPT/Javac 工具链。
#
# frpc 二进制：默认 Gradle 路径先运行 android/ensure-frpc.mjs；若缺少
# android/jniLibs/arm64-v8a/libfrpc.so，从 frp 官方 Release 下载 package.json
# 指定版本，校验官方 SHA-256 checksums 后原子就位。
# （APK 内路径 lib/arm64-v8a/libfrpc.so，安装后由系统解压到 nativeLibraryDir，
# Android 仅允许执行该目录——这也是把 frpc 改名为 lib*.so 的原因）。
#
# 签名密钥（AND-05 / CI-01 合约）：
#   - 开发构建（默认）：%USERPROFILE%\.android\dsh-remote.jks 首次构建自动生成
#     （PKCS12），口令随机生成并写入同目录 dsh-remote.pass（不再硬编码固定口令）。
#     升级安装必须沿用同一密钥与口令文件，请一并备份。
#   - 发布构建（环境变量 DSH_RELEASE=1）：要求 ~/.android/dsh-remote.jks 已就位，
#     口令来自 DSH_KEYSTORE_PASS / DSH_KEY_PASS（可选 DSH_KEY_ALIAS 指定别名）；
#     缺 keystore 或口令立即报错退出，绝不回落生成临时密钥。
#     CI 侧由 .github/workflows/release.yml 解码 GitHub secret 写入上述文件并设环境变量。
#
# 测试期可观测构建（-Debug，等价环境变量 DSH_DEBUG=1）：
#   走 Gradle :app:assembleDebug，产出可调试且可与现有正式包并存安装的 APK，
#   产物另名为 android/dist/dsh-remote-debug.apk，包名 com.xiufeigo.dshremote.debug，
#   桌面显示名 DSH Remote Debug，版本名带 `+debug` 后缀。仅供真机/模拟器
#   取证用——MainActivity 只在 FLAG_DEBUGGABLE 时开 WebView DevTools，发布包
#   不带该 flag，因此发布包不暴露调试口。release 与独立 debug 均包含 Kotlin Native；
#   -DebugSamePackage 是 WebView-only 对照变体。
#   用法：pwsh -File android/build.ps1 -Debug
#
# T51（R3）：未知/拼错的参数**必须报错退出**（T50 §7.3 实测 `-DebugBuild` 会 exit 0
# 并静默产出**发布包** dsh-remote.apk，同时磁盘上留着一个**陈旧的** debug 包 ——
# 按名字去装 debug 包的人会装到上一次的旧代码，在设备上测半天得出「改了没用」。
# 静默出包比构建失败危险得多，所以这里宁可拒绝启动。

param(
	# 开关形式（-Debug）优先；未传时回落环境变量 DSH_DEBUG=1。
	[switch]$Debug,
	# T138：**同包名**的可调试构建（A/B 前后对比专用）。与 -Debug 的区别只有一处：
	# 不传 --rename-manifest-package，applicationId 仍是 com.xiufeigo.dshremote，
	# 因此 `adb install -r` 是**真升级**（保留已配对 cookie、已保存的直连/隧道配置），
	# 可以在同一个 App 上做「改前 / 改后」对比。产物另存 dsh-remote-debug-samepkg.apk，
	# 绝不覆盖 -Debug 的并存包，也绝不覆盖发布产物。
	#
	# 为什么必须有它：-Debug 的并存语义（com.xiufeigo.dshremote.debug）是**故意**的，
	# 但它让"改前/改后同机对比"无法成立——两个 applicationId 是两个 App，数据目录不同，
	# 配对状态也不同（实测：.debug 装出来是空数据目录，连不上已有会话）。
	# 需要真机取证又需要保留会话时，用这个开关。
	[switch]$DebugSamePackage,
	# 紧急回退：保留原手工 AAPT2/Javac/D8 工具链；日常与 CI 不应使用。
	[switch]$LegacyManual
)

# ── T51（R3）：参数白名单 ──
# $args 收的是没有被 param() 绑定的一切：拼错的开关（-DebugBuild）、多写的值、
# 位置参数都落在这里。有一个就报全部错，别让人猜。
if ($args -and $args.Count -gt 0) {
	Write-Host ""
	Write-Host "构建参数错误：未知的参数 $($args -join ' ')" -ForegroundColor Red
	Write-Host "本脚本只接受以下参数：" -ForegroundColor Red
	Write-Host "  -Debug    产出可调试且并存安装的 APK（android/dist/dsh-remote-debug.apk，包名 com.xiufeigo.dshremote.debug，版本名带 +debug）" -ForegroundColor Red
	Write-Host "  -DebugSamePackage  产出可调试、**同包名**的 WebView-only 对照 APK（android/dist/dsh-remote-debug-samepkg.apk，覆盖升级保留配对与配置）" -ForegroundColor Red
	Write-Host "  -LegacyManual      紧急回退到原手工 AAPT2/Javac/D8 构建（默认不启用）" -ForegroundColor Red
	Write-Host "环境变量：DSH_DEBUG=1 等价于 -Debug；DSH_RELEASE=1 走发布签名（缺密钥即报错）。" -ForegroundColor Red
	Write-Host "例如 -DebugBuild 会被拒绝——它拼错了，PowerShell 不会当成 -Debug，"
	Write-Host "而旧版本会照常产出**发布包**并留下陈旧的 debug 包（T50 §7.3 实测）。" -ForegroundColor Red
	Write-Host "未产出任何产物。" -ForegroundColor Red
	exit 2
}

if (-not $Debug -and $env:DSH_DEBUG -eq "1") { $Debug = $true }
# T138：同包名可调试构建（A/B 对比用）。两个开关互斥：-Debug 是"并存包"，
# -DebugSamePackage 是"覆盖升级包"，语义相反，同时给出来必须报错而不是猜。
if ($Debug -and $DebugSamePackage) {
	Write-Host "构建参数冲突：-Debug 与 -DebugSamePackage 互斥。" -ForegroundColor Red
	Write-Host "  -Debug              并存安装（包名 +.debug，数据目录独立）" -ForegroundColor Red
	Write-Host "  -DebugSamePackage   同包名覆盖升级（保留配对与配置，供改前/改后对比）" -ForegroundColor Red
	Write-Host "未产出任何产物。" -ForegroundColor Red
	exit 2
}
$DebugBuild = [bool]($Debug -or $DebugSamePackage)
$SamePkgDebug = [bool]$DebugSamePackage

# ── 正式入口：默认委托已验证的 Gradle/AGP 路径，然后退出 ──
# 旧手工工具链完整保留在后方，只有显式 -LegacyManual 才能到达。
if (-not $LegacyManual) {
	$ErrorActionPreference = "Stop"
	Set-StrictMode -Version Latest

	$GradleVariant = if ($SamePkgDebug) { "debugSamePackage" }
		elseif ($DebugBuild) { "debug" }
		else { "release" }
	Write-Host "== 正式 Android 构建：Gradle / AGP（$GradleVariant，legacy 签名）=="

	$nodeCommand = Get-Command node -ErrorAction SilentlyContinue
	if (-not $nodeCommand) { throw "ensure-frpc 与 Gradle 资源同步需要 node>=24；未在 PATH 找到 node" }
	$EnsureFrpc = Join-Path $PSScriptRoot "ensure-frpc.mjs"
	if (-not (Test-Path -LiteralPath $EnsureFrpc)) { throw "frpc 准备脚本缺失：$EnsureFrpc" }
	& $nodeCommand.Source $EnsureFrpc
	if ($LASTEXITCODE -ne 0) { throw "ensure-frpc 失败（exit $LASTEXITCODE）" }

	$GradleBuilder = Join-Path $PSScriptRoot "build-gradle-spike.ps1"
	if (-not (Test-Path -LiteralPath $GradleBuilder)) { throw "Gradle 构建入口缺失：$GradleBuilder" }
	# legacy 是唯一允许经过正式入口的签名模式：开发自动 dsh-remote.jks，
	# DSH_RELEASE=1 强制环境密钥；绝不选择 spike 的 isolated 测试证书。
	& $GradleBuilder -Variant $GradleVariant -SigningMode legacy
	if ($LASTEXITCODE -ne 0) { throw "Gradle APK 构建失败（exit $LASTEXITCODE）" }

	$GradleApkName = if ($GradleVariant -eq "release") { "dsh-remote-release.apk" }
		elseif ($GradleVariant -eq "debug") { "dsh-remote-debug.apk" }
		else { "dsh-remote-debug-samepkg.apk" }
	$GradleApk = Join-Path $PSScriptRoot "build/gradle-spike/dist/$GradleApkName"
	if (-not (Test-Path -LiteralPath $GradleApk) -or (Get-Item -LiteralPath $GradleApk).Length -le 0) {
		throw "Gradle 未产出有效 APK：$GradleApk"
	}

	$DistDir = if ($env:DSHR_ANDROID_DIST_DIR) {
		[System.IO.Path]::GetFullPath($env:DSHR_ANDROID_DIST_DIR)
	} else { Join-Path $PSScriptRoot "dist" }
	New-Item -ItemType Directory -Force -Path $DistDir | Out-Null
	$ApkName = if ($SamePkgDebug) { "dsh-remote-debug-samepkg.apk" }
		elseif ($DebugBuild) { "dsh-remote-debug.apk" }
		else { "dsh-remote.apk" }
	$Apk = Join-Path $DistDir $ApkName
	Copy-Item -LiteralPath $GradleApk -Destination $Apk -Force
	Write-Host ""
	Write-Host "OK 构建完成：$Apk"
	exit 0
}

Write-Host "== LegacyManual：紧急回退到原手工 AAPT2/Javac/D8 工具链 ==" -ForegroundColor Yellow
if ($DebugBuild) {
	Write-Host $(if ($SamePkgDebug) {
		"== 测试期可观测构建（debuggable / 同包名覆盖升级 / dsh-remote-debug-samepkg.apk）=="
	} else {
		"== 测试期可观测构建（debuggable / dsh-remote-debug.apk）=="
	})
}

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$isWin = ($env:OS -like "*NT*")
$exe = if ($isWin) { ".exe" } else { "" }

# 在探测 SDK 和生成资源之前，复用 bump / release 的版本校验。
$nodeCmd = Get-Command node -ErrorAction SilentlyContinue
if (-not $nodeCmd) { throw "版本校验与渲染 SW 单一源需要 node>=24；未在 PATH 找到 node" }
$VersionScript = Join-Path (Split-Path $PSScriptRoot -Parent) "scripts/version.mjs"
$VersionJson = & $nodeCmd.Source $VersionScript check
if ($LASTEXITCODE -ne 0) { throw "APK 版本校验失败" }
$VersionInfo = $VersionJson | ConvertFrom-Json
$AppVersion = [string]$VersionInfo.version
$VersionCode = [int]$VersionInfo.versionCode
Write-Host "== 版本：$AppVersion (versionCode $VersionCode) =="

# ---- 工具链定位 ----
$Sdk = $env:ANDROID_SDK_ROOT
if (-not $Sdk) {
	if ($isWin) { $Sdk = Join-Path $env:LOCALAPPDATA "Android\Sdk" } else { $Sdk = "/opt/android-sdk" }
}
$Bt = Join-Path $Sdk "build-tools/35.0.0"
$PlatformJar = Join-Path $Sdk "platforms/android-36/android.jar"

$JavaHome = $env:JAVA_HOME
if (-not $JavaHome) {
	if ($isWin) { $JavaHome = Join-Path $env:ProgramFiles "Android/Android Studio/jbr" }
	else { $JavaHome = "/usr/lib/jvm/default-java" }
}
$JavaHome = (Resolve-Path $JavaHome).Path
$Java = Join-Path $JavaHome "bin/java$exe"
$Javac = Join-Path $JavaHome "bin/javac$exe"
$Keytool = Join-Path $JavaHome "bin/keytool$exe"
$Jar = Join-Path $JavaHome "bin/jar$exe"

foreach ($tool in @((Join-Path $Bt "aapt2$exe"), (Join-Path $Bt "zipalign$exe"), (Join-Path $Bt "lib/d8.jar"), (Join-Path $Bt "lib/apksigner.jar"), $PlatformJar, $Java, $Javac)) {
	if (-not (Test-Path $tool)) { throw "缺少工具或平台：$tool" }
}

$AppDir = Join-Path $PSScriptRoot "app"
# 每次编译使用独立目录，避免清理已有构建、并行编译或上次失败的现场。
$OutDir = Join-Path $PSScriptRoot ("build/run-" + [guid]::NewGuid().ToString("N"))
$DistDir = if ($env:DSHR_ANDROID_DIST_DIR) {
	[System.IO.Path]::GetFullPath($env:DSHR_ANDROID_DIST_DIR)
} else { Join-Path $PSScriptRoot "dist" }
New-Item -ItemType Directory -Force "$OutDir/classes", "$OutDir/gen", "$OutDir/dex", "$DistDir" | Out-Null

$PkgJson = Join-Path (Split-Path $PSScriptRoot -Parent) "package.json"
$Pkg = Get-Content -Raw -LiteralPath $PkgJson | ConvertFrom-Json

# ---- frp 版本（单一来源：根 package.json 的 config.frpVersion，OPS-05）----
# 读取失败（字段尚未添加等）回落硬编码版本并告警，不阻断构建。
$FrpVersion = ""
try { $FrpVersion = [string]$Pkg.config.frpVersion } catch { $FrpVersion = "" }
if (-not $FrpVersion) {
	$FrpVersion = "0.61.1"
	Write-Host "警告：未从根 package.json 读到 config.frpVersion，回落硬编码版本 $FrpVersion"
}

# WEB-02：移动适配脚本单一源 = packages/gateway/assets/mobile-web.js（edge 网关注入
# 与安卓壳注入共用同一份代码，平台差异运行时探测）。这里字节级同步到 res/raw/mobile.js，
# 不做任何编码转换；res/raw 副本禁止手改。源文件缺失时直接报错（宁可不打包也不带旧脚本）。
$MobileSrc = Join-Path (Split-Path $PSScriptRoot -Parent) "packages/gateway/assets/mobile-web.js"
$MobileDst = Join-Path $AppDir "src/main/res/raw/mobile.js"
if (-not (Test-Path $MobileSrc)) { throw "移动适配脚本单一源缺失：$MobileSrc" }
New-Item -ItemType Directory -Force (Split-Path $MobileDst -Parent) | Out-Null
Copy-Item -Force -LiteralPath $MobileSrc -Destination $MobileDst
Write-Host "== 已同步 mobile.js 单一源（$((Get-Item $MobileSrc).Length) 字节）=="

# T49：Service Worker 源码单一源 = packages/gateway/src/pwa.ts 的 renderServiceWorker()
# （与网关 /__dsh_remote__/sw.js 下发的是同一份）。这里渲染成 res/raw/dsh_sw.js，
# 供 App 用 ServiceWorkerClient 本地供给——SW 脚本抓取不经 WebViewClient，
# 拿不到 SslErrorHandler 放行，自签证书下 register() 必失败（见 scratch/t45）。
# 脚本不经网络 ⇒ 证书不参与 ⇒ pin/TOFU 流程一行不改。res/raw 副本禁止手改。
$SwSyncScript = Join-Path $PSScriptRoot "sync-sw-asset.mjs"
$SwDst = Join-Path $AppDir "src/main/res/raw/dsh_sw.js"
if (-not (Test-Path $SwSyncScript)) { throw "SW 单一源渲染脚本缺失：$SwSyncScript" }
& $nodeCmd.Source $SwSyncScript $SwDst
if ($LASTEXITCODE -ne 0) { throw "渲染 SW 单一源失败" }
if (-not (Test-Path $SwDst)) { throw "SW 资源未生成：$SwDst" }
Write-Host "== 已渲染 dsh_sw.js（$((Get-Item $SwDst).Length) 字节）=="

Write-Host "== aapt2 compile =="
& "$Bt/aapt2$exe" compile --dir (Join-Path $AppDir "src/main/res") -o "$OutDir/res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile 失败" }

Write-Host "== aapt2 link（同时生成 R.java）=="
# --debug-mode 只在测试期开关打开时传：它让 aapt2 在产物清单里写入
# android:debuggable="true"，MainActivity 据此决定是否开 WebView DevTools。
# 默认路径不传 ⇒ 产物清单里根本没有 debuggable 属性（与改动前逐字节一致）。
$LinkDebugArgs = @()
$ApkVersionName = $AppVersion
$ManifestPath = Join-Path $AppDir "src/main/AndroidManifest.xml"
if ($DebugBuild) {
	# --debug-mode 让清单里写入 android:debuggable="true"（MainActivity 据此开
	# WebView DevTools）。**两个可调试变体都要它**，区别只在包名改写。
	$LinkDebugArgs = @("--debug-mode")
	$ApkVersionName = "$AppVersion+debug"
	if (-not $SamePkgDebug) {
		# 并存变体：改包名 + 改 FileProvider authority（同机两个 App 不能共用 authority）
		# + 改显示名。这是 T138 之前的既有语义，一个字未动。
		$DebugPkg = "com.xiufeigo.dshremote.debug"
		$ManifestRaw = Get-Content -Raw -LiteralPath $ManifestPath -Encoding UTF8
		$ManifestRaw = $ManifestRaw.Replace('android:name=".MainActivity"', 'android:name="com.xiufeigo.dshremote.MainActivity"')
		$ManifestRaw = $ManifestRaw.Replace('android:name=".ChooserCacheProvider"', 'android:name="com.xiufeigo.dshremote.ChooserCacheProvider"')
		$ManifestRaw = $ManifestRaw.Replace('android:name=".TunnelService"', 'android:name="com.xiufeigo.dshremote.TunnelService"')
		$ManifestRaw = $ManifestRaw.Replace('android:authorities="com.xiufeigo.dshremote.choosercache"', "android:authorities=`"$DebugPkg.choosercache`"")
		$ManifestRaw = $ManifestRaw.Replace('android:label="DSH Remote"', 'android:label="DSH Remote Debug"')
		$ManifestPath = Join-Path $OutDir "AndroidManifest.xml"
		[System.IO.File]::WriteAllText($ManifestPath, $ManifestRaw, [System.Text.UTF8Encoding]::new($false))
		$LinkDebugArgs += @("--rename-manifest-package", $DebugPkg)
	}
	# 同包名变体（T138）：manifest 原样用，applicationId 仍是 com.xiufeigo.dshremote，
	# 因此 adb install -r 是真升级 ⇒ 已配对 cookie / 已保存的直连与隧道配置全部保留，
	# 「改前 / 改后」在同一个 App 上可比。显示名也不改（保持 "DSH Remote" 一致）。
}
& "$Bt/aapt2$exe" link -o "$OutDir/base.apk" -I $PlatformJar `
	--manifest $ManifestPath `
	--java "$OutDir/gen" `
	--min-sdk-version 24 --target-sdk-version 35 `
	--version-code $VersionCode --version-name $ApkVersionName `
	@LinkDebugArgs `
	"$OutDir/res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link 失败" }

# LegacyManual has no Gradle-generated BuildConfig. Its emergency fallback is always
# WebView-only; Native Kotlin sources and Compose dependencies are deliberately absent.
$ManualBuildConfigDir = Join-Path $OutDir "gen/com/xiufeigo/dshremote"
New-Item -ItemType Directory -Force -Path $ManualBuildConfigDir | Out-Null
$ManualBuildConfig = Join-Path $ManualBuildConfigDir "BuildConfig.java"
[System.IO.File]::WriteAllText($ManualBuildConfig, @"
package com.xiufeigo.dshremote;
public final class BuildConfig {
    public static final boolean NATIVE_UI_ENABLED = false;
}
"@, [System.Text.UTF8Encoding]::new($false))

Write-Host "== javac =="
$sources = @(Get-ChildItem -Recurse (Join-Path $AppDir "src/main/java") -Filter *.java | ForEach-Object { $_.FullName })
$sources += @(Get-ChildItem -Recurse "$OutDir/gen" -Filter *.java | ForEach-Object { $_.FullName })
if ($sources.Count -eq 0) { throw "未找到任何 Java 源文件" }
# PS 5.1 对原生命令的数组展开不可靠：统一走 @argfile
Set-Content -Path "$OutDir/sources.txt" -Value $sources -Encoding Ascii
# core-lambda-stubs 提供 LambdaMetafactory 编译期符号（dex 期由 d8 脱糖），AGP 同款做法
$LambdaStubs = Join-Path $Bt "core-lambda-stubs.jar"
& $Javac -encoding UTF-8 -nowarn -source 8 -target 8 `
	-bootclasspath "$PlatformJar$([System.IO.Path]::PathSeparator)$LambdaStubs" `
	-d "$OutDir/classes" "@$OutDir/sources.txt"
if ($LASTEXITCODE -ne 0) { throw "javac 失败" }

Write-Host "== d8 dex =="
$classFiles = Get-ChildItem -Recurse "$OutDir/classes" -Filter *.class |
	ForEach-Object { $_.FullName }
Set-Content -Path "$OutDir/classes.txt" -Value $classFiles -Encoding Ascii
& $Java -cp (Join-Path $Bt "lib/d8.jar") com.android.tools.r8.D8 `
	--release --lib $PlatformJar --min-api 24 --output "$OutDir/dex" "@$OutDir/classes.txt"
if ($LASTEXITCODE -ne 0) { throw "d8 失败" }

Copy-Item "$OutDir/base.apk" "$OutDir/unsigned.apk" -Force
& $Jar uf "$OutDir/unsigned.apk" -C "$OutDir/dex" classes.dex
if ($LASTEXITCODE -ne 0) { throw "打包 classes.dex 失败" }

# ---- 内嵌 frpc（访客隧道核心）----
Write-Host "== 打包 frpc（android arm64）=="
$FrpcSo = Join-Path $PSScriptRoot "jniLibs/arm64-v8a/libfrpc.so"
if (-not (Test-Path $FrpcSo)) {
	Write-Host "本地没有 libfrpc.so，自动下载 frp v$FrpVersion android_arm64 …"
	New-Item -ItemType Directory -Force (Split-Path $FrpcSo -Parent) | Out-Null
	$Tmp = Join-Path $OutDir "frp-download"
	New-Item -ItemType Directory -Force $Tmp | Out-Null
	$tgz = Join-Path $Tmp "frp.tgz"
	$downloaded = $false
	foreach ($u in @(
			"https://github.com/fatedier/frp/releases/download/v$FrpVersion/frp_${FrpVersion}_android_arm64.tar.gz",
			"https://ghproxy.net/https://github.com/fatedier/frp/releases/download/v$FrpVersion/frp_${FrpVersion}_android_arm64.tar.gz")) {
		try {
			Invoke-WebRequest -Uri $u -OutFile $tgz -UseBasicParsing
			if ((Get-Item $tgz).Length -gt 1MB) { $downloaded = $true; break }
			Write-Host "下载不完整（$((Get-Item $tgz).Length) 字节），换源重试…"
		} catch { Write-Host "下载失败：$u —— $($_.Exception.Message)" }
	}
	if (-not $downloaded) { throw "frpc android_arm64 下载失败；请手动下载并放到 $FrpcSo" }
	tar -xzf $tgz -C $Tmp "frp_${FrpVersion}_android_arm64/frpc"
	if ($LASTEXITCODE -ne 0) { throw "解包 frpc android_arm64 失败" }
	Copy-Item -LiteralPath (Join-Path $Tmp "frp_${FrpVersion}_android_arm64/frpc") -Destination $FrpcSo
	Write-Host "已就位：$FrpcSo ($([math]::Round((Get-Item $FrpcSo).Length / 1MB, 1)) MB)"
}
# APK 内固定布局 lib/<abi>/lib*.so
$Stage = Join-Path $OutDir "libstage"
New-Item -ItemType Directory -Force (Join-Path $Stage "lib/arm64-v8a") | Out-Null
Copy-Item $FrpcSo (Join-Path $Stage "lib/arm64-v8a/libfrpc.so") -Force
& $Jar uf "$OutDir/unsigned.apk" -C $Stage lib
if ($LASTEXITCODE -ne 0) { throw "打包 libfrpc.so 失败" }

Write-Host "== zipalign =="
& "$Bt/zipalign$exe" -f 4 "$OutDir/unsigned.apk" "$OutDir/aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign 失败" }

Write-Host "== apksigner =="
# AND-05：发布/开发双模式签名。
#   发布（DSH_RELEASE=1，CI-01 合约）：release.yml 已把 GitHub secret 解码写入
#   ~/.android/dsh-remote.jks，并设置 DSH_RELEASE=1 与口令环境变量。发布路径
#   缺 keystore/口令一律报错退出——绝不就地生成临时密钥（否则每次发版签名不同，
#   APK 无法覆盖升级）。
#   开发（默认）：保留首次构建自动生成密钥，但口令改为随机生成并写入
#   同目录 dsh-remote.pass，不再硬编码固定口令；旧固定口令时代的存量密钥
#   缺口令文件时自动尝试找回（env DSH_KEYSTORE_PASS → 旧固定口令），找回后
#   补写 .pass 并沿用原密钥签名，保证已装设备可平滑覆盖升级。
$Keystore = if ($isWin) { Join-Path $env:USERPROFILE ".android/dsh-remote.jks" } else { Join-Path $env:HOME ".android/dsh-remote.jks" }
$ReleaseMode = ($env:DSH_RELEASE -eq "1")
$StorePass = ""
$KeyPass = ""
$KeyAlias = ""
if ($ReleaseMode) {
	if (-not (Test-Path $Keystore)) {
		throw "发布构建缺少 keystore：$Keystore（release.yml 应把 RELEASE_KEYSTORE_B64 解码写入该路径）"
	}
	$StorePass = $env:DSH_KEYSTORE_PASS
	$KeyPass = $env:DSH_KEY_PASS
	if (-not $StorePass) { throw "发布构建缺少环境变量 DSH_KEYSTORE_PASS" }
	if (-not $KeyPass) { $KeyPass = $StorePass }
	$KeyAlias = $env:DSH_KEY_ALIAS
	$SignMsg = "发布签名：$Keystore（口令来自环境变量"
	if ($KeyAlias) { $SignMsg += "，别名 $KeyAlias" }
	$SignMsg += "）"
	Write-Host $SignMsg
} else {
	$PassFile = Join-Path (Split-Path $Keystore -Parent) "dsh-remote.pass"
	if (-not (Test-Path $Keystore)) {
		New-Item -ItemType Directory -Force (Split-Path $Keystore -Parent) | Out-Null
		# 随机口令（64 位十六进制）：仅本次生成时产生，随后只从口令文件读取。
		$StorePass = [guid]::NewGuid().ToString("N") + [guid]::NewGuid().ToString("N")
		$KeyPass = $StorePass
		& $Keytool -genkeypair -keystore $Keystore -storetype PKCS12 `
			-alias dshremote -keyalg RSA -keysize 2048 -validity 10950 `
			-storepass $StorePass -keypass $KeyPass -dname "CN=DSH Remote Dev"
		if ($LASTEXITCODE -ne 0) { throw "生成签名密钥失败" }
		Set-Content -Path $PassFile -Value $StorePass -Encoding Ascii -NoNewline
		if (-not $isWin) {
			try { & chmod 600 $PassFile $Keystore 2>$null } catch { }
		}
		Write-Host "已生成开发签名密钥：$Keystore（随机口令保存在 $PassFile，请一并备份；丢失口令文件须删除密钥重新生成）"
	} else {
		if (-not (Test-Path $PassFile)) {
			# 旧密钥兼容找回：修复轮之前的 build.ps1 用硬编码固定口令创建开发密钥
			# （该口令已随 git 历史公开）。存量机器上的 keystore 缺配套口令文件时，
			# 依次尝试 DSH_KEYSTORE_PASS 与旧固定口令；找回成功即补写 .pass 并继续
			# 用**同一把密钥**签名——证书不变，已装设备可直接覆盖升级（平滑迁移）。
			# 注意：这只是找回通道，新生成的密钥仍然只用随机口令。
			$candidates = @()
			if ($env:DSH_KEYSTORE_PASS) { $candidates += $env:DSH_KEYSTORE_PASS }
			$candidates += "dsh-remote-2026"
			$recovered = ""
			foreach ($cand in $candidates) {
				& $Keytool -list -keystore $Keystore -storepass $cand 2>$null | Out-Null
				if ($LASTEXITCODE -eq 0) { $recovered = $cand; break }
			}
			if (-not $recovered) {
				throw "开发 keystore 存在但口令无法找回（缺 $PassFile，DSH_KEYSTORE_PASS 与旧固定口令均未打开密钥）。若不需要覆盖升级已装设备：删除 $Keystore 后重新构建（自动生成随机口令新密钥，旧调试包届时须卸载重装）；若需要：用 keytool -list 确认口令后手工写入 $PassFile。"
			}
			Set-Content -Path $PassFile -Value $recovered -Encoding Ascii -NoNewline
			if (-not $isWin) { try { & chmod 600 $PassFile 2>$null } catch { } }
			Write-Host "已找回旧开发密钥口令并补写 $PassFile（继续用原密钥签名，覆盖升级不受影响）"
		}
		$StorePass = (Get-Content -Raw -LiteralPath $PassFile).Trim()
		if (-not $StorePass) { throw "开发签名口令文件为空：$PassFile" }
		$KeyPass = $StorePass
	}
}
# 产物名：测试期开关打开时另存，绝不覆盖发布产物与并存调试包。
# T138：同包名可调试构建有**自己**的文件名（dsh-remote-debug-samepkg.apk）——
# 它和并存包 dsh-remote-debug.apk 的包名不同，用同一个文件名会让人装错包
# （正是 T50 §7.3 记过的"按名字装到旧代码"那类事故）。
$Apk = if ($SamePkgDebug) { Join-Path $DistDir "dsh-remote-debug-samepkg.apk" }
	elseif ($DebugBuild) { Join-Path $DistDir "dsh-remote-debug.apk" }
	else { Join-Path $DistDir "dsh-remote.apk" }
$SignArgs = @("sign", "--ks", $Keystore, "--ks-pass", "pass:$StorePass")
if ($KeyAlias) { $SignArgs += @("--ks-key-alias", $KeyAlias) }
if ($KeyPass -ne $StorePass) { $SignArgs += @("--key-pass", "pass:$KeyPass") }
$SignArgs += @("--out", $Apk, "$OutDir/aligned.apk")
& $Java -jar (Join-Path $Bt "lib/apksigner.jar") @SignArgs
if ($LASTEXITCODE -ne 0) { throw "APK 签名失败" }

& $Java -jar (Join-Path $Bt "lib/apksigner.jar") verify $Apk
if ($LASTEXITCODE -ne 0) { throw "签名校验未通过" }

Write-Host ""
Write-Host "OK 构建完成：$Apk"
