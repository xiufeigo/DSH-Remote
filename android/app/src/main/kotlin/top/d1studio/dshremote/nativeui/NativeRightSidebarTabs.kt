package top.d1studio.dshremote.nativeui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import top.d1studio.dshremote.designsystem.DshAnchoredPopover
import top.d1studio.dshremote.designsystem.DshBackIcon
import top.d1studio.dshremote.designsystem.DshButton
import top.d1studio.dshremote.designsystem.DshButtonSize
import top.d1studio.dshremote.designsystem.DshButtonVariant
import top.d1studio.dshremote.designsystem.DshChevronRightIcon
import top.d1studio.dshremote.designsystem.DshCloseIcon
import top.d1studio.dshremote.designsystem.DshEditIcon
import top.d1studio.dshremote.designsystem.DshGlobeIcon
import top.d1studio.dshremote.designsystem.DshHairlineDivider
import top.d1studio.dshremote.designsystem.DshIconButton
import top.d1studio.dshremote.designsystem.DshInteractiveTerminalViewport
import top.d1studio.dshremote.designsystem.DshMenuRow
import top.d1studio.dshremote.designsystem.DshMenuSectionHeader
import top.d1studio.dshremote.designsystem.DshPlusIcon
import top.d1studio.dshremote.designsystem.DshRefreshIcon
import top.d1studio.dshremote.designsystem.DshRemoteBrowserViewport
import top.d1studio.dshremote.designsystem.DshSpinningArc
import top.d1studio.dshremote.designsystem.DshStatusDot
import top.d1studio.dshremote.designsystem.DshSurfaceCard
import top.d1studio.dshremote.designsystem.DshSurfaceCardVariant
import top.d1studio.dshremote.designsystem.DshTerminalIcon
import top.d1studio.dshremote.designsystem.DshTextField
import top.d1studio.dshremote.designsystem.DshTheme
import top.d1studio.dshremote.designsystem.dshHairlineWidth
import java.util.UUID

/**
 * 100% pure-Kotlin interactive remote terminal (Plan B) inside the Right Sidebar tab bar.
 * Mirrors official 0.4.0-rc.1 `ui-sidebar-terminal`: zero bottom chat input box,
 * full-viewport Canvas grid with CJK double-width support, blinking cursor, dynamic resize,
 * direct tap-to-type IME bridge, and a compact touch auxiliary key strip.
 */
@Composable
internal fun NativeTerminalTabPane(
	sessionId: String?,
	launches: RightTerminalLaunches,
	codeFontSizeSp: Int,
	onListTerminals: suspend () -> List<NativeTerminalInfo>,
	onListShells: suspend () -> List<NativeTerminalShell>,
	onCreateTerminal: suspend (id: String, cols: Int, rows: Int, shellPath: String?) -> NativeTerminalInfo,
	onCloseTerminal: suspend (id: String) -> Boolean,
	onAttachTerminal: (terminalId: String) -> NativeTerminalConnection?,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val context = LocalContext.current
	val scope = rememberCoroutineScope()

	val terminals = remember(sessionId) { mutableStateListOf<NativeTerminalInfo>() }
	var shells by remember(sessionId) { mutableStateOf<List<NativeTerminalShell>>(emptyList()) }
	var activeId by remember(sessionId) { mutableStateOf<String?>(null) }
	LaunchedEffect(activeId) { if (activeId != null) launches.selectedId = activeId }
	var loading by remember(sessionId) { mutableStateOf(true) }
	var errorMsg by remember(sessionId) { mutableStateOf<String?>(null) }
	var closing by remember(sessionId) { mutableStateOf<String?>(null) }
	var closeFailed by remember(sessionId) { mutableStateOf(false) }
	var connected by remember { mutableStateOf(false) }
	var shellMenuOpen by remember { mutableStateOf(false) }
	var connRef by remember { mutableStateOf<NativeTerminalConnection?>(null) }
	var measuredCols by remember { mutableIntStateOf(80) }
	var measuredRows by remember { mutableIntStateOf(24) }
	var scrollOffsetRows by remember(activeId) { mutableIntStateOf(0) }
	var focusSignal by remember { mutableIntStateOf(0) }
	var ctrlArmed by remember { mutableStateOf(false) }
	var altArmed by remember { mutableStateOf(false) }

	val buffer = remember(activeId) { NativeAnsiTerminalBuffer(cols = measuredCols, rows = measuredRows) }
	var renderRevision by remember(activeId) { mutableIntStateOf(0) }
	val snapshot = remember(buffer, renderRevision, scrollOffsetRows) {
		buffer.renderFrameSnapshot(scrollOffsetRows)
	}

	fun bumpRender() {
		renderRevision += 1
	}

	fun spawnNew(shellPath: String? = null) {
		if (sessionId == null) return
		scope.launch {
			loading = true
			errorMsg = null
			try {
				val info = onCreateTerminal(UUID.randomUUID().toString(), measuredCols, measuredRows, shellPath)
				if (terminals.none { it.id == info.id }) terminals += info
				activeId = info.id
				loading = false
			} catch (error: Exception) {
				loading = false
				errorMsg = error.message?.takeIf { it.isNotBlank() } ?: "无法创建远程终端"
			}
		}
	}

	val pending = launches.pending
	LaunchedEffect(sessionId, launches.revision) {
		if (sessionId == null) {
			loading = false
			errorMsg = "请先打开一个会话"
			return@LaunchedEffect
		}
		loading = true
		errorMsg = null
		try {
			val existing = onListTerminals()
			val discoveredShells = onListShells()
			shells = discoveredShells
			terminals.clear()
			terminals.addAll(existing)
			if (pending == null && existing.isNotEmpty()) {
				activeId = existing.firstOrNull { it.id == launches.selectedId }?.id ?: existing.first().id
				loading = false
			} else {
				val info = onCreateTerminal(UUID.randomUUID().toString(), measuredCols, measuredRows, pending?.shellPath)
				terminals += info
				activeId = info.id
				loading = false
			}
		} catch (cancel: kotlinx.coroutines.CancellationException) {
			throw cancel
		} catch (error: Exception) {
			loading = false
			errorMsg = error.message?.takeIf { it.isNotBlank() } ?: "当前主机暂不支持远程终端"
		} finally {
			if (pending === launches.pending) launches.pending = null
		}
	}

	DisposableEffect(sessionId, activeId) {
		val id = activeId
		if (sessionId == null || id == null) {
			connected = false
			return@DisposableEffect onDispose {}
		}
		val conn = onAttachTerminal(id)
		connRef = conn
		if (conn == null) {
			connected = false
			errorMsg = "无法建立终端实时连接"
			return@DisposableEffect onDispose {}
		}
		conn.resize(measuredCols, measuredRows)
		val job = scope.launch {
			conn.frames.collect { frame ->
				when (frame) {
					is NativeTerminalFrame.Snapshot -> {
						connected = true
						errorMsg = null
						buffer.resize(frame.info.cols, frame.info.rows)
						buffer.resetAndLoad(frame.screen)
						if (measuredCols != frame.info.cols || measuredRows != frame.info.rows) {
							buffer.resize(measuredCols, measuredRows)
							conn.resize(measuredCols, measuredRows)
						}
						scrollOffsetRows = 0
						bumpRender()
					}
					is NativeTerminalFrame.Output -> {
						connected = true
						buffer.append(frame.data)
						if (scrollOffsetRows == 0) bumpRender()
					}
					is NativeTerminalFrame.State -> {
						val idx = terminals.indexOfFirst { it.id == frame.info.id }
						if (idx >= 0) terminals[idx] = frame.info
					}
					is NativeTerminalFrame.Error -> {
						connected = false
						if (frame.code != "stream-closed") errorMsg = frame.message
					}
					is NativeTerminalFrame.Ack -> { /* ok */ }
				}
			}
		}
		onDispose {
			job.cancel()
			conn.disconnect()
			if (connRef === conn) connRef = null
		}
	}

	val activeInfo = terminals.firstOrNull { it.id == activeId }

	Column(modifier = modifier.fillMaxSize().background(colors.bgBase)) {
		// Terminal instance bar
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.padding(horizontal = spacing.sm, vertical = spacing.xs),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.xs),
		) {
			Row(
				modifier = Modifier
					.weight(1f)
					.horizontalScroll(rememberScrollState()),
				horizontalArrangement = Arrangement.spacedBy(spacing.xs),
				verticalAlignment = Alignment.CenterVertically,
			) {
				terminals.forEach { term ->
					val sel = term.id == activeId
					Row(
						modifier = Modifier
							.heightIn(min = dims.rightTabHeight)
							.clip(shapes.sm)
							.background(if (sel) colors.selectorBg else colors.transparent)
							.border(
								dshHairlineWidth(),
								if (sel) colors.borderL3 else colors.transparent,
								shapes.sm,
							)
							.clickable { activeId = term.id }
							.padding(horizontal = spacing.sm, vertical = spacing.xs),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.xs),
					) {
						DshStatusDot(
							color = if (term.state == "running") colors.stateSuccessPrimary else colors.labelCaption,
							size = dims.smallDotSize,
						)
						BasicText(
							text = term.title,
							style = typography.captionStrong12(if (sel) colors.labelPrimary else colors.labelSecondary),
							maxLines = 1,
						)
						DshIconButton(
							contentDesc = "关闭终端",
							enabled = closing == null,
							onClick = {
								closing = term.id
								closeFailed = false
								scope.launch {
									try {
										if (onCloseTerminal(term.id)) {
											terminals.removeAll { it.id == term.id }
											if (activeId == term.id) activeId = terminals.firstOrNull()?.id
										} else closeFailed = true
									} catch (cancel: kotlinx.coroutines.CancellationException) {
										throw cancel
									} catch (_: Exception) {
										closeFailed = true
									} finally {
										closing = null
									}
								}
							},
							tint = colors.labelTertiary,
							iconSize = dims.iconXs,
							containerSize = dims.attachmentRemoveBadgeSize,
						) { tint, size -> DshCloseIcon(tint, size) }
					}
				}
			}
			DshIconButton(
				contentDesc = "唤起键盘",
				enabled = connected,
				onClick = { focusSignal += 1 },
				tint = colors.labelSecondary,
				iconSize = dims.iconSm,
				containerSize = dims.sidebarActionButtonSize,
			) { tint, size -> DshEditIcon(tint, size) }
			Box {
				DshIconButton(
					contentDesc = "新建终端",
					onClick = {
						if (shells.size > 1) shellMenuOpen = true else spawnNew(shells.firstOrNull()?.path)
					},
					tint = colors.labelSecondary,
					iconSize = dims.iconSm,
					containerSize = dims.sidebarActionButtonSize,
				) { tint, size -> DshPlusIcon(tint, size) }
				DshAnchoredPopover(
					expanded = shellMenuOpen,
					onDismissRequest = { shellMenuOpen = false },
					width = dims.popoverNarrowWidth,
					alignEnd = true,
				) {
					DshMenuSectionHeader("选择 Shell")
					shells.forEach { s ->
						DshMenuRow(
							label = s.name,
							subtitle = s.path,
							onClick = {
								shellMenuOpen = false
								spawnNew(s.path)
							},
						)
					}
				}
			}
		}

		if (closeFailed) BasicText(
			"未能确认终端已关闭，请重试", style = typography.caption12(colors.stateErrorPrimary),
			modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.xxs),
		)
		activeInfo?.cwd?.takeIf { it.isNotBlank() }?.let { cwd ->
			BasicText(
				text = cwd,
				style = typography.micro10(colors.labelTertiary),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.xxs),
			)
		}
		DshHairlineDivider(color = colors.borderL2)

		// Pure-Kotlin interactive terminal viewport (matches official bgBase + labelPrimary)
		Box(
			modifier = Modifier
				.weight(1f)
				.fillMaxWidth()
				.background(colors.bgBase),
		) {
			when {
				loading && activeId == null -> {
					Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
						Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
							DshSpinningArc(color = colors.labelSecondary, size = dims.iconSm)
							BasicText("正在启动远程终端…", style = typography.secondary13(colors.labelSecondary))
						}
					}
				}
				errorMsg != null && !connected -> {
					Box(modifier = Modifier.fillMaxSize().padding(spacing.lg), contentAlignment = Alignment.Center) {
						DshSurfaceCard(variant = DshSurfaceCardVariant.Error, contentPadding = spacing.lg) {
							BasicText(errorMsg.orEmpty(), style = typography.secondary13(colors.stateErrorPrimary))
							Spacer(Modifier.height(spacing.sm))
							DshButton(label = "重试", variant = DshButtonVariant.Outline, size = DshButtonSize.Sm, onClick = { spawnNew() })
						}
					}
				}
				terminals.isEmpty() -> {
					Box(modifier = Modifier.fillMaxSize().padding(spacing.lg), contentAlignment = Alignment.Center) {
						Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
							DshTerminalIcon(colors.labelCaption, dims.iconBrandWidth)
							BasicText("暂无活动终端", style = typography.secondary13(colors.labelSecondary))
							DshButton(label = "新建终端", variant = DshButtonVariant.Primary, size = DshButtonSize.Sm, onClick = { spawnNew() })
						}
					}
				}
				else -> {
					DshInteractiveTerminalViewport(
						snapshot = snapshot,
						fontSizeSp = codeFontSizeSp,
						enabled = connected,
						focusSignal = focusSignal,
						ctrlArmed = ctrlArmed,
						altArmed = altArmed,
						onConsumeModifiers = {
							ctrlArmed = false
							altArmed = false
						},
						onSendData = { seq -> connRef?.write(seq, typed = true) },
						onResize = { newCols, newRows ->
							if (newCols != measuredCols || newRows != measuredRows) {
								measuredCols = newCols
								measuredRows = newRows
								buffer.resize(newCols, newRows)
								connRef?.resize(newCols, newRows)
								bumpRender()
							}
						},
						onScrollDeltaRows = { deltaLines ->
							scrollOffsetRows = (scrollOffsetRows + deltaLines).coerceIn(0, buffer.scrollbackCount)
						},
						onScrollToBottom = {
							scrollOffsetRows = 0
							bumpRender()
						},
					)
				}
			}
		}

		DshHairlineDivider(color = colors.borderL2)

		// Compact touch auxiliary key bar (NO bottom chat input box!)
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.horizontalScroll(rememberScrollState())
				.padding(horizontal = spacing.sm, vertical = spacing.xs),
			horizontalArrangement = Arrangement.spacedBy(spacing.xs),
			verticalAlignment = Alignment.CenterVertically,
		) {
			TerminalKeyPill("ESC", enabled = connected) { connRef?.write("\u001b", typed = true) }
			TerminalKeyPill("TAB", enabled = connected) { connRef?.write("\t", typed = true) }
			TerminalKeyPill("CTRL", enabled = connected, active = ctrlArmed) { ctrlArmed = !ctrlArmed }
			TerminalKeyPill("ALT", enabled = connected, active = altArmed) { altArmed = !altArmed }
			TerminalKeyPill("CTRL+C", enabled = connected) { connRef?.write("\u0003", typed = true) }
			TerminalKeyPill("CTRL+D", enabled = connected) { connRef?.write("\u0004", typed = true) }
			TerminalKeyPill("↑", enabled = connected) {
				connRef?.write(if (buffer.applicationCursorKeys) "\u001bOA" else "\u001b[A", typed = true)
			}
			TerminalKeyPill("↓", enabled = connected) {
				connRef?.write(if (buffer.applicationCursorKeys) "\u001bOB" else "\u001b[B", typed = true)
			}
			TerminalKeyPill("←", enabled = connected) {
				connRef?.write(if (buffer.applicationCursorKeys) "\u001bOD" else "\u001b[D", typed = true)
			}
			TerminalKeyPill("→", enabled = connected) {
				connRef?.write(if (buffer.applicationCursorKeys) "\u001bOC" else "\u001b[C", typed = true)
			}
			TerminalKeyPill("粘贴", enabled = connected) {
				val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
				val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
				if (clip.isNotEmpty()) {
					val payload = if (buffer.bracketedPasteMode) "\u001b[200~$clip\u001b[201~" else clip
					connRef?.write(payload, typed = true)
				}
			}
		}
	}
}

@Composable
private fun TerminalKeyPill(
	label: String,
	enabled: Boolean,
	active: Boolean = false,
	onClick: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	Box(
		modifier = Modifier
			.clip(shapes.xs)
			.background(if (active) colors.brandPrimary else colors.selectorBg)
			.border(dshHairlineWidth(), if (active) colors.brandPrimary else colors.borderL2, shapes.xs)
			.clickable(enabled = enabled, onClick = onClick)
			.padding(horizontal = spacing.sm, vertical = spacing.xxs),
	) {
		BasicText(
			text = label,
			style = typography.microStrong11(if (active) colors.labelInverted else colors.labelSecondary),
		)
	}
}

/** Validates an inline browser address using official 0.4.0-rc.1 `ui-sidebar-browser` rules. */
internal fun validateInlineBrowserUrl(rawInput: String, gatewayOrigin: String?): Pair<String?, String?> {
	val trimmed = rawInput.trim()
	if (trimmed.isEmpty()) return null to "请输入地址。"
	if (trimmed.length > 2048) return null to "这个地址无效或过长。"
	val withScheme = if (trimmed.contains("://")) {
		trimmed
	} else {
		val lower = trimmed.lowercase()
		val isLocal = lower.startsWith("localhost") || lower.startsWith("127.0.0.1") || lower.startsWith("10.") ||
			lower.startsWith("192.168.") || lower.startsWith("172.")
		if (isLocal) "http://$trimmed" else "https://$trimmed"
	}
	val uri = runCatching { Uri.parse(withScheme) }.getOrNull() ?: return null to "这个地址无效或过长。"
	val scheme = uri.scheme?.lowercase()
	if (scheme != "http" && scheme != "https") {
		return null to "只支持 HTTP 和 HTTPS 地址；本地文件请使用文件预览。"
	}
	if (!uri.userInfo.isNullOrEmpty()) {
		return null to "地址不能包含用户名或密码。"
	}
	val host = uri.host
	if (host.isNullOrBlank()) return null to "这个地址无效或过长。"
	if (!gatewayOrigin.isNullOrBlank()) {
		val gw = runCatching { Uri.parse(gatewayOrigin) }.getOrNull()
		if (gw != null && gw.host.equals(host, ignoreCase = true) && gw.scheme.equals(scheme, ignoreCase = true) &&
			effectivePort(gw) == effectivePort(uri)
		) {
			return null to "不能在嵌入浏览器中打开 DSH 应用自身。"
		}
	}
	return withScheme to null
}

private fun effectivePort(uri: Uri): Int = when {
	uri.port > 0 -> uri.port
	uri.scheme.equals("https", ignoreCase = true) -> 443
	else -> 80
}

/**
 * Pure Kotlin true remote browser pane (`/__dshr_browser__/ws` over headless Chromium CDP).
 * Zero Android local WebView — every page runs on the host computer's network!
 */
@Composable
internal fun NativeBrowserTabPane(
	gatewayOrigin: String?,
	client: NativeRemoteBrowserClient?,
	recentUrls: List<String> = emptyList(),
	onTitleChange: (String) -> Unit = {},
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val context = LocalContext.current

	val browserState = client?.state?.collectAsState()?.value

	var addressDraft by remember { mutableStateOf("") }
	var validationError by remember { mutableStateOf<String?>(null) }
	var hasRequestedNavigation by remember(client) { mutableStateOf(!browserState?.currentUrl.isNullOrBlank()) }
	var keyboardFocusSignal by remember { mutableIntStateOf(0) }

	LaunchedEffect(browserState?.currentUrl) {
		val remoteUrl = browserState?.currentUrl.orEmpty()
		if (remoteUrl.isNotBlank()) addressDraft = remoteUrl
	}
	LaunchedEffect(browserState?.pageTitle) {
		val pageTitle = browserState?.pageTitle.orEmpty().trim()
		if (pageTitle.isNotBlank()) onTitleChange(pageTitle)
	}

	fun navigate(raw: String) {
		val (validUrl, err) = validateInlineBrowserUrl(raw, gatewayOrigin)
		if (validUrl == null) {
			validationError = err
			return
		}
		validationError = null
		addressDraft = validUrl
		hasRequestedNavigation = true
		client?.navigate(validUrl)
	}

	val phase = browserState?.phase ?: NativeRemoteBrowserPhase.ERROR
	val isReady = phase == NativeRemoteBrowserPhase.READY

	Column(modifier = modifier.fillMaxSize().background(colors.bgBase)) {
		// Official 38dp browser toolbar
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.heightIn(min = dims.browserToolbarHeight)
				.padding(horizontal = spacing.sm, vertical = spacing.xs),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.xs),
		) {
			DshIconButton(
				contentDesc = "后退",
				enabled = isReady && browserState?.canGoBack == true,
				onClick = { client?.goBack() },
				tint = if (browserState?.canGoBack == true) colors.labelSecondary else colors.labelCaption,
				iconSize = dims.iconSm,
				containerSize = dims.sidebarActionButtonSize,
			) { tint, size -> DshBackIcon(tint, size) }
			DshIconButton(
				contentDesc = "前进",
				enabled = isReady && browserState?.canGoForward == true,
				onClick = { client?.goForward() },
				tint = if (browserState?.canGoForward == true) colors.labelSecondary else colors.labelCaption,
				iconSize = dims.iconSm,
				containerSize = dims.sidebarActionButtonSize,
			) { tint, size -> DshChevronRightIcon(tint, size) }
			DshIconButton(
				contentDesc = "刷新",
				enabled = isReady && hasRequestedNavigation,
				onClick = { client?.reload() },
				tint = colors.labelSecondary,
				iconSize = dims.iconSm,
				containerSize = dims.sidebarActionButtonSize,
			) { tint, size -> DshRefreshIcon(tint, size) }
			DshTextField(
				value = addressDraft,
				onValueChange = { addressDraft = it },
				placeholder = "输入 HTTP(S) 地址（服务端访问）",
				compact = true,
				imeAction = ImeAction.Go,
				modifier = Modifier.weight(1f),
			)
			DshButton(
				label = "前往",
				variant = DshButtonVariant.Primary,
				size = DshButtonSize.Sm,
				enabled = isReady,
				onClick = { navigate(addressDraft) },
			)
			DshIconButton(
				contentDesc = "唤起键盘",
				enabled = isReady && hasRequestedNavigation,
				onClick = { keyboardFocusSignal += 1 },
				tint = colors.labelSecondary,
				iconSize = dims.iconSm,
				containerSize = dims.sidebarActionButtonSize,
			) { tint, size -> DshEditIcon(tint, size) }
			if (browserState?.currentUrl?.isNotBlank() == true) {
				DshIconButton(
					contentDesc = "在系统浏览器中打开",
					onClick = {
						val u = browserState.currentUrl
						runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) }
					},
					tint = colors.labelSecondary,
					iconSize = dims.iconSm,
					containerSize = dims.sidebarActionButtonSize,
				) { tint, size -> DshGlobeIcon(tint, size) }
			}
		}

		if (browserState?.isLoading == true) {
			Box(modifier = Modifier.fillMaxWidth().height(dims.uploadProgressHeight).background(colors.selectorBg)) {
				Box(
					modifier = Modifier
						.fillMaxWidth(0.65f)
						.height(dims.uploadProgressHeight)
						.background(colors.brandPrimary),
				)
			}
		} else {
			DshHairlineDivider(color = colors.borderL2)
		}

		val bannerError = validationError ?: browserState?.errorMessage?.takeIf { isReady }
		bannerError?.let { err ->
			BasicText(
				text = err,
				style = typography.caption12(colors.stateErrorPrimary),
				modifier = Modifier
					.fillMaxWidth()
					.background(colors.stateErrorSurface)
					.padding(horizontal = spacing.md, vertical = spacing.xs),
			)
		}

		when {
			client == null -> {
				Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(spacing.xl), contentAlignment = Alignment.Center) {
					BasicText("请先连接服务器后再打开远程浏览器。", style = typography.secondary13(colors.labelSecondary))
				}
			}
			phase == NativeRemoteBrowserPhase.CONNECTING -> {
				Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
					Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
						DshSpinningArc(color = colors.labelSecondary, size = dims.iconSm)
						BasicText("正在连接服务端浏览器…", style = typography.secondary13(colors.labelSecondary))
					}
				}
			}
			phase == NativeRemoteBrowserPhase.GATEWAY_UPGRADE_NEEDED -> {
				Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(spacing.xl), contentAlignment = Alignment.Center) {
					DshSurfaceCard(
						modifier = Modifier.widthIn(max = dims.guideCardMaxWidth),
						variant = DshSurfaceCardVariant.Notice,
						contentPadding = spacing.xl,
					) {
						DshGlobeIcon(colors.stateBusinessPrimary, dims.iconXl)
						Spacer(Modifier.height(spacing.sm))
						BasicText("服务端网关尚未加载远程浏览器通道", style = typography.bodyStrong14(colors.labelPrimary))
						Spacer(Modifier.height(spacing.xs))
						BasicText(
							"请在电脑端 DSH「设置 → 插件 → DSH Remote」点击「重启网关」，重启后即可在平板直接访问服务端本机 localhost 与内网网页。",
							style = typography.caption12(colors.labelSecondary),
						)
						Spacer(Modifier.height(spacing.md))
						DshButton(
							label = "重新连接",
							variant = DshButtonVariant.Primary,
							size = DshButtonSize.Sm,
							onClick = { client.connect() },
						)
					}
				}
			}
			phase == NativeRemoteBrowserPhase.BROWSER_UNAVAILABLE -> {
				Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(spacing.xl), contentAlignment = Alignment.Center) {
					DshSurfaceCard(
						modifier = Modifier.widthIn(max = dims.guideCardMaxWidth),
						variant = DshSurfaceCardVariant.Error,
						contentPadding = spacing.xl,
					) {
						BasicText("服务端未检测到 Edge 或 Chrome", style = typography.bodyStrong14(colors.stateErrorPrimary))
						Spacer(Modifier.height(spacing.xs))
						BasicText(
							browserState?.errorMessage ?: "请在电脑端安装 Microsoft Edge 或 Google Chrome 后重试。",
							style = typography.caption12(colors.labelSecondary),
						)
					}
				}
			}
			phase == NativeRemoteBrowserPhase.ERROR -> {
				Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(spacing.xl), contentAlignment = Alignment.Center) {
					DshSurfaceCard(
						modifier = Modifier.widthIn(max = dims.guideCardMaxWidth),
						variant = DshSurfaceCardVariant.Error,
						contentPadding = spacing.xl,
					) {
						BasicText(
							browserState?.errorMessage ?: "远程浏览器连接失败",
							style = typography.secondary13(colors.stateErrorPrimary),
						)
						Spacer(Modifier.height(spacing.md))
						DshButton(
							label = "重新连接",
							variant = DshButtonVariant.Outline,
							size = DshButtonSize.Sm,
							onClick = { client.connect() },
						)
					}
				}
			}
			!hasRequestedNavigation && browserState?.currentUrl.isNullOrBlank() -> {
				Box(
					modifier = Modifier.weight(1f).fillMaxWidth().padding(spacing.xl),
					contentAlignment = Alignment.Center,
				) {
					Column(
						modifier = Modifier.widthIn(max = dims.guideCardMaxWidth),
						horizontalAlignment = Alignment.CenterHorizontally,
						verticalArrangement = Arrangement.spacedBy(spacing.md),
					) {
						DshGlobeIcon(colors.labelCaption, dims.guideCompassSize)
						BasicText(
							text = "输入 HTTP(S) 地址，在服务端浏览器中打开",
							style = typography.secondary13(colors.labelSecondary),
						)
						browserState?.browserName?.let { name ->
							BasicText(
								text = "已连接服务端 $name（支持 localhost / 内网）",
								style = typography.micro11(colors.labelTertiary),
							)
						}
						if (recentUrls.isNotEmpty()) {
							Column(
								modifier = Modifier.fillMaxWidth(),
								verticalArrangement = Arrangement.spacedBy(spacing.xs),
							) {
								recentUrls.take(4).forEach { url ->
									Row(
										modifier = Modifier
											.fillMaxWidth()
											.clip(shapes.sm)
											.background(colors.selectorBg)
											.clickable { navigate(url) }
											.padding(horizontal = spacing.md, vertical = spacing.sm),
									) {
										BasicText(
											text = url,
											style = typography.caption12(colors.labelLink),
											maxLines = 1,
											overflow = TextOverflow.Ellipsis,
										)
									}
								}
							}
						}
					}
				}
			}
			else -> {
				DshRemoteBrowserViewport(
					frameBitmap = browserState?.frameBitmap,
					remoteWidth = browserState?.frameWidth ?: 640,
					remoteHeight = browserState?.frameHeight ?: 720,
					keyboardFocusSignal = keyboardFocusSignal,
					onViewportSize = { w, h, dpr -> client.setViewport(w, h, dpr) },
					onClickAt = { x, y -> client.clickAt(x, y) },
					onScrollWheel = { x, y, dx, dy -> client.scrollWheel(x, y, dx, dy) },
					onSendText = { txt -> client.sendText(txt) },
					onSendKey = { k, c, vk -> client.sendKey(k, c, vk) },
					modifier = Modifier.weight(1f).fillMaxWidth(),
				)
			}
		}
	}
}
