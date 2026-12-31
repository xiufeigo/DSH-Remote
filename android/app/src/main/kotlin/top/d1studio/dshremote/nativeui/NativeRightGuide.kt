package top.d1studio.dshremote.nativeui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import android.view.KeyEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.CancellationException
import top.d1studio.dshremote.designsystem.*

internal class TerminalLaunch(val shellPath: String?)

internal class RightTerminalLaunches {
	var pending: TerminalLaunch? = null
	var selectedId: String? = null
	var revision by mutableIntStateOf(0)
		private set

	fun request(shell: String?) {
		pending = TerminalLaunch(shell)
		revision++
	}
}

/** Android can route key events to the window before any Compose child has focus. */
@Composable
internal fun BindRightToolShortcuts(
	enabled: Boolean,
	actions: NativeRightActions?,
) {
	val activity = LocalContext.current
	DisposableEffect(activity, enabled, actions) {
		fun bind(value: NativeRightActions?) {
			when (activity) {
				is NativeSessionsActivity -> activity.rightShortcuts = value
				is NativeSessionDetailActivity -> activity.rightShortcuts = value
			}
		}
		if (enabled) bind(actions)
		onDispose { bind(null) }
	}
}

internal fun NativeRightActions.handleShortcut(key: KeyEvent): Boolean {
	if (!key.isCtrlPressed || key.isAltPressed || key.isShiftPressed || key.isMetaPressed) return false
	val kind = when (key.keyCode) {
		KeyEvent.KEYCODE_P -> NativeRightTabKind.FILES
		KeyEvent.KEYCODE_GRAVE -> NativeRightTabKind.TERMINAL
		KeyEvent.KEYCODE_T -> NativeRightTabKind.BROWSER
		else -> return false
	}
	if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) {
		if (kind == NativeRightTabKind.TERMINAL) launches.request(null)
		open(kind, null)
	}
	return true
}

@Composable
internal fun NativeRightPanes(
	split: Boolean,
	modifier: Modifier,
	sessionId: String?,
	initialFraction: Float,
	onResize: (Float) -> Unit,
	pane: @Composable (secondary: Boolean, showSplit: Boolean) -> Unit,
) {
	val dims = DshTheme.dimensions
	val spacing = DshTheme.spacing
	val colors = DshTheme.colors
	val minWidth = with(LocalDensity.current) { dims.rightSplitMinWidth.roundToPx() }
	val splitThreshold = with(LocalDensity.current) { dims.tabletRightPanelDefaultWidth.roundToPx() }
	var enoughRoom by remember { mutableStateOf(false) }
	var showSplit by remember { mutableStateOf(false) }
	var extent by remember { mutableIntStateOf(1) }
	var fraction by remember(sessionId, split) { mutableFloatStateOf(initialFraction) }
	val stacked = split && !enoughRoom
	Layout(modifier = modifier.fillMaxSize().onSizeChanged {
		enoughRoom = it.width >= minWidth
		showSplit = it.width >= splitThreshold
		extent = (if (enoughRoom) it.width else it.height).coerceAtLeast(1)
	}, content = {
		Box(Modifier.fillMaxSize().clipToBounds()) {
			pane(false, showSplit)
		}
		if (split) {
			Box(
				Modifier.fillMaxSize()
					.draggable(
						state = rememberDraggableState { delta ->
							fraction = (fraction + delta / extent).coerceIn(.2f, .8f)
						},
						orientation = if (stacked) Orientation.Vertical else Orientation.Horizontal,
						onDragStopped = { onResize(fraction) },
					)
					.semantics { contentDescription = "调整分栏宽度" },
				contentAlignment = Alignment.Center,
			) {
				val line = if (stacked) Modifier.height(dshHairlineWidth()).fillMaxWidth()
					else Modifier.width(dshHairlineWidth()).fillMaxHeight()
				Spacer(line.background(colors.borderL3))
			}
			Box(Modifier.fillMaxSize().clipToBounds()) {
				pane(true, false)
			}
		}
	}) { children, constraints ->
		val w = constraints.maxWidth
		val h = constraints.maxHeight
		if (!split) {
			val body = children.single().measure(constraints)
			layout(w, h) { body.placeRelative(0, 0) }
		} else {
			val length = if (stacked) h else w
			val divider = spacing.md.roundToPx().coerceAtMost(length)
			val available = length - divider
			val min = (minWidth / 2).coerceAtMost(available / 2)
			val first = (available * fraction).toInt().coerceIn(min, available - min)
			val sizes = listOf(first, divider, available - first)
			val parts = children.mapIndexed { i, child ->
				child.measure(if (stacked) Constraints.fixed(w, sizes[i]) else Constraints.fixed(sizes[i], h))
			}
			layout(w, h) {
				var offset = 0
				parts.forEachIndexed { i, part ->
					if (stacked) part.placeRelative(0, offset) else part.placeRelative(offset, 0)
					offset += sizes[i]
				}
			}
		}
	}
}

@Composable
internal fun NativeRightGuide(
	tools: List<NativePluginRightTabSpec>,
	onListShells: suspend () -> List<NativeTerminalShell>,
	onOpen: (NativeRightTabKind, String?) -> Unit,
	onPlugin: (NativePluginRightTabSpec) -> Unit,
	onBrowse: (() -> Unit)?,
	onCreate: ((String) -> Unit)?,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val spacing = DshTheme.spacing
	var shellMenu by remember { mutableStateOf(false) }
	var moreMenu by remember { mutableStateOf(false) }
	var shells by remember { mutableStateOf<List<NativeTerminalShell>?>(null) }
	LaunchedEffect(shellMenu) {
		if (shellMenu) {
			shells = try {
				onListShells()
			} catch (cancel: CancellationException) {
				throw cancel
			} catch (_: Exception) {
				emptyList()
			}
		}
	}
	// GuideBody.module.css: 24px gutters, 14px gaps, lift the stack by 5%
	// when space permits; on short screens the entire column scrolls.
	Column(
		modifier.background(colors.bgBase)
			.padding(horizontal = spacing.xxxl, vertical = dims.guideEntryGap)
			.layout { measurable, constraints ->
				val child = measurable.measure(constraints.copy(minHeight = 0))
				val height = constraints.maxHeight
				val y = ((height - child.height) / 2 - height / 20).coerceAtLeast(0)
				layout(child.width, height) { child.placeRelative(0, y) }
			}
			.verticalScroll(rememberScrollState()),
		horizontalAlignment = Alignment.CenterHorizontally,
	) {
		DshCompassIcon(colors.guideHeroTint, dims.guideCompassSize)
		Spacer(Modifier.height(dims.guideHeroGap))
		Column(
			modifier = Modifier.widthIn(max = dims.guideCardOfficialMaxWidth).fillMaxWidth(),
			verticalArrangement = Arrangement.spacedBy(dims.guideEntryGap),
		) {
			GuideCard("工作区文件", "Ctrl + P", { onOpen(NativeRightTabKind.FILES, null) }) {
				DshGuideFilesArtwork(dims.guideArtworkSize)
			}
			GuideCard("新建终端", "Ctrl + `", { onOpen(NativeRightTabKind.TERMINAL, null) }, picker = {
				Box {
					DshIconButton(
						contentDesc = "选择终端 Shell",
						onClick = { shellMenu = true },
						tint = colors.labelTertiary,
						iconSize = dims.iconSm,
						containerSize = dims.guideOfficialArtworkSize,
					) { tint, size -> DshChevronDownIcon(tint, size) }
					DshAnchoredPopover(shellMenu, { shellMenu = false }, width = dims.popoverCompactWidth) {
						if (shells == null) DshMenuRow("加载中…", enabled = false, onClick = {})
						else if (shells.isNullOrEmpty()) DshMenuRow("默认终端", onClick = {
							shellMenu = false
							onOpen(NativeRightTabKind.TERMINAL, null)
						})
						shells.orEmpty().forEach { shell ->
							DshMenuRow(shell.name, subtitle = shell.path, onClick = {
								shellMenu = false
								onOpen(NativeRightTabKind.TERMINAL, shell.path)
							}, leadingIcon = { DshApiTerminalIcon(it, dims.iconSm) })
						}
					}
				}
			}) { DshGuideTerminalArtwork(dims.guideArtworkSize) }
			GuideCard("浏览器", "Ctrl + T", { onOpen(NativeRightTabKind.BROWSER, null) }) {
				DshGuideBrowserArtwork(dims.guideArtworkSize)
			}
			GuideCard("时间线", onClick = { onOpen(NativeRightTabKind.TIMELINE, null) }) {
				DshTimelineIcon(colors.labelSecondary, dims.guideArtworkSize)
			}
			GuideCard("会话数据诊断", onClick = { onOpen(NativeRightTabKind.INSPECTOR, null) }) {
				DshCubeIcon(colors.labelTertiary, dims.guideArtworkSize)
			}
			if (onBrowse != null || onCreate != null || tools.isNotEmpty()) Box {
				GuideCard("更多工具", onClick = { moreMenu = true }, selected = moreMenu) {
					DshAppsAddIcon(colors.labelCaption, dims.guideArtworkSize)
				}
				DshAnchoredPopover(
					expanded = moreMenu,
					onDismissRequest = { moreMenu = false },
					width = dims.guideCardOfficialMaxWidth,
					alignEnd = true,
				) {
					Column(Modifier.verticalScroll(rememberScrollState())) {
					if (onBrowse != null) DshMenuRow("浏览更多插件", onClick = {
						moreMenu = false
						onBrowse()
					}, leadingIcon = { DshPluginPinwheelIcon(it, dims.iconMd) })
					if (onCreate != null) DshMenuRow("创建你的插件", onClick = {
						moreMenu = false
						onCreate("创建一个带右侧栏入口的 DSH 插件。")
					}, leadingIcon = { DshPlusIcon(it, dims.iconMd) })
					// The native catalog lists registered tab types, not guide contributions.
					if (tools.isNotEmpty()) DshMenuDivider()
					tools.forEach { tool ->
						DshMenuRow(tool.title, onClick = {
							moreMenu = false
							onPlugin(tool)
						}, leadingIcon = { DshCubeIcon(it, dims.iconMd) })
					}
					}
				}
			}
		}
	}
}

@Composable
private fun GuideCard(
	title: String,
	shortcut: String? = null,
	onClick: () -> Unit,
	picker: (@Composable () -> Unit)? = null,
	selected: Boolean = false,
	icon: @Composable () -> Unit,
) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val shape = DshTheme.shapes.xl
	val minForShortcut = with(LocalDensity.current) { dims.popoverNarrowWidth.roundToPx() }
	var compact by remember { mutableStateOf(false) }
	Row(
		modifier = Modifier.fillMaxWidth().heightIn(min = dims.guideCardMinHeight)
			.onSizeChanged { compact = it.width < minForShortcut }
			.clip(shape).background(if (selected) colors.interactiveBgHover else colors.bgLayer1)
			.border(dshHairlineWidth(), colors.borderL3, shape)
			.clickable(role = Role.Button, onClick = onClick)
			.padding(horizontal = dims.guideCardPadH, vertical = dims.guideCardPadV),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Box(Modifier.size(dims.guideOfficialArtworkSize), contentAlignment = Alignment.Center) { icon() }
		Spacer(Modifier.width(dims.guideEntryGap))
		Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
			BasicText(title, modifier = Modifier.weight(1f, fill = false), style = DshTheme.typography.body14(colors.labelPrimary),
				maxLines = 1, overflow = TextOverflow.Ellipsis)
			picker?.invoke()
		}
		if (shortcut != null && !compact) {
			BasicText(shortcut, style = DshTheme.typography.caption12(colors.labelTertiary), maxLines = 1)
		}
	}
}
