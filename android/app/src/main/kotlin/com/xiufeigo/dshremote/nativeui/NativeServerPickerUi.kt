package com.xiufeigo.dshremote.nativeui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import com.xiufeigo.dshremote.ProfileStore
import com.xiufeigo.dshremote.VisitorConfig
import com.xiufeigo.dshremote.designsystem.DshAnchoredPopover
import com.xiufeigo.dshremote.designsystem.DshButton
import com.xiufeigo.dshremote.designsystem.DshButtonSize
import com.xiufeigo.dshremote.designsystem.DshButtonVariant
import com.xiufeigo.dshremote.designsystem.DshCheckIcon
import com.xiufeigo.dshremote.designsystem.DshChevronDownIcon
import com.xiufeigo.dshremote.designsystem.DshCloseIcon
import com.xiufeigo.dshremote.designsystem.DshEditIcon
import com.xiufeigo.dshremote.designsystem.DshEyeIcon
import com.xiufeigo.dshremote.designsystem.DshIconButton
import com.xiufeigo.dshremote.designsystem.DshMenuDivider
import com.xiufeigo.dshremote.designsystem.DshMenuRow
import com.xiufeigo.dshremote.designsystem.DshMenuSectionHeader
import com.xiufeigo.dshremote.designsystem.DshModalDialog
import com.xiufeigo.dshremote.designsystem.DshPlusIcon
import com.xiufeigo.dshremote.designsystem.DshSegmentedControl
import com.xiufeigo.dshremote.designsystem.DshServerIcon
import com.xiufeigo.dshremote.designsystem.DshSettingsIcon
import com.xiufeigo.dshremote.designsystem.DshStatusDot
import com.xiufeigo.dshremote.designsystem.DshStopSquareIcon
import com.xiufeigo.dshremote.designsystem.DshTextField
import com.xiufeigo.dshremote.designsystem.DshTheme
import com.xiufeigo.dshremote.designsystem.dshHairlineWidth

internal data class NativeServerFormTarget(
	val isTunnel: Boolean,
	val tunnel: ProfileStore.Profile? = null,
	val direct: ProfileStore.DirectNode? = null,
)

/**
 * Refined SV-06 compact server picker pill + anchored floating dropdown (`DshAnchoredPopover`).
 * Never pushes sidebar content inline.
 */
@Composable
internal fun NativeServerPickerPill(
	serverSnapshot: NativeServerSnapshot,
	expanded: Boolean,
	tunnelRunning: Boolean,
	hasError: Boolean,
	isConnecting: Boolean,
	onToggle: () -> Unit,
	onDismiss: () -> Unit,
	onSelectServer: (NativeServerEntry) -> Unit,
	onAddServer: () -> Unit,
	onEditServer: (NativeServerEntry) -> Unit,
	onPasteImport: () -> Unit,
	onStopTunnel: () -> Unit,
	onManageServers: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val spec = DshTheme.specialization
	val typography = DshTheme.typography
	val currentEntry = serverSnapshot.entries.firstOrNull { it.isCurrent }
	val modeBadge = when (currentEntry?.kind) {
		NativeExistingSessionResolver.KIND_TUNNEL -> "隧道"
		NativeExistingSessionResolver.KIND_DIRECT -> "直连"
		else -> null
	}
	val dotColor = when {
		hasError -> colors.stateErrorPrimary
		isConnecting -> colors.stateWarningPrimary
		else -> colors.stateSuccessPrimary
	}

	Box(modifier = modifier.fillMaxWidth()) {
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.heightIn(min = spec.serverPickerControlHeight)
				.clip(shapes.md)
				.background(if (expanded) colors.interactiveBgHover else colors.bgBase)
				.border(dshHairlineWidth(), colors.borderL3, shapes.md)
				.clickable(onClick = onToggle)
				.padding(start = dims.sidebarInlinePadding, end = spacing.md, top = spacing.xs, bottom = spacing.xs)
				.semantics {
					role = Role.Button
					contentDescription = NativeStrings.switchServer
				},
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(dims.sidebarLabelGap),
		) {
			Box(
				modifier = Modifier.width(dims.sidebarLeadingSlotWidth),
				contentAlignment = Alignment.Center,
			) {
				DshStatusDot(color = dotColor, size = dims.smallDotSize)
			}
			BasicText(
				text = serverSnapshot.currentName,
				style = typography.secondaryStrong13(colors.labelPrimary),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.weight(1f),
			)
			if (modeBadge != null) {
				Box(
					modifier = Modifier
						.clip(shapes.xs)
						.background(colors.selectorBg)
						.padding(horizontal = spacing.xs + spacing.xxs, vertical = spacing.xxs),
				) {
					BasicText(
						text = modeBadge,
						style = typography.micro10(colors.labelTertiary),
						maxLines = 1,
					)
				}
			}
			DshChevronDownIcon(color = colors.labelTertiary, size = dims.iconXs)
		}

		DshAnchoredPopover(
			expanded = expanded,
			onDismissRequest = onDismiss,
			width = dims.popoverCompactWidth,
		) {
			DshMenuSectionHeader(title = NativeStrings.switchServer)
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.heightIn(max = dims.serverPickerMenuMaxHeight)
					.verticalScroll(rememberScrollState()),
			) {
				if (serverSnapshot.entries.isEmpty()) {
					BasicText(
						text = "尚未配置服务器",
						style = typography.caption12(colors.labelTertiary),
						modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
					)
				} else {
					serverSnapshot.entries.forEach { entry ->
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.heightIn(min = dims.serverPickerRowMinHeight)
								.clip(shapes.md)
								.background(if (entry.isCurrent) colors.interactiveBgHover else colors.transparent)
								.clickable(enabled = entry.enabled) {
									onDismiss()
									onSelectServer(entry)
								}
								.padding(horizontal = spacing.md, vertical = spacing.sm),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(spacing.sm),
						) {
							DshStatusDot(
								color = when {
									!entry.enabled -> colors.labelCaption
									entry.isCurrent -> dotColor
									else -> colors.borderL4
								},
								size = dims.smallDotSize,
							)
							Column(modifier = Modifier.weight(1f)) {
								BasicText(
									text = entry.name,
									style = if (entry.isCurrent) {
										typography.secondaryStrong13(colors.labelPrimary)
									} else {
										typography.secondary13(colors.labelPrimary)
									},
									maxLines = 1,
									overflow = TextOverflow.Ellipsis,
								)
								BasicText(
									text = entry.detail,
									style = typography.micro11(colors.labelTertiary),
									maxLines = 1,
									overflow = TextOverflow.Ellipsis,
								)
							}
							if (entry.isCurrent) {
								DshCheckIcon(color = colors.stateBusinessPrimary, size = dims.iconSm)
							}
							DshIconButton(
								contentDesc = "编辑 ${entry.name}",
								onClick = {
									onDismiss()
									onEditServer(entry)
								},
								tint = colors.labelTertiary,
								iconSize = dims.iconSm,
								containerSize = dims.sidebarActionButtonSize,
							) { tint, size -> DshEditIcon(tint, size) }
						}
					}
				}
			}
			DshMenuDivider()
			DshMenuRow(
				label = "添加服务器",
				leadingIcon = { DshPlusIcon(it, dims.iconSm) },
				onClick = {
					onDismiss()
					onAddServer()
				},
			)
			DshMenuRow(
				label = "粘贴导入链接",
				leadingIcon = { DshServerIcon(it, dims.iconSm) },
				onClick = {
					onDismiss()
					onPasteImport()
				},
			)
			if (tunnelRunning) {
				DshMenuRow(
					label = "停止隧道",
					destructive = true,
					leadingIcon = { DshStopSquareIcon(it, dims.iconXs) },
					onClick = {
						onDismiss()
						onStopTunnel()
					},
				)
			}
			DshMenuRow(
				label = "服务器管理…",
				leadingIcon = { DshSettingsIcon(it, dims.iconSm) },
				onClick = {
					onDismiss()
					onManageServers()
				},
			)
		}
	}
}

/**
 * SV-06 refined inline modal form matching `tablet-form-2.png` with `隧道 | 直连` segmented switch,
 * proper keyboard types, secret show/hide toggles, strategy cards, cert pin reset & delete.
 */
@Composable
internal fun NativeServerEditDialog(
	initialTarget: NativeServerFormTarget,
	onDismiss: () -> Unit,
	onSaveDirect: (existingId: String?, name: String, url: String) -> NativeServerSaveResult,
	onSaveTunnel: (
		existingId: String?,
		name: String,
		serverAddr: String,
		serverPort: Int,
		tunnelName: String,
		authToken: String,
		secretKey: String,
		strategy: String,
	) -> NativeServerSaveResult,
	onDeleteDirect: (String) -> Unit,
	onDeleteTunnel: (String) -> Unit,
	onResetPin: (kind: String, id: String, rawUrl: String?) -> Unit,
	onConnectAfterSave: (kind: String, id: String) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography

	val isEditing = initialTarget.tunnel != null || initialTarget.direct != null
	var modeIndex by remember(initialTarget) { mutableIntStateOf(if (initialTarget.isTunnel) 0 else 1) }

	// Direct fields
	var directName by remember(initialTarget) { mutableStateOf(initialTarget.direct?.name.orEmpty()) }
	var directUrl by remember(initialTarget) { mutableStateOf(initialTarget.direct?.url.orEmpty()) }

	// Tunnel fields
	var tunnelNameLabel by remember(initialTarget) { mutableStateOf(initialTarget.tunnel?.name.orEmpty()) }
	var serverAddr by remember(initialTarget) { mutableStateOf(initialTarget.tunnel?.serverAddr.orEmpty()) }
	var serverPort by remember(initialTarget) {
		mutableStateOf(initialTarget.tunnel?.serverPort?.takeIf { it > 0 }?.toString().orEmpty())
	}
	var frpTunnelName by remember(initialTarget) { mutableStateOf(initialTarget.tunnel?.tunnelName.orEmpty()) }
	var authToken by remember(initialTarget) { mutableStateOf(initialTarget.tunnel?.authToken.orEmpty()) }
	var secretKey by remember(initialTarget) { mutableStateOf(initialTarget.tunnel?.secretKey.orEmpty()) }
	var strategy by remember(initialTarget) {
		mutableStateOf(initialTarget.tunnel?.strategy?.ifBlank { VisitorConfig.STRATEGY_P2P } ?: VisitorConfig.STRATEGY_P2P)
	}
	var showToken by remember { mutableStateOf(false) }
	var showSecret by remember { mutableStateOf(false) }
	var errorMsg by remember { mutableStateOf<String?>(null) }
	var pinResetDone by remember { mutableStateOf(false) }

	DshModalDialog(
		onDismissRequest = onDismiss,
		maxWidth = dims.modalFormWidth,
	) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.sm),
		) {
			BasicText(
				text = if (isEditing) "编辑服务器" else "添加服务器",
				style = typography.heading16(colors.labelPrimary),
				modifier = Modifier.weight(1f),
			)
			DshIconButton(
				contentDesc = NativeStrings.close,
				onClick = onDismiss,
				tint = colors.labelTertiary,
				iconSize = dims.iconSm,
				containerSize = dims.sidebarActionButtonSize,
			) { tint, size -> DshCloseIcon(tint, size) }
		}
		Spacer(Modifier.height(spacing.md))

		if (!isEditing) {
			DshSegmentedControl(
				options = listOf("隧道", "直连"),
				selectedIndex = modeIndex,
				onSelect = {
					modeIndex = it
					errorMsg = null
				},
				modifier = Modifier.fillMaxWidth(),
			)
			Spacer(Modifier.height(spacing.md))
		}

		Column(
			modifier = Modifier
				.fillMaxWidth()
				.heightIn(max = dims.modalTallMaxHeight)
				.verticalScroll(rememberScrollState()),
			verticalArrangement = Arrangement.spacedBy(spacing.md),
		) {
			if (modeIndex == 1) {
				FormField(
					label = "名称（可选）",
					value = directName,
					onValueChange = { directName = it },
					placeholder = "例如：家里电脑",
					imeAction = ImeAction.Next,
				)
				FormField(
					label = "HTTPS 网关地址",
					value = directUrl,
					onValueChange = { directUrl = it; errorMsg = null },
					placeholder = "https://example.com:8443",
					keyboardType = KeyboardType.Uri,
					imeAction = ImeAction.Done,
				)
			} else {
				FormField(
					label = "名称（可选）",
					value = tunnelNameLabel,
					onValueChange = { tunnelNameLabel = it },
					placeholder = "例如：办公机隧道",
					imeAction = ImeAction.Next,
				)
				Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
					FormField(
						label = "中转 VPS 地址",
						value = serverAddr,
						onValueChange = { serverAddr = it; errorMsg = null },
						placeholder = "frps.example.com",
						keyboardType = KeyboardType.Uri,
						imeAction = ImeAction.Next,
						modifier = Modifier.weight(1.7f),
					)
					FormField(
						label = "控制端口",
						value = serverPort,
						onValueChange = { serverPort = it.filter { ch -> ch.isDigit() }.take(5); errorMsg = null },
						placeholder = DEFAULT_TUNNEL_SERVER_PORT.toString(),
						keyboardType = KeyboardType.Number,
						imeAction = ImeAction.Next,
						modifier = Modifier.weight(1f),
					)
				}
				FormField(
					label = "隧道名称",
					value = frpTunnelName,
					onValueChange = { frpTunnelName = it },
					placeholder = ProfileStore.DEFAULT_TUNNEL_NAME,
					imeAction = ImeAction.Next,
				)
				SecretFormField(
					label = "登录密钥 (authToken)",
					value = authToken,
					onValueChange = { authToken = it; errorMsg = null },
					visible = showToken,
					onToggleVisible = { showToken = !showToken },
					placeholder = "输入 frps authToken",
				)
				SecretFormField(
					label = "访客密钥 (secretKey)",
					value = secretKey,
					onValueChange = { secretKey = it; errorMsg = null },
					visible = showSecret,
					onToggleVisible = { showSecret = !showSecret },
					placeholder = "输入 visitor secretKey",
				)
				Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
					BasicText("连接策略", style = typography.captionStrong12(colors.labelSecondary))
					Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
						StrategyCard(
							title = "打洞优先",
							subtitle = "低延迟直连，失败自动回落中转",
							selected = strategy != VisitorConfig.STRATEGY_RELAY,
							onClick = { strategy = VisitorConfig.STRATEGY_P2P },
							modifier = Modifier.weight(1f),
						)
						StrategyCard(
							title = "只用中转",
							subtitle = "稳定性优先，绕过严格 NAT",
							selected = strategy == VisitorConfig.STRATEGY_RELAY,
							onClick = { strategy = VisitorConfig.STRATEGY_RELAY },
							modifier = Modifier.weight(1f),
						)
					}
				}
			}

			if (isEditing) {
				Row(
					modifier = Modifier.fillMaxWidth(),
					horizontalArrangement = Arrangement.spacedBy(spacing.sm),
				) {
					DshButton(
						label = if (pinResetDone) "已重置指纹" else "重置证书指纹",
						variant = DshButtonVariant.Outline,
						size = DshButtonSize.Sm,
						onClick = {
							val tunnel = initialTarget.tunnel
							val direct = initialTarget.direct
							if (tunnel != null) {
								onResetPin(NativeExistingSessionResolver.KIND_TUNNEL, tunnel.id, null)
							} else if (direct != null) {
								onResetPin(NativeExistingSessionResolver.KIND_DIRECT, direct.id, direct.url)
							}
							pinResetDone = true
						},
						modifier = Modifier.weight(1f),
					)
					DshButton(
						label = "删除此服务器",
						variant = DshButtonVariant.Danger,
						size = DshButtonSize.Sm,
						onClick = {
							initialTarget.tunnel?.let { onDeleteTunnel(it.id) }
							initialTarget.direct?.let { onDeleteDirect(it.id) }
							onDismiss()
						},
						modifier = Modifier.weight(1f),
					)
				}
			}

			errorMsg?.let { msg ->
				Box(
					modifier = Modifier
						.fillMaxWidth()
						.clip(shapes.sm)
						.background(colors.stateErrorSurface)
						.padding(spacing.md),
				) {
					BasicText(msg, style = typography.caption12(colors.stateErrorPrimary))
				}
			}
		}

		Spacer(Modifier.height(spacing.lg))
		Row(
			modifier = Modifier.fillMaxWidth(),
			horizontalArrangement = Arrangement.End,
			verticalAlignment = Alignment.CenterVertically,
		) {
			DshButton(
				label = NativeStrings.cancel,
				variant = DshButtonVariant.Ghost,
				size = DshButtonSize.Sm,
				onClick = onDismiss,
			)
			Spacer(Modifier.width(spacing.sm))
			DshButton(
				label = "保存并连接",
				variant = DshButtonVariant.Primary,
				size = DshButtonSize.Sm,
				onClick = {
					if (modeIndex == 1) {
						when (val res = onSaveDirect(initialTarget.direct?.id, directName, directUrl)) {
							is NativeServerSaveResult.Invalid -> errorMsg = res.message
							is NativeServerSaveResult.Saved -> {
								onDismiss()
								onConnectAfterSave(res.kind, res.id)
							}
						}
					} else {
						val portInt = parseTunnelServerPortInput(serverPort)
						when (
							val res = onSaveTunnel(
								initialTarget.tunnel?.id,
								tunnelNameLabel,
								serverAddr,
								portInt,
								frpTunnelName,
								authToken,
								secretKey,
								strategy,
							)
						) {
							is NativeServerSaveResult.Invalid -> errorMsg = res.message
							is NativeServerSaveResult.Saved -> {
								onDismiss()
								onConnectAfterSave(res.kind, res.id)
							}
						}
					}
				},
			)
		}
	}
}

@Composable
internal fun NativePasteImportDialog(
	onDismiss: () -> Unit,
	onImport: (String) -> Boolean,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography
	var raw by remember { mutableStateOf("") }
	var error by remember { mutableStateOf<String?>(null) }

	DshModalDialog(
		onDismissRequest = onDismiss,
		maxWidth = dims.modalFormWidth,
	) {
		BasicText("粘贴导入链接", style = typography.heading16(colors.labelPrimary))
		Spacer(Modifier.height(spacing.xs))
		BasicText(
			"支持 dsh-remote://visitor?... 格式的分享链接。",
			style = typography.caption12(colors.labelTertiary),
		)
		Spacer(Modifier.height(spacing.md))
		DshTextField(
			value = raw,
			onValueChange = { raw = it; error = null },
			placeholder = "dsh-remote://visitor?...",
			singleLine = false,
			imeAction = ImeAction.Done,
		)
		error?.let {
			Spacer(Modifier.height(spacing.xs))
			BasicText(it, style = typography.caption12(colors.stateErrorPrimary))
		}
		Spacer(Modifier.height(spacing.lg))
		Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
			DshButton(label = NativeStrings.cancel, variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = onDismiss)
			Spacer(Modifier.width(spacing.sm))
			DshButton(
				label = "解析并导入",
				variant = DshButtonVariant.Primary,
				size = DshButtonSize.Sm,
				enabled = raw.isNotBlank(),
				onClick = {
					if (onImport(raw.trim())) onDismiss() else error = "无法识别此链接，请检查是否完整复制"
				},
			)
		}
	}
}

@Composable
private fun FormField(
	label: String,
	value: String,
	onValueChange: (String) -> Unit,
	placeholder: String,
	keyboardType: KeyboardType = KeyboardType.Text,
	imeAction: ImeAction = ImeAction.Default,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
		BasicText(label, style = typography.captionStrong12(colors.labelSecondary))
		DshTextField(
			value = value,
			onValueChange = onValueChange,
			placeholder = placeholder,
			keyboardType = keyboardType,
			imeAction = imeAction,
		)
	}
}

@Composable
private fun SecretFormField(
	label: String,
	value: String,
	onValueChange: (String) -> Unit,
	visible: Boolean,
	onToggleVisible: () -> Unit,
	placeholder: String,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography
	Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
		BasicText(label, style = typography.captionStrong12(colors.labelSecondary))
		DshTextField(
			value = value,
			onValueChange = onValueChange,
			placeholder = placeholder,
			visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
			keyboardType = KeyboardType.Password,
			imeAction = ImeAction.Next,
			trailing = {
				DshIconButton(
					contentDesc = if (visible) "隐藏密钥" else "显示密钥",
					onClick = onToggleVisible,
					tint = colors.labelTertiary,
					iconSize = dims.iconSm,
					containerSize = dims.sidebarActionButtonSize,
				) { tint, size -> DshEyeIcon(tint, size, visible = visible) }
			},
		)
	}
}

@Composable
internal fun StrategyCard(
	title: String,
	subtitle: String,
	selected: Boolean,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	Column(
		modifier = modifier
			.clip(shapes.md)
			.background(if (selected) colors.stateBusinessTertiary else colors.bgBase)
			.border(
				dshHairlineWidth(),
				if (selected) colors.stateBusinessPrimary else colors.borderL3,
				shapes.md,
			)
			.clickable(onClick = onClick)
			.padding(spacing.md),
		verticalArrangement = Arrangement.spacedBy(spacing.xxs),
	) {
		BasicText(
			text = title,
			style = typography.captionStrong12(if (selected) colors.stateBusinessPrimary else colors.labelPrimary),
			maxLines = 1,
		)
		BasicText(
			text = subtitle,
			style = typography.micro10(colors.labelTertiary),
			maxLines = 2,
		)
	}
}
