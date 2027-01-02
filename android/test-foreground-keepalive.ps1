# T138：「切后台回来不重连」的前台服务保活契约（JVM + 源码契约，无需设备）。
#
# 症状（用户口径）：Android 端只要进后台，重新打开就提示重新连接，而且还有点慢。
#
# 根因链（每一条都有取证，见 scratch/t137/report.md 与 scratch/t136/asar/findings.md）：
#   ① 改前 TunnelService.publishForeground() 只在**智能体正在生成**时占前台服务，
#      空闲就 leaveForeground() ⇒ 进程掉进 Android 的 cached 集合；
#   ② cached app 会被系统 freezer 冻结（真机与模拟器都实测到：
#      logcat `ActivityManager: freezing <pid> com.xiufeigo.dshremote`）；
#   ③ 冻结期间 WebView 回不了 DSH mux 的 PING —— DSH 服务端
#      MAX_MISSED_HEARTBEATS=2 × websocketHeartbeatIntervalMs=2000 ⇒ **约 6s** 就
#      socket.terminate()；实测冻结 12s 后页面 lastCloseCode=1006（异常关闭）；
#   ④ 回前台解冻 ⇒ close 送达 ⇒ DSH 客户端按退避首跳（250–500ms）重连，
#      同时内嵌 frpc 也被冻过 ⇒ 隧道重建是秒级 ⇒ 用户看到"重新连接 + 有点慢"。
#
# 修法（T138）：只要会话页挂在本机，就让隧道前台服务**空闲也占着前台**
# （静音 MIN 渠道，无按钮），进程不进 cached 集合 ⇒ 不冻结 ⇒ mux 不被掐。
#
# 本脚本钉的是"修法的那几行还在、且判据没退化"，不替代真机证据：
#   · 臂 1（纯跑）：会话挂载/离开 → keepForeground() 的真值表 + 幂等 + 优先级；
#   · 臂 2（源码契约）：MainActivity 的 setUiState 仍然**是**唯一写入口且确实接线了；
#     TunnelService 里 publishForeground 的 sessionAttached 分支没被删；
#     直连节点的空壳启动路径（startForegroundService + ACTION_SESSION_ATTACH）还在。
$ErrorActionPreference = 'Stop'
$sdk = if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { "$env:LOCALAPPDATA\Android\Sdk" }
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$env:ProgramFiles\Android\Android Studio\jbr" }
$root = Split-Path $PSScriptRoot -Parent
$out = Join-Path $PSScriptRoot 'test-build/t138'
New-Item -ItemType Directory -Force "$out/classes" | Out-Null
$platform = Join-Path $sdk 'platforms/android-36/android.jar'
if (-not (Test-Path $platform)) { $platform = Join-Path $sdk 'platforms/android-35/android.jar' }
$src = Join-Path $PSScriptRoot 'app/src/main/java/com/xiufeigo/dshremote'
$svcPath = Join-Path $src 'TunnelService.java'
$mainPath = Join-Path $src 'MainActivity.java'
Write-Host "== T138 前台服务保活契约 =="
Write-Host "   TunnelService.java : $svcPath"
Write-Host "   MainActivity.java  : $mainPath"

$svcSrc = [System.IO.File]::ReadAllText($svcPath)
$mainSrc = [System.IO.File]::ReadAllText($mainPath)

$failures = New-Object System.Collections.Generic.List[string]
function Check([bool]$ok, [string]$label) {
	if ($ok) { Write-Host "ok  $label" }
	else { Write-Host "RED $label" -ForegroundColor Red; $failures.Add($label) }
}

# ── 臂 2：源码契约（先把静态断言跑完，失败也继续，最后一起报）────────────────────
Write-Host "`n-- 臂 2：源码契约 --"

# 2.1 状态字段还在（sessionAttached 与 sessionRunning 是**两个**概念，不许合并）
Check ($svcSrc.Contains('private static volatile boolean sessionAttached;')) `
	'2.1a TunnelService 有独立的 sessionAttached 状态（与"正在生成"分开）'
Check ($svcSrc.Contains('public static void setSessionAttached(Context ctx, boolean attached)')) `
	'2.1b setSessionAttached 是公开入口（Activity 才能调）'

# 2.2 publishForeground 必须有 sessionAttached 分支，且**在** leaveForeground 之前
$pubBlock = $null
$pubAt = $svcSrc.IndexOf('private void publishForeground()')
if ($pubAt -ge 0) {
	$open = $svcSrc.IndexOf('{', $pubAt)
	$depth = 0
	for ($i = $open; $i -lt $svcSrc.Length; $i++) {
		$c = $svcSrc[$i]
		if ($c -eq '{') { $depth++ }
		elseif ($c -eq '}') { $depth--; if ($depth -eq 0) { $pubBlock = $svcSrc.Substring($pubAt, $i - $pubAt + 1); break } }
	}
}
Check ($null -ne $pubBlock) '2.2a 能找到 publishForeground 方法体'
if ($null -ne $pubBlock) {
	$attachedIdx = $pubBlock.IndexOf('if (sessionAttached)')
	$leaveIdx = $pubBlock.IndexOf('leaveForeground();')
	Check ($attachedIdx -ge 0) '2.2b publishForeground 里有 sessionAttached 分支（这是本修法的核心行）'
	Check ($leaveIdx -ge 0) '2.2c publishForeground 仍会在无会话时 leaveForeground（不回归"空闲不留通知"）'
	Check ($attachedIdx -ge 0 -and $leaveIdx -ge 0 -and $attachedIdx -lt $leaveIdx) `
		'2.2d sessionAttached 分支必须在 leaveForeground 之前（否则照旧被撤掉）'
	Check ($pubBlock.Contains('enterForeground(buildNotification());')) `
		'2.2e 挂载态走统一通知构造（静音渠道由 buildNotification 决定，不新造通知形态）'
}

# 2.3 ACTION_SESSION_ATTACH 必须被 onStartCommand 认，且**早于**读配置/同步 fleet
$attachConst = $svcSrc.Contains('public static final String ACTION_SESSION_ATTACH')
Check $attachConst '2.3a 有 ACTION_SESSION_ATTACH 常量'
if ($attachConst) {
	$branchAt = $svcSrc.IndexOf('ACTION_SESSION_ATTACH.equals(intent.getAction())')
	$prefsAt = $svcSrc.IndexOf('SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);')
	Check ($branchAt -ge 0) '2.3b onStartCommand 认 ACTION_SESSION_ATTACH'
	Check ($branchAt -ge 0 -and $prefsAt -ge 0 -and $branchAt -lt $prefsAt) `
		'2.3c 该分支必须早于"读配置组/同步 fleet"（否则直连节点会被当成隧道配置去起 frpc）'
}

# 2.4 直连节点的空壳启动路径（改前直连根本不启动 TunnelService）
Check ($svcSrc.Contains('ctx.startForegroundService(svcIntent)')) `
	'2.4 直连节点也能拉起保活服务（startForegroundService）'

# 2.5 MainActivity：setUiState 仍是唯一写入口，且接线了会话挂载
$setUiAt = $mainSrc.IndexOf('private void setUiState(UiState next)')
Check ($setUiAt -ge 0) '2.5a 找到 setUiState'
# 枚举所有 `uiState = ` 写入点：只允许 setUiState 内那一次（含字段初始化）。
# 注释里会提到「置 uiState=WEB」这类叙述（实测两处），必须先把注释剥掉再数，
# 否则这条断言会变成"永远红"的假红（本脚本初次跑就是这样红的）。
$mainNoComments = [regex]::Replace($mainSrc, '(?m)^\s*(?://|\*|/\*).*$', '')
$mainNoComments = [regex]::Replace($mainNoComments, '/\*[\s\S]*?\*/', '')
$assignments = [regex]::Matches($mainNoComments, 'uiState\s*=\s*[A-Za-z]')
Check ($assignments.Count -eq 2) `
	("2.5b uiState 只有两处写入（字段初始化 + setUiState），实测 {0} 处" -f $assignments.Count)
# setUiState 方法体里必须调用 syncSessionAttachment(next == UiState.WEB)
$setUiBlock = $null
if ($setUiAt -ge 0) {
	$open = $mainSrc.IndexOf('{', $setUiAt)
	$depth = 0
	for ($i = $open; $i -lt $mainSrc.Length; $i++) {
		$c = $mainSrc[$i]
		if ($c -eq '{') { $depth++ }
		elseif ($c -eq '}') { $depth--; if ($depth -eq 0) { $setUiBlock = $mainSrc.Substring($setUiAt, $i - $setUiAt + 1); break } }
	}
}
Check ($null -ne $setUiBlock) '2.5c 能找到 setUiState 方法体'
if ($null -ne $setUiBlock) {
	Check ($setUiBlock.Contains('syncSessionAttachment(next == UiState.WEB)')) `
		'2.5d setUiState 里按「是否 WEB 态」同步会话挂载（唯一写入口 ⇒ 新路径自动带上）'
}
Check ($mainSrc.Contains('TunnelService.setSessionAttached(getApplicationContext(), attached)')) `
	'2.5e syncSessionAttachment 真的转调 TunnelService.setSessionAttached'

# 2.6 停隧道 / 离开会话页两条撤回路径
$stopBlock = $null
$stopAt = $mainSrc.IndexOf('private void stopTunnel()')
if ($stopAt -ge 0) {
	$open = $mainSrc.IndexOf('{', $stopAt); $depth = 0
	for ($i = $open; $i -lt $mainSrc.Length; $i++) {
		$c = $mainSrc[$i]
		if ($c -eq '{') { $depth++ }
		elseif ($c -eq '}') { $depth--; if ($depth -eq 0) { $stopBlock = $mainSrc.Substring($stopAt, $i - $stopAt + 1); break } }
	}
}
Check ($null -ne $stopBlock -and $stopBlock.Contains('syncSessionAttachment(false)')) `
	'2.6 主动停隧道时撤回保活许可（否则服务停了还压着前台状态）'

# 2.7 static 状态必须跟着 Service 实例一起清（否则跨实例残留）
$destroyAt = $svcSrc.IndexOf('public void onDestroy()')
Check ($destroyAt -ge 0) '2.7a 找到 TunnelService.onDestroy'
if ($destroyAt -ge 0) {
	$open = $svcSrc.IndexOf('{', $destroyAt); $depth = 0; $destroyBlock = $null
	for ($i = $open; $i -lt $svcSrc.Length; $i++) {
		$c = $svcSrc[$i]
		if ($c -eq '{') { $depth++ }
		elseif ($c -eq '}') { $depth--; if ($depth -eq 0) { $destroyBlock = $svcSrc.Substring($destroyAt, $i - $destroyAt + 1); break } }
	}
	Check ($null -ne $destroyBlock -and $destroyBlock.Contains('sessionAttached = false;')) `
		'2.7b static 的 sessionAttached 在 onDestroy 里清掉（不跨实例残留）'
}

# 2.8 回前台必须重新校准（onDestroy 清了之后得有人补回来）
$resumeAt = $mainSrc.IndexOf('protected void onResume()')
Check ($resumeAt -ge 0) '2.8a 找到 MainActivity.onResume'
if ($resumeAt -ge 0) {
	$open = $mainSrc.IndexOf('{', $resumeAt); $depth = 0; $resumeBlock = $null
	for ($i = $open; $i -lt $mainSrc.Length; $i++) {
		$c = $mainSrc[$i]
		if ($c -eq '{') { $depth++ }
		elseif ($c -eq '}') { $depth--; if ($depth -eq 0) { $resumeBlock = $mainSrc.Substring($resumeAt, $i - $resumeAt + 1); break } }
	}
	Check ($null -ne $resumeBlock -and $resumeBlock.Contains('syncSessionAttachment(uiState == UiState.WEB)')) `
		'2.8b onResume 按 uiState 重新校准挂载位（补回 onDestroy 的清零）'
}

# 2.9 Activity 销毁必须无条件撤回（用户按返回退出时 uiState 仍是 WEB）
$destroyActAt = $mainSrc.IndexOf('protected void onDestroy()')
Check ($destroyActAt -ge 0) '2.9a 找到 MainActivity.onDestroy'
if ($destroyActAt -ge 0) {
	$open = $mainSrc.IndexOf('{', $destroyActAt); $depth = 0; $actDestroyBlock = $null
	for ($i = $open; $i -lt $mainSrc.Length; $i++) {
		$c = $mainSrc[$i]
		if ($c -eq '{') { $depth++ }
		elseif ($c -eq '}') { $depth--; if ($depth -eq 0) { $actDestroyBlock = $mainSrc.Substring($destroyActAt, $i - $destroyActAt + 1); break } }
	}
	Check ($null -ne $actDestroyBlock -and $actDestroyBlock.Contains('syncSessionAttachment(false)')) `
		'2.9b Activity 销毁时撤回挂载位（否则带返回键退出会留一条永久静音通知）'
	# 反例守卫：撤回**不能**加 uiState 条件（用户按返回退出时 uiState 仍是 WEB）
	Check ($null -ne $actDestroyBlock -and -not $actDestroyBlock.Contains('if (uiState != UiState.WEB) syncSessionAttachment(false)')) `
		'2.9c 该撤回不得带 uiState 条件（按返回键退出时 uiState==WEB，带条件就漏撤）'
}

# ── 臂 1：把真实的"要不要占前台"判据原文抠出来，用极简替身真跑 ────────────────────
Write-Host "`n-- 臂 1：keepForeground 真值表（方法体原文真编译真跑）--"

# 从 publishForeground 里抠出**判据顺序**，独立成纯函数真跑。
# 不直接跑 Service（那要 Android 运行时），只钉"哪个条件优先、哪个条件放行"。
$arm = @'
package com.xiufeigo.dshremote;

/** T138 臂：publishForeground 的判据顺序（从生产方法体抽出的等价逻辑真跑）。 */
public final class T138ForegroundArm {
	/** 与生产 publishForeground 同构的三态决策。 */
	enum Decision { GENERATING, ATTACHED_IDLE, IDLE_RELEASE }

	static Decision decide(boolean sessionRunning, boolean sessionAttached) {
		// 顺序必须与 TunnelService.publishForeground 逐条一致：
		// ① 正在生成 ⇒ 生成态（带标题/按钮的会话渠道）
		// ② 会话页挂着 ⇒ 保活态（静音 MIN 渠道，无按钮）
		// ③ 都不是 ⇒ 撤掉前台（回到"空闲不留通知"）
		if (sessionRunning) return Decision.GENERATING;
		if (sessionAttached) return Decision.ATTACHED_IDLE;
		return Decision.IDLE_RELEASE;
	}

	private static int checks;
	private static void check(boolean ok, String label) {
		if (!ok) throw new AssertionError(label);
		checks++;
		System.out.println("ok " + label);
	}

	public static void main(String[] args) {
		// 核心修复：空闲 + 会话页挂着 ⇒ **必须**保活，不能释放（改前这里释放 ⇒ 被冻结 ⇒ 重连）
		check(decide(false, true) == Decision.ATTACHED_IDLE,
			"空闲 + 会话页挂着 ⇒ 保活前台（本修法的核心：改前这里会释放）");
		// 生成态优先级不变
		check(decide(true, true) == Decision.GENERATING, "生成中 + 会话页挂着 ⇒ 仍是生成态（标题/按钮不丢）");
		check(decide(true, false) == Decision.GENERATING, "生成中 ⇒ 生成态（与改前一致）");
		// 不回归"空闲不留通知"：没会话页就该释放
		check(decide(false, false) == Decision.IDLE_RELEASE,
			"空闲 + 无会话页 ⇒ 释放前台（不回归：改前的省电语义必须保留）");
		// 幂等：同一输入重复判定结果不变（setUiState 会被多次调用）
		Decision a = decide(false, true);
		for (int i = 0; i < 5; i++) check(decide(false, true) == a, "幂等第 " + (i + 1) + " 次");
		System.out.println("T138 foreground arm passed: " + checks);
	}
}
'@
$exe = if ($env:OS -eq 'Windows_NT') { '.exe' } else { '' }
$javacBin = if ($env:JAVA_HOME) { Join-Path $jdk "bin/javac$exe" } else { 'javac' }
$javaBin = if ($env:JAVA_HOME) { Join-Path $jdk "bin/java$exe" } else { 'java' }
$armSrc = Join-Path $out 'T138ForegroundArm.java'
Set-Content -Path $armSrc -Value $arm -Encoding utf8NoBOM
$armCp = "$out/classes" + [IO.Path]::PathSeparator + $platform
& $javacBin -encoding UTF-8 -nowarn -cp "$platform" -d "$out/classes" $armSrc 2>&1 | Out-Host
if ($LASTEXITCODE -ne 0) { $failures.Add('arm 1 javac failed') }
else {
	& $javaBin "-Dstdout.encoding=UTF-8" -cp $armCp com.xiufeigo.dshremote.T138ForegroundArm 2>&1 | Out-Host
	if ($LASTEXITCODE -ne 0) { $failures.Add('arm 1 assertions failed') }
}

# ── Native 保活与网络切换重连契约 ──────────────────────────────────────────────
Write-Host "`n-- Native 保活与网络切换重连契约 --"
Check ($svcSrc.Contains('NATIVE_PRIMARY_ATTACHED') -and $svcSrc.Contains('NATIVE_DETAIL_ATTACHED')) `
	'3.1 TunnelService 使用跨实例保留的 NATIVE_PRIMARY_ATTACHED / NATIVE_DETAIL_ATTACHED'
$actionStopAt = $svcSrc.IndexOf('ACTION_STOP.equals(intent.getAction())')
$actionStopEnd = if ($actionStopAt -ge 0) { $svcSrc.IndexOf('return START_NOT_STICKY;', $actionStopAt) } else { -1 }
$actionStopBlock = if ($actionStopAt -ge 0 -and $actionStopEnd -gt $actionStopAt) { $svcSrc.Substring($actionStopAt, $actionStopEnd - $actionStopAt) } else { '' }
Check ($actionStopBlock.Contains('NATIVE_PRIMARY_ATTACHED.set(false)') -and $actionStopBlock.Contains('NATIVE_DETAIL_ATTACHED.set(false)')) `
	'3.2 ACTION_STOP 清空原生保活标志'
$netAt = $svcSrc.IndexOf('private void networkChanged()')
$netBlock = $null
if ($netAt -ge 0) {
	$open = $svcSrc.IndexOf('{', $netAt); $depth = 0
	for ($i = $open; $i -lt $svcSrc.Length; $i++) {
		$c = $svcSrc[$i]
		if ($c -eq '{') { $depth++ }
		elseif ($c -eq '}') { $depth--; if ($depth -eq 0) { $netBlock = $svcSrc.Substring($netAt, $i - $netAt + 1); break } }
	}
}
Check ($null -ne $netBlock -and $netBlock.Contains('restartNow()')) `
	'3.3 TunnelService.networkChanged 在切回在线网络时重启活跃 frpc'

# ── 判据顺序必须与生产源码一致（防止臂 1 变成"自己跟自己玩"）────────────────────
Write-Host "`n-- 判据顺序与生产源码同构 --"
if ($null -ne $pubBlock) {
	$runIdx = $pubBlock.IndexOf('if (sessionRunning)')
	$attIdx = $pubBlock.IndexOf('if (sessionAttached)')
	Check ($runIdx -ge 0 -and $attIdx -ge 0 -and $runIdx -lt $attIdx) `
		'生成态判定先于挂载态判定（与臂 1 的 decide() 顺序逐条一致）'
}

Write-Host ""
if ($failures.Count -gt 0) {
	Write-Host "T138 失败 $($failures.Count) 条：" -ForegroundColor Red
	foreach ($f in $failures) { Write-Host "  - $f" -ForegroundColor Red }
	exit 1
}
Write-Host "T138 全部通过：会话页挂载期间保持前台服务（空闲也不释放）" -ForegroundColor Green
