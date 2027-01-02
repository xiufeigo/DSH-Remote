package com.xiufeigo.dshremote.nativeui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import com.xiufeigo.dshremote.CertPin
import com.xiufeigo.dshremote.ProfileStore
import com.xiufeigo.dshremote.VisitorConfig
import com.xiufeigo.dshremote.designsystem.DshBackIcon
import com.xiufeigo.dshremote.designsystem.DshBrandHeader
import com.xiufeigo.dshremote.designsystem.DshButton
import com.xiufeigo.dshremote.designsystem.DshButtonSize
import com.xiufeigo.dshremote.designsystem.DshButtonVariant
import com.xiufeigo.dshremote.designsystem.DshHairlineDivider
import com.xiufeigo.dshremote.designsystem.DshIconButton
import com.xiufeigo.dshremote.designsystem.DshKimiSettingsGroup
import com.xiufeigo.dshremote.designsystem.DshKimiSettingsRow
import com.xiufeigo.dshremote.designsystem.DshServerIcon
import com.xiufeigo.dshremote.designsystem.DshSurfaceCard
import com.xiufeigo.dshremote.designsystem.DshSurfaceCardVariant
import com.xiufeigo.dshremote.designsystem.DshTabletShellFrame
import com.xiufeigo.dshremote.designsystem.DshTextField
import com.xiufeigo.dshremote.designsystem.DshTheme
import com.xiufeigo.dshremote.designsystem.DshTopBar
import com.xiufeigo.dshremote.designsystem.DshWarningIcon
import com.xiufeigo.dshremote.designsystem.DshWhaleLogo

@Composable
private fun LabeledConnField(
	label: String,
	value: String,
	onValueChange: (String) -> Unit,
	placeholder: String,
	masked: Boolean = false,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
		BasicText(text = label, style = typography.captionStrong12(colors.labelSecondary))
		DshTextField(
			value = value,
			onValueChange = onValueChange,
			placeholder = placeholder,
			visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
		)
	}
}

@Composable
fun NativeConnectingScreen(
	serverName: String,
	stage: String,
	onManageServers: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography

	DshTabletShellFrame {
		Box(
			modifier = Modifier.fillMaxSize().padding(spacing.xxxl),
			contentAlignment = Alignment.Center,
		) {
			Column(
				modifier = Modifier.widthIn(max = dims.heroContentMaxWidth).fillMaxWidth(),
				horizontalAlignment = Alignment.CenterHorizontally,
				verticalArrangement = Arrangement.spacedBy(spacing.lg),
			) {
				DshWhaleLogo(color = colors.labelPrimary)
				BasicText(
					text = "${NativeStrings.connConnecting} · $serverName",
					style = typography.heading16(colors.labelPrimary),
				)
				BasicText(
					text = stage,
					style = typography.secondary13(colors.labelSecondary),
				)
				DshButton(
					label = NativeStrings.manageServers,
					onClick = onManageServers,
					variant = DshButtonVariant.Ghost,
					size = DshButtonSize.Sm,
				)
			}
		}
	}
}

@Composable
fun NativeCertTrustScreen(
	target: NativeActiveTarget,
	actualSha256: String,
	decision: CertPin.Decision,
	onTrust: () -> Unit,
	onCancel: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography
	val changed = decision.action == CertPin.Action.CHANGED

	DshTabletShellFrame {
		Box(
			modifier = Modifier.fillMaxSize().padding(spacing.xxxl),
			contentAlignment = Alignment.Center,
		) {
			DshSurfaceCard(
				modifier = Modifier.widthIn(max = dims.heroContentMaxWidth).fillMaxWidth(),
				variant = if (changed) DshSurfaceCardVariant.Error else DshSurfaceCardVariant.Notice,
				contentPadding = spacing.xxl,
			) {
				Row(
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(spacing.md),
				) {
					DshWarningIcon(color = if (changed) colors.stateErrorPrimary else colors.stateBusinessPrimary)
					BasicText(
						text = if (changed) NativeStrings.connCertChangedTitle else NativeStrings.connCertTofuTitle,
						style = typography.heading16(if (changed) colors.stateErrorPrimary else colors.labelPrimary),
					)
				}
				Spacer(Modifier.height(spacing.md))
				BasicText(
					text = if (changed) NativeStrings.connCertChangedBody else NativeStrings.connCertTofuBody,
					style = typography.body14(colors.labelPrimary),
				)
				Spacer(Modifier.height(spacing.md))
				BasicText(
					text = "${target.name} · ${decision.label}",
					style = typography.captionStrong12(colors.labelSecondary),
				)
				Spacer(Modifier.height(spacing.sm))
				BasicText(
					text = "SHA-256: $actualSha256",
					style = typography.micro11(colors.labelTertiary),
				)
				Spacer(Modifier.height(spacing.xl))
				Row(
					modifier = Modifier.fillMaxWidth(),
					horizontalArrangement = Arrangement.End,
					verticalAlignment = Alignment.CenterVertically,
				) {
					DshButton(
						label = NativeStrings.cancel,
						onClick = onCancel,
						variant = DshButtonVariant.Ghost,
						size = DshButtonSize.Sm,
					)
					Spacer(Modifier.padding(horizontal = spacing.xs))
					DshButton(
						label = if (changed) NativeStrings.connUpdateTrust else NativeStrings.connTrustAndContinue,
						onClick = onTrust,
						variant = if (changed) DshButtonVariant.Danger else DshButtonVariant.Primary,
						size = DshButtonSize.Sm,
					)
				}
			}
		}
	}
}

@Composable
fun NativeAuthScreen(
	state: NativeConnectionUiState.NeedsAuth,
	onSubmit: (secretOrCode: String, mode: String) -> Unit,
	onManageServers: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography
	var mode by remember(state.target.id, state.mode) { mutableStateOf(state.mode) }
	var input by remember(state.target.id, mode) { mutableStateOf("") }

	DshTabletShellFrame {
		Box(
			modifier = Modifier.fillMaxSize().padding(spacing.xxxl),
			contentAlignment = Alignment.Center,
		) {
			DshSurfaceCard(
				modifier = Modifier.widthIn(max = dims.heroContentMaxWidth).fillMaxWidth(),
				variant = DshSurfaceCardVariant.Standard,
				contentPadding = spacing.xxl,
			) {
				Row(
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(spacing.md),
				) {
					DshServerIcon(color = colors.labelPrimary)
					BasicText(
						text = "${NativeStrings.connAuthTitle} · ${state.target.name}",
						style = typography.heading16(colors.labelPrimary),
					)
				}
				Spacer(Modifier.height(spacing.lg))
				Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
					DshButton(
						label = NativeStrings.connAuthTabSecret,
						onClick = { mode = "login" },
						variant = if (mode == "login") DshButtonVariant.Primary else DshButtonVariant.Outline,
						size = DshButtonSize.Sm,
					)
					DshButton(
						label = NativeStrings.connAuthTabPair,
						onClick = { mode = "pair" },
						variant = if (mode == "pair") DshButtonVariant.Primary else DshButtonVariant.Outline,
						size = DshButtonSize.Sm,
					)
				}
				Spacer(Modifier.height(spacing.lg))
				DshTextField(
					value = input,
					onValueChange = { input = it },
					placeholder = if (mode == "pair") NativeStrings.connAuthPairPlaceholder else NativeStrings.connAuthSecretPlaceholder,
					enabled = !state.isSubmitting,
					singleLine = true,
					imeAction = ImeAction.Done,
					visualTransformation = if (mode == "pair") VisualTransformation.None else PasswordVisualTransformation(),
				)
				state.errorMessage?.let { msg ->
					Spacer(Modifier.height(spacing.sm))
					BasicText(text = msg, style = typography.caption12(colors.stateErrorPrimary))
				}
				Spacer(Modifier.height(spacing.xl))
				Row(
					modifier = Modifier.fillMaxWidth(),
					horizontalArrangement = Arrangement.End,
					verticalAlignment = Alignment.CenterVertically,
				) {
					DshButton(
						label = NativeStrings.manageServers,
						onClick = onManageServers,
						variant = DshButtonVariant.Ghost,
						size = DshButtonSize.Sm,
					)
					Spacer(Modifier.padding(horizontal = spacing.xs))
					DshButton(
						label = if (state.isSubmitting) NativeStrings.submitting else NativeStrings.connAuthSubmit,
						enabled = input.isNotBlank() && !state.isSubmitting,
						onClick = { onSubmit(input.trim(), mode) },
						variant = DshButtonVariant.Primary,
						size = DshButtonSize.Sm,
					)
				}
			}
		}
	}
}

@Composable
fun NativeConnectionFailedScreen(
	serverName: String,
	message: String,
	onRetry: () -> Unit,
	onManageServers: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography

	DshTabletShellFrame {
		Box(
			modifier = Modifier.fillMaxSize().padding(spacing.xxxl),
			contentAlignment = Alignment.Center,
		) {
			DshSurfaceCard(
				modifier = Modifier.widthIn(max = dims.heroContentMaxWidth).fillMaxWidth(),
				variant = DshSurfaceCardVariant.Error,
				contentPadding = spacing.xxl,
			) {
				BasicText(
					text = "${NativeStrings.connConnectFailed} · $serverName",
					style = typography.heading16(colors.stateErrorPrimary),
				)
				Spacer(Modifier.height(spacing.sm))
				BasicText(text = message, style = typography.body14(colors.labelPrimary))
				Spacer(Modifier.height(spacing.xl))
				Row(horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
					DshButton(
						label = NativeStrings.retry,
						onClick = onRetry,
						variant = DshButtonVariant.Primary,
						size = DshButtonSize.Sm,
					)
					DshButton(
						label = NativeStrings.manageServers,
						onClick = onManageServers,
						variant = DshButtonVariant.Outline,
						size = DshButtonSize.Sm,
					)
				}
			}
		}
	}
}

@Composable
fun NativeServerManagerScreen(
	tunnels: List<ProfileStore.Profile>,
	directNodes: List<ProfileStore.DirectNode>,
	canClose: Boolean,
	onClose: () -> Unit,
	onConnectTunnel: (ProfileStore.Profile) -> Unit,
	onConnectDirect: (ProfileStore.DirectNode) -> Unit,
	onSaveDirect: (existingId: String?, name: String, url: String) -> NativeServerSaveResult,
	onDeleteDirect: (String) -> Unit,
	onSaveTunnel: (existingId: String?, name: String, addr: String, port: Int, tunnelName: String, authToken: String, secretKey: String, strategy: String) -> NativeServerSaveResult,
	onDeleteTunnel: (String) -> Unit,
	onImportLink: (String) -> Boolean,
	onResetPin: (kind: String, id: String, url: String?) -> Unit,
	onSavedWithoutConnect: (NativeServerSaveResult.Saved, ProfileStore.Profile?, ProfileStore.DirectNode?) -> Unit = { _, _, _ -> },
	onConnectAfterSave: (kind: String, id: String) -> Unit = { _, _ -> },
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	var editingDirect by remember { mutableStateOf<ProfileStore.DirectNode?>(null) }
	var addingDirect by remember { mutableStateOf(false) }
	var editingTunnel by remember { mutableStateOf<ProfileStore.Profile?>(null) }
	var addingTunnel by remember { mutableStateOf(false) }
	var showImport by remember { mutableStateOf(false) }
	var importText by remember { mutableStateOf("") }
	var formError by remember { mutableStateOf<String?>(null) }
	val inSubForm = addingDirect || editingDirect != null || addingTunnel || editingTunnel != null || showImport
	fun exitSubForm() {
		addingDirect = false
		editingDirect = null
		addingTunnel = false
		editingTunnel = null
		showImport = false
		formError = null
	}
	BackHandler(enabled = inSubForm) {
		exitSubForm()
	}
	val topBarTitle = when {
		editingDirect != null -> NativeStrings.connEditDirect
		addingDirect -> NativeStrings.connAddDirect
		editingTunnel != null -> NativeStrings.connEditTunnel
		addingTunnel -> NativeStrings.connAddTunnel
		showImport -> NativeStrings.connImportTitle
		else -> NativeStrings.connTitle
	}

	DshTabletShellFrame {
		Column(modifier = Modifier.fillMaxSize()) {
			DshTopBar(
				title = topBarTitle,
				leading = if (inSubForm || canClose) {
					{
						DshIconButton(
							contentDesc = NativeStrings.back,
							onClick = { if (inSubForm) exitSubForm() else onClose() },
							tint = colors.labelPrimary,
						) { tint, size -> DshBackIcon(tint, size) }
					}
				} else {
					{ DshBrandHeader(compact = true) }
				},
			)
			Column(
				modifier = Modifier
					.fillMaxSize()
					.verticalScroll(rememberScrollState())
					.padding(horizontal = spacing.xl, vertical = spacing.xxl),
				horizontalAlignment = Alignment.CenterHorizontally,
				verticalArrangement = Arrangement.spacedBy(spacing.xl),
			) {
				if (addingDirect || editingDirect != null) {
					val existing = editingDirect
					var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
					var url by remember(existing?.id) { mutableStateOf(existing?.url.orEmpty()) }
					DshKimiSettingsGroup(
						title = if (existing != null) NativeStrings.connEditDirect else NativeStrings.connAddDirect,
						isDetail = true,
					) {
						Column(
							modifier = Modifier.padding(spacing.xl),
							verticalArrangement = Arrangement.spacedBy(spacing.md),
						) {
							LabeledConnField(NativeStrings.connServerName, name, { name = it }, NativeStrings.connServerName)
							LabeledConnField(NativeStrings.connGatewayUrl, url, { url = it }, NativeStrings.connGatewayUrl)
							formError?.let { BasicText(it, style = typography.caption12(colors.stateErrorPrimary)) }
							Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), modifier = Modifier.fillMaxWidth()) {
								if (existing != null) {
									DshButton(
										label = NativeStrings.delete,
										variant = DshButtonVariant.Danger,
										size = DshButtonSize.Sm,
										onClick = {
										onDeleteDirect(existing.id)
										editingDirect = null
										addingDirect = false
										formError = null
									},
									)
								}
								Spacer(Modifier.weight(1f))
								DshButton(
									label = NativeStrings.cancel,
									variant = DshButtonVariant.Ghost,
									size = DshButtonSize.Sm,
									onClick = { editingDirect = null; addingDirect = false; formError = null },
								)
								DshButton(
									label = NativeStrings.save,
									variant = DshButtonVariant.Outline,
									size = DshButtonSize.Sm,
									onClick = {
										when (val res = onSaveDirect(existing?.id, name, url)) {
											is NativeServerSaveResult.Invalid -> formError = res.message
											is NativeServerSaveResult.Saved -> {
												editingDirect = null
												addingDirect = false
												formError = null
												onSavedWithoutConnect(res, null, existing)
											}
										}
									},
								)
								DshButton(
									label = "保存并连接",
									variant = DshButtonVariant.Primary,
									size = DshButtonSize.Sm,
									onClick = {
										when (val res = onSaveDirect(existing?.id, name, url)) {
											is NativeServerSaveResult.Invalid -> formError = res.message
											is NativeServerSaveResult.Saved -> {
												editingDirect = null
												addingDirect = false
												formError = null
												onConnectAfterSave(res.kind, res.id)
											}
										}
									},
								)
							}
						}
					}
				} else if (addingTunnel || editingTunnel != null) {
					val existing = editingTunnel
					var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
					var addr by remember(existing?.id) { mutableStateOf(existing?.serverAddr.orEmpty()) }
					var portStr by remember(existing?.id) {
						mutableStateOf(existing?.serverPort?.takeIf { it > 0 }?.toString().orEmpty())
					}
					var tunnelName by remember(existing?.id) { mutableStateOf(existing?.tunnelName.orEmpty()) }
					var authToken by remember(existing?.id) { mutableStateOf(existing?.authToken.orEmpty()) }
					var secretKey by remember(existing?.id) { mutableStateOf(existing?.secretKey.orEmpty()) }
					var strategy by remember(existing?.id) {
						mutableStateOf(existing?.strategy?.ifBlank { VisitorConfig.STRATEGY_P2P } ?: VisitorConfig.STRATEGY_P2P)
					}
					DshKimiSettingsGroup(
						title = if (existing != null) NativeStrings.connEditTunnel else NativeStrings.connAddTunnel,
						isDetail = true,
					) {
						Column(
							modifier = Modifier.padding(spacing.xl),
							verticalArrangement = Arrangement.spacedBy(spacing.md),
						) {
							LabeledConnField(NativeStrings.connServerName, name, { name = it }, NativeStrings.connServerName)
							LabeledConnField(NativeStrings.connVpsAddr, addr, { addr = it }, NativeStrings.connVpsAddr)
							LabeledConnField(NativeStrings.connVpsPort, portStr, { portStr = it }, DEFAULT_TUNNEL_SERVER_PORT.toString())
							LabeledConnField(NativeStrings.connTunnelName, tunnelName, { tunnelName = it }, ProfileStore.DEFAULT_TUNNEL_NAME)
							LabeledConnField(NativeStrings.connAuthToken, authToken, { authToken = it }, NativeStrings.connAuthToken, masked = true)
							LabeledConnField(NativeStrings.connSecretKey, secretKey, { secretKey = it }, NativeStrings.connSecretKey, masked = true)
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
							formError?.let { BasicText(it, style = typography.caption12(colors.stateErrorPrimary)) }
							Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), modifier = Modifier.fillMaxWidth()) {
								if (existing != null) {
									DshButton(
										label = NativeStrings.delete,
										variant = DshButtonVariant.Danger,
										size = DshButtonSize.Sm,
										onClick = {
											onDeleteTunnel(existing.id)
											editingTunnel = null
											addingTunnel = false
											formError = null
										},
									)
								}
								Spacer(Modifier.weight(1f))
								DshButton(
									label = NativeStrings.cancel,
									variant = DshButtonVariant.Ghost,
									size = DshButtonSize.Sm,
									onClick = { editingTunnel = null; addingTunnel = false; formError = null },
								)
								DshButton(
									label = NativeStrings.save,
									variant = DshButtonVariant.Outline,
									size = DshButtonSize.Sm,
									onClick = {
										val port = parseTunnelServerPortInput(portStr)
										when (val res = onSaveTunnel(existing?.id, name, addr, port, tunnelName, authToken, secretKey, strategy)) {
											is NativeServerSaveResult.Invalid -> formError = res.message
											is NativeServerSaveResult.Saved -> {
												editingTunnel = null
												addingTunnel = false
												formError = null
												onSavedWithoutConnect(res, existing, null)
											}
										}
									},
								)
								DshButton(
									label = "保存并连接",
									variant = DshButtonVariant.Primary,
									size = DshButtonSize.Sm,
									onClick = {
										val port = parseTunnelServerPortInput(portStr)
										when (val res = onSaveTunnel(existing?.id, name, addr, port, tunnelName, authToken, secretKey, strategy)) {
											is NativeServerSaveResult.Invalid -> formError = res.message
											is NativeServerSaveResult.Saved -> {
												editingTunnel = null
												addingTunnel = false
												formError = null
												onConnectAfterSave(res.kind, res.id)
											}
										}
									},
								)
							}
						}
					}
				} else if (showImport) {
					DshKimiSettingsGroup(title = NativeStrings.connImportTitle, isDetail = true) {
						Column(
							modifier = Modifier.padding(spacing.xl),
							verticalArrangement = Arrangement.spacedBy(spacing.md),
						) {
							DshTextField(
								value = importText,
								onValueChange = { importText = it },
								placeholder = NativeStrings.connImportPlaceholder,
								singleLine = false,
								minLines = 2,
								maxLines = 4,
							)
							formError?.let { BasicText(it, style = typography.caption12(colors.stateErrorPrimary)) }
							Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
								DshButton(
									label = NativeStrings.cancel,
									variant = DshButtonVariant.Ghost,
									size = DshButtonSize.Sm,
									onClick = { showImport = false; formError = null },
								)
								DshButton(
									label = NativeStrings.connImportConfirm,
									variant = DshButtonVariant.Primary,
									size = DshButtonSize.Sm,
									onClick = {
										if (onImportLink(importText)) {
											showImport = false
											importText = ""
											formError = null
										} else {
											formError = "无法识别该导入链接"
										}
									},
								)
							}
						}
					}
				} else {
					if (tunnels.isEmpty() && directNodes.isEmpty()) {
						DshSurfaceCard(
							modifier = Modifier.widthIn(max = DshTheme.specialization.settingsRootMaxWidth).fillMaxWidth(),
							variant = DshSurfaceCardVariant.Standard,
							contentPadding = spacing.xxl,
						) {
							BasicText(NativeStrings.connEmpty, style = typography.heading16(colors.labelPrimary))
							Spacer(Modifier.height(spacing.xs))
							BasicText(NativeStrings.connSubtitle, style = typography.secondary13(colors.labelSecondary))
						}
					} else {
						DshKimiSettingsGroup(title = NativeStrings.connTitle) {
							var rowIdx = 0
							tunnels.forEach { profile ->
								if (rowIdx > 0) DshHairlineDivider(color = colors.borderL2)
								rowIdx++
								DshKimiSettingsRow(
									title = profile.name.ifBlank { profile.serverAddr },
									subtitle = "${NativeStrings.connTunnelTag} · ${profile.serverAddr}:${profile.serverPort}",
									onClick = { onConnectTunnel(profile) },
									trailing = {
										Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
											DshButton(
												label = NativeStrings.edit,
												variant = DshButtonVariant.Ghost,
												size = DshButtonSize.Sm,
												onClick = { editingTunnel = profile; formError = null },
											)
											DshButton(
												label = NativeStrings.connClearPin,
												variant = DshButtonVariant.Ghost,
												size = DshButtonSize.Sm,
												onClick = { onResetPin(NativeExistingSessionResolver.KIND_TUNNEL, profile.id, null) },
											)
										}
									},
								)
							}
							directNodes.forEach { node ->
								if (rowIdx > 0) DshHairlineDivider(color = colors.borderL2)
								rowIdx++
								DshKimiSettingsRow(
									title = node.name.ifBlank { node.url },
									subtitle = "${NativeStrings.connDirectTag} · ${node.url}",
									onClick = { onConnectDirect(node) },
									trailing = {
										Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
											DshButton(
												label = NativeStrings.edit,
												variant = DshButtonVariant.Ghost,
												size = DshButtonSize.Sm,
												onClick = { editingDirect = node; formError = null },
											)
											DshButton(
												label = NativeStrings.connClearPin,
												variant = DshButtonVariant.Ghost,
												size = DshButtonSize.Sm,
												onClick = { onResetPin(NativeExistingSessionResolver.KIND_DIRECT, node.id, node.url) },
											)
										}
									},
								)
							}
						}
					}

					DshKimiSettingsGroup {
						DshKimiSettingsRow(title = NativeStrings.connAddDirect, showChevron = true, onClick = { addingDirect = true; formError = null })
						DshHairlineDivider(color = colors.borderL2)
						DshKimiSettingsRow(title = NativeStrings.connAddTunnel, showChevron = true, onClick = { addingTunnel = true; formError = null })
						DshHairlineDivider(color = colors.borderL2)
						DshKimiSettingsRow(title = NativeStrings.connImportLink, showChevron = true, onClick = { showImport = true; formError = null })
					}
				}
			}
		}
	}
}

@Composable
fun NativeImportConfirmScreen(
	cfg: VisitorConfig,
	onConfirm: () -> Unit,
	onDismiss: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography
	val fp = CertPin.normalizeFingerprint(cfg.fingerprint)
	val fpLabel = if (fp.length >= 12) fp.take(12) + "…" else if (fp.isEmpty()) "未提供" else fp

	DshTabletShellFrame {
		Box(
			modifier = Modifier.fillMaxSize().padding(spacing.xxxl),
			contentAlignment = Alignment.Center,
		) {
			DshSurfaceCard(
				modifier = Modifier.widthIn(max = dims.heroContentMaxWidth).fillMaxWidth(),
				variant = DshSurfaceCardVariant.Notice,
				contentPadding = spacing.xxl,
			) {
				BasicText(NativeStrings.connImportTitle, style = typography.heading16(colors.labelPrimary))
				Spacer(Modifier.height(spacing.md))
				BasicText(
					text = "${cfg.serverAddr}:${cfg.serverPort} · ${cfg.serverName}",
					style = typography.body14(colors.labelPrimary),
					maxLines = 2,
					overflow = TextOverflow.Ellipsis,
				)
				Spacer(Modifier.height(spacing.xs))
				BasicText("指纹：$fpLabel", style = typography.caption12(colors.labelSecondary))
				Spacer(Modifier.height(spacing.xl))
				Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
					DshButton(label = NativeStrings.cancel, variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = onDismiss)
					Spacer(Modifier.padding(horizontal = spacing.xs))
					DshButton(label = NativeStrings.connImportConfirm, variant = DshButtonVariant.Primary, size = DshButtonSize.Sm, onClick = onConfirm)
				}
			}
		}
	}
}
