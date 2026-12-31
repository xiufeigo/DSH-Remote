package com.xiufeigo.dshremote.nativeui

import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.xiufeigo.dshremote.designsystem.DshAnchoredPopover
import com.xiufeigo.dshremote.designsystem.DshBackIcon
import com.xiufeigo.dshremote.designsystem.DshButton
import com.xiufeigo.dshremote.designsystem.DshButtonSize
import com.xiufeigo.dshremote.designsystem.DshButtonVariant
import com.xiufeigo.dshremote.designsystem.DshChevronDownIcon
import com.xiufeigo.dshremote.designsystem.DshClockIcon
import com.xiufeigo.dshremote.designsystem.DshCloseFillIcon
import com.xiufeigo.dshremote.designsystem.DshCollapsedSidebarLeadingControls
import com.xiufeigo.dshremote.designsystem.DshHairlineDivider
import com.xiufeigo.dshremote.designsystem.DshIconButton
import com.xiufeigo.dshremote.designsystem.DshMenuDivider
import com.xiufeigo.dshremote.designsystem.DshMenuRow
import com.xiufeigo.dshremote.designsystem.DshModalDialog
import com.xiufeigo.dshremote.designsystem.DshMoreIcon
import com.xiufeigo.dshremote.designsystem.DshPluginArtworkIcon
import com.xiufeigo.dshremote.designsystem.DshPlusIcon
import com.xiufeigo.dshremote.designsystem.DshRefreshIcon
import com.xiufeigo.dshremote.designsystem.DshScheduleEmptyIllustration
import com.xiufeigo.dshremote.designsystem.DshSearchIcon
import com.xiufeigo.dshremote.designsystem.DshSegmentedControl
import com.xiufeigo.dshremote.designsystem.DshSidebarToggleIcon
import com.xiufeigo.dshremote.designsystem.DshSpinningArc
import com.xiufeigo.dshremote.designsystem.DshSurfaceCard
import com.xiufeigo.dshremote.designsystem.DshSurfaceCardVariant
import com.xiufeigo.dshremote.designsystem.DshSwitch
import com.xiufeigo.dshremote.designsystem.DshTextField
import com.xiufeigo.dshremote.designsystem.DshTheme
import com.xiufeigo.dshremote.designsystem.DshToast
import com.xiufeigo.dshremote.designsystem.DshTrashIcon
import com.xiufeigo.dshremote.designsystem.LocalDshGlassBackdrop
import com.xiufeigo.dshremote.designsystem.dshHairlineWidth
import com.xiufeigo.dshremote.glassspike.glassBackdropSource
import com.xiufeigo.dshremote.glassspike.rememberGlassBackdropState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val PLUGIN_GROUP_FOLD_THRESHOLD = 6

/** Official 0.4.0-rc.1 `packages/util/official-bundles/src/plugin-manager.ts`. */
private val HIDDEN_PLUGIN_BUNDLES = setOf(
	"@deepseek-ai/dsh-base",
	"@deepseek-ai/dsh-web-app",
	"@deepseek-ai/dsh-desktop-host",
	"@deepseek-ai/dsh-headless",
	"@deepseek-ai/dsh-sdk-app",
	"@deepseek-ai/dsh-sdk-preset",
	"@deepseek-ai/dsh-acp-app",
	"@deepseek-ai/dsh-sdk-minimal",
	"@deepseek-ai/dsh-cua-mcp",
	"@deepseek-ai/dsh-experimental-tool-worktree",
	"@deepseek-ai/dsh-client-ui-exec-host",
)

private val DESKTOP_ONLY_PLUGIN_BUNDLES = setOf(
	"@deepseek-ai/dsh-office-frame-forwarding-bundle",
)

private val EXPERIMENTAL_PLUGIN_BUNDLES = setOf(
	"@deepseek-ai/dsh-timeline",
	"@deepseek-ai/dsh-experimental-terminal-bundle",
	"@deepseek-ai/dsh-experimental-voice-input-bundle",
	"@deepseek-ai/dsh-read-aloud-bundle",
	"@deepseek-ai/dsh-experimental-auto-review",
	"@deepseek-ai/dsh-experimental-inspector-profile",
	"@deepseek-ai/dsh-experimental-forge-bundle",
	"@deepseek-ai/dsh-experimental-tool-worktree",
	"@deepseek-ai/dsh-experimental-cot-translation-bundle",
	"@deepseek-ai/dsh-experimental-session-search",
	"@deepseek-ai/dsh-experimental-session-titles-bundle",
	"@deepseek-ai/dsh-experimental-badge-skill-bundle",
	"@deepseek-ai/dsh-experimental-plugin-market-bundle",
	"@deepseek-ai/dsh-experimental-liveshare",
	"@deepseek-ai/dsh-session-auto-resume",
	"@deepseek-ai/dsh-client-ui-connectors",
	"@deepseek-ai/dsh-client-ui-exec-host",
	"@deepseek-ai/dsh-office-frame-forwarding-bundle",
)

private fun listedInOfficialPlugins(bundle: NativePluginBundleInfo, desktop: Boolean = false): Boolean {
	if (bundle.name in HIDDEN_PLUGIN_BUNDLES || (!desktop && bundle.name in DESKTOP_ONLY_PLUGIN_BUNDLES)) return false
	if (!bundle.listedByDefault && !bundle.enabled && !bundle.installed && bundle.errorCode == null) return false
	return bundle.official || bundle.installed || bundle.errorCode != null
}

private data class ScheduleRecommendation(
	val key: String,
	val title: String,
	val description: String,
	val schedule: String,
	val prompt: String,
)

/** Official 0.4.0-rc.1 `packages/client/ui-schedule/src/client/recommendation-locales.ts` (zh). */
private val officialScheduleRecommendations = listOf(
	ScheduleRecommendation(
		key = "dailyBrief",
		title = "每日简报",
		description = "汇总工作区最近的变化和待跟进的事，列出今天先做什么。",
		schedule = "工作日 9:00",
		prompt = "创建一个名为「每日简报」的自动化任务：每个工作日 9:00 查看当前工作区过去 24 小时的变化，列出需要我跟进的事和今天先做的事；工作区是代码仓库时，也看新提交、待我评审的 PR 和失败的 CI。",
	),
	ScheduleRecommendation(
		key = "weeklyReview",
		title = "每周回顾",
		description = "回顾自己这周在工作区做的事，列出没收尾的事和下周先做什么。",
		schedule = "周五 16:00",
		prompt = "创建一个名为「每周回顾」的自动化任务：每周五 16:00 回顾我这一周在当前工作区做了什么，列出还没收尾的事和下周先做的事；工作区是代码仓库时，只看我这周的提交，以及我提的、这周合入或还开着的 PR。只在这里汇总，不改工作区里的文件。",
	),
	ScheduleRecommendation(
		key = "issueScan",
		title = "Issue 扫描",
		description = "把新开的 issue 分成 bug、需求、提问，标出重复的和需要回复的。",
		schedule = "工作日 10:00",
		prompt = "创建一个名为「Issue 扫描」的自动化任务：每个工作日 10:00 扫描当前工作区仓库新开的 issue，分成 bug、需求、提问，标出重复的和需要我回复的，只在这里汇总，不在 GitHub 上回复。",
	),
	ScheduleRecommendation(
		key = "pluginCompat",
		title = "插件兼容检查",
		description = "DSH 出新版本时，检查已装的插件和自己做的插件要不要改。",
		schedule = "每天 10:00",
		prompt = "创建一个名为「插件兼容检查」的自动化任务：每天 10:00 检查 DSH 有没有新版本；有的话读这个版本的升级指引，逐个检查我装的非官方插件和自己做的插件会不会受影响，列出要改的地方和改法。",
	),
	ScheduleRecommendation(
		key = "topicTracking",
		title = "主题和论文追踪",
		description = "搜索关注主题的新消息和 arXiv 新论文，各列几条要点。",
		schedule = "每天 9:00",
		prompt = "创建一个名为「主题和论文追踪」的自动化任务：每天 9:00 搜索我关注主题的新消息和 arXiv 新论文，各列几条要点。创建前先问我主题、关键词和来源。",
	),
	ScheduleRecommendation(
		key = "branchCleanup",
		title = "分支和 worktree 清理",
		description = "列出 PR 已合并或关闭的本地分支和 worktree，确认后再删。",
		schedule = "周五 17:00",
		prompt = "创建一个名为「分支和 worktree 清理」的自动化任务：每周五 17:00 列出当前工作区里 PR 已合并或关闭的本地分支和 worktree，我确认后再删。",
	),
	ScheduleRecommendation(
		key = "weather",
		title = "天气和出行",
		description = "今天和接下来三天的天气，要带伞或加衣时提一句。",
		schedule = "每天 7:30",
		prompt = "创建一个名为「天气和出行」的自动化任务：每天 7:30 告诉我所在城市今天和接下来三天的天气，要带伞、加衣或出行受影响时单独提一句。创建前先问我城市。",
	),
	ScheduleRecommendation(
		key = "workout",
		title = "一周运动计划",
		description = "按目标和每周能练的日子排好下周的运动计划。",
		schedule = "周日 20:00",
		prompt = "创建一个名为「一周运动计划」的自动化任务：每周日 20:00 按我的目标和每周能练的日子排好下周的运动计划，运行时不再问我。创建前先问我目标、每周能练几天、哪几天有空、在哪练。",
	),
)

private enum class ScheduleFilter(val label: String) {
	ACTIVE("已开启"),
	PAUSED("已暂停"),
	ENDED("已结束"),
	ALL("全部"),
}

/**
 * 1:1 Official DeepSeek Harness 0.4.0-rc.1 `PluginManagerPage`:
 * - `52dp` top bar with left label-width underline tabs `我的` | `发现`, no `"插件"` title.
 * - Plain non-collapsible group headers (`已安装` / `内置` / `实验性`), `36dp` artwork icons,
 *   no trailing status words, fold >6 items behind `"展开其余 N 项"`, NO auto-selection on entry.
 * - Stacked detail hero + `启用插件`/`停用插件` button + `... -> 卸载`.
 * - `38dp` underline sub-tabs: `设置` | `概述` | `版本信息`.
 */
@Composable
internal fun NativePluginManagerPane(
	state: NativeSessionsUiState,
	showSidebarToggle: Boolean,
	onToggleSidebar: () -> Unit,
	onNewSession: (() -> Unit)? = null,
	observeSidebarCollapse: Boolean = false,
	onLoadPlugins: () -> Unit,
	onLoadBundleDetail: (String) -> Unit,
	onToggleBundle: (name: String, enabled: Boolean) -> Unit,
	onToggleRow: (entryId: String, enabled: Boolean) -> Unit,
	onInstallPlugin: (spec: String, registry: String?, onSuccess: () -> Unit) -> Unit,
	onClearInstallError: () -> Unit,
	onClearNotice: () -> Unit,
	onUninstallPlugin: (String) -> Unit,
	onLoadMarket: (Boolean) -> Unit,
	onMarketQueryChange: (String) -> Unit,
	onSelectMarketIndex: (String) -> Unit,
	onSetMarketIndexes: (List<String>, () -> Unit) -> Unit = { _, done -> done() },
	onLoadQuotaProviders: (Boolean) -> Unit = {},
	onMutateQuotaGateway: (provider: String?, family: String?, resetSuppressed: Boolean) -> Unit = { _, _, _ -> },
	onLoadAutoReviewSafeCalls: () -> Unit = {},
	onSetAutoReviewSafeCalls: (Boolean) -> Unit = {},
	connectionConfig: NativeConnectionConfig? = null,
	chatFontSizeSp: Int = 14,
	onOpenExtensionPanel: (NativePluginSidebarPanel) -> Unit = {},
	onNavigateFromPluginToSession: (String) -> Unit = {},
	onLivePluginCatalogHarvested: (String) -> Unit = {},
	onOpenSettings: () -> Unit,
	onOpenWebView: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val isCompact = LocalConfiguration.current.screenWidthDp < dims.drawerBreakpoint.value.toInt()
	val backdrop = rememberGlassBackdropState()

	var topTab by remember { mutableIntStateOf(0) } // 0 = 我的, 1 = 发现
	var searchQuery by remember { mutableStateOf("") }
	var pluginSearchOpen by remember { mutableStateOf(false) }
	val pluginSearchFocusRequester = remember { FocusRequester() }
	var selectedId by remember { mutableStateOf<String?>(null) }
	var activeConfigIsland by remember { mutableStateOf<NativePluginIslandTarget.PluginDetailConfig?>(null) }
	var detailOpenMobile by remember { mutableStateOf(false) }
	var detailSubTab by remember { mutableIntStateOf(0) } // 0 = 设置, 1 = 概述, 2 = 版本信息
	var addDialogOpen by remember { mutableStateOf(false) }
	var addMenuOpen by remember { mutableStateOf(false) }
	var sourcesDialogOpen by remember { mutableStateOf(false) }
	var uninstallTarget by remember { mutableStateOf<NativePluginBundleInfo?>(null) }
	val expandedGroups = remember { mutableStateMapOf<String, Boolean>() }

	LaunchedEffect(pluginSearchOpen, topTab) {
		if (pluginSearchOpen) {
			try {
				pluginSearchFocusRequester.requestFocus()
			} catch (_: Exception) {
			}
		}
	}
	BackHandler(enabled = pluginSearchOpen) {
		if (topTab == 0) searchQuery = "" else onMarketQueryChange("")
		pluginSearchOpen = false
	}

	LaunchedEffect(Unit) {
		if (state.pluginBundles.isEmpty() && !state.isLoadingPlugins) onLoadPlugins()
	}
	LaunchedEffect(topTab) {
		if (topTab == 1 && state.marketIndexes.isEmpty() && !state.isLoadingMarket) onLoadMarket(false)
	}
	LaunchedEffect(state.pluginNotice) {
		if (state.pluginNotice != null) {
			kotlinx.coroutines.delay(3_000L)
			onClearNotice()
		}
	}

	val visibleBundles = remember(state.pluginBundles) {
		state.pluginBundles.filter { listedInOfficialPlugins(it, desktop = false) }
	}
	val needle = searchQuery.trim()
	val matchesQuery: (NativePluginBundleInfo) -> Boolean = remember(needle) {
		{ b ->
			needle.isEmpty() || b.displayName.contains(needle, ignoreCase = true) || b.name.contains(needle, ignoreCase = true)
		}
	}
	val installedBundles = remember(visibleBundles, matchesQuery) {
		visibleBundles.filter { !it.official }.filter(matchesQuery)
	}
	val officialBundles = remember(visibleBundles, matchesQuery) {
		visibleBundles.filter {
			it.official && it.name !in EXPERIMENTAL_PLUGIN_BUNDLES && !it.name.contains("experimental", ignoreCase = true)
		}.filter(matchesQuery)
	}
	val experimentalBundles = remember(visibleBundles, matchesQuery) {
		visibleBundles.filter {
			it.official && (it.name in EXPERIMENTAL_PLUGIN_BUNDLES || it.name.contains("experimental", ignoreCase = true))
		}.filter(matchesQuery)
	}

	val selectedBundle = remember(selectedId, visibleBundles) {
		if (selectedId?.startsWith("pkg:") == true) {
			val name = selectedId!!.removePrefix("pkg:")
			visibleBundles.firstOrNull { it.name == name }
		} else {
			null
		}
	}

	LaunchedEffect(selectedBundle?.name) {
		selectedBundle?.name?.let { onLoadBundleDetail(it) }
		detailSubTab = 0
	}

	if (addDialogOpen) {
		AddPluginDialog(
			isInstalling = state.isInstallingPlugin,
			errorMessage = state.installError,
			onDismiss = {
				onClearInstallError()
				addDialogOpen = false
			},
			onInstall = { spec, registry ->
				onInstallPlugin(spec, registry) {
					addDialogOpen = false
				}
			},
		)
	}

	if (sourcesDialogOpen) {
		SourcesDialog(
			currentUrls = state.marketIndexes.map { it.url },
			onDismiss = { sourcesDialogOpen = false },
			onSave = { urls ->
				onSetMarketIndexes(urls) { sourcesDialogOpen = false }
			},
		)
	}

	uninstallTarget?.let { bundle ->
		DshModalDialog(onDismissRequest = { uninstallTarget = null }, maxWidth = dims.modalFormWidth) {
			BasicText("卸载「${bundle.displayName}」？", style = typography.heading16(colors.labelPrimary))
			Spacer(Modifier.height(spacing.sm))
			BasicText(
				"卸载后将移除包依赖并停用该插件提供的所有组件，不会删除已有对话记录。",
				style = typography.secondary13(colors.labelSecondary),
			)
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(label = "取消", variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = { uninstallTarget = null })
				Spacer(Modifier.width(spacing.sm))
				DshButton(
					label = "卸载",
					variant = DshButtonVariant.Danger,
					size = DshButtonSize.Sm,
					onClick = {
						val targetName = bundle.name
						uninstallTarget = null
						selectedId = null
						onUninstallPlugin(targetName)
					},
				)
			}
		}
	}

	CompositionLocalProvider(LocalDshGlassBackdrop provides backdrop) {
		Box(modifier = Modifier.fillMaxSize().background(colors.bgBase)) {
			Column(modifier = Modifier.fillMaxSize()) {
				// Official 52dp top bar: left underline tabs `我的` | `发现`, no "插件" title.
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.height(dims.pluginTopBarHeight)
						.padding(horizontal = spacing.xl),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(spacing.sm),
				) {
					if (showSidebarToggle) {
						DshCollapsedSidebarLeadingControls(
							openSidebarDesc = NativeStrings.openSidebar,
							onOpenSidebar = onToggleSidebar,
							newSessionDesc = NativeStrings.newSession,
							onNewSession = onNewSession,
							observeEffectiveCollapse = observeSidebarCollapse,
						)
					}
					Row(
						modifier = Modifier.fillMaxHeight(),
						horizontalArrangement = Arrangement.spacedBy(dims.chatTabGap),
						verticalAlignment = Alignment.Bottom,
					) {
						listOf("我的", "发现").forEachIndexed { idx, label ->
							val selected = topTab == idx
							Column(
								modifier = Modifier
									.width(IntrinsicSize.Max)
									.fillMaxHeight()
									.clickable { topTab = idx },
								horizontalAlignment = Alignment.CenterHorizontally,
								verticalArrangement = Arrangement.Bottom,
							) {
								Box(
									modifier = Modifier.weight(1f),
									contentAlignment = Alignment.Center,
								) {
									BasicText(
										text = label,
										style = typography.body14(if (selected) colors.labelPrimary else colors.labelTertiary)
											.copy(fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal),
									)
								}
								Box(
									modifier = Modifier
										.fillMaxWidth()
										.height(dims.tabUnderlineHeight)
										.background(if (selected) colors.labelPrimary else colors.transparent),
								)
							}
						}
					}
					Spacer(Modifier.weight(1f))
					DshIconButton(
						contentDesc = "搜索插件",
						onClick = {
							pluginSearchOpen = !pluginSearchOpen
							if (!pluginSearchOpen) {
								if (topTab == 0) searchQuery = "" else onMarketQueryChange("")
							}
						},
						tint = if (pluginSearchOpen) colors.labelPrimary else colors.labelSecondary,
						iconSize = dims.iconSm,
						containerSize = dims.sidebarActionButtonSize,
					) { tint, size -> DshSearchIcon(tint, size) }
					Row(
						modifier = Modifier
							.height(dims.buttonSmHeight)
							.clip(shapes.sm)
							.clickable(enabled = if (topTab == 0) !state.isLoadingPlugins else !state.isLoadingMarket) {
								if (topTab == 0) onLoadPlugins() else onLoadMarket(true)
							}
							.padding(horizontal = spacing.sm),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.xs),
					) {
						DshRefreshIcon(colors.labelSecondary, dims.iconSm)
						BasicText("刷新", style = typography.secondary13(colors.labelSecondary))
					}
					if (topTab == 0) {
						Box {
							Row(
								modifier = Modifier
									.height(dims.buttonSmHeight)
									.clip(shapes.sm)
									.background(colors.buttonPrimaryFill),
								verticalAlignment = Alignment.CenterVertically,
							) {
								Row(
									modifier = Modifier
										.fillMaxHeight()
										.clickable {
											onClearInstallError()
											addDialogOpen = true
										}
										.padding(start = spacing.md, end = spacing.sm),
									verticalAlignment = Alignment.CenterVertically,
									horizontalArrangement = Arrangement.spacedBy(spacing.xs),
								) {
									DshPlusIcon(colors.labelOnColor, dims.iconSm)
									BasicText("添加插件", style = typography.secondaryStrong13(colors.labelOnColor))
								}
								Box(
									modifier = Modifier
										.width(dshHairlineWidth())
										.height(dims.rightTabDividerHeight)
										.background(colors.labelOnColor.copy(alpha = 0.28f)),
								)
								Box(
									modifier = Modifier
										.fillMaxHeight()
										.clickable { addMenuOpen = !addMenuOpen }
										.padding(horizontal = spacing.sm),
									contentAlignment = Alignment.Center,
								) {
									DshChevronDownIcon(colors.labelOnColor, dims.iconXs)
								}
							}
							DshAnchoredPopover(
								expanded = addMenuOpen,
								onDismissRequest = { addMenuOpen = false },
								width = dims.popoverNarrowWidth,
								alignEnd = true,
							) {
								DshMenuRow(
									label = "从 npm / Git / 本地安装",
									leadingIcon = { DshPlusIcon(it, dims.iconSm) },
									onClick = {
										addMenuOpen = false
										onClearInstallError()
										addDialogOpen = true
									},
								)
								DshMenuRow(
									label = "管理索引源",
									onClick = {
										addMenuOpen = false
										sourcesDialogOpen = true
									},
								)
							}
						}
					} else {
						DshButton(
							label = "管理索引源",
							variant = DshButtonVariant.Outline,
							size = DshButtonSize.Sm,
							onClick = { sourcesDialogOpen = true },
						)
					}
				}
				DshHairlineDivider(color = colors.borderL3)

				if (topTab == 1) {
					DiscoverMarketPane(
						state = state,
						searchOpen = pluginSearchOpen,
						searchFocusRequester = pluginSearchFocusRequester,
						onCloseSearch = {
							onMarketQueryChange("")
							pluginSearchOpen = false
						},
						onSearchChange = onMarketQueryChange,
						onRefresh = { onLoadMarket(true) },
						onSelectIndex = onSelectMarketIndex,
						onInstall = { spec ->
							onInstallPlugin(spec, null) {}
						},
						onOpenSourcesDialog = { sourcesDialogOpen = true },
						modifier = Modifier.weight(1f).fillMaxWidth(),
					)
				} else {
					when {
						state.isLoadingPlugins && state.pluginBundles.isEmpty() -> {
							Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
								Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
									DshSpinningArc(color = colors.labelTertiary, size = dims.iconMd)
									BasicText("正在读取插件…", style = typography.secondary13(colors.labelSecondary))
								}
							}
						}
						state.pluginError != null && state.pluginBundles.isEmpty() -> {
							Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(spacing.xl), contentAlignment = Alignment.Center) {
								DshSurfaceCard(variant = DshSurfaceCardVariant.Error, contentPadding = spacing.xl) {
									BasicText(state.pluginError, style = typography.secondary13(colors.stateErrorPrimary))
									Spacer(Modifier.height(spacing.md))
									Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
										DshButton(label = NativeStrings.retry, variant = DshButtonVariant.Outline, size = DshButtonSize.Sm, onClick = onLoadPlugins)
										DshButton(label = "打开网页视图", variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = onOpenWebView)
									}
								}
							}
						}
						else -> {
							val showMaster = !isCompact || !detailOpenMobile
							val showDetail = !isCompact || detailOpenMobile
							Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
								if (showMaster) {
									val pluginRailBackdrop = rememberGlassBackdropState()
									CompositionLocalProvider(LocalDshGlassBackdrop provides pluginRailBackdrop) {
										Box(
											modifier = Modifier
												.then(if (isCompact) Modifier.fillMaxWidth() else Modifier.width(dims.pluginRailWidth))
												.fillMaxHeight()
												.padding(horizontal = spacing.md),
										) {
											LazyColumn(
												modifier = Modifier
													.fillMaxSize()
													.glassBackdropSource(pluginRailBackdrop)
													.background(colors.bgBase),
												contentPadding = PaddingValues(
													top = if (pluginSearchOpen) dims.sidebarSearchHeight + spacing.lg else spacing.sm,
													bottom = spacing.lg,
												),
												verticalArrangement = Arrangement.spacedBy(spacing.xxs),
											) {
												// 1. 已安装
												if (installedBundles.isNotEmpty()) {
													item(key = "grp_installed") { PluginGroupHeader(label = "已安装") }
													val isExpanded = expandedGroups["installed"] == true || needle.isNotEmpty()
													val shown = if (isExpanded) installedBundles else installedBundles.take(PLUGIN_GROUP_FOLD_THRESHOLD)
													items(shown, key = { "inst_${it.name}" }) { pkg ->
														PluginRailRow(
															title = pkg.displayName,
															iconKind = pkg.name,
															iconDataUrl = pkg.iconDataUrl,
															selected = selectedId == "pkg:${pkg.name}",
															enabled = pkg.enabled,
															hasError = pkg.errorCode != null,
															onClick = {
																selectedId = "pkg:${pkg.name}"
																if (isCompact) detailOpenMobile = true
															},
														)
													}
													if (!isExpanded && installedBundles.size > PLUGIN_GROUP_FOLD_THRESHOLD) {
														item(key = "grp_installed_more") {
															PluginFoldRow(
																restCount = installedBundles.size - PLUGIN_GROUP_FOLD_THRESHOLD,
																onClick = { expandedGroups["installed"] = true },
															)
														}
													}
												}

												// 2. 官方扩展
												if (officialBundles.isNotEmpty()) {
													item(key = "grp_official") { PluginGroupHeader(label = "官方扩展") }
													val isExpanded = expandedGroups["official"] == true || needle.isNotEmpty()
													val shown = if (isExpanded) officialBundles else officialBundles.take(PLUGIN_GROUP_FOLD_THRESHOLD)
													items(shown, key = { "off_${it.name}" }) { pkg ->
														PluginRailRow(
															title = pkg.displayName,
															iconKind = pkg.name,
															iconDataUrl = pkg.iconDataUrl,
															selected = selectedId == "pkg:${pkg.name}",
															enabled = pkg.enabled,
															hasError = pkg.errorCode != null,
															onClick = {
																selectedId = "pkg:${pkg.name}"
																if (isCompact) detailOpenMobile = true
															},
														)
													}
													if (!isExpanded && officialBundles.size > PLUGIN_GROUP_FOLD_THRESHOLD) {
														item(key = "grp_official_more") {
															PluginFoldRow(
																restCount = officialBundles.size - PLUGIN_GROUP_FOLD_THRESHOLD,
																onClick = { expandedGroups["official"] = true },
															)
														}
													}
												}

												// 3. 实验性
												if (experimentalBundles.isNotEmpty()) {
													item(key = "grp_experimental") { PluginGroupHeader(label = "实验性") }
													val isExpanded = expandedGroups["experimental"] == true || needle.isNotEmpty()
													val shown = if (isExpanded) experimentalBundles else experimentalBundles.take(PLUGIN_GROUP_FOLD_THRESHOLD)
													items(shown, key = { "exp_${it.name}" }) { pkg ->
														PluginRailRow(
															title = pkg.displayName,
															iconKind = pkg.name,
															iconDataUrl = pkg.iconDataUrl,
															selected = selectedId == "pkg:${pkg.name}",
															enabled = pkg.enabled,
															hasError = pkg.errorCode != null,
															onClick = {
																selectedId = "pkg:${pkg.name}"
																if (isCompact) detailOpenMobile = true
															},
														)
													}
													if (!isExpanded && experimentalBundles.size > PLUGIN_GROUP_FOLD_THRESHOLD) {
														item(key = "grp_experimental_more") {
															PluginFoldRow(
																restCount = experimentalBundles.size - PLUGIN_GROUP_FOLD_THRESHOLD,
																onClick = { expandedGroups["experimental"] = true },
															)
														}
													}
												}
											}
											if (pluginSearchOpen) {
												Box(
													modifier = Modifier
														.align(Alignment.TopCenter)
														.fillMaxWidth()
														.padding(vertical = spacing.xs),
												) {
													DshTextField(
														value = searchQuery,
														onValueChange = { searchQuery = it },
														placeholder = "搜索插件",
														compact = true,
														focusRequester = pluginSearchFocusRequester,
														leading = { DshSearchIcon(colors.labelTertiary, dims.iconSm) },
														trailing = {
															if (searchQuery.isNotEmpty()) {
																DshIconButton(
																	contentDesc = "清空搜索",
																	onClick = { searchQuery = "" },
																	tint = colors.labelTertiary,
																	iconSize = dims.iconSm,
																	containerSize = dims.codeToolbarIconButtonSize,
																) { tint, size -> DshCloseFillIcon(tint, size) }
															}
														},
													)
												}
											}
										}
									}
								}
								if (!isCompact) {
									DshHairlineDivider(vertical = true, color = colors.borderL2)
								}
								if (showDetail) {
									Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
										when {
											selectedBundle != null -> {
												val bundlePanels = remember(selectedBundle.name, state.pluginUiCatalog.sidebarPanels) {
													state.pluginUiCatalog.sidebarPanels.filter {
														it.packageName == selectedBundle.name || it.panelId == selectedBundle.name
													}
												}
												val bundleConfigActions = remember(selectedBundle.name, state.pluginUiCatalog.detailActions) {
													state.pluginUiCatalog.detailActions.filter {
														it.packageName == selectedBundle.name ||
															it.actionId == selectedBundle.name ||
															selectedBundle.name == "dsh-${it.actionId}"
													}
												}
												PluginBundleDetailPane(
													bundle = selectedBundle,
													runtimePlugins = state.runtimePlugins,
													detail = state.bundleDetails[selectedBundle.name],
													subTab = detailSubTab,
													onSubTabChange = { detailSubTab = it },
													showBack = isCompact,
													onBack = { detailOpenMobile = false },
													onToggleBundle = { next -> onToggleBundle(selectedBundle.name, next) },
													onToggleRow = onToggleRow,
													onInstallTarget = { spec -> onInstallPlugin(spec, null) {} },
													onRequestUninstall = { uninstallTarget = selectedBundle },
													quotaProviders = state.quotaProviders,
													isLoadingQuotaProviders = state.isLoadingQuotaProviders,
													isMutatingQuotaGateway = state.isMutatingQuotaGateway,
													onLoadQuotaProviders = onLoadQuotaProviders,
													onMutateQuotaGateway = onMutateQuotaGateway,
													autoReviewSafeCalls = state.autoReviewSafeCalls,
													autoReviewSafeCallsWritable = state.autoReviewSafeCallsWritable,
													isSavingAutoReviewSafeCalls = state.isSavingAutoReviewSafeCalls,
													onLoadAutoReviewSafeCalls = onLoadAutoReviewSafeCalls,
													onSetAutoReviewSafeCalls = onSetAutoReviewSafeCalls,
													sidebarPanels = bundlePanels,
													configActions = bundleConfigActions,
													canOpenConfigIsland = connectionConfig != null,
													onOpenExtensionPanel = onOpenExtensionPanel,
													onOpenConfigAction = { action ->
														activeConfigIsland = NativePluginIslandTarget.PluginDetailConfig(
															packageName = selectedBundle.name,
															displayName = selectedBundle.displayName,
															actionId = action.actionId,
															slotKind = action.slotKind,
														)
													},
												)
											}
											else -> {
												Box(modifier = Modifier.fillMaxSize().padding(spacing.xxl), contentAlignment = Alignment.Center) {
													Column(
														horizontalAlignment = Alignment.CenterHorizontally,
														verticalArrangement = Arrangement.spacedBy(spacing.sm),
													) {
														DshPluginArtworkIcon(kind = "default", size = dims.pluginHeroIconSize, muted = true)
														BasicText(
															text = "管理和配置你的插件",
															style = typography.bodyStrong14(colors.labelPrimary),
														)
														BasicText(
															text = "从左侧选择一个插件，或点击右上角「添加插件」进行安装。",
															style = typography.caption12(colors.labelTertiary),
														)
													}
												}
											}
										}
									}
								}
							}
						}
					}
				}
			}

			state.pluginNotice?.let { notice ->
				DshToast(
					message = notice,
					modifier = Modifier
						.align(Alignment.BottomCenter)
						.padding(bottom = spacing.xxl),
				)
			}

			val configTarget = activeConfigIsland
			if (configTarget != null && connectionConfig != null) {
				BackHandler { activeConfigIsland = null }
				Column(modifier = Modifier.fillMaxSize().background(colors.bgBase)) {
					Row(
						modifier = Modifier
							.fillMaxWidth()
							.height(dims.pluginTopBarHeight)
							.padding(horizontal = spacing.lg),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.sm),
					) {
						Row(
							modifier = Modifier
								.clip(shapes.xs)
								.clickable { activeConfigIsland = null }
								.padding(horizontal = spacing.xs, vertical = spacing.xs),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(spacing.xs),
						) {
							DshBackIcon(colors.labelSecondary, dims.iconSm)
							BasicText("返回插件详情", style = typography.secondary13(colors.labelSecondary))
						}
						BasicText(
							text = "${configTarget.displayName} · 配置",
							style = typography.secondaryStrong13(colors.labelPrimary),
							maxLines = 1,
							overflow = TextOverflow.Ellipsis,
						)
					}
					DshHairlineDivider(color = colors.borderL3)
					NativePluginWebIsland(
						config = connectionConfig,
						target = configTarget,
						chatFontSizeSp = chatFontSizeSp,
						onNavigateToSession = { sid ->
							activeConfigIsland = null
							onNavigateFromPluginToSession(sid)
						},
						onLiveCatalogHarvested = onLivePluginCatalogHarvested,
						onExit = { activeConfigIsland = null },
						modifier = Modifier.weight(1f).fillMaxWidth(),
					)
				}
			}
		}
	}
}

@Composable
private fun PluginGroupHeader(label: String) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	BasicText(
		text = label,
		style = typography.caption12(colors.labelTertiary),
		modifier = Modifier
			.fillMaxWidth()
			.padding(start = spacing.sm, end = spacing.sm, top = spacing.md, bottom = spacing.xs),
	)
}

@Composable
private fun PluginFoldRow(restCount: Int, onClick: () -> Unit) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	BasicText(
		text = "展开其余 $restCount 项",
		style = typography.caption12(colors.labelTertiary),
		modifier = Modifier
			.fillMaxWidth()
			.clip(shapes.sm)
			.clickable(onClick = onClick)
			.padding(horizontal = spacing.sm, vertical = spacing.xs),
	)
}

@Composable
private fun PluginRailRow(
	title: String,
	iconKind: String,
	iconDataUrl: String?,
	selected: Boolean,
	enabled: Boolean,
	hasError: Boolean,
	onClick: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.alpha(if (enabled) 1f else 0.62f)
			.clip(shapes.md)
			.background(if (selected) colors.interactiveBgHover else colors.transparent)
			.clickable(onClick = onClick)
			.padding(horizontal = spacing.sm, vertical = spacing.xs),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(spacing.md),
	) {
		PluginIconView(kind = iconKind, iconDataUrl = iconDataUrl, size = dims.pluginRailArtworkSize, muted = !enabled)
		BasicText(
			text = title,
			style = typography.secondary13(
				if (hasError) colors.stateErrorPrimary else colors.labelPrimary,
			).copy(fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal),
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier.weight(1f),
		)
	}
}

@Composable
private fun PluginIconView(kind: String, iconDataUrl: String?, size: Dp, muted: Boolean = false) {
	val shapes = DshTheme.shapes
	val bitmap = remember(iconDataUrl) {
		if (iconDataUrl.isNullOrBlank() || !iconDataUrl.startsWith("data:image/")) null
		else runCatching {
			val base64 = iconDataUrl.substringAfter("base64,", "")
			if (base64.isEmpty()) null
			else {
				val bytes = Base64.decode(base64, Base64.DEFAULT)
				BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
			}
		}.getOrNull()
	}
	if (bitmap != null) {
		Box(
			modifier = Modifier
				.size(size)
				.alpha(if (muted) 0.55f else 1f)
				.clip(shapes.md),
			contentAlignment = Alignment.Center,
		) {
			Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.fillMaxSize())
		}
	} else {
		DshPluginArtworkIcon(kind = kind, size = size, muted = muted)
	}
}

@Composable
private fun PluginBundleDetailPane(
	bundle: NativePluginBundleInfo,
	runtimePlugins: List<NativeRuntimePluginInfo>,
	detail: NativePluginBundleDetail?,
	subTab: Int,
	onSubTabChange: (Int) -> Unit,
	showBack: Boolean,
	onBack: () -> Unit,
	onToggleBundle: (Boolean) -> Unit,
	onToggleRow: (String, Boolean) -> Unit,
	onInstallTarget: (String) -> Unit,
	onRequestUninstall: () -> Unit,
	quotaProviders: List<NativeQuotaProviderEntry>? = null,
	isLoadingQuotaProviders: Boolean = false,
	isMutatingQuotaGateway: Boolean = false,
	onLoadQuotaProviders: (Boolean) -> Unit = {},
	onMutateQuotaGateway: (provider: String?, family: String?, resetSuppressed: Boolean) -> Unit = { _, _, _ -> },
	autoReviewSafeCalls: Boolean? = null,
	autoReviewSafeCallsWritable: Boolean = true,
	isSavingAutoReviewSafeCalls: Boolean = false,
	onLoadAutoReviewSafeCalls: () -> Unit = {},
	onSetAutoReviewSafeCalls: (Boolean) -> Unit = {},
	sidebarPanels: List<NativePluginSidebarPanel> = emptyList(),
	configActions: List<NativePluginDetailActionSpec> = emptyList(),
	canOpenConfigIsland: Boolean = false,
	onOpenExtensionPanel: (NativePluginSidebarPanel) -> Unit = {},
	onOpenConfigAction: (NativePluginDetailActionSpec) -> Unit = {},
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val runtimeById = remember(runtimePlugins) { runtimePlugins.associateBy { it.entryId } }
	var moreMenuOpen by remember { mutableStateOf(false) }

	Column(
		modifier = Modifier
			.fillMaxSize()
			.verticalScroll(rememberScrollState())
			.padding(spacing.xxl),
		verticalArrangement = Arrangement.spacedBy(spacing.lg),
	) {
		if (showBack) {
			Row(
				modifier = Modifier
					.clip(shapes.xs)
					.clickable(onClick = onBack)
					.padding(vertical = spacing.xs),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.xs),
			) {
				DshBackIcon(colors.labelSecondary, dims.iconSm)
				BasicText("返回插件", style = typography.secondary13(colors.labelSecondary))
			}
		}

		// Stacked official detail hero: 48dp icon -> title/version -> enable button + `...` menu.
		Column(
			modifier = Modifier.fillMaxWidth(),
			verticalArrangement = Arrangement.spacedBy(spacing.md),
		) {
			PluginIconView(kind = bundle.name, iconDataUrl = bundle.iconDataUrl, size = dims.pluginHeroIconSize, muted = !bundle.enabled)
			Row(
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.sm),
			) {
				BasicText(
					text = bundle.displayName,
					style = typography.title20(colors.labelPrimary),
					maxLines = 2,
					overflow = TextOverflow.Ellipsis,
					modifier = Modifier.weight(1f, fill = false),
				)
				bundle.version?.let { ver ->
					Box(
						modifier = Modifier
							.clip(shapes.xs)
							.background(colors.selectorBg)
							.padding(horizontal = spacing.sm, vertical = spacing.xxs),
					) {
						BasicText("v$ver", style = typography.micro11(colors.labelSecondary))
					}
				}
			}
			bundle.description?.takeIf { it.isNotBlank() }?.let { desc ->
				BasicText(desc, style = typography.body14(colors.labelSecondary))
			}
			Row(
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.sm),
			) {
				if (bundle.availability == "missing" && !bundle.installTargetSpec.isNullOrBlank()) {
					DshButton(
						label = "安装",
						variant = DshButtonVariant.Primary,
						size = DshButtonSize.Sm,
						onClick = { onInstallTarget(bundle.installTargetSpec) },
					)
				} else {
					DshButton(
						label = if (bundle.enabled) "停用插件" else "启用插件",
						variant = if (bundle.enabled) DshButtonVariant.Outline else DshButtonVariant.Primary,
						size = DshButtonSize.Sm,
						onClick = { onToggleBundle(!bundle.enabled) },
					)
					if (bundle.enabled) {
						sidebarPanels.forEach { panel ->
							DshButton(
								label = "打开「${panel.label}」",
								variant = DshButtonVariant.Primary,
								size = DshButtonSize.Sm,
								onClick = { onOpenExtensionPanel(panel) },
							)
						}
						if (canOpenConfigIsland && !bundle.official && bundle.name != "dsh-meter" && bundle.name != "dsh-remote-plugin") {
							configActions
								.filter { it.slotKind == "plugins.detail.actions" }
								.forEach { action ->
									DshButton(
										label = action.label.ifBlank { "配置" },
										variant = DshButtonVariant.Outline,
										size = DshButtonSize.Sm,
										onClick = { onOpenConfigAction(action) },
									)
								}
						}
					}
				}
				if (bundle.removable && bundle.availability != "missing") {
					Box {
						DshIconButton(
							contentDesc = "更多操作",
							onClick = { moreMenuOpen = !moreMenuOpen },
							tint = colors.labelSecondary,
							iconSize = dims.iconMd,
							containerSize = dims.actionIconButtonSize,
						) { tint, size -> DshMoreIcon(tint, size) }
						DshAnchoredPopover(
							expanded = moreMenuOpen,
							onDismissRequest = { moreMenuOpen = false },
							width = dims.popoverNarrowWidth,
						) {
							DshMenuRow(
								label = "卸载",
								destructive = true,
								leadingIcon = { DshTrashIcon(it, dims.iconSm) },
								onClick = {
									moreMenuOpen = false
									onRequestUninstall()
								},
							)
						}
					}
				}
			}
		}

		bundle.errorCode?.let { errCode ->
			DshSurfaceCard(variant = DshSurfaceCardVariant.Error, contentPadding = spacing.md) {
				val label = when (errCode) {
					"incompatible-version" -> "此插件与当前 DSH 版本不兼容"
					"not-bundle" -> "未声明可管理的组合包，无法使用"
					else -> "无法读取或加载此插件（$errCode）"
				}
				BasicText(label, style = typography.secondaryStrong13(colors.stateErrorPrimary))
				bundle.errorDiagnostic?.takeIf { it.isNotBlank() }?.let { diag ->
					Spacer(Modifier.height(spacing.xs))
					BasicText(diag, style = typography.caption12(colors.labelSecondary))
				}
			}
		}

		// Official 38dp underline sub-tabs: 设置 | 概述 | 版本信息
		Column(modifier = Modifier.fillMaxWidth()) {
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.height(dims.pluginSubTabHeight),
				horizontalArrangement = Arrangement.spacedBy(dims.chatTabGap),
				verticalAlignment = Alignment.Bottom,
			) {
				listOf("设置", "概述", "版本信息").forEachIndexed { idx, label ->
					val selected = subTab == idx
					Column(
						modifier = Modifier
							.width(IntrinsicSize.Max)
							.fillMaxHeight()
							.clickable { onSubTabChange(idx) },
						horizontalAlignment = Alignment.CenterHorizontally,
						verticalArrangement = Arrangement.Bottom,
					) {
						Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
							BasicText(
								text = label,
								style = typography.secondary13(if (selected) colors.labelPrimary else colors.labelTertiary)
									.copy(fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal),
							)
						}
						Box(
							modifier = Modifier
								.fillMaxWidth()
								.height(dims.tabUnderlineHeight)
								.background(if (selected) colors.labelPrimary else colors.transparent),
						)
					}
				}
			}
			DshHairlineDivider(color = colors.borderL3)
		}

		when (subTab) {
			// 设置: dsh-meter gateway recognition + auto-review ReviewSettings + component row switches
			0 -> {
				val isAutoReviewBundle = bundle.name == "@deepseek-ai/dsh-experimental-auto-review"
				if (isAutoReviewBundle) {
					if (!bundle.enabled) {
						BasicText(
							text = "自动模式设置不可用。启用该插件后即可编辑。",
							style = typography.secondary13(colors.labelTertiary),
						)
					} else {
						LaunchedEffect(bundle.name, bundle.enabled) {
							if (autoReviewSafeCalls == null && !isSavingAutoReviewSafeCalls) {
								onLoadAutoReviewSafeCalls()
							}
						}
						DshSurfaceCard(variant = DshSurfaceCardVariant.Standard, contentPadding = spacing.lg) {
							Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
								if (!autoReviewSafeCallsWritable) {
									BasicText(
										text = "此部署中的设置为只读",
										style = typography.caption12(colors.labelTertiary),
									)
								}
								Row(
									modifier = Modifier.fillMaxWidth(),
									verticalAlignment = Alignment.CenterVertically,
									horizontalArrangement = Arrangement.spacedBy(spacing.md),
								) {
									Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
										BasicText("安全调用无需审查", style = typography.bodyStrong14(colors.labelPrimary))
										BasicText(
											"当一次回复中的所有调用都是安全调用时跳过审查，例如读取文件，或编辑工作区写入权限允许的文件。",
											style = typography.caption12(colors.labelSecondary),
										)
									}
									DshSwitch(
										checked = autoReviewSafeCalls ?: true,
										enabled = autoReviewSafeCallsWritable && !isSavingAutoReviewSafeCalls,
										onCheckedChange = onSetAutoReviewSafeCalls,
										contentDesc = "安全调用无需审查",
									)
								}
							}
						}
					}
				}
				if (bundle.name == "dsh-meter" && bundle.enabled) {
					LaunchedEffect(bundle.name, bundle.enabled) {
						if (quotaProviders == null && !isLoadingQuotaProviders) {
							onLoadQuotaProviders(true)
						}
					}
					DshSurfaceCard(variant = DshSurfaceCardVariant.Standard, contentPadding = spacing.lg) {
						Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
							Row(
								modifier = Modifier.fillMaxWidth(),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(spacing.sm),
							) {
								BasicText(
									text = "自建网关额度识别（Sub2API / New API）",
									style = typography.bodyStrong14(colors.labelPrimary),
									modifier = Modifier.weight(1f),
								)
								DshButton(
									label = "重新识别",
									variant = DshButtonVariant.Outline,
									size = DshButtonSize.Sm,
									enabled = !isLoadingQuotaProviders && !isMutatingQuotaGateway,
									onClick = { onMutateQuotaGateway(null, null, true) },
								)
							}
							BasicText(
								text = "纯凭模型 API 密钥查询额度与余额，无需额外登录控制台。自建网关支持按 URL 自动探测或手动指定类型。",
								style = typography.caption12(colors.labelSecondary),
							)
							val customProviders = remember(quotaProviders) {
								quotaProviders.orEmpty().filter { !it.builtin }
							}
							when {
								isLoadingQuotaProviders && quotaProviders == null -> {
									Row(
										horizontalArrangement = Arrangement.spacedBy(spacing.sm),
										verticalAlignment = Alignment.CenterVertically,
									) {
										DshSpinningArc(size = dims.iconSm, color = colors.labelTertiary)
										BasicText("正在检测模型通道…", style = typography.caption12(colors.labelSecondary))
									}
								}
								customProviders.isEmpty() -> {
									BasicText(
										text = "当前主机暂无自定义模型网关通道；在「设置 → 模型与 API 密钥」添加 Sub2API 或 New API 通道后将在此展示。",
										style = typography.caption12(colors.labelTertiary),
									)
								}
								else -> {
									Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
										customProviders.forEach { entry ->
											DshHairlineDivider(color = colors.borderL2)
											Row(
												modifier = Modifier.fillMaxWidth(),
												verticalAlignment = Alignment.CenterVertically,
												horizontalArrangement = Arrangement.spacedBy(spacing.sm),
											) {
												Column(
													modifier = Modifier.weight(1f),
													verticalArrangement = Arrangement.spacedBy(spacing.xxs),
												) {
													BasicText(
														text = entry.id,
														style = typography.secondaryStrong13(colors.labelPrimary),
														maxLines = 1,
														overflow = TextOverflow.Ellipsis,
													)
													entry.baseUrl?.takeIf { it.isNotBlank() }?.let { url ->
														BasicText(
															text = url,
															style = typography.micro11(colors.labelTertiary),
															maxLines = 1,
															overflow = TextOverflow.Ellipsis,
														)
													}
												}
												if (entry.family == "sub2api" || entry.family == "new-api") {
													val label = buildString {
														append(if (entry.family == "sub2api") "Sub2API" else "New API")
														append(if (entry.source == "manual") " · 手动" else " · 自动")
													}
													Box(
														modifier = Modifier
															.clip(shapes.xs)
															.background(colors.selectorBg)
															.padding(horizontal = spacing.sm, vertical = spacing.xxs),
													) {
														BasicText(label, style = typography.microStrong11(colors.labelPrimary))
													}
													DshButton(
														label = "取消识别",
														variant = DshButtonVariant.Ghost,
														size = DshButtonSize.Sm,
														enabled = !isMutatingQuotaGateway,
														onClick = {
															val clearVal = if (entry.source == "auto") "none" else null
															onMutateQuotaGateway(entry.id, clearVal, false)
														},
													)
												} else {
													BasicText("未识别", style = typography.micro11(colors.labelTertiary))
													DshButton(
														label = "Sub2API",
														variant = DshButtonVariant.Outline,
														size = DshButtonSize.Sm,
														enabled = !isMutatingQuotaGateway,
														onClick = { onMutateQuotaGateway(entry.id, "sub2api", false) },
													)
													DshButton(
														label = "New API",
														variant = DshButtonVariant.Outline,
														size = DshButtonSize.Sm,
														enabled = !isMutatingQuotaGateway,
														onClick = { onMutateQuotaGateway(entry.id, "new-api", false) },
													)
												}
											}
										}
									}
								}
							}
						}
					}
				}
				if (bundle.enabled && canOpenConfigIsland && configActions.isNotEmpty() && !bundle.official && bundle.name != "dsh-meter" && bundle.name != "dsh-remote-plugin") {
					DshSurfaceCard(variant = DshSurfaceCardVariant.Standard, contentPadding = spacing.lg) {
						Row(
							modifier = Modifier.fillMaxWidth(),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(spacing.md),
						) {
							Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
								BasicText("${bundle.displayName} 专属配置面板", style = typography.bodyStrong14(colors.labelPrimary))
								BasicText("打开该插件注册的交互式配置界面。", style = typography.caption12(colors.labelSecondary))
							}
							DshButton(
								label = configActions.first().label.ifBlank { "打开配置" },
								variant = DshButtonVariant.Primary,
								size = DshButtonSize.Sm,
								onClick = { onOpenConfigAction(configActions.first()) },
							)
						}
					}
				}
				val hasCustomConfigCard = bundle.enabled && canOpenConfigIsland && configActions.isNotEmpty() &&
					!bundle.official && bundle.name != "dsh-meter" && bundle.name != "dsh-remote-plugin"
				val singleDuplicatesHero = bundle.rows.size == 1 && (
					bundle.name == "dsh-meter" ||
						isAutoReviewBundle ||
						bundle.rows.first().moduleName == bundle.name ||
						bundle.rows.first().displayName == bundle.displayName ||
						bundle.rows.first().description?.trim() == bundle.description?.trim()
					)
				if (bundle.rows.isEmpty()) {
					if (bundle.name != "dsh-meter" && !isAutoReviewBundle && !hasCustomConfigCard) {
						BasicText("此插件暂无可独立配置的组件。", style = typography.secondary13(colors.labelTertiary))
					}
				} else if (!singleDuplicatesHero) {
					Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
						bundle.rows.forEach { row ->
							val runtime = row.entryId?.let { runtimeById[it] }
							val isRowEnabled = runtime?.enabled ?: bundle.enabled
							val readOnly = runtime?.readOnlyReason != null || row.entryId == null
							val showRowDesc = !row.description.isNullOrBlank() &&
								row.description.trim() != bundle.description?.trim()
							DshSurfaceCard(variant = DshSurfaceCardVariant.Standard, contentPadding = spacing.md) {
								Row(
									modifier = Modifier.fillMaxWidth(),
									verticalAlignment = Alignment.CenterVertically,
									horizontalArrangement = Arrangement.spacedBy(spacing.md),
								) {
									Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
										BasicText(row.displayName, style = typography.bodyStrong14(colors.labelPrimary))
										if (showRowDesc) {
											BasicText(row.description!!, style = typography.caption12(colors.labelSecondary), maxLines = 2, overflow = TextOverflow.Ellipsis)
										}
										BasicText(
											text = row.moduleName,
											style = typography.micro11(
												if (runtime?.phase == "failed") colors.stateErrorPrimary else colors.labelTertiary,
											),
										)
									}
									DshSwitch(
										checked = isRowEnabled,
										enabled = !readOnly,
										onCheckedChange = { next ->
											row.entryId?.let { onToggleRow(it, next) }
										},
										contentDesc = "启用组件 ${row.displayName}",
									)
								}
							}
						}
					}
				}
			}
			// 概述: README Markdown
			1 -> {
				val md = detail?.markdown
				when {
					detail == null -> Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
						DshSpinningArc(size = dims.iconSm, color = colors.labelTertiary)
						BasicText("正在加载说明文档…", style = typography.caption12(colors.labelSecondary))
					}
					!md.isNullOrBlank() -> DshSurfaceCard(variant = DshSurfaceCardVariant.Standard, contentPadding = spacing.lg) {
						val cleanMd = remember(md) {
							md.replace(Regex("""<a\s+(?:id|name)=["'][^"']*["']\s*>\s*</a>""", RegexOption.IGNORE_CASE), "")
								.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
								.replace(Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE), "")
								.replace(Regex("""!\[[^\]]*]\(\./[^)]*\)"""), "")
						}
						NativeMarkdownView(markdown = cleanMd)
					}
					else -> BasicText(
						bundle.description?.takeIf { it.isNotBlank() } ?: "此插件未提供详细说明文档。",
						style = typography.secondary13(colors.labelTertiary),
					)
				}
			}
			// 版本信息
			else -> {
				DshSurfaceCard(variant = DshSurfaceCardVariant.Standard, contentPadding = spacing.lg) {
					Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
						PluginFactRow("包名", bundle.name)
						DshHairlineDivider(color = colors.borderL2)
						PluginFactRow("当前版本", bundle.version ?: bundle.installTargetVersion ?: "—")
						DshHairlineDivider(color = colors.borderL2)
						PluginFactRow(
							"代码来源",
							when {
								bundle.availability == "installation" -> "内置"
								!bundle.source.isNullOrBlank() -> bundle.source
								!bundle.installTargetSpec.isNullOrBlank() -> bundle.installTargetSpec
								else -> "profile"
							},
						)
					}
				}
			}
		}
	}
}

@Composable
private fun PluginFactRow(label: String, value: String) {
	val colors = DshTheme.colors
	val typography = DshTheme.typography
	Row(
		modifier = Modifier.fillMaxWidth(),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.SpaceBetween,
	) {
		BasicText(label, style = typography.secondary13(colors.labelSecondary))
		BasicText(value, style = typography.secondary13(colors.labelPrimary), maxLines = 2, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
private fun SourcesDialog(
	currentUrls: List<String>,
	onDismiss: () -> Unit,
	onSave: (List<String>) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography
	var urls by remember(currentUrls) { mutableStateOf(currentUrls) }
	var draft by remember { mutableStateOf("") }

	DshModalDialog(onDismissRequest = onDismiss, maxWidth = dims.modalFormWidth) {
		BasicText("管理插件索引源", style = typography.heading16(colors.labelPrimary))
		Spacer(Modifier.height(spacing.xs))
		BasicText("添加 HTTP(S) 插件市场索引地址。", style = typography.caption12(colors.labelSecondary))
		Spacer(Modifier.height(spacing.md))
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.sm),
		) {
			DshTextField(
				value = draft,
				onValueChange = { draft = it },
				placeholder = "https://example.com/index.json",
				compact = true,
				modifier = Modifier.weight(1f),
			)
			DshButton(
				label = "添加",
				variant = DshButtonVariant.Outline,
				size = DshButtonSize.Sm,
				enabled = draft.trim().startsWith("http"),
				onClick = {
					val trimmed = draft.trim()
					if (trimmed.isNotEmpty() && trimmed !in urls) urls = urls + trimmed
					draft = ""
				},
			)
		}
		if (urls.isNotEmpty()) {
			Spacer(Modifier.height(spacing.md))
			Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
				urls.forEach { url ->
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.sm),
					) {
						BasicText(url, style = typography.caption12(colors.labelPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
						DshIconButton(
							contentDesc = "移除索引源",
							onClick = { urls = urls - url },
							tint = colors.stateErrorPrimary,
							iconSize = dims.iconSm,
							containerSize = dims.codeToolbarIconButtonSize,
						) { tint, size -> DshTrashIcon(tint, size) }
					}
				}
			}
		}
		Spacer(Modifier.height(spacing.lg))
		Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
			DshButton(label = "取消", variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = onDismiss)
			Spacer(Modifier.width(spacing.sm))
			DshButton(label = "保存", variant = DshButtonVariant.Primary, size = DshButtonSize.Sm, onClick = { onSave(urls) })
		}
	}
}

@Composable
private fun AddPluginDialog(
	isInstalling: Boolean,
	errorMessage: String?,
	onDismiss: () -> Unit,
	onInstall: (spec: String, registry: String?) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography
	var spec by remember { mutableStateOf("") }
	var registryIdx by remember { mutableIntStateOf(0) }
	var customRegistry by remember { mutableStateOf("") }

	DshModalDialog(onDismissRequest = onDismiss, maxWidth = dims.modalFormWidth) {
		BasicText("添加插件", style = typography.heading16(colors.labelPrimary))
		Spacer(Modifier.height(spacing.xs))
		BasicText("输入插件的 npm 包名、Git 仓库地址或主机本地目录路径。", style = typography.caption12(colors.labelSecondary))
		Spacer(Modifier.height(spacing.md))
		DshTextField(
			value = spec,
			onValueChange = { spec = it },
			placeholder = "例如 dsh-plugin-whale-pet",
		)
		Spacer(Modifier.height(spacing.md))
		BasicText("安装源", style = typography.captionStrong12(colors.labelTertiary))
		Spacer(Modifier.height(spacing.xs))
		DshSegmentedControl(
			options = listOf("默认", "npm 官方", "国内镜像", "自定义"),
			selectedIndex = registryIdx,
			onSelect = { registryIdx = it },
		)
		if (registryIdx == 3) {
			Spacer(Modifier.height(spacing.sm))
			DshTextField(
				value = customRegistry,
				onValueChange = { customRegistry = it },
				placeholder = "https://npm.example.com/",
			)
		}
		Spacer(Modifier.height(spacing.md))
		BasicText(
			"请确认插件来源可信。插件在远程主机以你的权限运行。",
			style = typography.micro11(colors.labelTertiary),
		)
		errorMessage?.let { err ->
			Spacer(Modifier.height(spacing.sm))
			DshSurfaceCard(variant = DshSurfaceCardVariant.Error, contentPadding = spacing.sm) {
				BasicText(err, style = typography.caption12(colors.stateErrorPrimary))
			}
		}
		Spacer(Modifier.height(spacing.lg))
		Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
			DshButton(label = "取消", variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, enabled = !isInstalling, onClick = onDismiss)
			Spacer(Modifier.width(spacing.sm))
			val resolvedRegistry = when (registryIdx) {
				1 -> "https://registry.npmjs.org"
				2 -> "https://registry.npmmirror.com"
				3 -> customRegistry.trim().takeIf { it.isNotEmpty() }
				else -> null
			}
			DshButton(
				label = if (isInstalling) "安装中…" else "安装",
				variant = DshButtonVariant.Primary,
				size = DshButtonSize.Sm,
				enabled = spec.isNotBlank() && !isInstalling,
				onClick = { onInstall(spec.trim(), resolvedRegistry) },
			)
		}
	}
}

@Composable
private fun DiscoverMarketPane(
	state: NativeSessionsUiState,
	searchOpen: Boolean,
	searchFocusRequester: FocusRequester,
	onCloseSearch: () -> Unit,
	onSearchChange: (String) -> Unit,
	onRefresh: () -> Unit,
	onSelectIndex: (String) -> Unit,
	onInstall: (String) -> Unit,
	onOpenSourcesDialog: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography

	Column(
		modifier = modifier.padding(horizontal = spacing.xl, vertical = spacing.lg),
		verticalArrangement = Arrangement.spacedBy(spacing.md),
	) {
		if (state.marketIndexes.isEmpty() && !state.isLoadingMarket) {
			Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
				Column(
					modifier = Modifier.widthIn(max = dims.heroContentMaxWidth),
					horizontalAlignment = Alignment.CenterHorizontally,
					verticalArrangement = Arrangement.spacedBy(spacing.md),
				) {
					DshPluginArtworkIcon(kind = "default", size = dims.pluginHeroIconSize, muted = true)
					BasicText("还没有插件索引", style = typography.heading16(colors.labelPrimary))
					BasicText(
						"添加插件索引源后，可在此浏览和一键安装社区插件。",
						style = typography.secondary13(colors.labelSecondary),
					)
					DshButton(
						label = "添加索引源",
						variant = DshButtonVariant.Primary,
						size = DshButtonSize.Sm,
						leadingIcon = { DshPlusIcon(it, dims.iconSm) },
						onClick = onOpenSourcesDialog,
					)
				}
			}
		} else {
			if (searchOpen) {
				Row(
					modifier = Modifier.fillMaxWidth(),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(spacing.sm),
				) {
					DshTextField(
						value = state.marketQuery,
						onValueChange = onSearchChange,
						placeholder = "搜索插件市场",
						compact = true,
						focusRequester = searchFocusRequester,
						leading = { DshSearchIcon(colors.labelTertiary, dims.iconSm) },
						trailing = {
							if (state.marketQuery.isNotEmpty()) {
								DshIconButton(
									contentDesc = "清空搜索",
									onClick = onCloseSearch,
									tint = colors.labelTertiary,
									iconSize = dims.iconSm,
									containerSize = dims.codeToolbarIconButtonSize,
								) { tint, size -> DshCloseFillIcon(tint, size) }
							}
						},
						modifier = Modifier.weight(1f),
					)
					DshButton(label = "搜索", variant = DshButtonVariant.Outline, size = DshButtonSize.Sm, onClick = onRefresh)
				}
			}
			if (state.marketIndexes.size > 1) {
				Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
					state.marketIndexes.forEach { idx ->
						val sel = idx.url == state.selectedMarketUrl
						Box(
							modifier = Modifier
								.clip(shapes.pill)
								.background(if (sel) colors.stateBusinessTertiary else colors.selectorBg)
								.clickable { onSelectIndex(idx.url) }
								.padding(horizontal = spacing.md, vertical = spacing.xs),
						) {
							BasicText(
								text = idx.title ?: idx.url,
								style = typography.captionStrong12(if (sel) colors.stateBusinessPrimary else colors.labelSecondary),
								maxLines = 1,
							)
						}
					}
				}
			}
			if (state.isLoadingMarket && state.marketEntries.isEmpty()) {
				Box(modifier = Modifier.fillMaxWidth().padding(spacing.section), contentAlignment = Alignment.Center) {
					DshSpinningArc(size = dims.iconMd, color = colors.labelTertiary)
				}
			} else {
				LazyColumn(
					modifier = Modifier.weight(1f).fillMaxWidth(),
					verticalArrangement = Arrangement.spacedBy(spacing.sm),
				) {
					items(state.marketEntries, key = { it.name }) { entry ->
						DshSurfaceCard(variant = DshSurfaceCardVariant.Standard, contentPadding = spacing.lg) {
							Row(
								modifier = Modifier.fillMaxWidth(),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(spacing.md),
							) {
								DshPluginArtworkIcon(kind = entry.name, size = dims.pluginRailArtworkSize)
								Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
									Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
										BasicText(entry.title, style = typography.bodyStrong14(colors.labelPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
										BasicText("v${entry.defaultVersion}", style = typography.micro10(colors.labelTertiary))
									}
									entry.description?.takeIf { it.isNotBlank() }?.let {
										BasicText(it, style = typography.caption12(colors.labelSecondary), maxLines = 2, overflow = TextOverflow.Ellipsis)
									}
								}
								if (entry.status == "not-installed") {
									DshButton(
										label = "安装",
										variant = DshButtonVariant.Outline,
										size = DshButtonSize.Sm,
										onClick = { onInstall(entry.installSpec ?: entry.name) },
									)
								} else {
									BasicText("已安装", style = typography.captionStrong12(colors.stateSuccessPrimary))
								}
							}
						}
					}
				}
			}
		}
	}
}

/**
 * 1:1 Official DeepSeek Harness 0.4.0-rc.1 `ui-schedule` Automations pane (`自动化任务`).
 * Zero WebView fallback button: full native create, filter, clear ended, 8 official recommendations,
 * and `TaskDetail` (`规则` | `任务运行记录`, pause/resume/run-now/delete).
 */
@Composable
internal fun NativeAutomationsPane(
	state: NativeSessionsUiState,
	showSidebarToggle: Boolean,
	onToggleSidebar: () -> Unit,
	onNewSession: (() -> Unit)? = null,
	observeSidebarCollapse: Boolean = false,
	onLoadSchedules: () -> Unit,
	onCreateSchedule: (title: String, prompt: String, timingJson: String, onSuccess: () -> Unit) -> Unit = { _, _, _, done -> done() },
	onEditSchedule: (id: String, action: String, patchJson: String?, expectedUpdatedAt: String?, onSuccess: () -> Unit) -> Unit = { _, _, _, _, done -> done() },
	onRunSchedule: (String) -> Unit = {},
	onLoadScheduleHistory: (String) -> Unit = {},
	onDeleteInactiveSchedules: () -> Unit = {},
	onClearScheduleNotice: () -> Unit = {},
	onStartSchedulePrompt: (String) -> Unit = {},
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val backdrop = rememberGlassBackdropState()

	var searchOpen by remember { mutableStateOf(false) }
	var searchQuery by remember { mutableStateOf("") }
	val searchFocusRequester = remember { FocusRequester() }
	var filter by remember { mutableStateOf(ScheduleFilter.ACTIVE) }
	var createMenuOpen by remember { mutableStateOf(false) }
	var createDialogOpen by remember { mutableStateOf(false) }
	var selectedTaskId by remember { mutableStateOf<String?>(null) }
	var deleteConfirmTask by remember { mutableStateOf<NativeScheduleEntry?>(null) }

	LaunchedEffect(Unit) {
		if (state.schedules.isEmpty() && !state.isLoadingSchedules) onLoadSchedules()
	}
	LaunchedEffect(searchOpen) {
		if (searchOpen) {
			try {
				searchFocusRequester.requestFocus()
			} catch (_: Exception) {
			}
		}
	}
	LaunchedEffect(state.scheduleNotice) {
		if (state.scheduleNotice != null) {
			kotlinx.coroutines.delay(3_000L)
			onClearScheduleNotice()
		}
	}
	BackHandler(enabled = selectedTaskId != null || searchOpen) {
		if (selectedTaskId != null) selectedTaskId = null
		else {
			searchQuery = ""
			searchOpen = false
		}
	}

	val selectedTask = remember(selectedTaskId, state.schedules) {
		selectedTaskId?.let { id -> state.schedules.firstOrNull { it.id == id } }
	}
	LaunchedEffect(selectedTask?.id) {
		selectedTask?.id?.let { onLoadScheduleHistory(it) }
	}

	val endedCount = remember(state.schedules) {
		state.schedules.count { it.status != "active" && it.status != "paused" }
	}
	val filteredTasks = remember(state.schedules, filter, searchQuery) {
		val q = searchQuery.trim()
		state.schedules.filter { task ->
			val matchesFilter = when (filter) {
				ScheduleFilter.ACTIVE -> task.status == "active"
				ScheduleFilter.PAUSED -> task.status == "paused"
				ScheduleFilter.ENDED -> task.status != "active" && task.status != "paused"
				ScheduleFilter.ALL -> true
			}
			val matchesQuery = q.isEmpty() ||
				task.title.contains(q, ignoreCase = true) ||
				task.prompt?.contains(q, ignoreCase = true) == true
			matchesFilter && matchesQuery
		}
	}

	if (createDialogOpen) {
		CreateScheduleDialog(
			onDismiss = { createDialogOpen = false },
			onCreate = { title, prompt, timingJson ->
				onCreateSchedule(title, prompt, timingJson) { createDialogOpen = false }
			},
		)
	}

	deleteConfirmTask?.let { task ->
		DshModalDialog(onDismissRequest = { deleteConfirmTask = null }, maxWidth = dims.modalFormWidth) {
			BasicText("删除「${task.title}」？", style = typography.heading16(colors.labelPrimary))
			Spacer(Modifier.height(spacing.sm))
			BasicText("删除后此任务将停止调度，无法恢复。", style = typography.secondary13(colors.labelSecondary))
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(label = "取消", variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = { deleteConfirmTask = null })
				Spacer(Modifier.width(spacing.sm))
				DshButton(
					label = "删除",
					variant = DshButtonVariant.Danger,
					size = DshButtonSize.Sm,
					onClick = {
						val target = task
						deleteConfirmTask = null
						onEditSchedule(target.id, "delete", null, target.updatedAt) {
							if (selectedTaskId == target.id) selectedTaskId = null
						}
					},
				)
			}
		}
	}

	CompositionLocalProvider(LocalDshGlassBackdrop provides backdrop) {
		Box(modifier = Modifier.fillMaxSize().background(colors.bgBase)) {
			Column(modifier = Modifier.fillMaxSize()) {
				// Official centered 680dp header bar
				Box(
					modifier = Modifier
						.fillMaxWidth()
						.height(dims.pluginTopBarHeight),
					contentAlignment = Alignment.Center,
				) {
					Row(
						modifier = Modifier
							.widthIn(max = dims.automationsMaxWidth)
							.fillMaxWidth()
							.padding(horizontal = spacing.xl),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.sm),
					) {
						if (showSidebarToggle) {
							DshCollapsedSidebarLeadingControls(
								openSidebarDesc = NativeStrings.openSidebar,
								onOpenSidebar = onToggleSidebar,
								newSessionDesc = NativeStrings.newSession,
								onNewSession = onNewSession,
								observeEffectiveCollapse = observeSidebarCollapse,
							)
						}
						if (selectedTask != null) {
							DshIconButton(
								contentDesc = "返回列表",
								onClick = { selectedTaskId = null },
								tint = colors.labelSecondary,
								iconSize = dims.iconSm,
								containerSize = dims.sidebarActionButtonSize,
							) { tint, size -> DshBackIcon(tint, size) }
							BasicText(
								text = selectedTask.title,
								style = typography.heading16(colors.labelPrimary),
								maxLines = 1,
								overflow = TextOverflow.Ellipsis,
								modifier = Modifier.weight(1f),
							)
						} else {
							BasicText(
								text = "自动化任务",
								style = typography.heading16(colors.labelPrimary),
								modifier = Modifier.weight(1f),
							)
							DshIconButton(
								contentDesc = "搜索任务",
								onClick = {
									searchOpen = !searchOpen
									if (!searchOpen) searchQuery = ""
								},
								tint = if (searchOpen) colors.labelPrimary else colors.labelSecondary,
								iconSize = dims.iconSm,
								containerSize = dims.sidebarActionButtonSize,
							) { tint, size -> DshSearchIcon(tint, size) }
							DshIconButton(
								contentDesc = NativeStrings.refresh,
								enabled = !state.isLoadingSchedules,
								onClick = onLoadSchedules,
								tint = colors.labelSecondary,
								iconSize = dims.iconSm,
								containerSize = dims.sidebarActionButtonSize,
							) { tint, size -> DshRefreshIcon(tint, size) }
							Box {
								Row(
									modifier = Modifier
										.height(dims.buttonSmHeight)
										.clip(shapes.sm)
										.background(colors.buttonPrimaryFill),
									verticalAlignment = Alignment.CenterVertically,
								) {
									Row(
										modifier = Modifier
											.fillMaxHeight()
											.clickable { createDialogOpen = true }
											.padding(start = spacing.md, end = spacing.sm),
										verticalAlignment = Alignment.CenterVertically,
										horizontalArrangement = Arrangement.spacedBy(spacing.xs),
									) {
										DshPlusIcon(colors.labelOnColor, dims.iconSm)
										BasicText("新建", style = typography.secondaryStrong13(colors.labelOnColor))
									}
									Box(
										modifier = Modifier
											.width(dshHairlineWidth())
											.height(dims.rightTabDividerHeight)
											.background(colors.labelOnColor.copy(alpha = 0.28f)),
									)
									Box(
										modifier = Modifier
											.fillMaxHeight()
											.clickable { createMenuOpen = !createMenuOpen }
											.padding(horizontal = spacing.sm),
										contentAlignment = Alignment.Center,
									) {
										DshChevronDownIcon(colors.labelOnColor, dims.iconXs)
									}
								}
								DshAnchoredPopover(
									expanded = createMenuOpen,
									onDismissRequest = { createMenuOpen = false },
									width = dims.popoverNarrowWidth,
									alignEnd = true,
								) {
									DshMenuRow(
										label = "在会话中创建",
										onClick = {
											createMenuOpen = false
											onStartSchedulePrompt("帮我创建一个自动化任务：")
										},
									)
									DshMenuRow(
										label = "手动创建",
										onClick = {
											createMenuOpen = false
											createDialogOpen = true
										},
									)
								}
							}
						}
					}
				}
				DshHairlineDivider(color = colors.borderL3)

				if (selectedTask != null) {
					ScheduleTaskDetailPane(
						task = selectedTask,
						history = state.scheduleHistoryById[selectedTask.id].orEmpty(),
						isLoadingHistory = state.isLoadingScheduleHistory,
						onPauseResume = {
							val nextStatus = if (selectedTask.status == "active") "paused" else "active"
							onEditSchedule(selectedTask.id, "update", "{\"status\":\"$nextStatus\"}", selectedTask.updatedAt) {}
						},
						onRunNow = { onRunSchedule(selectedTask.id) },
						onDelete = { deleteConfirmTask = selectedTask },
						onRefreshHistory = { onLoadScheduleHistory(selectedTask.id) },
						modifier = Modifier.weight(1f).fillMaxWidth().glassBackdropSource(backdrop),
					)
				} else {
					Box(
						modifier = Modifier
							.weight(1f)
							.fillMaxWidth()
							.glassBackdropSource(backdrop)
							.background(colors.bgBase),
						contentAlignment = Alignment.TopCenter,
					) {
						LazyColumn(
							modifier = Modifier
								.widthIn(max = dims.automationsMaxWidth)
								.fillMaxSize(),
							contentPadding = PaddingValues(horizontal = spacing.xl, vertical = spacing.lg),
							verticalArrangement = Arrangement.spacedBy(spacing.md),
						) {
							if (searchOpen) {
								item(key = "schedule_search") {
									DshTextField(
										value = searchQuery,
										onValueChange = { searchQuery = it },
										placeholder = "搜索自动化任务",
										compact = true,
										focusRequester = searchFocusRequester,
										leading = { DshSearchIcon(colors.labelTertiary, dims.iconSm) },
										trailing = {
											if (searchQuery.isNotEmpty()) {
												DshIconButton(
													contentDesc = "清空搜索",
													onClick = { searchQuery = "" },
													tint = colors.labelTertiary,
													iconSize = dims.iconSm,
													containerSize = dims.codeToolbarIconButtonSize,
												) { tint, size -> DshCloseFillIcon(tint, size) }
											}
										},
									)
								}
							}

							// 4 Filter chips + 清空已结束
							item(key = "schedule_filters") {
								Row(
									modifier = Modifier.fillMaxWidth(),
									verticalAlignment = Alignment.CenterVertically,
									horizontalArrangement = Arrangement.spacedBy(spacing.xs),
								) {
									ScheduleFilter.entries.forEach { f ->
										val sel = f == filter
										Box(
											modifier = Modifier
												.clip(shapes.pill)
												.background(if (sel) colors.interactiveBgActive else colors.selectorBg)
												.clickable { filter = f }
												.padding(horizontal = spacing.md, vertical = spacing.xs),
										) {
											BasicText(
												text = f.label,
												style = typography.caption12(if (sel) colors.labelPrimary else colors.labelSecondary)
													.copy(fontWeight = if (sel) FontWeight.Medium else FontWeight.Normal),
											)
										}
									}
									Spacer(Modifier.weight(1f))
									if (endedCount > 0 && (filter == ScheduleFilter.ENDED || filter == ScheduleFilter.ALL)) {
										BasicText(
											text = "清空已结束",
											style = typography.caption12(colors.labelTertiary),
											modifier = Modifier
												.clip(shapes.xs)
												.clickable(onClick = onDeleteInactiveSchedules)
												.padding(horizontal = spacing.sm, vertical = spacing.xs),
										)
									}
								}
							}

							when {
								state.isLoadingSchedules && state.schedules.isEmpty() -> {
									item(key = "schedule_loading") {
										Box(
											modifier = Modifier.fillMaxWidth().padding(spacing.section),
											contentAlignment = Alignment.Center,
										) {
											Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
												DshSpinningArc(color = colors.labelTertiary, size = dims.iconMd)
												BasicText("正在加载自动化任务…", style = typography.secondary13(colors.labelSecondary))
											}
										}
									}
								}
								filteredTasks.isEmpty() -> {
									item(key = "schedule_empty") {
										Column(
											modifier = Modifier.fillMaxWidth().padding(vertical = spacing.xxl),
											horizontalAlignment = Alignment.CenterHorizontally,
											verticalArrangement = Arrangement.spacedBy(spacing.sm),
										) {
											DshScheduleEmptyIllustration(color = colors.labelCaption, size = dims.guideCompassSize)
											val emptyTitle = when (filter) {
												ScheduleFilter.ACTIVE -> "还没有已开启的自动化任务"
												ScheduleFilter.PAUSED -> "没有已暂停的任务"
												ScheduleFilter.ENDED -> "没有已结束的任务"
												ScheduleFilter.ALL -> "还没有自动化任务"
											}
											BasicText(emptyTitle, style = typography.bodyStrong14(colors.labelPrimary))
											BasicText(
												text = "选择一个推荐模板快速开始，或点击右上角「新建」自定义规则。",
												style = typography.caption12(colors.labelTertiary),
											)
										}
									}
									item(key = "schedule_rec_heading") {
										BasicText(
											text = "推荐",
											style = typography.captionStrong12(colors.labelTertiary),
											modifier = Modifier.padding(top = spacing.sm),
										)
									}
									items(officialScheduleRecommendations, key = { "rec_${it.key}" }) { rec ->
										Row(
											modifier = Modifier
												.fillMaxWidth()
												.clip(shapes.lg)
												.background(colors.bgLayer1)
												.border(dshHairlineWidth(), colors.borderL2, shapes.lg)
												.clickable { onStartSchedulePrompt(rec.prompt) }
												.padding(spacing.lg),
											verticalAlignment = Alignment.Top,
											horizontalArrangement = Arrangement.spacedBy(spacing.md),
										) {
											Box(
												modifier = Modifier
													.size(dims.pluginRailArtworkSize)
													.clip(shapes.md)
													.background(colors.selectorBg),
												contentAlignment = Alignment.Center,
											) {
												DshClockIcon(colors.labelSecondary, dims.iconMd)
											}
											Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
												Row(
													modifier = Modifier.fillMaxWidth(),
													verticalAlignment = Alignment.CenterVertically,
													horizontalArrangement = Arrangement.SpaceBetween,
												) {
													BasicText(rec.title, style = typography.bodyStrong14(colors.labelPrimary))
													BasicText(rec.schedule, style = typography.micro11(colors.labelTertiary))
												}
												BasicText(rec.description, style = typography.caption12(colors.labelSecondary))
											}
										}
									}
								}
								else -> {
									items(filteredTasks, key = { it.id }) { task ->
										val subtitle = buildString {
											if (task.status == "paused") append("已暂停 · ")
											else if (task.status != "active") append("已结束 · ")
											append(task.ruleSummary ?: task.kind)
											task.nextRunAt?.takeIf { it.isNotBlank() && task.status == "active" }?.let { next ->
												append(" · 下次计划时间：")
												append(formatScheduleTimestamp(next))
											}
										}
										// Borderless R16 clock row
										Row(
											modifier = Modifier
												.fillMaxWidth()
												.clip(shapes.lg)
												.background(colors.bgLayer1)
												.clickable { selectedTaskId = task.id }
												.padding(spacing.lg),
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(spacing.md),
										) {
											Box(
												modifier = Modifier
													.size(dims.pluginRailArtworkSize)
													.clip(shapes.md)
													.background(colors.selectorBg),
												contentAlignment = Alignment.Center,
											) {
												DshClockIcon(
													color = if (task.status == "active") colors.labelPrimary else colors.labelCaption,
													size = dims.iconMd,
												)
											}
											Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
												BasicText(
													text = task.title,
													style = typography.bodyStrong14(if (task.status == "active") colors.labelPrimary else colors.labelSecondary),
													maxLines = 1,
													overflow = TextOverflow.Ellipsis,
												)
												BasicText(
													text = subtitle,
													style = typography.caption12(colors.labelTertiary),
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
				}
			}

			state.scheduleNotice?.let { notice ->
				DshToast(
					message = notice,
					modifier = Modifier
						.align(Alignment.BottomCenter)
						.padding(bottom = spacing.xxl),
				)
			}
		}
	}
}

@Composable
private fun ScheduleTaskDetailPane(
	task: NativeScheduleEntry,
	history: List<NativeScheduleDeliveryRecord>,
	isLoadingHistory: Boolean,
	onPauseResume: () -> Unit,
	onRunNow: () -> Unit,
	onDelete: () -> Unit,
	onRefreshHistory: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	var subTab by remember { mutableIntStateOf(0) } // 0 = 规则, 1 = 任务运行记录

	Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
		Column(
			modifier = Modifier
				.widthIn(max = dims.automationsMaxWidth)
				.fillMaxSize()
				.verticalScroll(rememberScrollState())
				.padding(spacing.xl),
			verticalArrangement = Arrangement.spacedBy(spacing.lg),
		) {
			Row(
				modifier = Modifier.fillMaxWidth(),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.sm),
			) {
				DshButton(
					label = if (task.status == "active") "暂停" else "恢复",
					variant = DshButtonVariant.Outline,
					size = DshButtonSize.Sm,
					onClick = onPauseResume,
				)
				DshButton(
					label = "立即运行",
					variant = DshButtonVariant.Primary,
					size = DshButtonSize.Sm,
					onClick = onRunNow,
				)
				Spacer(Modifier.weight(1f))
				DshButton(
					label = "删除",
					variant = DshButtonVariant.Danger,
					size = DshButtonSize.Sm,
					onClick = onDelete,
				)
			}

			Column(modifier = Modifier.fillMaxWidth()) {
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.height(dims.pluginSubTabHeight),
					horizontalArrangement = Arrangement.spacedBy(dims.chatTabGap),
					verticalAlignment = Alignment.Bottom,
				) {
					listOf("规则", "任务运行记录").forEachIndexed { idx, label ->
						val sel = subTab == idx
						Column(
							modifier = Modifier
								.width(IntrinsicSize.Max)
								.fillMaxHeight()
								.clickable {
									subTab = idx
									if (idx == 1) onRefreshHistory()
								},
							horizontalAlignment = Alignment.CenterHorizontally,
							verticalArrangement = Arrangement.Bottom,
						) {
							Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
								BasicText(
									text = label,
									style = typography.secondary13(if (sel) colors.labelPrimary else colors.labelTertiary)
										.copy(fontWeight = if (sel) FontWeight.Medium else FontWeight.Normal),
								)
							}
							Box(
								modifier = Modifier
									.fillMaxWidth()
									.height(dims.tabUnderlineHeight)
									.background(if (sel) colors.labelPrimary else colors.transparent),
							)
						}
					}
				}
				DshHairlineDivider(color = colors.borderL3)
			}

			if (subTab == 0) {
				DshSurfaceCard(variant = DshSurfaceCardVariant.Standard, contentPadding = spacing.lg) {
					Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
						PluginFactRow("状态", when (task.status) { "active" -> "已开启"; "paused" -> "已暂停"; else -> "已结束" })
						DshHairlineDivider(color = colors.borderL2)
						PluginFactRow("频率", task.ruleSummary ?: task.kind)
						task.nextRunAt?.takeIf { it.isNotBlank() }?.let { next ->
							DshHairlineDivider(color = colors.borderL2)
							PluginFactRow("下次计划时间", formatScheduleTimestamp(next))
						}
						task.lastDeliveryAt?.takeIf { it.isNotBlank() }?.let { last ->
							DshHairlineDivider(color = colors.borderL2)
							PluginFactRow("上次执行", formatScheduleTimestamp(last))
						}
						task.timeZone?.takeIf { it.isNotBlank() }?.let { tz ->
							DshHairlineDivider(color = colors.borderL2)
							PluginFactRow("时区", tz)
						}
					}
				}
				task.prompt?.takeIf { it.isNotBlank() }?.let { prompt ->
					DshSurfaceCard(variant = DshSurfaceCardVariant.Standard, contentPadding = spacing.lg) {
						Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
							BasicText("任务指令", style = typography.captionStrong12(colors.labelTertiary))
							BasicText(prompt, style = typography.body14(colors.labelPrimary))
						}
					}
				}
			} else {
				when {
					isLoadingHistory && history.isEmpty() -> Row(
						horizontalArrangement = Arrangement.spacedBy(spacing.sm),
						verticalAlignment = Alignment.CenterVertically,
					) {
						DshSpinningArc(size = dims.iconSm, color = colors.labelTertiary)
						BasicText("正在读取运行记录…", style = typography.caption12(colors.labelSecondary))
					}
					history.isEmpty() -> BasicText(
						text = "暂无运行记录",
						style = typography.secondary13(colors.labelTertiary),
					)
					else -> Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
						history.forEach { rec ->
							Row(
								modifier = Modifier
									.fillMaxWidth()
									.clip(shapes.lg)
									.background(colors.bgLayer1)
									.padding(spacing.md),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(spacing.md),
							) {
								Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
									BasicText(
										text = formatScheduleTimestamp(rec.deliveredAt),
										style = typography.secondaryStrong13(colors.labelPrimary),
									)
									rec.prompt?.takeIf { it.isNotBlank() }?.let { p ->
										BasicText(p, style = typography.caption12(colors.labelTertiary), maxLines = 2, overflow = TextOverflow.Ellipsis)
									}
								}
							}
						}
					}
				}
			}
		}
	}
}

@Composable
private fun CreateScheduleDialog(
	onDismiss: () -> Unit,
	onCreate: (title: String, prompt: String, timingJson: String) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography
	var title by remember { mutableStateOf("") }
	var prompt by remember { mutableStateOf("") }
	var modeIdx by remember { mutableIntStateOf(0) } // 0=daily, 1=weekly, 2=every, 3=cron
	var timeStr by remember { mutableStateOf("09:00") }
	var everyHours by remember { mutableStateOf("1") }
	var cronExpr by remember { mutableStateOf("0 9 * * 1-5") }
	val tzId = remember { TimeZone.getDefault().id }

	DshModalDialog(onDismissRequest = onDismiss, maxWidth = dims.modalFormWidth) {
		BasicText("新建自动化任务", style = typography.heading16(colors.labelPrimary))
		Spacer(Modifier.height(spacing.md))
		DshTextField(value = title, onValueChange = { title = it }, placeholder = "任务名称", compact = true)
		Spacer(Modifier.height(spacing.sm))
		DshTextField(value = prompt, onValueChange = { prompt = it }, placeholder = "每次运行时发送给智能体的指令", maxLines = 4, singleLine = false)
		Spacer(Modifier.height(spacing.md))
		DshSegmentedControl(
			options = listOf("每天", "工作日", "间隔", "Cron"),
			selectedIndex = modeIdx,
			onSelect = { modeIdx = it },
		)
		Spacer(Modifier.height(spacing.sm))
		when (modeIdx) {
			0, 1 -> DshTextField(value = timeStr, onValueChange = { timeStr = it }, placeholder = "09:00", compact = true)
			2 -> DshTextField(value = everyHours, onValueChange = { everyHours = it }, placeholder = "每隔小时数（例如 1）", compact = true)
			else -> DshTextField(value = cronExpr, onValueChange = { cronExpr = it }, placeholder = "0 9 * * 1-5", compact = true)
		}
		Spacer(Modifier.height(spacing.lg))
		Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
			DshButton(label = "取消", variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = onDismiss)
			Spacer(Modifier.width(spacing.sm))
			DshButton(
				label = "创建",
				variant = DshButtonVariant.Primary,
				size = DshButtonSize.Sm,
				enabled = title.isNotBlank() && prompt.isNotBlank(),
				onClick = {
					val timing = when (modeIdx) {
						0 -> JSONObject()
							.put("kind", "daily")
							.put("time", timeStr.trim().ifBlank { "09:00" })
							.put("timeZone", tzId)
							.toString()
						1 -> JSONObject()
							.put("kind", "weekly")
							.put("weekdays", JSONArray(listOf(1, 2, 3, 4, 5)))
							.put("time", timeStr.trim().ifBlank { "09:00" })
							.put("timeZone", tzId)
							.toString()
						2 -> {
							val hrs = everyHours.trim().toLongOrNull()?.coerceAtLeast(1L) ?: 1L
							JSONObject()
								.put("kind", "every")
								.put("everySeconds", hrs * 3600L)
								.toString()
						}
						else -> JSONObject()
							.put("kind", "cron")
							.put("expression", cronExpr.trim().ifBlank { "0 9 * * 1-5" })
							.toString()
					}
					onCreate(title.trim(), prompt.trim(), timing)
				},
			)
		}
	}
}

private fun formatScheduleTimestamp(raw: String): String {
	val clean = raw.trim()
	if (clean.isEmpty()) return ""
	val parsedMs = clean.toLongOrNull() ?: runCatching {
		java.time.Instant.parse(clean).toEpochMilli()
	}.getOrNull() ?: return clean.take(16).replace('T', ' ')
	val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
	return fmt.format(Date(parsedMs))
}
