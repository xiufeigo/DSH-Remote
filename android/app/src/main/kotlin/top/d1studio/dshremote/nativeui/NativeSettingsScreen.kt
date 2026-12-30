package top.d1studio.dshremote.nativeui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import top.d1studio.dshremote.BuildConfig
import top.d1studio.dshremote.designsystem.DshBackIcon
import top.d1studio.dshremote.designsystem.DshBrowseDocIcon
import top.d1studio.dshremote.designsystem.DshButton
import top.d1studio.dshremote.designsystem.DshButtonSize
import top.d1studio.dshremote.designsystem.DshButtonVariant
import top.d1studio.dshremote.designsystem.DshHairlineDivider
import top.d1studio.dshremote.designsystem.DshIconButton
import top.d1studio.dshremote.designsystem.DshKimiSettingsGroup
import top.d1studio.dshremote.designsystem.DshKimiSettingsRow
import top.d1studio.dshremote.designsystem.DshModalDialog
import top.d1studio.dshremote.designsystem.DshPermissionIcon
import top.d1studio.dshremote.designsystem.DshPlusIcon
import top.d1studio.dshremote.designsystem.DshSegmentedControl
import top.d1studio.dshremote.designsystem.DshSelectableOptionRow
import top.d1studio.dshremote.designsystem.DshSurfaceCard
import top.d1studio.dshremote.designsystem.DshSurfaceCardVariant
import top.d1studio.dshremote.designsystem.DshSwitch
import top.d1studio.dshremote.designsystem.DshTabletShellFrame
import top.d1studio.dshremote.designsystem.DshTextField
import top.d1studio.dshremote.designsystem.DshTheme
import top.d1studio.dshremote.designsystem.DshTopBar
import top.d1studio.dshremote.designsystem.DshTrashIcon
import top.d1studio.dshremote.designsystem.DshUserIcon
import top.d1studio.dshremote.designsystem.DshWarningIcon
import top.d1studio.dshremote.designsystem.LocalDshGlassBackdrop
import top.d1studio.dshremote.glassspike.GlassMode
import top.d1studio.dshremote.glassspike.rememberGlassBackdropState

/** Kimi-style SV-05 settings categories mapped cleanly onto official 0.4.0-rc.1 IA. */
enum class NativeSettingsCategory {
	GENERAL,
	SESSION_MODES,
	MODELS_AND_KEYS,
	BUILT_IN_TOOLS,
	APPEARANCE,
	NOTIFICATIONS,
	RECOVERY,
}

internal val builtInNamespaceLabels = mapOf(
	"session-log-deepseek" to "会话日志记录",
	"subagent" to "子智能体",
	"web" to "联网搜索与网页获取",
	"web-search" to "联网搜索",
	"web-fetch" to "网页获取",
	"agent-loop" to "Agent 循环参数",
	"pwsh-sandbox" to "终端与沙箱",
	"shell" to "终端命令执行",
	"auxiliary-model" to "辅助模型",
)

internal val hostNamespaceDisplayLabels = builtInNamespaceLabels + mapOf(
	"agent-team" to "智能体协作团队",
	"web-search-deepseek" to "DeepSeek 联网搜索",
	"web-deepseek-api" to "DeepSeek 网页服务接口",
	"system-prompt" to "系统提示词",
	"subagent-model-selection-settings" to "子智能体模型选择",
	"ui-context-menu" to "右键与上下文菜单",
	"ui-account-notifications" to "账号消息通知",
	"mcp-manager" to "MCP 服务管理",
	"connection" to "连接与重连参数",
	"shortcuts" to "快捷键设置",
	"auto-review" to "自动权限审查",
	"timeline" to "时间线与任务树",
	"ui-settings" to "开发者工具与预览",
	"agent-preset" to "会话模式注册表",
	"chat-mode" to "聊天模式",
	"permission-presets" to "默认权限预设",
	"session-auto-resume" to "会话自动续跑",
	"cot-translation" to "思考过程机器翻译",
	"voice-input" to "语音输入",
	"read-aloud" to "语音朗读",
	"terminal" to "持久终端",
	"liveshare" to "实时会话共享",
	"im-connector" to "IM 消息连接器",
	"forge" to "变更请求与工作树",
	"dsh-meter" to "额度仪表",
)

internal fun resolveHostNamespaceLabel(ns: String): String {
	hostNamespaceDisplayLabels[ns]?.let { return it }
	return ns.split('-', '_', '.').filter { it.isNotBlank() }.joinToString(" ") { part ->
		part.replaceFirstChar { if (it.isLowerCase()) it.titlecase(java.util.Locale.ROOT) else it.toString() }
	}.ifBlank { ns }
}

private val knownApiKeyRefs = listOf(
	"DEEPSEEK_API_KEY" to "DeepSeek 官方 API",
	"OPENAI_API_KEY" to "OpenAI API",
	"ANTHROPIC_API_KEY" to "Anthropic API",
)

@Composable
fun NativeSettingsScreen(
	state: NativeSettingsUiState,
	friendlyServerName: String = "当前服务器",
	activeCategory: NativeSettingsCategory? = null,
	notifications: NativeNotificationSettings,
	notificationSystemStatus: String,
	appearance: NativeAppearanceSettings = NativeAppearanceSettings(),
	onOpenCategory: (NativeSettingsCategory) -> Unit = {},
	onBack: () -> Unit,
	onRefresh: () -> Unit,
	onOpenConnectionSettings: () -> Unit,
	onOpenWebView: () -> Unit,
	onOpenSystemNotificationSettings: () -> Unit,
	onNotificationsEnabledChange: (Boolean) -> Unit,
	onApprovalsChange: (Boolean) -> Unit,
	onQuestionsChange: (Boolean) -> Unit,
	onTurnCompletionChange: (Boolean) -> Unit,
	onThemeModeChange: (DshThemeMode) -> Unit = {},
	onChatFontSizeChange: (Int) -> Unit = {},
	onCodeFontSizeChange: (Int) -> Unit = {},
	onTerminalFontSizeChange: (Int) -> Unit = {},
	onShowCodeWorkViewChange: (Boolean) -> Unit = {},
	onDefaultAgentPresetChange: (String) -> Unit = {},
	onDefaultPermissionPresetChange: (String) -> Unit = {},
	onBusySendBehaviorChange: (String) -> Unit = {},
	onSessionLogUploadChange: (Boolean) -> Unit = {},
	onGlassModeChange: (GlassMode) -> Unit = {},
	onGlassShimmerChange: (Boolean) -> Unit = {},
	onSignOutAccount: () -> Unit = {},
	onSaveCredential: (String, String) -> Unit = { _, _ -> },
	onRemoveCredential: (String) -> Unit = {},
	onSaveCustomProvider: (providerId: String, apiProtocol: String, baseUrl: String, apiKeyRef: String?, modelId: String, onSuccess: () -> Unit) -> Unit = { _, _, _, _, _, done -> done() },
	onRemoveCustomProvider: (String) -> Unit = {},
	onRefreshModels: () -> Unit = onRefresh,
	onDiscoverModels: suspend (String, String?, String?, String?, String?) -> Result<List<NativeDiscoveredModel>> = { _, _, _, _, _ ->
		Result.failure(NativeApiException("capability-unavailable", 503, "Model discovery unavailable"))
	},
	onSaveProvider: (
		NativeProviderStatusInfo,
		String,
		Boolean,
		String?,
		String?,
		String?,
		List<NativeConfiguredModelDraft>?,
		Boolean,
		(String?) -> Unit,
	) -> Unit = { _, _, _, _, _, _, _, _, done -> done(null) },
	onCreateCustomProvider: (
		String,
		String,
		String,
		String,
		String,
		List<NativeConfiguredModelDraft>,
		(String?) -> Unit,
	) -> Unit = { _, _, _, _, _, _, done -> done(null) },
	onDeleteProvider: (NativeProviderStatusInfo, (String?) -> Unit) -> Unit = { _, done -> done(null) },
	onSaveAuxiliary: (String?, String?, String?, (String?) -> Unit) -> Unit = { _, _, _, done -> done(null) },
	onClearModelsNotice: () -> Unit = {},
	onOpenRecovery: (NativeRecoveryEntry) -> Unit,
	onOpenHostSettings: (String) -> Unit,
	onCloseHostSettings: () -> Unit,
	onRefreshHostSettings: () -> Unit,
	onSaveHostSetting: (NativeHostSettingField, String, () -> Unit) -> Unit,
	onResetHostSetting: (NativeHostSettingField) -> Unit = {},
	onReadAgentPresetSource: suspend (String) -> String? = { null },
	onStartModeDraft: () -> Unit = {},
) {
	val context = LocalContext.current

	if (state.hostSettingsDetailOpen) {
		NativeHostSettingsDetailScreen(
			state = state,
			onBack = onCloseHostSettings,
			onRefresh = onRefreshHostSettings,
			onSave = onSaveHostSetting,
			onResetField = onResetHostSetting,
		)
		return
	}
	when (activeCategory) {
		NativeSettingsCategory.GENERAL -> {
			NativeGeneralSettingsDetailScreen(
				state = state,
				appearance = appearance,
				onBack = onBack,
				onThemeModeChange = onThemeModeChange,
				onChatFontSizeChange = onChatFontSizeChange,
				onCodeFontSizeChange = onCodeFontSizeChange,
				onTerminalFontSizeChange = onTerminalFontSizeChange,
				onShowCodeWorkViewChange = onShowCodeWorkViewChange,
				onDefaultAgentPresetChange = onDefaultAgentPresetChange,
				onDefaultPermissionPresetChange = onDefaultPermissionPresetChange,
				onBusySendBehaviorChange = onBusySendBehaviorChange,
				onSessionLogUploadChange = onSessionLogUploadChange,
				onOpenSessionModes = { onOpenCategory(NativeSettingsCategory.SESSION_MODES) },
			)
			return
		}
		NativeSettingsCategory.SESSION_MODES -> {
			NativeSessionModesDetailScreen(
				state = state,
				appearance = appearance,
				onBack = onBack,
				onDefaultAgentPresetChange = onDefaultAgentPresetChange,
				onReadAgentPresetSource = onReadAgentPresetSource,
				onOpenHostSettings = onOpenHostSettings,
				onStartModeDraft = onStartModeDraft,
			)
			return
		}
		NativeSettingsCategory.MODELS_AND_KEYS -> {
			NativeModelsAndKeysDetailScreen(
				state = state,
				onBack = onBack,
				onRefreshModels = onRefreshModels,
				onDiscoverModels = onDiscoverModels,
				onSaveProvider = onSaveProvider,
				onCreateCustomProvider = onCreateCustomProvider,
				onDeleteProvider = onDeleteProvider,
				onSaveAuxiliary = onSaveAuxiliary,
				onClearModelsNotice = onClearModelsNotice,
			)
			return
		}
		NativeSettingsCategory.BUILT_IN_TOOLS -> {
			NativeBuiltInToolsDetailScreen(
				state = state,
				onBack = onBack,
				onOpenHostSettings = onOpenHostSettings,
			)
			return
		}
		NativeSettingsCategory.APPEARANCE -> {
			NativeAppearanceSettingsDetailScreen(
				appearance = appearance,
				onBack = onBack,
				onGlassModeChange = onGlassModeChange,
				onGlassShimmerChange = onGlassShimmerChange,
			)
			return
		}
		NativeSettingsCategory.NOTIFICATIONS -> {
			NativeNotificationsSettingsDetailScreen(
				notifications = notifications,
				notificationSystemStatus = notificationSystemStatus,
				onBack = onBack,
				onOpenSystemNotificationSettings = onOpenSystemNotificationSettings,
				onNotificationsEnabledChange = onNotificationsEnabledChange,
				onApprovalsChange = onApprovalsChange,
				onQuestionsChange = onQuestionsChange,
				onTurnCompletionChange = onTurnCompletionChange,
			)
			return
		}
		NativeSettingsCategory.RECOVERY -> {
			NativeRecoveryDetailScreen(
				state = state,
				onBack = onBack,
				onOpenRecovery = onOpenRecovery,
			)
			return
		}
		null -> Unit
	}

	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val spec = DshTheme.specialization
	val typography = DshTheme.typography
	var signOutConfirmOpen by remember { mutableStateOf(false) }

	if (signOutConfirmOpen) {
		DshModalDialog(onDismissRequest = { signOutConfirmOpen = false }, maxWidth = dims.modalFormWidth) {
			BasicText("确定退出 DeepSeek 账号？", style = typography.heading16(colors.labelPrimary))
			Spacer(Modifier.height(spacing.sm))
			BasicText("退出登录不会丢失任何数据，你仍可以登录此账号。", style = typography.secondary13(colors.labelSecondary))
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(label = "取消", variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = { signOutConfirmOpen = false })
				Spacer(Modifier.width(spacing.sm))
				DshButton(
					label = "退出登录",
					variant = DshButtonVariant.Danger,
					size = DshButtonSize.Sm,
					onClick = {
						signOutConfirmOpen = false
						onSignOutAccount()
					},
				)
			}
		}
	}

	fun openExternalOrWebView(url: String?) {
		if (!url.isNullOrBlank() && (url.startsWith("https://") || url.startsWith("http://"))) {
			val launched = runCatching {
				context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
			}.isSuccess
			if (launched) return
		}
		onOpenWebView()
	}

	val settingsBackdrop = rememberGlassBackdropState()
	CompositionLocalProvider(LocalDshGlassBackdrop provides settingsBackdrop) {
		DshTabletShellFrame {
			Column(modifier = Modifier.fillMaxSize()) {
				DshTopBar(
					title = NativeStrings.settings,
					leading = {
						Box(
							modifier = Modifier
								.size(dims.settingsBackCircleSize)
								.clip(CircleShape)
								.background(colors.selectorBg)
								.clickable(onClick = onBack),
							contentAlignment = Alignment.Center,
						) {
							DshBackIcon(color = colors.labelPrimary, size = dims.iconMd)
						}
					},
				)
				Box(
					modifier = Modifier.weight(1f).fillMaxWidth(),
					contentAlignment = Alignment.TopCenter,
				) {
					Column(
						modifier = Modifier
							.widthIn(max = spec.settingsRootMaxWidth)
							.fillMaxSize()
							.verticalScroll(rememberScrollState())
							.padding(horizontal = spacing.xl, vertical = spacing.xl),
						verticalArrangement = Arrangement.spacedBy(spacing.xl),
					) {
						// Group 1: DeepSeek 账号 (tri-state: never flash signed-out while accountState == null)
						val accountLoading = state.accountState == null
						val signedIn = state.accountState?.status == "credential-stored"
						val profileName = state.accountProfile?.name?.takeIf { it.isNotBlank() }
						val wallets = state.accountBalance?.wallets.orEmpty()
						val paidWallets = wallets.filter { !it.bonus }
						val bonusWallets = wallets.filter { it.bonus }
						val balanceSummary = formatAccountBalanceSummary(wallets)
						DshKimiSettingsGroup(title = "DeepSeek 账号") {
							if (signedIn && state.accountNotifications.isNotEmpty()) {
								state.accountNotifications.forEach { notif ->
									DshKimiSettingsRow(
										title = notif.title,
										subtitle = notif.body,
									)
									DshHairlineDivider()
								}
							}
							Row(
								modifier = Modifier
									.fillMaxWidth()
									.padding(horizontal = spacing.xl, vertical = spacing.lg),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(spacing.md),
							) {
								Box(
									modifier = Modifier
										.size(dims.settingsAvatarLargeSize)
										.clip(CircleShape)
										.background(colors.selectorBg),
									contentAlignment = Alignment.Center,
								) {
									if (profileName != null) {
										BasicText(profileName.first().uppercase(), style = typography.heading16(colors.labelPrimary))
									} else {
										DshUserIcon(colors.labelSecondary, dims.iconLg)
									}
								}
								Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
									BasicText(
										text = when {
											accountLoading -> "正在同步账号信息…"
											profileName != null -> profileName
											signedIn -> "DeepSeek 已登录账号"
											else -> "未登录 DeepSeek 账号"
										},
										style = typography.bodyStrong14(colors.labelPrimary),
										maxLines = 1,
										overflow = TextOverflow.Ellipsis,
									)
									val sub = when {
										accountLoading -> "正在读取账号状态与余额"
										!state.accountProfile?.contact.isNullOrBlank() -> state.accountProfile?.contact.orEmpty()
										signedIn -> "账号状态正常"
										else -> "在网页视图中登录可同步账号余额与模型"
									}
									BasicText(sub, style = typography.caption12(colors.labelTertiary), maxLines = 1, overflow = TextOverflow.Ellipsis)
								}
								if (!balanceSummary.isNullOrBlank()) {
									BasicText(balanceSummary, style = typography.secondaryStrong13(colors.labelPrimary))
								}
							}
							if (signedIn && (paidWallets.isNotEmpty() || bonusWallets.isNotEmpty())) {
								DshHairlineDivider()
								if (paidWallets.isNotEmpty()) {
									DshKimiSettingsRow(
										title = "充值余额",
										value = formatAccountBalanceSummary(paidWallets),
									)
								}
								if (bonusWallets.isNotEmpty()) {
									if (paidWallets.isNotEmpty()) DshHairlineDivider()
									DshKimiSettingsRow(
										title = "赠金余额",
										value = formatAccountBalanceSummary(bonusWallets),
									)
								}
							}
							if (!accountLoading) {
								DshHairlineDivider()
								if (signedIn && !state.accountState?.usageUrl.isNullOrBlank()) {
									DshKimiSettingsRow(
										title = "查看用量",
										showChevron = true,
										onClick = { openExternalOrWebView(state.accountState?.usageUrl) },
									)
									DshHairlineDivider()
								}
								DshKimiSettingsRow(
									title = if (signedIn) "前往充值" else "前往登录 DeepSeek 账号",
									showChevron = true,
									onClick = {
										if (signedIn) openExternalOrWebView(state.accountState?.topUpUrl ?: state.accountState?.usageUrl)
										else onOpenWebView()
									},
								)
								if (signedIn) {
									DshHairlineDivider()
									DshKimiSettingsRow(
										title = "退出账号",
										destructive = true,
										onClick = { signOutConfirmOpen = true },
									)
								}
							}
						}

						// Group 2: Harness 设置 (official 0.4.1-alpha.1 IA)
						val effectiveDefaultPreset = remember(appearance, state.agentPresetRoster) {
							resolveDefaultAgentPreset(appearance, state.agentPresetRoster)
						}
						DshKimiSettingsGroup(title = "Harness 设置") {
							DshKimiSettingsRow(
								title = "通用设置",
								subtitle = "主题、字号、默认模式与会话记录",
								value = when (appearance.themeMode) {
									DshThemeMode.SYSTEM -> "跟随系统"
									DshThemeMode.LIGHT -> "浅色"
									DshThemeMode.DARK -> "深色"
								},
								showChevron = true,
								onClick = { onOpenCategory(NativeSettingsCategory.GENERAL) },
							)
							DshHairlineDivider()
							DshKimiSettingsRow(
								title = "会话模式",
								subtitle = "选择新任务的默认模式，查看内置与自定义模式",
								value = resolveAgentPresetLabel(effectiveDefaultPreset, state.agentPresetRoster),
								showChevron = true,
								onClick = { onOpenCategory(NativeSettingsCategory.SESSION_MODES) },
							)
							DshHairlineDivider()
							DshKimiSettingsRow(
								title = "模型与 API 密钥",
								subtitle = "服务商连接状态、API 密钥与自定义服务商",
								showChevron = true,
								onClick = { onOpenCategory(NativeSettingsCategory.MODELS_AND_KEYS) },
							)
							DshHairlineDivider()
							val nsCount = state.hostSettings?.namespaces?.count { it.autoGenerate } ?: 0
							DshKimiSettingsRow(
								title = "内置工具与插件参数",
								subtitle = "子智能体、联网搜索、终端与高级配置",
								value = if (nsCount > 0) "$nsCount 项" else null,
								showChevron = true,
								onClick = { onOpenCategory(NativeSettingsCategory.BUILT_IN_TOOLS) },
							)
						}

						// Group 3: DSH Remote 客户端
						DshKimiSettingsGroup(title = "DSH Remote 客户端") {
							DshKimiSettingsRow(
								title = "服务器与隧道连接",
								value = friendlyServerName,
								showChevron = true,
								onClick = onOpenConnectionSettings,
							)
							DshHairlineDivider()
							DshKimiSettingsRow(
								title = "消息通知",
								subtitle = "系统权限：$notificationSystemStatus",
								value = if (notifications.enabled) "已开启" else "已关闭",
								showChevron = true,
								onClick = { onOpenCategory(NativeSettingsCategory.NOTIFICATIONS) },
							)
							DshHairlineDivider()
							DshKimiSettingsRow(
								title = "液态玻璃效果",
								value = glassModeLabel(appearance.glassMode),
								showChevron = true,
								onClick = { onOpenCategory(NativeSettingsCategory.APPEARANCE) },
							)
							val recoveryEntries = state.recoveryReport?.entries?.size ?: 0
							if (recoveryEntries > 0) {
								DshHairlineDivider()
								DshKimiSettingsRow(
									title = "草稿恢复箱",
									value = "$recoveryEntries 项",
									showChevron = true,
									onClick = { onOpenCategory(NativeSettingsCategory.RECOVERY) },
								)
							}
							DshHairlineDivider()
							DshKimiSettingsRow(
								title = NativeStrings.openWebView,
								subtitle = "打开完整桌面兼容网页界面",
								showChevron = true,
								onClick = onOpenWebView,
							)
						}

						state.errorMessage?.let { msg ->
							BasicText(
								text = msg,
								style = typography.caption12(colors.stateErrorPrimary),
								modifier = Modifier.padding(horizontal = spacing.xs),
							)
						}
					}
				}
			}
		}
	}
}

@Composable
private fun NativeGeneralSettingsDetailScreen(
	state: NativeSettingsUiState,
	appearance: NativeAppearanceSettings,
	onBack: () -> Unit,
	onThemeModeChange: (DshThemeMode) -> Unit,
	onChatFontSizeChange: (Int) -> Unit,
	onCodeFontSizeChange: (Int) -> Unit,
	onTerminalFontSizeChange: (Int) -> Unit,
	onShowCodeWorkViewChange: (Boolean) -> Unit,
	onDefaultAgentPresetChange: (String) -> Unit,
	onDefaultPermissionPresetChange: (String) -> Unit,
	onBusySendBehaviorChange: (String) -> Unit,
	onSessionLogUploadChange: (Boolean) -> Unit,
	onOpenSessionModes: () -> Unit = {},
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val spec = DshTheme.specialization
	val typography = DshTheme.typography
	val themeIdx = when (appearance.themeMode) {
		DshThemeMode.SYSTEM -> 0
		DshThemeMode.LIGHT -> 1
		DshThemeMode.DARK -> 2
	}
	val effectiveDefaultPreset = remember(appearance, state.agentPresetRoster) {
		resolveDefaultAgentPreset(appearance, state.agentPresetRoster)
	}
	val hasAutoReview = remember(state.hostSettings) {
		state.hostSettings?.namespaces?.any { it.ns == "auto-review" } == true
	}
	val permOptions = remember(hasAutoReview) {
		buildList {
			add("read-only" to "仅可查看")
			add("workspace-write" to "工作区内修改")
			add("full-access" to "完全权限")
			if (hasAutoReview) add("auto" to "自动")
		}
	}
	val permIdx = permOptions.indexOfFirst { it.first == appearance.defaultPermissionPreset }.coerceAtLeast(1)
	val busyIdx = if (appearance.busySendBehavior == "steer") 1 else 0
	var pendingConfirmPerm by remember { mutableStateOf<String?>(null) }
	var confirmAck by remember { mutableStateOf(false) }

	pendingConfirmPerm?.let { pendingPerm ->
		val isAuto = pendingPerm == "auto"
		DshModalDialog(onDismissRequest = { pendingConfirmPerm = null }, maxWidth = dims.modalFormWidth) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
				if (isAuto) DshPermissionIcon("auto", colors.stateBusinessPrimary, dims.iconLg)
				else DshWarningIcon(colors.stateWarningPrimary, dims.iconLg)
				BasicText(
					text = if (isAuto) NativeStrings.confirmAutoTitle else NativeStrings.confirmFullAccessTitle,
					style = typography.heading16(colors.labelPrimary),
					modifier = Modifier.weight(1f, fill = false),
				)
				if (isAuto) {
					Box(
						modifier = Modifier
							.clip(shapes.xs)
							.background(colors.stateBusinessTertiary)
							.padding(horizontal = spacing.xs, vertical = spacing.xxs),
					) {
						BasicText("EXP", style = typography.micro10(colors.stateBusinessPrimary))
					}
				}
			}
			Spacer(Modifier.height(spacing.md))
			BasicText(
				text = if (isAuto) NativeStrings.confirmAutoDesc else NativeStrings.confirmFullAccessDesc,
				style = typography.secondary13(colors.labelSecondary),
			)
			if (isAuto) {
				Spacer(Modifier.height(spacing.sm))
				Box(
					modifier = Modifier
						.fillMaxWidth()
						.clip(shapes.sm)
						.background(colors.stateWarningSurface)
						.padding(horizontal = spacing.md, vertical = spacing.sm),
				) {
					BasicText(NativeStrings.confirmAutoCost, style = typography.caption12(colors.stateWarningPrimary))
				}
			}
			Spacer(Modifier.height(spacing.md))
			val ackLabel = if (isAuto) NativeStrings.confirmAutoAck else NativeStrings.confirmFullAccessAck
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.clip(shapes.md)
					.background(colors.selectorBg)
					.clickable { confirmAck = !confirmAck }
					.padding(spacing.md),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.md),
			) {
				DshSwitch(
					checked = confirmAck,
					onCheckedChange = { confirmAck = it },
					contentDesc = ackLabel,
				)
				BasicText(ackLabel, style = typography.captionStrong12(colors.labelPrimary))
			}
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(label = NativeStrings.cancel, variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = { pendingConfirmPerm = null })
				Spacer(Modifier.width(spacing.sm))
				DshButton(
					label = if (isAuto) NativeStrings.confirmAutoBtn else NativeStrings.confirmFullAccessBtn,
					variant = if (isAuto) DshButtonVariant.Primary else DshButtonVariant.Danger,
					size = DshButtonSize.Sm,
					enabled = confirmAck,
					onClick = {
						val chosen = pendingPerm
						pendingConfirmPerm = null
						onDefaultPermissionPresetChange(chosen)
					},
				)
			}
		}
	}

	DshTabletShellFrame {
		Column(modifier = Modifier.fillMaxSize()) {
			DetailTopBar(title = "通用设置", onBack = onBack)
			Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
				Column(
					modifier = Modifier
						.widthIn(max = spec.settingsDetailMaxWidth)
						.fillMaxSize()
						.verticalScroll(rememberScrollState())
						.padding(horizontal = spacing.xl, vertical = spacing.lg),
					verticalArrangement = Arrangement.spacedBy(spacing.lg),
				) {
					DshKimiSettingsGroup(title = "外观主题", isDetail = true) {
						Column(modifier = Modifier.padding(spacing.lg)) {
							DshSegmentedControl(
								options = listOf("跟随系统", "浅色", "深色"),
								selectedIndex = themeIdx,
								onSelect = { idx ->
									onThemeModeChange(
										when (idx) {
											1 -> DshThemeMode.LIGHT
											2 -> DshThemeMode.DARK
											else -> DshThemeMode.SYSTEM
										},
									)
								},
								modifier = Modifier.fillMaxWidth(),
							)
						}
					}

					DshKimiSettingsGroup(title = "字号大小", isDetail = true) {
						FontSizeStepperRow("对话正文字号", appearance.chatFontSizeSp, 12, 20, onChatFontSizeChange)
						DshHairlineDivider()
						FontSizeStepperRow("代码块字号", appearance.codeFontSizeSp, 10, 15, onCodeFontSizeChange)
						DshHairlineDivider()
						FontSizeStepperRow("终端字号", appearance.terminalFontSizeSp, 10, 18, onTerminalFontSizeChange)
					}

					DshKimiSettingsGroup(title = "会话与交互", isDetail = true) {
						DshKimiSettingsRow(
							title = "显示代码工作视图",
							subtitle = "在对话顶栏显示「对话 / 轨迹 / 统计」切换栏",
							trailing = {
								DshSwitch(
									checked = appearance.showCodeWorkView,
									onCheckedChange = onShowCodeWorkViewChange,
									contentDesc = "显示代码工作视图",
								)
							},
						)
						DshHairlineDivider()
						DshKimiSettingsRow(
							title = "默认会话模式",
							subtitle = "在发送第一条消息前也可随时切换",
							value = resolveAgentPresetLabel(effectiveDefaultPreset, state.agentPresetRoster),
							showChevron = true,
							onClick = onOpenSessionModes,
						)
						DshHairlineDivider()
						Column(modifier = Modifier.padding(horizontal = spacing.xl, vertical = spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
							BasicText("会话默认权限", style = typography.body14(colors.labelPrimary))
							DshSegmentedControl(
								options = permOptions.map { if (it.first == "auto") "自动 EXP" else it.second },
								selectedIndex = permIdx,
								onSelect = { idx ->
									val target = permOptions.getOrNull(idx)?.first ?: return@DshSegmentedControl
									if (target == appearance.defaultPermissionPreset) return@DshSegmentedControl
									if (target == "full-access" || target == "auto") {
										confirmAck = false
										pendingConfirmPerm = target
									} else {
										onDefaultPermissionPresetChange(target)
									}
								},
								modifier = Modifier.fillMaxWidth(),
							)
						}
						DshHairlineDivider()
						Column(modifier = Modifier.padding(horizontal = spacing.xl, vertical = spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
							BasicText("繁忙时的发送行为", style = DshTheme.typography.body14(DshTheme.colors.labelPrimary))
							DshSegmentedControl(
								options = listOf("排队", "插话"),
								selectedIndex = busyIdx,
								onSelect = { idx -> onBusySendBehaviorChange(if (idx == 1) "steer" else "queue") },
								modifier = Modifier.fillMaxWidth(),
							)
						}
					}

					if (state.sessionLogUploadEnabled != null) {
						DshKimiSettingsGroup(title = "数据管理", isDetail = true) {
							DshKimiSettingsRow(
								title = "在使用官方模型 API 时上传 Session Log",
								trailing = {
									DshSwitch(
										checked = state.sessionLogUploadEnabled,
										onCheckedChange = onSessionLogUploadChange,
										contentDesc = "在使用官方模型 API 时上传 Session Log",
									)
								},
							)
						}
					}

					DshKimiSettingsGroup(title = "关于", isDetail = true) {
						DshKimiSettingsRow(
							title = "当前版本",
							value = BuildConfig.VERSION_NAME,
						)
					}
				}
			}
		}
	}
}

internal data class PresetGuideContent(
	val title: String,
	val intro: String,
	val explanationMd: String,
	val usageMd: String,
)

internal fun presetGuideContentFor(presetId: String): PresetGuideContent? = when (presetId.trim()) {
	"ptc" -> PresetGuideContent(
		title = "智能体模式",
		intro = "编写代码、撰写报告或分析数据时，告诉智能体你的目标和验收标准。",
		explanationMd = """
### 智能体能做什么

智能体可以编写代码、运行测试，或为 DSH 创建插件和会话模式。它也可以查找资料、整理文件、撰写文档和分析数据。

### 在应用中工作

开启「自动电脑操作」后，智能体可以操作你授权的应用，例如查看日历，找出有空的下午。每次工具调用都会被记录，并受你的权限设置约束。
		""".trimIndent(),
		usageMd = """
### 整理周报

> 根据本周的会议记录和 sales.csv 写一页周报。对比本周和上周的销售额，标出缺失的数据，并附上会议记录的链接。

你会得到一份周报，列出销售额的变化和还需核实的数据。

### 找时间散步

> 我已开启「自动电脑操作」。请查看日历，帮我找两个下周工作日下午能散步一小时的时段，不要改动日程。

如果时间允许，智能体会推荐两个时段，日历内容保持不变。

### 预览项目笔记

> 帮我写一个 DSH 插件，在侧栏列出项目里的 Markdown 文件，点选笔记就能预览。安装插件并检查预览是否正常。

你可以在侧栏浏览笔记，智能体还会说明预览功能的验证结果。
		""".trimIndent(),
	)
	"chat" -> PresetGuideContent(
		title = "聊天模式",
		intro = "新建任务时选择「聊天模式」，直接提问、讨论想法，或让它上网查资料。",
		explanationMd = """
### 包含哪些能力

系统提示词只有一句，工具只有联网搜索和阅读链接。每次发消息时会把日期、星期和语言告诉模型。上下文压力达到阈值时自动压缩较早历史；Agent 空闲时可输入 `/compact` 手动压缩。内置预设不加载 Skills、计划、文件工具和终端。

### 什么时候选

适合对话，以及需要从网上获取最新信息的问题。它不能读取或修改工作区里的文件，也不能运行命令。这类工作请用「智能体模式」。
		""".trimIndent(),
		usageMd = """
### 询问最近的事

> Node.js 最新的稳定版有哪些主要变化？列出要点并附上来源链接。

预期产出：一段简短的回答，附带所用网页的链接。

### 讨论一个想法

> 我要给工程团队做十分钟的分享，主题是提示词缓存。帮我列一个提纲，并建议一个值得展示的例子。

预期产出：对话中的一份提纲，不会创建文件。
		""".trimIndent(),
	)
	"standard", "cordis" -> PresetGuideContent(
		title = "传统模式",
		intro = "需要直接调用工具时，可以选择「传统模式」。",
		explanationMd = """
### 工作方式

Agent 直接调用工具来读写文件、检索资料和执行终端命令。包含 Skills、计划、目标、子 Agent、插件管理、只读运行时检查和上下文压缩等能力。
		""".trimIndent(),
		usageMd = """
### 修复一个问题

> 搜索表单连续提交两次后，结果会消失。请定位原因、修复问题并运行相关测试，最后说明原因和修改内容。

预期产出：代码修改、相关测试结果，以及问题原因说明。

### 整理项目资料

> 阅读项目中的 Markdown 记录，整理已经达成的结论和仍待确认的问题，并附上对应文件链接。

预期产出：一份带来源引用的总结，方便回到原文核对。
		""".trimIndent(),
	)
	else -> null
}

@Composable
private fun NativeSessionModesDetailScreen(
	state: NativeSettingsUiState,
	appearance: NativeAppearanceSettings,
	onBack: () -> Unit,
	onDefaultAgentPresetChange: (String) -> Unit,
	onReadAgentPresetSource: suspend (String) -> String?,
	onOpenHostSettings: (String) -> Unit,
	onStartModeDraft: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val spec = DshTheme.specialization
	val typography = DshTheme.typography
	val scope = rememberCoroutineScope()

	val rosterPresets = remember(state.agentPresetRoster) {
		val all = state.agentPresetRoster?.presets.orEmpty()
		if (all.isNotEmpty()) all else selectableAgentPresets(state.agentPresetRoster)
	}
	val effectiveDefaultPreset = remember(appearance, state.agentPresetRoster) {
		resolveDefaultAgentPreset(appearance, state.agentPresetRoster)
	}
	val builtInRows = remember(rosterPresets) { rosterPresets.filter { isBuiltInAgentPreset(it) } }
	val customRows = remember(rosterPresets) { rosterPresets.filter { !isBuiltInAgentPreset(it) } }
	val hasPtcHealthy = remember(rosterPresets) { rosterPresets.any { it.id == "ptc" && it.broken == null } }
	val chatNs = remember(state.hostSettings) { state.hostSettings?.namespaces?.firstOrNull { it.ns == "chat-mode" && it.autoGenerate } }
	val presetNs = remember(state.hostSettings) { state.hostSettings?.namespaces?.firstOrNull { it.ns == "agent-preset" && it.autoGenerate } }

	var guideState by remember { mutableStateOf<Pair<PresetGuideContent, Int>?>(null) }
	var sourceDialogState by remember { mutableStateOf<Pair<String, String>?>(null) }
	var loadingSourceId by remember { mutableStateOf<String?>(null) }

	guideState?.let { (guide, initialPage) ->
		var page by remember(guide) { mutableIntStateOf(initialPage) }
		DshModalDialog(onDismissRequest = { guideState = null }, maxWidth = dims.heroContentMaxWidth) {
			BasicText(guide.title, style = typography.heading16(colors.labelPrimary))
			Spacer(Modifier.height(spacing.xs))
			BasicText(guide.intro, style = typography.secondary13(colors.labelSecondary))
			Spacer(Modifier.height(spacing.md))
			DshSegmentedControl(
				options = listOf("模式说明", "如何使用"),
				selectedIndex = page,
				onSelect = { page = it },
				modifier = Modifier.fillMaxWidth(),
			)
			Spacer(Modifier.height(spacing.md))
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.heightIn(max = dims.modalFormWidth)
					.verticalScroll(rememberScrollState()),
			) {
				NativeMarkdownView(
					markdown = if (page == 0) guide.explanationMd else guide.usageMd,
					bodyFontSizeSp = appearance.chatFontSizeSp,
					codeFontSizeSp = appearance.codeFontSizeSp,
				)
			}
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(label = NativeStrings.close, variant = DshButtonVariant.Outline, size = DshButtonSize.Sm, onClick = { guideState = null })
			}
		}
	}

	sourceDialogState?.let { (title, content) ->
		DshModalDialog(onDismissRequest = { sourceDialogState = null }, maxWidth = dims.heroContentMaxWidth) {
			BasicText("查看配置 · $title", style = typography.heading16(colors.labelPrimary))
			Spacer(Modifier.height(spacing.md))
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.heightIn(max = dims.modalFormWidth)
					.clip(shapes.md)
					.background(colors.selectorBg)
					.verticalScroll(rememberScrollState())
					.padding(spacing.md),
			) {
				BasicText(
					text = content,
					style = typography.caption12(colors.labelPrimary).copy(fontFamily = FontFamily.Monospace),
				)
			}
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(label = NativeStrings.close, variant = DshButtonVariant.Outline, size = DshButtonSize.Sm, onClick = { sourceDialogState = null })
			}
		}
	}

	DshTabletShellFrame {
		Column(modifier = Modifier.fillMaxSize()) {
			DetailTopBar(title = "会话模式", onBack = onBack)
			Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
				Column(
					modifier = Modifier
						.widthIn(max = spec.settingsDetailMaxWidth)
						.fillMaxSize()
						.verticalScroll(rememberScrollState())
						.padding(horizontal = spacing.xl, vertical = spacing.lg),
					verticalArrangement = Arrangement.spacedBy(spacing.lg),
				) {
					BasicText(
						text = "选择新任务的默认模式。有多个模式可选时，你可以在发送第一条消息前切换。",
						style = typography.secondary13(colors.labelSecondary),
					)

					if (builtInRows.isNotEmpty()) {
						DshKimiSettingsGroup(title = "内置", isDetail = true) {
							builtInRows.forEachIndexed { idx, row ->
								if (idx > 0) DshHairlineDivider()
								SessionModePresetCardRow(
									row = row,
									roster = state.agentPresetRoster,
									builtIn = true,
									isDefault = row.id == effectiveDefaultPreset && row.broken == null,
									loadingSource = loadingSourceId == row.id,
									onSelectDefault = { onDefaultAgentPresetChange(row.id) },
									onOpenGuide = { page ->
										presetGuideContentFor(row.id)?.let { guideState = it to page }
									},
									onViewSource = {
										val label = resolveAgentPresetLabel(row.id, state.agentPresetRoster)
										loadingSourceId = row.id
										scope.launch {
											val src = runCatching { onReadAgentPresetSource(row.id) }.getOrNull()
											loadingSourceId = null
											if (!src.isNullOrBlank()) sourceDialogState = label to src
										}
									},
								)
							}
						}
					}

					DshKimiSettingsGroup(title = "自定义", isDetail = true) {
						if (customRows.isEmpty()) {
							DshKimiSettingsRow(
								title = "暂无自定义会话模式",
								subtitle = "可通过下方按钮让智能体帮你创建。",
							)
						} else {
							customRows.forEachIndexed { idx, row ->
								if (idx > 0) DshHairlineDivider()
								SessionModePresetCardRow(
									row = row,
									roster = state.agentPresetRoster,
									builtIn = false,
									isDefault = row.id == effectiveDefaultPreset && row.broken == null,
									loadingSource = loadingSourceId == row.id,
									onSelectDefault = { onDefaultAgentPresetChange(row.id) },
									onOpenGuide = { },
									onViewSource = {
										val label = resolveAgentPresetLabel(row.id, state.agentPresetRoster)
										loadingSourceId = row.id
										scope.launch {
											val src = runCatching { onReadAgentPresetSource(row.id) }.getOrNull()
											loadingSourceId = null
											if (!src.isNullOrBlank()) sourceDialogState = label to src
										}
									},
								)
							}
						}
						if (hasPtcHealthy) {
							DshHairlineDivider()
							DshKimiSettingsRow(
								title = "让 Agent 创建会话模式",
								subtitle = "返回新会话草稿并预填创建提示词",
								showChevron = true,
								onClick = onStartModeDraft,
							)
						}
					}

					if (chatNs != null || presetNs != null) {
						DshKimiSettingsGroup(title = "高级设置", isDetail = true) {
							if (chatNs != null) {
								DshKimiSettingsRow(
									title = "启用聊天模式",
									subtitle = "管理聊天模式是否在新任务中可选",
									showChevron = true,
									onClick = { onOpenHostSettings(chatNs.ns) },
								)
							}
							if (chatNs != null && presetNs != null) DshHairlineDivider()
							if (presetNs != null) {
								DshKimiSettingsRow(
									title = "会话模式高级配置",
									subtitle = "管理传统模式（原标准模式）与默认注册项",
									showChevron = true,
									onClick = { onOpenHostSettings(presetNs.ns) },
								)
							}
						}
					}
				}
			}
		}
	}
}

@Composable
private fun SessionModePresetCardRow(
	row: NativeAgentPresetOption,
	roster: NativeAgentPresetRoster?,
	builtIn: Boolean,
	isDefault: Boolean,
	loadingSource: Boolean,
	onSelectDefault: () -> Unit,
	onOpenGuide: (Int) -> Unit,
	onViewSource: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val label = resolveAgentPresetLabel(row.id, roster)
	val desc = resolveAgentPresetDescription(row.id, roster)
	val hasGuide = builtIn && presetGuideContentFor(row.id) != null
	val isBroken = row.broken != null

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clickable(enabled = !isDefault && !isBroken, onClick = onSelectDefault)
			.padding(horizontal = spacing.xl, vertical = spacing.lg),
		verticalArrangement = Arrangement.spacedBy(spacing.sm),
	) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.sm),
		) {
			Row(
				modifier = Modifier.weight(1f),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.sm),
			) {
				BasicText(
					text = label,
					style = typography.bodyStrong14(colors.labelPrimary),
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
					modifier = Modifier.weight(1f, fill = false),
				)
				if (isBroken) {
					Box(
						modifier = Modifier
							.clip(shapes.xs)
							.background(colors.stateErrorSurface)
							.padding(horizontal = spacing.xs, vertical = spacing.xxs),
					) {
						BasicText("加载失败", style = typography.micro11(colors.stateErrorPrimary))
					}
				} else {
					Box(
						modifier = Modifier
							.clip(shapes.xs)
							.background(if (isDefault) colors.buttonPrimaryFill else colors.selectorBg)
							.padding(horizontal = spacing.xs, vertical = spacing.xxs),
					) {
						BasicText(
							text = if (isDefault) "新任务默认" else if (builtIn) "内置" else "自定义",
							style = typography.micro11(if (isDefault) colors.labelOnColor else colors.labelSecondary),
						)
					}
				}
			}
			BasicText(
				text = row.id,
				style = typography.micro11(colors.labelCaption).copy(fontFamily = FontFamily.Monospace),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
		}
		BasicText(
			text = desc,
			style = typography.caption12(colors.labelSecondary),
		)
		if (isBroken && !row.broken.isNullOrBlank()) {
			BasicText(
				text = row.broken,
				style = typography.caption12(colors.stateErrorPrimary),
			)
		}
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.sm),
		) {
			if (hasGuide) {
				DshButton(
					label = "模式说明",
					variant = DshButtonVariant.Ghost,
					size = DshButtonSize.Sm,
					onClick = { onOpenGuide(0) },
				)
				DshButton(
					label = "如何使用",
					variant = DshButtonVariant.Ghost,
					size = DshButtonSize.Sm,
					onClick = { onOpenGuide(1) },
				)
			}
			Spacer(Modifier.weight(1f))
			DshIconButton(
				contentDesc = "查看配置",
				enabled = !loadingSource,
				onClick = onViewSource,
				tint = colors.labelSecondary,
				iconSize = dims.iconSm,
				containerSize = dims.codeToolbarIconButtonSize,
			) { tint, size -> DshBrowseDocIcon(tint, size) }
		}
	}
}

@Composable
private fun FontSizeStepperRow(
	title: String,
	valueSp: Int,
	minSp: Int,
	maxSp: Int,
	onChange: (Int) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = spacing.xl, vertical = spacing.md),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(spacing.md),
	) {
		BasicText(title, style = typography.body14(colors.labelPrimary), modifier = Modifier.weight(1f))
		DshButton(
			label = "A−",
			variant = DshButtonVariant.Outline,
			size = DshButtonSize.Sm,
			enabled = valueSp > minSp,
			onClick = { onChange(valueSp - 1) },
		)
		BasicText("${valueSp}sp", style = typography.secondaryStrong13(colors.labelPrimary))
		DshButton(
			label = "A+",
			variant = DshButtonVariant.Outline,
			size = DshButtonSize.Sm,
			enabled = valueSp < maxSp,
			onClick = { onChange(valueSp + 1) },
		)
	}
}

@Composable
private fun NativeModelsAndKeysDetailScreen(
	state: NativeSettingsUiState,
	onBack: () -> Unit,
	onRefreshModels: () -> Unit,
	onDiscoverModels: suspend (String, String?, String?, String?, String?) -> Result<List<NativeDiscoveredModel>>,
	onSaveProvider: (
		NativeProviderStatusInfo,
		String,
		Boolean,
		String?,
		String?,
		String?,
		List<NativeConfiguredModelDraft>?,
		Boolean,
		(String?) -> Unit,
	) -> Unit,
	onCreateCustomProvider: (
		String,
		String,
		String,
		String,
		String,
		List<NativeConfiguredModelDraft>,
		(String?) -> Unit,
	) -> Unit,
	onDeleteProvider: (NativeProviderStatusInfo, (String?) -> Unit) -> Unit,
	onSaveAuxiliary: (String?, String?, String?, (String?) -> Unit) -> Unit,
	onClearModelsNotice: () -> Unit,
) {
	val spacing = DshTheme.spacing
	val spec = DshTheme.specialization

	DshTabletShellFrame {
		Column(modifier = Modifier.fillMaxSize()) {
			DetailTopBar(title = "模型", onBack = onBack)
			Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
				Column(
					modifier = Modifier
						.widthIn(max = spec.settingsDetailMaxWidth)
						.fillMaxSize()
						.verticalScroll(rememberScrollState())
						.padding(horizontal = spacing.xl, vertical = spacing.lg),
				) {
					NativeModelsSectionContent(
						state = state,
						onRefreshModels = onRefreshModels,
						onDiscoverModels = onDiscoverModels,
						onSaveProvider = onSaveProvider,
						onCreateCustomProvider = onCreateCustomProvider,
						onDeleteProvider = onDeleteProvider,
						onSaveAuxiliary = onSaveAuxiliary,
						onClearModelsNotice = onClearModelsNotice,
					)
				}
			}
		}
	}
}

@Composable
private fun NativeBuiltInToolsDetailScreen(
	state: NativeSettingsUiState,
	onBack: () -> Unit,
	onOpenHostSettings: (String) -> Unit,
) {
	val spacing = DshTheme.spacing
	val spec = DshTheme.specialization
	var showAdvanced by remember { mutableStateOf(false) }

	val allNs = state.hostSettings?.namespaces.orEmpty()
	val builtIn = allNs.filter { it.ns in builtInNamespaceLabels.keys && it.ns != "session-log-deepseek" && it.ns != "auxiliary-model" }
	val advanced = allNs.filter { it.ns !in builtInNamespaceLabels.keys && it.ns != "session-log-deepseek" && it.autoGenerate }

	DshTabletShellFrame {
		Column(modifier = Modifier.fillMaxSize()) {
			DetailTopBar(title = "内置工具与插件参数", onBack = onBack)
			Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
				Column(
					modifier = Modifier
						.widthIn(max = spec.settingsDetailMaxWidth)
						.fillMaxSize()
						.verticalScroll(rememberScrollState())
						.padding(horizontal = spacing.xl, vertical = spacing.lg),
					verticalArrangement = Arrangement.spacedBy(spacing.lg),
				) {
					if (builtIn.isNotEmpty()) {
						DshKimiSettingsGroup(title = "内置模块", isDetail = true) {
							builtIn.forEachIndexed { idx, ns ->
								if (idx > 0) DshHairlineDivider()
								DshKimiSettingsRow(
									title = builtInNamespaceLabels[ns.ns] ?: ns.ns,
									showChevron = ns.autoGenerate,
									onClick = if (ns.autoGenerate) { { onOpenHostSettings(ns.ns) } } else null,
								)
							}
						}
					} else {
						DshKimiSettingsGroup(title = "内置模块", isDetail = true) {
							DshKimiSettingsRow(title = "当前主机暂无可配置模块")
						}
					}

					if (advanced.isNotEmpty()) {
						DshKimiSettingsGroup(title = "高级配置", isDetail = true) {
							DshKimiSettingsRow(
								title = if (showAdvanced) "收起高级插件配置" else "展开高级插件配置（${advanced.size}）",
								showChevron = !showAdvanced,
								onClick = { showAdvanced = !showAdvanced },
							)
							if (showAdvanced) {
								advanced.forEach { ns ->
									DshHairlineDivider()
									val displayTitle = resolveHostNamespaceLabel(ns.ns)
									DshKimiSettingsRow(
										title = displayTitle,
										subtitle = if (displayTitle != ns.ns) ns.ns else null,
										showChevron = true,
										onClick = { onOpenHostSettings(ns.ns) },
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

@Composable
private fun NativeRecoveryDetailScreen(
	state: NativeSettingsUiState,
	onBack: () -> Unit,
	onOpenRecovery: (NativeRecoveryEntry) -> Unit,
) {
	val spacing = DshTheme.spacing
	val spec = DshTheme.specialization
	val report = state.recoveryReport
	DshTabletShellFrame {
		Column(modifier = Modifier.fillMaxSize()) {
			DetailTopBar(title = "草稿恢复箱", onBack = onBack)
			Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
				Column(
					modifier = Modifier
						.widthIn(max = spec.settingsDetailMaxWidth)
						.fillMaxSize()
						.verticalScroll(rememberScrollState())
						.padding(horizontal = spacing.xl, vertical = spacing.lg),
					verticalArrangement = Arrangement.spacedBy(spacing.lg),
				) {
					DshKimiSettingsGroup(title = "待恢复记录", isDetail = true) {
						val entries = report?.entries.orEmpty()
						if (entries.isEmpty()) {
							DshKimiSettingsRow(title = "暂无待恢复草稿或发送记录")
						} else {
							entries.forEachIndexed { idx, entry ->
								if (idx > 0) DshHairlineDivider()
								NativeRecoveryRow(entry, onOpenRecovery)
							}
						}
					}
				}
			}
		}
	}
}

@Composable
private fun NativeAppearanceSettingsDetailScreen(
	appearance: NativeAppearanceSettings,
	onBack: () -> Unit,
	onGlassModeChange: (GlassMode) -> Unit,
	onGlassShimmerChange: (Boolean) -> Unit,
) {
	val spacing = DshTheme.spacing
	val spec = DshTheme.specialization
	val colors = DshTheme.colors
	val typography = DshTheme.typography
	val sdkInt = Build.VERSION.SDK_INT

	DshTabletShellFrame {
		Column(modifier = Modifier.fillMaxSize()) {
			DetailTopBar(title = "液态玻璃效果", onBack = onBack)
			Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
				Column(
					modifier = Modifier
						.widthIn(max = spec.settingsDetailMaxWidth)
						.fillMaxSize()
						.verticalScroll(rememberScrollState())
						.padding(horizontal = spacing.xl, vertical = spacing.lg),
					verticalArrangement = Arrangement.spacedBy(spacing.lg),
				) {
					DshKimiSettingsGroup(title = "材质模式", isDetail = true) {
						listOf(
							Triple(GlassMode.G0, "关闭（推荐）", "纯色半透明，最高帧率与清晰度"),
							Triple(GlassMode.G1, "标准模糊", "顶栏与输入框轻量背景模糊"),
							Triple(GlassMode.G2, "高级折射", "Android 13+ AGSL 液态玻璃折射效果"),
						).forEachIndexed { idx, (mode, title, desc) ->
							if (idx > 0) DshHairlineDivider()
							val supported = mode != GlassMode.G2 || sdkInt >= 33
							DshSelectableOptionRow(
								label = title,
								description = if (supported) desc else "需要 Android 13 及以上系统",
								selected = appearance.glassMode == mode,
								enabled = supported,
								onClick = { onGlassModeChange(mode) },
								modifier = Modifier.padding(horizontal = spacing.sm, vertical = spacing.xxs),
							)
						}
					}
					if (appearance.glassMode != GlassMode.G0) {
						DshKimiSettingsGroup(title = "细节", isDetail = true) {
							DshKimiSettingsRow(
								title = "高光微光效果",
								trailing = {
									DshSwitch(
										checked = appearance.glassShimmer,
										onCheckedChange = onGlassShimmerChange,
										contentDesc = "高光微光效果",
									)
								},
							)
						}
					}
					BasicText(
						"玻璃效果仅应用于悬浮面板、菜单与输入框，不影响对话正文与列表滚动性能。",
						style = typography.caption12(colors.labelTertiary),
					)
				}
			}
		}
	}
}

@Composable
private fun NativeNotificationsSettingsDetailScreen(
	notifications: NativeNotificationSettings,
	notificationSystemStatus: String,
	onBack: () -> Unit,
	onOpenSystemNotificationSettings: () -> Unit,
	onNotificationsEnabledChange: (Boolean) -> Unit,
	onApprovalsChange: (Boolean) -> Unit,
	onQuestionsChange: (Boolean) -> Unit,
	onTurnCompletionChange: (Boolean) -> Unit,
) {
	val spacing = DshTheme.spacing
	val spec = DshTheme.specialization
	DshTabletShellFrame {
		Column(modifier = Modifier.fillMaxSize()) {
			DetailTopBar(title = "消息通知", onBack = onBack)
			Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
				Column(
					modifier = Modifier
						.widthIn(max = spec.settingsDetailMaxWidth)
						.fillMaxSize()
						.verticalScroll(rememberScrollState())
						.padding(horizontal = spacing.xl, vertical = spacing.lg),
					verticalArrangement = Arrangement.spacedBy(spacing.lg),
				) {
					DshKimiSettingsGroup(title = "系统权限", isDetail = true) {
						DshKimiSettingsRow(
							title = "通知状态",
							value = notificationSystemStatus,
							showChevron = true,
							onClick = onOpenSystemNotificationSettings,
						)
						DshHairlineDivider()
						DshKimiSettingsRow(
							title = "启用会话通知",
							trailing = { DshSwitch(checked = notifications.enabled, onCheckedChange = onNotificationsEnabledChange, contentDesc = "启用会话通知") },
						)
					}
					if (notifications.enabled) {
						DshKimiSettingsGroup(title = "提醒类型", isDetail = true) {
							DshKimiSettingsRow(
								title = "审批确认",
								trailing = { DshSwitch(checked = notifications.approvals, onCheckedChange = onApprovalsChange, contentDesc = "审批确认") },
							)
							DshHairlineDivider()
							DshKimiSettingsRow(
								title = "主机提问",
								trailing = { DshSwitch(checked = notifications.questions, onCheckedChange = onQuestionsChange, contentDesc = "主机提问") },
							)
							DshHairlineDivider()
							DshKimiSettingsRow(
								title = "回复完成",
								trailing = { DshSwitch(checked = notifications.turnCompletion, onCheckedChange = onTurnCompletionChange, contentDesc = "回复完成") },
							)
						}
					}
				}
			}
		}
	}
}

@Composable
private fun DetailTopBar(title: String, onBack: () -> Unit) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	DshTopBar(
		title = title,
		leading = {
			DshIconButton(
				contentDesc = NativeStrings.back,
				onClick = onBack,
				tint = colors.labelPrimary,
				containerSize = dims.settingsBackCircleSize,
			) { tint, size -> DshBackIcon(tint, size) }
		},
	)
}

@Composable
private fun NativeRecoveryRow(
	entry: NativeRecoveryEntry,
	onOpenRecovery: (NativeRecoveryEntry) -> Unit,
) {
	val subtitle = buildList {
		if (entry.draftCharacters > 0) add("含未发送草稿")
		if (entry.attachmentCount > 0) add("${entry.attachmentCount} 个附件")
		if (entry.pendingPromptState != null) add("状态：${entry.pendingPromptState}")
	}.joinToString(" · ")
	DshKimiSettingsRow(
		title = entry.sessionTitle,
		subtitle = subtitle.ifBlank { entry.sessionId },
		showChevron = true,
		onClick = { onOpenRecovery(entry) },
	)
}

private fun glassModeLabel(mode: GlassMode): String = when (mode) {
	GlassMode.G0 -> "关闭"
	GlassMode.G1 -> "标准模糊"
	GlassMode.G2 -> "高级折射"
}

private fun formatAccountBalanceSummary(wallets: List<NativeAccountWallet>): String? {
	if (wallets.isEmpty()) return null
	val parsed = wallets.map { w ->
		val num = w.balance.toBigDecimalOrNull()
		Triple(w, num, if (w.currency == "USD") "$" else "¥")
	}
	val nonZero = parsed.filter { (_, num, _) -> num == null || num.compareTo(java.math.BigDecimal.ZERO) != 0 }
	val shown = if (nonZero.isNotEmpty()) nonZero else listOf(parsed.first())
	return shown.joinToString(" · ") { (_, num, sym) ->
		val formatted = if (num != null) {
			num.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
		} else {
			""
		}
		if (formatted.isNotEmpty()) "$sym$formatted" else "$sym--"
	}
}
