package top.d1studio.dshremote.nativeui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import top.d1studio.dshremote.BuildConfig
import top.d1studio.dshremote.designsystem.DshAgentPresetIcon
import top.d1studio.dshremote.designsystem.DshAnchoredPopover
import top.d1studio.dshremote.designsystem.DshArrowUpRightIcon
import top.d1studio.dshremote.designsystem.DshBackIcon
import top.d1studio.dshremote.designsystem.DshBrowseDocIcon
import top.d1studio.dshremote.designsystem.DshButton
import top.d1studio.dshremote.designsystem.DshButtonSize
import top.d1studio.dshremote.designsystem.DshButtonVariant
import top.d1studio.dshremote.designsystem.DshChevronDownIcon
import top.d1studio.dshremote.designsystem.DshChevronUpIcon
import top.d1studio.dshremote.designsystem.DshCloseIcon
import top.d1studio.dshremote.designsystem.DshDatabaseIcon
import top.d1studio.dshremote.designsystem.DshFollowSystemIcon
import top.d1studio.dshremote.designsystem.DshHairlineDivider
import top.d1studio.dshremote.designsystem.DshIconButton
import top.d1studio.dshremote.designsystem.DshModalDialog
import top.d1studio.dshremote.designsystem.DshMoonIcon
import top.d1studio.dshremote.designsystem.DshPermissionIcon
import top.d1studio.dshremote.designsystem.DshPlusIcon
import top.d1studio.dshremote.designsystem.DshRemoteConnectionIcon
import top.d1studio.dshremote.designsystem.DshSegmentedControl
import top.d1studio.dshremote.designsystem.DshSettingsIcon
import top.d1studio.dshremote.designsystem.DshSunIcon
import top.d1studio.dshremote.designsystem.DshSwitch
import top.d1studio.dshremote.designsystem.DshTheme
import top.d1studio.dshremote.designsystem.DshUserIcon
import top.d1studio.dshremote.designsystem.DshWarningIcon
import top.d1studio.dshremote.designsystem.dshHairlineWidth
import top.d1studio.dshremote.glassspike.GlassMode
import java.math.BigDecimal
import java.math.RoundingMode

private enum class TabletSettingsSection(val id: String, val label: String) {
	ACCOUNT("account", "账号与余额"),
	GENERAL("general", "通用设置"),
	MODELS("models", "模型"),
	AGENT_PRESETS("agent-presets", "会话模式"),
	REMOTE_CONNECTION("remote-connection", "远程连接"),
}

/**
 * 1:1 Official DeepSeek Harness `SettingsRoot.tsx` centered 824x800 R28 modal dialog for Tablet (`>=768dp`).
 * Drops SV-05 Kimi drill-down specialization on tablets per user directive.
 */
@Composable
fun NativeTabletSettingsModal(
	state: NativeSettingsUiState,
	friendlyServerName: String,
	notifications: NativeNotificationSettings,
	notificationSystemStatus: String,
	appearance: NativeAppearanceSettings,
	initialSectionId: String? = null,
	fullScreenHost: Boolean = false,
	onDismiss: () -> Unit,
	onOpenConnectionSettings: () -> Unit,
	onOpenWebView: () -> Unit,
	onOpenSystemNotificationSettings: () -> Unit,
	onNotificationsEnabledChange: (Boolean) -> Unit,
	onApprovalsChange: (Boolean) -> Unit,
	onQuestionsChange: (Boolean) -> Unit,
	onTurnCompletionChange: (Boolean) -> Unit,
	onThemeModeChange: (DshThemeMode) -> Unit,
	onChatFontSizeChange: (Int) -> Unit,
	onCodeFontSizeChange: (Int) -> Unit,
	onTerminalFontSizeChange: (Int) -> Unit,
	onShowCodeWorkViewChange: (Boolean) -> Unit,
	onDefaultAgentPresetChange: (String) -> Unit,
	onDefaultPermissionPresetChange: (String) -> Unit,
	onBusySendBehaviorChange: (String) -> Unit,
	onSessionLogUploadChange: (Boolean) -> Unit,
	onGlassModeChange: (GlassMode) -> Unit,
	onGlassShimmerChange: (Boolean) -> Unit,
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
	onOpenRecovery: (NativeRecoveryEntry) -> Unit,
	onOpenHostSettings: (String) -> Unit,
	onCloseHostSettings: () -> Unit,
	onRefreshHostSettings: () -> Unit,
	onSaveHostSetting: (NativeHostSettingField, String, () -> Unit) -> Unit,
	onResetHostSetting: (NativeHostSettingField) -> Unit,
	onReadAgentPresetSource: suspend (String) -> String?,
	onStartModeDraft: () -> Unit,
	onTogglePresetChatEnabled: (Boolean) -> Unit = {},
	onTogglePresetLegacyEnabled: (Boolean) -> Unit = {},
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val hairline = dshHairlineWidth()

	var activeSection by remember(initialSectionId) {
		mutableStateOf(
			TabletSettingsSection.entries.firstOrNull { it.id == initialSectionId }
				?: TabletSettingsSection.ACCOUNT,
		)
	}

	BackHandler {
		if (state.hostSettingsDetailOpen && !state.hostSettingsSaving) onCloseHostSettings()
		else onDismiss()
	}

	val maskInteraction = remember { MutableInteractionSource() }
	val panelInteraction = remember { MutableInteractionSource() }

	BoxWithConstraints(
		modifier = Modifier
			.fillMaxSize()
			.background(if (fullScreenHost) colors.bgBase else colors.bgMask1)
			.clickable(interactionSource = maskInteraction, indication = null) {
				if (!fullScreenHost) onDismiss()
			},
		contentAlignment = Alignment.Center,
	) {
		val maxPanelH = (maxHeight - dims.settingsModalViewportMargin * 2).coerceAtLeast(dims.modalTallMaxHeight.coerceAtMost(maxHeight))
		val panelHeight = minOf(dims.settingsModalMaxHeight, maxPanelH)
		val maxPanelW = (maxWidth - dims.settingsModalViewportMargin * 2).coerceAtLeast(dims.settingsModalWidth.coerceAtMost(maxWidth))
		val panelWidth = minOf(dims.settingsModalWidth, maxPanelW)

		Row(
			modifier = Modifier
				.width(panelWidth)
				.height(panelHeight)
				.shadow(elevation = dims.elevationProminent, shape = shapes.panel)
				.clip(shapes.panel)
				.background(colors.bgLayer2)
				.border(hairline, colors.borderL2, shapes.panel)
				.clickable(interactionSource = panelInteraction, indication = null) {},
		) {
			// Left Rail (212dp)
			Column(
				modifier = Modifier
					.width(dims.settingsNavRailWidth)
					.fillMaxHeight(),
			) {
				Box(
					modifier = Modifier
						.fillMaxWidth()
						.height(dims.settingsHeaderHeight)
						.padding(start = spacing.xxxl, end = spacing.lg, top = spacing.xxl + spacing.xxs, bottom = spacing.md),
					contentAlignment = Alignment.CenterStart,
				) {
					BasicText("设置", style = typography.heading16(colors.labelPrimary))
				}
				Column(
					modifier = Modifier
						.fillMaxWidth()
						.weight(1f)
						.verticalScroll(rememberScrollState())
						.padding(top = spacing.md + spacing.xxs, start = spacing.lg, end = spacing.lg, bottom = spacing.lg),
					verticalArrangement = Arrangement.spacedBy(spacing.xs),
				) {
					TabletSettingsSection.entries.forEach { section ->
						val selected = section == activeSection
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.height(dims.settingsNavCellHeight)
								.clip(shapes.md)
								.background(if (selected) colors.sidebarNavItemActive else colors.transparent)
								.clickable {
									if (state.hostSettingsDetailOpen) onCloseHostSettings()
									activeSection = section
								}
								.padding(start = spacing.lg, end = spacing.xl)
								.semantics { role = Role.Tab },
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(spacing.md),
						) {
							when (section) {
								TabletSettingsSection.ACCOUNT -> DshUserIcon(colors.labelPrimary, dims.iconMd)
								TabletSettingsSection.GENERAL -> DshSettingsIcon(colors.labelPrimary, dims.iconMd)
								TabletSettingsSection.MODELS -> DshDatabaseIcon(colors.labelPrimary, dims.iconMd)
								TabletSettingsSection.AGENT_PRESETS -> DshAgentPresetIcon(colors.labelPrimary, dims.iconMd)
								TabletSettingsSection.REMOTE_CONNECTION -> DshRemoteConnectionIcon(colors.labelPrimary, dims.iconMd)
							}
							BasicText(
								text = section.label,
								style = typography.body14(colors.labelPrimary),
								maxLines = 1,
								overflow = TextOverflow.Ellipsis,
							)
						}
					}
				}
			}

			// Right Content Column (1fr)
			Column(
				modifier = Modifier
					.weight(1f)
					.fillMaxHeight(),
			) {
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.height(dims.settingsHeaderHeight)
						.padding(top = spacing.xxl, end = spacing.lg + spacing.xxs, bottom = spacing.md, start = spacing.md + spacing.xxs),
					verticalAlignment = Alignment.Top,
					horizontalArrangement = Arrangement.SpaceBetween,
				) {
					if (state.hostSettingsDetailOpen) {
						DshIconButton(
							contentDesc = "返回",
							onClick = onCloseHostSettings,
							tint = colors.labelPrimary,
							iconSize = dims.iconSm,
							containerSize = dims.actionIconButtonSize,
						) { tint, size -> DshBackIcon(tint, size) }
					} else {
						Spacer(Modifier.width(dims.actionIconButtonSize))
					}
					DshIconButton(
						contentDesc = "关闭",
						onClick = onDismiss,
						tint = colors.labelPrimary,
						iconSize = dims.iconSm,
						containerSize = dims.actionIconButtonSize,
					) { tint, size -> DshCloseIcon(tint, size) }
				}

				if (state.hostSettingsDetailOpen) {
					Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
						NativeHostSettingsDetailScreen(
							state = state,
							onBack = onCloseHostSettings,
							onRefresh = onRefreshHostSettings,
							onSave = onSaveHostSetting,
							onResetField = onResetHostSetting,
						)
					}
				} else {
					Column(
						modifier = Modifier
							.weight(1f)
							.fillMaxWidth()
							.verticalScroll(rememberScrollState())
							.padding(start = spacing.xxxl, end = spacing.xxxl, bottom = spacing.xxxl),
					) {
						when (activeSection) {
							TabletSettingsSection.ACCOUNT -> {
								OfficialAccountSection(
									state = state,
									onOpenWebView = onOpenWebView,
								)
							}
							TabletSettingsSection.GENERAL -> {
								OfficialGeneralSection(
									state = state,
									appearance = appearance,
									notifications = notifications,
									notificationSystemStatus = notificationSystemStatus,
									onThemeModeChange = onThemeModeChange,
									onChatFontSizeChange = onChatFontSizeChange,
									onCodeFontSizeChange = onCodeFontSizeChange,
									onTerminalFontSizeChange = onTerminalFontSizeChange,
									onShowCodeWorkViewChange = onShowCodeWorkViewChange,
									onDefaultPermissionPresetChange = onDefaultPermissionPresetChange,
									onBusySendBehaviorChange = onBusySendBehaviorChange,
									onOpenSystemNotificationSettings = onOpenSystemNotificationSettings,
									onNotificationsEnabledChange = onNotificationsEnabledChange,
									onApprovalsChange = onApprovalsChange,
									onQuestionsChange = onQuestionsChange,
									onTurnCompletionChange = onTurnCompletionChange,
									onSessionLogUploadChange = onSessionLogUploadChange,
									onOpenRecovery = onOpenRecovery,
								)
							}
							TabletSettingsSection.MODELS -> {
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
							TabletSettingsSection.AGENT_PRESETS -> {
								OfficialAgentPresetSection(
									state = state,
									appearance = appearance,
									onDefaultAgentPresetChange = onDefaultAgentPresetChange,
									onReadAgentPresetSource = onReadAgentPresetSource,
									onTogglePresetChatEnabled = onTogglePresetChatEnabled,
									onTogglePresetLegacyEnabled = onTogglePresetLegacyEnabled,
									onStartModeDraft = {
										onStartModeDraft()
										onDismiss()
									},
								)
							}
							TabletSettingsSection.REMOTE_CONNECTION -> {
								OfficialRemoteConnectionSection(
									state = state,
									friendlyServerName = friendlyServerName,
									appearance = appearance,
									onOpenConnectionSettings = {
										onDismiss()
										onOpenConnectionSettings()
									},
									onGlassModeChange = onGlassModeChange,
									onGlassShimmerChange = onGlassShimmerChange,
									onOpenHostSettings = onOpenHostSettings,
									onOpenWebView = {
										onDismiss()
										onOpenWebView()
									},
								)
							}
						}
					}
				}
			}
		}
	}
}

private fun formatWalletDisplay(wallets: List<NativeAccountWallet>): String =
	wallets.joinToString(" + ") { w ->
		val sym = if (w.currency.equals("CNY", ignoreCase = true)) "¥" else "$"
		val formatted = w.balance.toBigDecimalOrNull()
			?.setScale(2, RoundingMode.HALF_UP)
			?.toPlainString()
			?: w.balance
		"$sym$formatted"
	}

@Composable
private fun OfficialAccountSection(
	state: NativeSettingsUiState,
	onOpenWebView: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val hairline = dshHairlineWidth()
	val context = LocalContext.current

	fun openUrlOrWebView(url: String?) {
		if (!url.isNullOrBlank() && (url.startsWith("https://") || url.startsWith("http://"))) {
			if (runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isSuccess) return
		}
		onOpenWebView()
	}

	val accState = state.accountState
	// Never flash signed-out while accountState is still null (unknown).
	if (accState == null) {
		Column(
			modifier = Modifier
				.fillMaxWidth()
				.padding(vertical = spacing.md),
			verticalArrangement = Arrangement.spacedBy(spacing.xl),
		) {
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.clip(shapes.xl)
					.background(colors.settingsCardFill)
					.border(hairline, colors.settingsCardStroke, shapes.xl)
					.padding(horizontal = spacing.xl, vertical = spacing.lg),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.md + spacing.xxs),
			) {
				Box(
					modifier = Modifier
						.size(dims.settingsAvatarSize)
						.clip(CircleShape)
						.background(colors.selectorBg),
					contentAlignment = Alignment.Center,
				) {
					DshUserIcon(colors.labelTertiary, dims.iconMd)
				}
				Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
					BasicText("加载中…", style = typography.bodyStrong14(colors.labelPrimary))
					BasicText("正在同步账号状态与余额", style = typography.secondary13(colors.labelTertiary))
				}
			}
		}
		return
	}

	val signedIn = accState.status == "credential-stored"
	if (!signedIn) {
		Column(
			modifier = Modifier
				.fillMaxWidth()
				.padding(top = spacing.section * 3),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.spacedBy(spacing.xxl),
		) {
			Column(
				horizontalAlignment = Alignment.CenterHorizontally,
				verticalArrangement = Arrangement.spacedBy(spacing.xs),
			) {
				BasicText("当前未登录 DeepSeek Harness 账号", style = typography.body14(colors.labelPrimary))
				BasicText("登录 DeepSeek Harness 账号获取专属 API Key", style = typography.caption12(colors.labelTertiary))
			}
			DshButton(
				label = "登录",
				variant = DshButtonVariant.Primary,
				size = DshButtonSize.Md,
				onClick = onOpenWebView,
			)
		}
		return
	}

	val profileName = state.accountProfile?.name?.takeIf { it.isNotBlank() } ?: "已登录 DeepSeek"
	val statusSub = state.accountProfile?.contact?.takeIf { it.isNotBlank() }
		?: if (state.accountProfile == null && state.isLoading) "加载中…" else "账号资料暂不可用"
	val wallets = state.accountBalance?.wallets.orEmpty()
	val paidWallets = wallets.filter { !it.bonus }
	val bonusWallets = wallets.filter { w ->
		w.bonus && (w.balance.toBigDecimalOrNull()?.let { it.compareTo(BigDecimal.ZERO) > 0 } ?: false)
	}
	val showBonusRow = state.accountBalance == null || bonusWallets.isNotEmpty()
	val accountHomeUrl = accState.usageUrl?.let { raw ->
		runCatching {
			val u = java.net.URI(raw)
			"${u.scheme}://${u.authority}/"
		}.getOrNull()
	}

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(vertical = spacing.md),
		verticalArrangement = Arrangement.spacedBy(spacing.xl),
	) {
		// Identity card (AccountSection.tsx)
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.clip(shapes.xl)
				.background(colors.settingsCardFill)
				.border(hairline, colors.settingsCardStroke, shapes.xl)
				.padding(horizontal = spacing.xl, vertical = spacing.lg),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.SpaceBetween,
		) {
			Row(
				modifier = Modifier.weight(1f).heightIn(min = dims.touchTargetMin),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.md + spacing.xxs),
			) {
				Box(
					modifier = Modifier
						.size(dims.settingsAvatarSize)
						.clip(CircleShape)
						.background(colors.selectorBg),
					contentAlignment = Alignment.Center,
				) {
					if (state.accountProfile?.name?.isNotBlank() == true) {
						BasicText(
							text = profileName.first().uppercase(),
							style = typography.secondaryStrong13(colors.labelPrimary),
						)
					} else {
						DshUserIcon(colors.labelTertiary, dims.iconMd)
					}
				}
				Column(modifier = Modifier.weight(1f)) {
					BasicText(
						text = profileName,
						style = typography.bodyStrong14(colors.labelPrimary),
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
					)
					BasicText(
						text = statusSub,
						style = typography.secondary13(colors.labelTertiary),
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
					)
				}
			}
			Row(
				modifier = Modifier
					.clip(shapes.sm)
					.clickable { openUrlOrWebView(accountHomeUrl ?: accState.usageUrl) }
					.padding(horizontal = spacing.xs, vertical = spacing.xs),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.xxs),
			) {
				BasicText("更多账号信息", style = typography.secondary13(colors.labelPrimary))
				DshArrowUpRightIcon(color = colors.labelPrimary, size = dims.iconXs)
			}
		}

		// Balance card (AccountSection.tsx)
		Column(
			modifier = Modifier
				.fillMaxWidth()
				.clip(shapes.xl)
				.background(colors.settingsCardFill)
				.border(hairline, colors.settingsCardStroke, shapes.xl)
				.padding(horizontal = spacing.xl, vertical = spacing.lg),
			verticalArrangement = Arrangement.spacedBy(spacing.md),
		) {
			Row(
				modifier = Modifier.fillMaxWidth().heightIn(min = dims.inputMinHeight),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.SpaceBetween,
			) {
				BasicText("充值余额", style = typography.secondary13(colors.labelPrimary))
				when {
					paidWallets.isNotEmpty() -> BasicText(
						text = formatWalletDisplay(paidWallets),
						style = typography.title18(colors.labelPrimary),
					)
					state.accountBalance == null -> BasicText("加载中…", style = typography.secondary13(colors.labelTertiary))
					else -> BasicText(
						text = "前往开放平台查看",
						style = typography.secondary13(colors.labelTertiary),
						modifier = Modifier.clickable { openUrlOrWebView(accState.usageUrl) },
					)
				}
			}
			if (showBonusRow) {
				DshHairlineDivider()
				Row(
					modifier = Modifier.fillMaxWidth().heightIn(min = dims.inputMinHeight),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.SpaceBetween,
				) {
					BasicText("赠金余额", style = typography.secondary13(colors.labelPrimary))
					when {
						bonusWallets.isNotEmpty() -> BasicText(
							text = formatWalletDisplay(bonusWallets),
							style = typography.title18(colors.labelPrimary),
						)
						else -> BasicText("加载中…", style = typography.secondary13(colors.labelTertiary))
					}
				}
			}
			DshHairlineDivider()
			Row(
				modifier = Modifier.fillMaxWidth().heightIn(min = dims.inputMinHeight),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.SpaceBetween,
			) {
				BasicText("更多", style = typography.secondary13(colors.labelTertiary))
				Row(horizontalArrangement = Arrangement.spacedBy(spacing.md - spacing.xxs)) {
					DshButton(
						label = "查询用量",
						variant = DshButtonVariant.Outline,
						size = DshButtonSize.Md,
						onClick = { openUrlOrWebView(accState.usageUrl) },
					)
					DshButton(
						label = "充值",
						variant = DshButtonVariant.Primary,
						size = DshButtonSize.Md,
						onClick = { openUrlOrWebView(accState.topUpUrl ?: accState.usageUrl) },
					)
				}
			}
		}
	}
}

@Composable
private fun OfficialGeneralGroup(
	title: String,
	content: @Composable () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val hairline = dshHairlineWidth()
	Column(verticalArrangement = Arrangement.spacedBy(spacing.md + spacing.xxs)) {
		BasicText(title, style = typography.secondaryStrong13(colors.labelPrimary))
		Column(
			modifier = Modifier
				.fillMaxWidth()
				.clip(shapes.xl)
				.background(colors.settingsCardFill)
				.border(hairline, colors.settingsCardStroke, shapes.xl)
				.padding(horizontal = spacing.xl),
		) {
			content()
		}
	}
}

@Composable
private fun OfficialFontStepperRow(
	title: String,
	description: String,
	valuePx: Int,
	minPx: Int,
	maxPx: Int,
	onChange: (Int) -> Unit,
	expanded: Boolean? = null,
	onToggleExpand: (() -> Unit)? = null,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography

	Row(
		modifier = Modifier
			.fillMaxWidth()
			.padding(vertical = spacing.xl),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(spacing.md),
	) {
		Column(
			modifier = Modifier.weight(1f).padding(end = spacing.xxl),
			verticalArrangement = Arrangement.spacedBy(spacing.xs),
		) {
			BasicText(title, style = typography.body14(colors.labelPrimary))
			BasicText(description, style = typography.caption12(colors.labelTertiary))
		}
		Row(
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.md),
		) {
			Box(
				modifier = Modifier
					.widthIn(min = dims.settingsFontStepperMinWidth)
					.height(dims.buttonMdHeight)
					.clip(shapes.md)
					.background(colors.bgModulePlatform),
			) {
				BasicText(
					text = valuePx.toString(),
					style = typography.body14(colors.labelPrimary),
					modifier = Modifier.align(Alignment.Center),
				)
				Column(
					modifier = Modifier
						.align(Alignment.CenterEnd)
						.padding(end = spacing.sm),
					verticalArrangement = Arrangement.spacedBy(spacing.xxs),
				) {
					Box(
						modifier = Modifier
							.size(dims.iconMd, dims.iconXs)
							.clip(shapes.xs)
							.background(colors.bgLayer1)
							.clickable(enabled = valuePx < maxPx) { onChange(valuePx + 1) },
						contentAlignment = Alignment.Center,
					) {
						DshChevronUpIcon(if (valuePx < maxPx) colors.labelPrimary else colors.labelCaption, dims.iconXs)
					}
					Box(
						modifier = Modifier
							.size(dims.iconMd, dims.iconXs)
							.clip(shapes.xs)
							.background(colors.bgLayer1)
							.clickable(enabled = valuePx > minPx) { onChange(valuePx - 1) },
						contentAlignment = Alignment.Center,
					) {
						DshChevronDownIcon(if (valuePx > minPx) colors.labelPrimary else colors.labelCaption, dims.iconXs)
					}
				}
			}
			BasicText("px", style = typography.body14(colors.labelSecondary))
			if (expanded != null && onToggleExpand != null) {
				DshIconButton(
					contentDesc = "更多字号设置",
					onClick = onToggleExpand,
					tint = colors.labelSecondary,
					iconSize = dims.iconXs,
					containerSize = dims.codeToolbarIconButtonSize,
				) { tint, size ->
					if (expanded) DshChevronUpIcon(tint, size) else DshChevronDownIcon(tint, size)
				}
			}
		}
	}
}

@Composable
private fun OfficialGeneralSection(
	state: NativeSettingsUiState,
	appearance: NativeAppearanceSettings,
	notifications: NativeNotificationSettings,
	notificationSystemStatus: String,
	onThemeModeChange: (DshThemeMode) -> Unit,
	onChatFontSizeChange: (Int) -> Unit,
	onCodeFontSizeChange: (Int) -> Unit,
	onTerminalFontSizeChange: (Int) -> Unit,
	onShowCodeWorkViewChange: (Boolean) -> Unit,
	onDefaultPermissionPresetChange: (String) -> Unit,
	onBusySendBehaviorChange: (String) -> Unit,
	onOpenSystemNotificationSettings: () -> Unit,
	onNotificationsEnabledChange: (Boolean) -> Unit,
	onApprovalsChange: (Boolean) -> Unit,
	onQuestionsChange: (Boolean) -> Unit,
	onTurnCompletionChange: (Boolean) -> Unit,
	onSessionLogUploadChange: (Boolean) -> Unit,
	onOpenRecovery: (NativeRecoveryEntry) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val hairline = dshHairlineWidth()

	var fontsExpanded by remember { mutableStateOf(false) }
	var pendingConfirmPerm by remember { mutableStateOf<String?>(null) }
	var confirmAck by remember { mutableStateOf(false) }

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
				DshSwitch(checked = confirmAck, onCheckedChange = { confirmAck = it }, contentDesc = ackLabel)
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

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(vertical = spacing.md),
		verticalArrangement = Arrangement.spacedBy(spacing.xxxl + spacing.xs),
	) {
		BasicText("通用设置", style = typography.title18(colors.labelPrimary))

		// Group: 常规
		OfficialGeneralGroup(title = "常规") {
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.padding(vertical = spacing.xl),
				verticalArrangement = Arrangement.spacedBy(spacing.md),
			) {
				BasicText("外观", style = typography.body14(colors.labelPrimary))
				Row(
					modifier = Modifier.fillMaxWidth(),
					horizontalArrangement = Arrangement.spacedBy(spacing.md),
				) {
					listOf(
						Triple(DshThemeMode.LIGHT, "浅色", "light"),
						Triple(DshThemeMode.DARK, "深色", "dark"),
						Triple(DshThemeMode.SYSTEM, "跟随系统", "system"),
					).forEach { (mode, label, kind) ->
						val selected = appearance.themeMode == mode
						Column(
							modifier = Modifier
								.weight(1f)
								.clip(shapes.xl)
								.background(if (selected) colors.appearanceSelectedFill else colors.bgModulePlatform)
								.border(
									hairline,
									if (selected) colors.appearanceSelectedBorder else colors.transparent,
									shapes.xl,
								)
								.clickable { onThemeModeChange(mode) }
								.padding(horizontal = spacing.lg, vertical = spacing.xxl),
							horizontalAlignment = Alignment.CenterHorizontally,
							verticalArrangement = Arrangement.spacedBy(spacing.xs),
						) {
							when (kind) {
								"light" -> DshSunIcon(colors.labelPrimary, dims.iconMd)
								"dark" -> DshMoonIcon(colors.labelPrimary, dims.iconMd)
								else -> DshFollowSystemIcon(colors.labelPrimary, dims.iconMd)
							}
							BasicText(label, style = typography.body14(colors.labelPrimary))
						}
					}
				}
			}
			DshHairlineDivider()
			OfficialFontStepperRow(
				title = "正文字号",
				description = "对话与界面文字大小",
				valuePx = appearance.chatFontSizeSp,
				minPx = 12,
				maxPx = 20,
				onChange = onChatFontSizeChange,
				expanded = fontsExpanded,
				onToggleExpand = { fontsExpanded = !fontsExpanded },
			)
			if (fontsExpanded) {
				DshHairlineDivider()
				OfficialFontStepperRow(
					title = "代码字号",
					description = "代码块与文件预览文字大小",
					valuePx = appearance.codeFontSizeSp,
					minPx = 10,
					maxPx = 15,
					onChange = onCodeFontSizeChange,
				)
				DshHairlineDivider()
				OfficialFontStepperRow(
					title = "终端字号",
					description = "远程终端输出文字大小",
					valuePx = appearance.terminalFontSizeSp,
					minPx = 10,
					maxPx = 18,
					onChange = onTerminalFontSizeChange,
				)
			}
		}

		// Group: 会话偏好
		OfficialGeneralGroup(title = "会话偏好") {
			val selectedPermLabel = permOptions.firstOrNull { it.first == appearance.defaultPermissionPreset }?.second ?: "工作区内修改"
			Row(
				modifier = Modifier.fillMaxWidth().padding(vertical = spacing.xl),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.md),
			) {
				Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
					BasicText("新会话默认权限", style = typography.body14(colors.labelPrimary))
					BasicText("新建会话默认使用的权限模式", style = typography.caption12(colors.labelTertiary))
				}
				DshSettingsDropdownButton(
					valueLabel = selectedPermLabel,
					options = permOptions.map { SettingsDropdownOption(it.first, if (it.first == "auto") "自动 EXP" else it.second) },
					selectedId = appearance.defaultPermissionPreset,
					usePlatformFill = true,
					alignEnd = true,
					onSelect = { target ->
						if (target == appearance.defaultPermissionPreset) return@DshSettingsDropdownButton
						if (target == "full-access" || target == "auto") {
							confirmAck = false
							pendingConfirmPerm = target
						} else {
							onDefaultPermissionPresetChange(target)
						}
					},
				)
			}
			DshHairlineDivider()
			Row(
				modifier = Modifier.fillMaxWidth().padding(vertical = spacing.xl),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.md),
			) {
				Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
					BasicText("显示代码工作视图", style = typography.body14(colors.labelPrimary))
					BasicText("开启后，显示轨迹和本轮代码差异", style = typography.caption12(colors.labelTertiary))
				}
				DshSwitch(
					checked = appearance.showCodeWorkView,
					onCheckedChange = onShowCodeWorkViewChange,
					contentDesc = "显示代码工作视图",
				)
			}
		}

		// Group: 交互与快捷键
		OfficialGeneralGroup(title = "交互与快捷键") {
			val busyLabel = if (appearance.busySendBehavior == "steer") "插话" else "排队"
			Row(
				modifier = Modifier.fillMaxWidth().padding(vertical = spacing.xl),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.md),
			) {
				Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
					BasicText("回答时发送消息", style = typography.body14(colors.labelPrimary))
					BasicText("智能体运行期间发送新消息的处理方式", style = typography.caption12(colors.labelTertiary))
				}
				DshSettingsDropdownButton(
					valueLabel = busyLabel,
					options = listOf(
						SettingsDropdownOption("queue", "排队"),
						SettingsDropdownOption("steer", "插话"),
					),
					selectedId = appearance.busySendBehavior,
					usePlatformFill = true,
					alignEnd = true,
					onSelect = onBusySendBehaviorChange,
				)
			}
		}

		// Group: 通知
		OfficialGeneralGroup(title = "通知") {
			Row(
				modifier = Modifier.fillMaxWidth().padding(vertical = spacing.xl),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.md),
			) {
				Column(
					modifier = Modifier.weight(1f).clickable(onClick = onOpenSystemNotificationSettings),
					verticalArrangement = Arrangement.spacedBy(spacing.xs),
				) {
					BasicText("启用会话通知", style = typography.body14(colors.labelPrimary))
					BasicText("系统权限：$notificationSystemStatus", style = typography.caption12(colors.labelTertiary))
				}
				DshSwitch(
					checked = notifications.enabled,
					onCheckedChange = onNotificationsEnabledChange,
					contentDesc = "启用会话通知",
				)
			}
			if (notifications.enabled) {
				DshHairlineDivider()
				Row(
					modifier = Modifier.fillMaxWidth().padding(vertical = spacing.lg),
					verticalAlignment = Alignment.CenterVertically,
				) {
					BasicText("审批确认", style = typography.body14(colors.labelPrimary), modifier = Modifier.weight(1f))
					DshSwitch(checked = notifications.approvals, onCheckedChange = onApprovalsChange, contentDesc = "审批确认")
				}
				DshHairlineDivider()
				Row(
					modifier = Modifier.fillMaxWidth().padding(vertical = spacing.lg),
					verticalAlignment = Alignment.CenterVertically,
				) {
					BasicText("主机提问", style = typography.body14(colors.labelPrimary), modifier = Modifier.weight(1f))
					DshSwitch(checked = notifications.questions, onCheckedChange = onQuestionsChange, contentDesc = "主机提问")
				}
				DshHairlineDivider()
				Row(
					modifier = Modifier.fillMaxWidth().padding(vertical = spacing.lg),
					verticalAlignment = Alignment.CenterVertically,
				) {
					BasicText("回复完成", style = typography.body14(colors.labelPrimary), modifier = Modifier.weight(1f))
					DshSwitch(checked = notifications.turnCompletion, onCheckedChange = onTurnCompletionChange, contentDesc = "回复完成")
				}
			}
		}

		// Group: 数据管理
		val recoveryEntries = state.recoveryReport?.entries.orEmpty()
		if (state.sessionLogUploadEnabled != null || recoveryEntries.isNotEmpty()) {
			OfficialGeneralGroup(title = "数据管理") {
				state.sessionLogUploadEnabled?.let { enabled ->
					Row(
						modifier = Modifier.fillMaxWidth().padding(vertical = spacing.xl),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.md),
					) {
						BasicText(
							text = "在使用官方模型 API 时上传 Session Log",
							style = typography.body14(colors.labelPrimary),
							modifier = Modifier.weight(1f),
						)
						DshSwitch(
							checked = enabled,
							onCheckedChange = onSessionLogUploadChange,
							contentDesc = "在使用官方模型 API 时上传 Session Log",
						)
					}
				}
				if (state.sessionLogUploadEnabled != null && recoveryEntries.isNotEmpty()) {
					DshHairlineDivider()
				}
				recoveryEntries.forEachIndexed { idx, entry ->
					if (idx > 0) DshHairlineDivider()
					Row(
						modifier = Modifier
							.fillMaxWidth()
							.clickable { onOpenRecovery(entry) }
							.padding(vertical = spacing.lg),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.md),
					) {
						Column(modifier = Modifier.weight(1f)) {
							BasicText(entry.sessionTitle, style = typography.body14(colors.labelPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
							BasicText("含本地未发送草稿", style = typography.caption12(colors.labelTertiary))
						}
						BasicText("恢复", style = typography.secondary13(colors.labelLink))
					}
				}
			}
		}

		// Group: 版本与更新
		OfficialGeneralGroup(title = "版本与更新") {
			Row(
				modifier = Modifier.fillMaxWidth().padding(vertical = spacing.xl),
				verticalAlignment = Alignment.CenterVertically,
			) {
				BasicText("当前版本：${BuildConfig.VERSION_NAME}", style = typography.body14(colors.labelPrimary))
			}
		}
	}
}

@Composable
private fun OfficialAgentPresetSection(
	state: NativeSettingsUiState,
	appearance: NativeAppearanceSettings,
	onDefaultAgentPresetChange: (String) -> Unit,
	onReadAgentPresetSource: suspend (String) -> String?,
	onTogglePresetChatEnabled: (Boolean) -> Unit,
	onTogglePresetLegacyEnabled: (Boolean) -> Unit,
	onStartModeDraft: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val hairline = dshHairlineWidth()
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
	val builtInChat = remember(rosterPresets) { rosterPresets.firstOrNull { it.id == "chat" && isBuiltInAgentPreset(it) } }
	val uiChatNs = remember(state.hostSettings) { state.hostSettings?.namespaces?.firstOrNull { it.ns == "ui-agent-preset" } }
	val registryNs = remember(state.hostSettings) { state.hostSettings?.namespaces?.firstOrNull { it.ns == "agent-preset-registry" } }
	val chatIsDefault = builtInChat?.isDefault == true
	val chatEnabled: Boolean? = if (builtInChat == null) null else (chatIsDefault || (state.hostSettings?.uiAgentPresetChatEnabled ?: true))
	val chatWritable = state.hostSettings?.hostWritable == true && uiChatNs != null
	val registryWritable = state.hostSettings?.hostWritable == true && registryNs != null
	val legacyEnabled: Boolean? = if (state.agentPresetRoster?.legacyAvailable == true) state.agentPresetRoster.legacyEnabled else null
	val visibleBuiltInRows = remember(builtInRows, chatEnabled) {
		builtInRows.filter { it.id != "chat" || chatEnabled == true }
	}

	var advancedMenuOpen by remember { mutableStateOf(false) }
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

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.widthIn(max = dims.settingsSectionMaxWidth),
		verticalArrangement = Arrangement.spacedBy(spacing.xxxl),
	) {
		Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
			BasicText("会话模式", style = typography.heading16(colors.labelPrimary))
			BasicText(
				text = "选择新任务的默认模式。有多个模式可选时，你可以在发送第一条消息前切换。",
				style = typography.body14(colors.labelTertiary),
			)
		}

		// Built-in group (1-column grid matching 0.4.1-alpha.1 AgentPresetSection.module.css)
		if (builtInRows.isNotEmpty()) {
			Column(verticalArrangement = Arrangement.spacedBy(spacing.md + spacing.xxs)) {
				Row(
					modifier = Modifier.fillMaxWidth(),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.SpaceBetween,
				) {
					BasicText("内置", style = typography.captionStrong12(colors.labelTertiary))
					if (chatEnabled != null || legacyEnabled != null) {
						Box {
							DshButton(
								label = "高级设置",
								variant = DshButtonVariant.Ghost,
								size = DshButtonSize.Sm,
								trailingIcon = {
									if (advancedMenuOpen) DshChevronUpIcon(it, dims.iconXs)
									else DshChevronDownIcon(it, dims.iconXs)
								},
								onClick = { advancedMenuOpen = !advancedMenuOpen },
							)
							DshAnchoredPopover(
								expanded = advancedMenuOpen,
								onDismissRequest = { advancedMenuOpen = false },
								width = dims.settingsAdvancedPopoverWidth,
								alignEnd = true,
								offsetY = spacing.xs,
							) {
								Column(
									modifier = Modifier
										.fillMaxWidth()
										.padding(horizontal = spacing.xl),
								) {
									if (chatEnabled != null) {
										Row(
											modifier = Modifier
												.fillMaxWidth()
												.padding(vertical = spacing.xl),
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(spacing.xl),
										) {
											Column(
												modifier = Modifier.weight(1f),
												verticalArrangement = Arrangement.spacedBy(spacing.xs),
											) {
												BasicText("启用聊天模式", style = typography.bodyStrong14(colors.labelPrimary))
												BasicText(
													text = if (chatIsDefault) "请先选择其他默认模式，再关闭聊天模式" else "启用后，可在新任务中选择聊天模式。",
													style = typography.caption12(colors.labelSecondary),
												)
											}
											DshSwitch(
												checked = chatEnabled,
												enabled = chatWritable && !chatIsDefault,
												onCheckedChange = onTogglePresetChatEnabled,
												contentDesc = "启用聊天模式",
											)
										}
									}
									if (chatEnabled != null && legacyEnabled != null) {
										DshHairlineDivider()
									}
									if (legacyEnabled != null) {
										Row(
											modifier = Modifier
												.fillMaxWidth()
												.padding(vertical = spacing.xl),
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(spacing.xl),
										) {
											Column(
												modifier = Modifier.weight(1f),
												verticalArrangement = Arrangement.spacedBy(spacing.xs),
											) {
												BasicText("启用传统模式（原标准模式）", style = typography.bodyStrong14(colors.labelPrimary))
												BasicText(
													text = "启用后，可在新任务中选择传统模式。",
													style = typography.caption12(colors.labelSecondary),
												)
											}
											DshSwitch(
												checked = legacyEnabled,
												enabled = registryWritable,
												onCheckedChange = onTogglePresetLegacyEnabled,
												contentDesc = "启用传统模式（原标准模式）",
											)
										}
									}
								}
							}
						}
					}
				}
				Column(verticalArrangement = Arrangement.spacedBy(spacing.lg)) {
					visibleBuiltInRows.forEach { row ->
						OfficialPresetGridCard(
							row = row,
							roster = state.agentPresetRoster,
							builtIn = true,
							isDefault = row.id == effectiveDefaultPreset && row.broken == null,
							loadingSource = loadingSourceId == row.id,
							fillHeight = false,
							modifier = Modifier.fillMaxWidth(),
							onSelectDefault = { onDefaultAgentPresetChange(row.id) },
							onOpenGuide = { page -> presetGuideContentFor(row.id)?.let { guideState = it to page } },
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
		}

		// Custom group + dashed creator button
		Column(verticalArrangement = Arrangement.spacedBy(spacing.md + spacing.xxs)) {
			BasicText("自定义", style = typography.captionStrong12(colors.labelTertiary))
			if (customRows.isNotEmpty()) {
				customRows.chunked(2).forEach { pair ->
					Row(
						modifier = Modifier
							.fillMaxWidth()
							.height(IntrinsicSize.Max),
						horizontalArrangement = Arrangement.spacedBy(spacing.lg),
					) {
						pair.forEach { row ->
							OfficialPresetGridCard(
								row = row,
								roster = state.agentPresetRoster,
								builtIn = false,
								isDefault = row.id == effectiveDefaultPreset && row.broken == null,
								loadingSource = loadingSourceId == row.id,
								fillHeight = true,
								modifier = Modifier
									.weight(1f)
									.fillMaxHeight(),
								onSelectDefault = { onDefaultAgentPresetChange(row.id) },
								onOpenGuide = {},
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
						if (pair.size == 1) Spacer(Modifier.weight(1f))
					}
				}
			}
			if (hasPtcHealthy) {
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.height(dims.settingsAddButtonHeight)
						.clip(shapes.lg)
						.dshDashedRoundedBorder(colors.borderL3, DshTheme.radii.lg, dims.borderStandard)
						.clickable(onClick = onStartModeDraft)
						.semantics { role = Role.Button },
					horizontalArrangement = Arrangement.Center,
					verticalAlignment = Alignment.CenterVertically,
				) {
					DshPlusIcon(color = colors.labelPrimary, size = dims.iconSm)
					Spacer(Modifier.width(spacing.sm))
					BasicText("让 Agent 创建会话模式", style = typography.body14(colors.labelPrimary))
				}
			}
		}
	}
}

@Composable
private fun OfficialPresetGridCard(
	row: NativeAgentPresetOption,
	roster: NativeAgentPresetRoster?,
	builtIn: Boolean,
	isDefault: Boolean,
	loadingSource: Boolean,
	fillHeight: Boolean,
	modifier: Modifier = Modifier,
	onSelectDefault: () -> Unit,
	onOpenGuide: (Int) -> Unit,
	onViewSource: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val hairline = dshHairlineWidth()
	val label = resolveAgentPresetLabel(row.id, roster)
	val desc = resolveAgentPresetDescription(row.id, roster)
	val isBroken = row.broken != null
	val hasGuide = builtIn && presetGuideContentFor(row.id) != null

	Column(
		modifier = modifier
			.clip(shapes.xl)
			.background(if (isDefault) colors.bgModulePlatform else colors.settingsCardFill)
			.border(
				hairline,
				when {
					isBroken -> colors.stateErrorPrimary
					isDefault -> colors.borderSelected
					else -> colors.settingsCardStroke
				},
				shapes.xl,
			),
	) {
		Column(
			modifier = Modifier
				.fillMaxWidth()
				.then(if (fillHeight) Modifier.weight(1f) else Modifier)
				.clickable(enabled = !isDefault && !isBroken, onClick = onSelectDefault)
				.padding(start = spacing.xl, end = spacing.xl, top = spacing.lg + spacing.xxs, bottom = spacing.lg),
			verticalArrangement = Arrangement.spacedBy(spacing.lg),
		) {
			Row(
				modifier = Modifier.fillMaxWidth(),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.SpaceBetween,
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
					Box(
						modifier = Modifier
							.clip(shapes.xs)
							.background(if (isDefault) colors.buttonPrimaryFill else colors.transparent)
							.then(if (isDefault) Modifier else Modifier.border(hairline, colors.borderL3, shapes.xs))
							.padding(horizontal = spacing.sm, vertical = spacing.xxs),
					) {
						BasicText(
							text = when {
								isBroken -> "加载失败"
								isDefault -> "新任务默认"
								builtIn -> "内置"
								else -> "自定义"
							},
							style = typography.micro11(if (isDefault) colors.labelPrimaryForeground else colors.labelSecondary),
						)
					}
				}
				Spacer(Modifier.width(spacing.sm))
				BasicText(
					text = row.id,
					style = typography.micro11(colors.labelTertiary).copy(fontFamily = FontFamily.Monospace),
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
				)
			}
			BasicText(
				text = desc,
				style = typography.secondary13(colors.labelSecondary),
				maxLines = 4,
				overflow = TextOverflow.Ellipsis,
			)
		}
		DshHairlineDivider()
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.padding(horizontal = spacing.md + spacing.xxs, vertical = spacing.sm),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.xs),
		) {
			if (hasGuide) {
				DshButton(label = "模式说明", variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = { onOpenGuide(0) })
				DshButton(label = "如何使用", variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = { onOpenGuide(1) })
			}
			Spacer(Modifier.weight(1f))
			DshIconButton(
				contentDesc = "查看配置",
				enabled = !loadingSource,
				onClick = onViewSource,
				tint = colors.labelTertiary,
				iconSize = dims.iconSm,
				containerSize = dims.actionIconButtonSize,
			) { tint, size -> DshBrowseDocIcon(tint, size) }
		}
	}
}

@Composable
private fun OfficialRemoteConnectionSection(
	state: NativeSettingsUiState,
	friendlyServerName: String,
	appearance: NativeAppearanceSettings,
	onOpenConnectionSettings: () -> Unit,
	onGlassModeChange: (GlassMode) -> Unit,
	onGlassShimmerChange: (Boolean) -> Unit,
	onOpenHostSettings: (String) -> Unit,
	onOpenWebView: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	val sdkInt = Build.VERSION.SDK_INT
	var showAdvancedNs by remember { mutableStateOf(false) }

	val allNs = state.hostSettings?.namespaces.orEmpty()
	val builtIn = allNs.filter { it.ns in builtInNamespaceLabels.keys && it.ns != "session-log-deepseek" && it.ns != "auxiliary-model" }
	val advanced = allNs.filter { it.ns !in builtInNamespaceLabels.keys && it.ns != "session-log-deepseek" && it.autoGenerate }

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.widthIn(max = DshTheme.dimensions.settingsSectionMaxWidth),
		verticalArrangement = Arrangement.spacedBy(spacing.xxxl),
	) {
		Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
			BasicText("远程连接", style = typography.heading16(colors.labelPrimary))
			BasicText("管理当前连接的 DSH Remote 网关、隧道与客户端专属选项。", style = typography.body14(colors.labelTertiary))
		}

		OfficialGeneralGroup(title = "当前服务器") {
			Row(
				modifier = Modifier.fillMaxWidth().padding(vertical = spacing.xl),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.md),
			) {
				Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
					BasicText(friendlyServerName, style = typography.bodyStrong14(colors.labelPrimary))
					BasicText(state.endpoint, style = typography.caption12(colors.labelTertiary), maxLines = 1, overflow = TextOverflow.Ellipsis)
					BasicText(state.certificateSummary, style = typography.micro11(colors.labelCaption))
				}
				DshButton(
					label = "切换或管理服务器",
					variant = DshButtonVariant.Outline,
					size = DshButtonSize.Md,
					onClick = onOpenConnectionSettings,
				)
			}
			DshHairlineDivider()
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.clickable(onClick = onOpenWebView)
					.padding(vertical = spacing.lg),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.SpaceBetween,
			) {
				Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
					BasicText(NativeStrings.openWebView, style = typography.body14(colors.labelPrimary))
					BasicText("打开完整桌面兼容网页界面", style = typography.caption12(colors.labelTertiary))
				}
				DshButton(label = "打开", variant = DshButtonVariant.Outline, size = DshButtonSize.Sm, onClick = onOpenWebView)
			}
		}

		OfficialGeneralGroup(title = "客户端材质") {
			Row(
				modifier = Modifier.fillMaxWidth().padding(vertical = spacing.xl),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.md),
			) {
				Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
					BasicText("液态玻璃材质", style = typography.body14(colors.labelPrimary))
					BasicText("应用于悬浮面板、菜单与输入框", style = typography.caption12(colors.labelTertiary))
				}
				DshSettingsDropdownButton(
					valueLabel = when (appearance.glassMode) {
						GlassMode.G0 -> "关闭"
						GlassMode.G1 -> "标准模糊"
						GlassMode.G2 -> "高级折射"
					},
					options = listOf(
						SettingsDropdownOption(GlassMode.G0.name, "关闭"),
						SettingsDropdownOption(GlassMode.G1.name, "标准模糊"),
						SettingsDropdownOption(GlassMode.G2.name, if (sdkInt >= 33) "高级折射" else "高级折射（需 Android 13+）", enabled = sdkInt >= 33),
					),
					selectedId = appearance.glassMode.name,
					usePlatformFill = true,
					alignEnd = true,
					onSelect = { name ->
						GlassMode.entries.firstOrNull { it.name == name }?.let(onGlassModeChange)
					},
				)
			}
			if (appearance.glassMode != GlassMode.G0) {
				DshHairlineDivider()
				Row(
					modifier = Modifier.fillMaxWidth().padding(vertical = spacing.lg),
					verticalAlignment = Alignment.CenterVertically,
				) {
					BasicText("高光微光效果", style = typography.body14(colors.labelPrimary), modifier = Modifier.weight(1f))
					DshSwitch(checked = appearance.glassShimmer, onCheckedChange = onGlassShimmerChange, contentDesc = "高光微光效果")
				}
			}
		}

		if (builtIn.isNotEmpty() || advanced.isNotEmpty()) {
			OfficialGeneralGroup(title = "内置工具与插件参数") {
				builtIn.forEachIndexed { idx, ns ->
					if (idx > 0) DshHairlineDivider()
					Row(
						modifier = Modifier
							.fillMaxWidth()
							.clickable(enabled = ns.autoGenerate) { onOpenHostSettings(ns.ns) }
							.padding(vertical = spacing.lg),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.SpaceBetween,
					) {
						BasicText(builtInNamespaceLabels[ns.ns] ?: ns.ns, style = typography.body14(colors.labelPrimary))
						if (ns.autoGenerate) BasicText("配置", style = typography.secondary13(colors.labelLink))
					}
				}
				if (advanced.isNotEmpty()) {
					if (builtIn.isNotEmpty()) DshHairlineDivider()
					Row(
						modifier = Modifier
							.fillMaxWidth()
							.clickable { showAdvancedNs = !showAdvancedNs }
							.padding(vertical = spacing.lg),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.SpaceBetween,
					) {
						BasicText(
							text = if (showAdvancedNs) "收起高级插件配置" else "展开高级插件配置（${advanced.size}）",
							style = typography.body14(colors.labelPrimary),
						)
						BasicText(if (showAdvancedNs) "收起" else "展开", style = typography.secondary13(colors.labelTertiary))
					}
					if (showAdvancedNs) {
						advanced.forEach { ns ->
							DshHairlineDivider()
							val displayTitle = resolveHostNamespaceLabel(ns.ns)
							Row(
								modifier = Modifier
									.fillMaxWidth()
									.clickable { onOpenHostSettings(ns.ns) }
									.padding(vertical = spacing.lg),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.SpaceBetween,
							) {
								Column(modifier = Modifier.weight(1f)) {
									BasicText(displayTitle, style = typography.body14(colors.labelPrimary))
									if (displayTitle != ns.ns) {
										BasicText(ns.ns, style = typography.micro11(colors.labelTertiary))
									}
								}
								BasicText("配置", style = typography.secondary13(colors.labelLink))
							}
						}
					}
				}
			}
		}
	}
}
