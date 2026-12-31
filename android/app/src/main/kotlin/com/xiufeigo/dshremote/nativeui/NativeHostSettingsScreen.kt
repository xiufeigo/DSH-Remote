package com.xiufeigo.dshremote.nativeui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import com.xiufeigo.dshremote.designsystem.DshBackIcon
import com.xiufeigo.dshremote.designsystem.DshButton
import com.xiufeigo.dshremote.designsystem.DshButtonSize
import com.xiufeigo.dshremote.designsystem.DshButtonVariant
import com.xiufeigo.dshremote.designsystem.DshHairlineDivider
import com.xiufeigo.dshremote.designsystem.DshIconButton
import com.xiufeigo.dshremote.designsystem.DshKimiSettingsGroup
import com.xiufeigo.dshremote.designsystem.DshKimiSettingsRow
import com.xiufeigo.dshremote.designsystem.DshRefreshIcon
import com.xiufeigo.dshremote.designsystem.DshSelectableOptionRow
import com.xiufeigo.dshremote.designsystem.DshSurfaceCard
import com.xiufeigo.dshremote.designsystem.DshSurfaceCardVariant
import com.xiufeigo.dshremote.designsystem.DshSwitch
import com.xiufeigo.dshremote.designsystem.DshTabletShellFrame
import com.xiufeigo.dshremote.designsystem.DshTextField
import com.xiufeigo.dshremote.designsystem.DshTheme
import com.xiufeigo.dshremote.designsystem.DshTopBar

@Composable
fun NativeHostSettingsDetailScreen(
	state: NativeSettingsUiState,
	onBack: () -> Unit,
	onRefresh: () -> Unit,
	onSave: (NativeHostSettingField, String, () -> Unit) -> Unit,
	onResetField: (NativeHostSettingField) -> Unit = {},
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val spec = DshTheme.specialization
	val typography = DshTheme.typography
	val namespace = state.hostSettingsNamespace.orEmpty()
	val localizedTitle = if (namespace.isEmpty()) NativeStrings.hostSettings else resolveHostNamespaceLabel(namespace)
	var editingNamespace by rememberSaveable { mutableStateOf("") }
	var editingPath by rememberSaveable { mutableStateOf<String?>(null) }
	var editorInput by rememberSaveable { mutableStateOf("") }

	LaunchedEffect(namespace) {
		if (editingNamespace != namespace) {
			editingNamespace = namespace
			editingPath = null
			editorInput = ""
		}
	}
	LaunchedEffect(state.hostSettingsDetailLoading) {
		if (state.hostSettingsDetailLoading) {
			editingPath = null
			editorInput = ""
		}
	}

	BackHandler(enabled = editingPath != null && !state.hostSettingsSaving) {
		editingPath = null
		editorInput = ""
	}

	DshTabletShellFrame {
		Box(modifier = Modifier.fillMaxSize()) {
			Column(modifier = Modifier.fillMaxSize()) {
				DshTopBar(
					title = localizedTitle,
					leading = {
						DshIconButton(
							contentDesc = NativeStrings.back,
							enabled = !state.hostSettingsSaving,
							onClick = {
								if (editingPath != null) {
									editingPath = null
									editorInput = ""
								} else {
									onBack()
								}
							},
							tint = colors.labelPrimary,
						) { tint, size -> DshBackIcon(tint, size) }
					},
					actions = {
						DshIconButton(
							contentDesc = NativeStrings.refresh,
							enabled = !state.hostSettingsDetailLoading && !state.hostSettingsSaving,
							onClick = onRefresh,
							tint = colors.labelSecondary,
						) { tint, size -> DshRefreshIcon(tint, size) }
					},
				)
				Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
					Column(
						modifier = Modifier
							.widthIn(max = spec.settingsDetailMaxWidth)
							.fillMaxSize()
							.verticalScroll(rememberScrollState())
							.padding(horizontal = spacing.xl, vertical = spacing.lg),
						verticalArrangement = Arrangement.spacedBy(spacing.lg),
					) {
						state.hostSettingsDetailErrorMessage?.let { message ->
							DshSurfaceCard(modifier = Modifier.fillMaxWidth(), variant = DshSurfaceCardVariant.Error, contentPadding = spacing.xl) {
								BasicText(
									text = hostSettingsErrorGuidance(state.hostSettingsDetailErrorCode, message),
									style = typography.secondary13(colors.stateErrorPrimary),
								)
							}
						}
						val detail = state.hostSettingsDetail
						when {
							state.hostSettingsDetailLoading -> BasicText(
								text = NativeStrings.loadingSchema,
								style = typography.secondary13(colors.labelSecondary),
							)
							detail == null -> BasicText(
								text = NativeStrings.noHostPageLoaded,
								style = typography.secondary13(colors.labelSecondary),
							)
							else -> {
								DshKimiSettingsGroup(title = NativeStrings.fields, isDetail = true) {
									if (detail.truncated) {
										BasicText(
											text = NativeStrings.fieldLimitReached,
											style = typography.micro11(colors.stateErrorPrimary),
											modifier = Modifier.padding(horizontal = spacing.xl, vertical = spacing.md),
										)
										DshHairlineDivider()
									}
									detail.fields.forEachIndexed { idx, field ->
										if (idx > 0) DshHairlineDivider()
										val editing = editingPath == field.pathKey
										NativeHostSettingRow(
											field = field,
											detail = detail,
											editing = editing,
											input = if (editing) editorInput else "",
											saving = state.hostSettingsSaving,
											onEdit = {
												editingPath = field.pathKey
												editorInput = nativeHostSettingEditorValue(field)
											},
											onInput = { editorInput = it },
											onCancel = { editingPath = null; editorInput = "" },
											onSave = {
												onSave(field, editorInput) {
													editingPath = null
													editorInput = ""
												}
											},
											onSaveInstant = { valueStr ->
												onSave(field, valueStr) {}
											},
											onReset = { onResetField(field) },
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

private fun hostSettingsErrorGuidance(code: String?, fallback: String): String = when (code) {
	"settings-conflict" -> if (NativeStrings.isZh) {
		"配置已被其他客户端修改，请刷新后再试（本次未自动重试）。"
	} else {
		"Another client changed this page. Refresh to discard the stale revision; the save was not retried."
	}
	"settings-rejected" -> if (NativeStrings.isZh) {
		"宿主拒绝了该配置值，请核对格式后再试（本次未自动重试）。"
	} else {
		"The Host rejected this value. Review the format and try again; the save was not retried."
	}
	"submission-unknown" -> if (NativeStrings.isZh) {
		"保存结果未知，请先刷新核对当前生效值后再操作。"
	} else {
		"The save outcome is unknown. Refresh and compare the authoritative value before another attempt."
	}
	"capability-unavailable" -> if (NativeStrings.isZh) {
		"该配置暂不支持在此修改。"
	} else {
		"This configuration cannot be edited here."
	}
	else -> fallback
}

@Composable
private fun NativeHostSettingRow(
	field: NativeHostSettingField,
	detail: NativeHostSettingsDetail,
	editing: Boolean,
	input: String,
	saving: Boolean,
	onEdit: () -> Unit,
	onInput: (String) -> Unit,
	onCancel: () -> Unit,
	onSave: () -> Unit,
	onSaveInstant: (String) -> Unit,
	onReset: () -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = spacing.xl, vertical = spacing.lg),
		verticalArrangement = Arrangement.spacedBy(spacing.md),
	) {
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
			BasicText(
				text = field.label,
				style = typography.bodyStrong14(colors.labelPrimary),
				modifier = Modifier.weight(1f),
			)
			if (field.overridden) {
				BasicText(
					text = NativeStrings.overrideTag,
					style = typography.microStrong11(colors.stateBusinessPrimary),
				)
			}
		}
		if (field.path.size > 1) {
			BasicText(text = field.path.joinToString(" / "), style = typography.micro11(colors.labelTertiary))
		}
		field.description?.let {
			BasicText(text = it, style = typography.caption12(colors.labelSecondary))
		}
		BasicText(
			text = nativeHostSettingDisplayValueZh(field),
			style = typography.secondary13(
				if (field.kind == "secret" || field.kind == "unsupported") colors.labelTertiary else colors.labelPrimary,
			),
			maxLines = 6,
			overflow = TextOverflow.Ellipsis,
		)
		if (!editing) {
			if (field.kind == "boolean") {
				val checked = field.valueJson == "true"
				Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
					DshSwitch(
						checked = checked,
						enabled = detail.mutationsEnabled && !saving,
						onCheckedChange = { next ->
							onSaveInstant(if (next) "true" else "false")
						},
						contentDesc = field.label,
					)
					BasicText(
						text = if (checked) NativeStrings.onLabel else NativeStrings.offLabel,
						style = typography.captionStrong12(colors.labelSecondary),
					)
					if (field.overridden && detail.mutationsEnabled) {
						DshButton(
							label = "恢复默认",
							enabled = !saving,
							onClick = onReset,
							variant = DshButtonVariant.Ghost,
							size = DshButtonSize.Sm,
						)
					}
				}
			} else if (field.editable) {
				Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
					DshButton(
						label = NativeStrings.edit,
						enabled = detail.mutationsEnabled && !saving,
						onClick = onEdit,
						variant = DshButtonVariant.Outline,
						size = DshButtonSize.Sm,
					)
					if (field.overridden && detail.mutationsEnabled) {
						DshButton(
							label = "恢复默认",
							enabled = !saving,
							onClick = onReset,
							variant = DshButtonVariant.Ghost,
							size = DshButtonSize.Sm,
						)
					}
				}
			} else if (field.kind == "secret") {
				BasicText(
					text = NativeStrings.secretWebManaged,
					style = typography.micro11(colors.labelTertiary),
				)
			}
		} else {
			when (field.kind) {
				"boolean" -> Row(horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
					DshButton(
						label = if (input == "true") "${NativeStrings.onLabel} ✓" else NativeStrings.onLabel,
						enabled = !saving,
						onClick = { onInput("true") },
						variant = if (input == "true") DshButtonVariant.Primary else DshButtonVariant.Outline,
						size = DshButtonSize.Sm,
					)
					DshButton(
						label = if (input == "false") "${NativeStrings.offLabel} ✓" else NativeStrings.offLabel,
						enabled = !saving,
						onClick = { onInput("false") },
						variant = if (input == "false") DshButtonVariant.Primary else DshButtonVariant.Outline,
						size = DshButtonSize.Sm,
					)
				}
				"enum" -> Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
					for (option in field.options) {
						DshSelectableOptionRow(
							label = option.label,
							selected = input == option.value,
							enabled = !saving,
							onClick = { onInput(option.value) },
							roleType = Role.RadioButton,
						)
					}
				}
				"string", "number" -> DshTextField(
					value = input,
					onValueChange = onInput,
					enabled = !saving,
					singleLine = field.kind == "number",
					maxLines = if (field.kind == "number") 1 else 4,
					imeAction = ImeAction.Done,
					placeholder = if (field.kind == "number") "请填数字；留空表示使用默认值。" else "",
					contentDesc = "${NativeStrings.edit} ${field.label}",
				)
			}
			Row(horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
				DshButton(
					label = if (saving) NativeStrings.saving else NativeStrings.save,
					enabled = !saving && (field.kind == "string" || input.isNotEmpty() || field.kind == "number"),
					onClick = {
						if (field.kind == "number" && input.isBlank()) {
							onReset()
							onCancel()
						} else {
							onSave()
						}
					},
					variant = DshButtonVariant.Primary,
					size = DshButtonSize.Sm,
				)
				DshButton(
					label = NativeStrings.cancel,
					enabled = !saving,
					onClick = onCancel,
					variant = DshButtonVariant.Outline,
					size = DshButtonSize.Sm,
				)
			}
		}
	}
}
