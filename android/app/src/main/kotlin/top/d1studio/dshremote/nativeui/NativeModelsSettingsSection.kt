package top.d1studio.dshremote.nativeui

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.launch
import top.d1studio.dshremote.designsystem.DshAnchoredPopover
import top.d1studio.dshremote.designsystem.DshButton
import top.d1studio.dshremote.designsystem.DshButtonSize
import top.d1studio.dshremote.designsystem.DshButtonVariant
import top.d1studio.dshremote.designsystem.DshCheckIcon
import top.d1studio.dshremote.designsystem.DshChevronDownIcon
import top.d1studio.dshremote.designsystem.DshChevronRightIcon
import top.d1studio.dshremote.designsystem.DshEyeIcon
import top.d1studio.dshremote.designsystem.DshHairlineDivider
import top.d1studio.dshremote.designsystem.DshIconButton
import top.d1studio.dshremote.designsystem.DshModalDialog
import top.d1studio.dshremote.designsystem.DshPlusIcon
import top.d1studio.dshremote.designsystem.DshSegmentedControl
import top.d1studio.dshremote.designsystem.DshTextField
import top.d1studio.dshremote.designsystem.DshTheme
import top.d1studio.dshremote.designsystem.DshTrashIcon
import top.d1studio.dshremote.designsystem.dshHairlineWidth
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private val ROUTE_ID_PATTERN = Regex("^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$")
private val CAPACITY_PATTERN = Regex("^(\\d+(?:\\.\\d+)?)([km])?$", RegexOption.IGNORE_CASE)

private fun modelsProtocolLabel(protocol: String): String = when (protocol) {
	"openai-completions" -> "OpenAI Chat Completions"
	"openai-responses" -> "OpenAI Responses"
	"anthropic-messages" -> "Anthropic Messages"
	"google-generative-ai" -> "Gemini API"
	else -> protocol
}

private fun modelsProtocolBaseUrlPlaceholder(protocol: String): String = when (protocol) {
	"anthropic-messages" -> "https://gateway.example"
	"google-generative-ai" -> "https://gateway.example/v1beta"
	else -> "https://gateway.example/v1"
}

private fun formatModelCapacity(value: Long?): String {
	if (value == null || value <= 0L) return ""
	return when {
		value % 1_000_000L == 0L -> "${value / 1_000_000L}M"
		value % 1_000L == 0L -> "${value / 1_000L}K"
		else -> value.toString()
	}
}

private fun parseModelCapacity(raw: String): Long? {
	val trimmed = raw.trim()
	if (trimmed.isEmpty()) return null
	val match = CAPACITY_PATTERN.matchEntire(trimmed) ?: return -1L
	val num = match.groupValues[1].toDoubleOrNull() ?: return -1L
	val scale = when (match.groupValues[2].lowercase(Locale.ROOT)) {
		"k" -> 1_000.0
		"m" -> 1_000_000.0
		else -> 1.0
	}
	val scaled = num * scale
	val rounded = scaled.roundToLong()
	if (rounded <= 0L) return -1L
	return if (abs(scaled - rounded) < 1e-4) rounded else rounded
}

private fun isValidHttpUrl(value: String): Boolean = try {
	val uri = java.net.URI(value.trim())
	val scheme = uri.scheme?.lowercase(Locale.ROOT)
	(scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
} catch (_: Exception) {
	false
}

private fun providerTargetLabel(provider: NativeProviderStatusInfo): String =
	if (provider.provider == provider.displayName) provider.provider
	else "${provider.displayName} (${provider.provider})"

@Composable
internal fun Modifier.dshDashedRoundedBorder(
	color: Color,
	cornerRadius: Dp,
	strokeWidth: Dp,
): Modifier {
	val density = LocalDensity.current
	return this.drawBehind {
		val sw = with(density) { strokeWidth.toPx() }
		val r = with(density) { cornerRadius.toPx() }
		val half = sw / 2f
		drawRoundRect(
			color = color,
			topLeft = Offset(half, half),
			size = Size(size.width - sw, size.height - sw),
			cornerRadius = CornerRadius(r, r),
			style = Stroke(
				width = sw,
				pathEffect = PathEffect.dashPathEffect(floatArrayOf(sw * 4f, sw * 3f), 0f),
			),
		)
	}
}

internal data class SettingsDropdownOption(
	val id: String,
	val label: String,
	val isHeader: Boolean = false,
	val enabled: Boolean = true,
)

@Composable
internal fun DshSettingsDropdownButton(
	valueLabel: String,
	options: List<SettingsDropdownOption>,
	selectedId: String,
	onSelect: (String) -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	usePlatformFill: Boolean = false,
	fullWidth: Boolean = false,
	alignEnd: Boolean = false,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val hairline = dshHairlineWidth()
	var open by remember { mutableStateOf(false) }

	Box(modifier = modifier) {
		Row(
			modifier = Modifier
				.then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
				.height(if (usePlatformFill) dims.buttonMdHeight else dims.settingsInputHeight)
				.alpha(if (enabled) 1f else 0.45f)
				.clip(shapes.md)
				.background(if (usePlatformFill) colors.bgModulePlatform else colors.bgLayer1)
				.then(if (usePlatformFill) Modifier else Modifier.border(hairline, colors.borderL4, shapes.md))
				.clickable(enabled = enabled) { open = !open }
				.padding(horizontal = spacing.lg),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.SpaceBetween,
		) {
			BasicText(
				text = valueLabel,
				style = typography.body14(if (enabled) colors.labelPrimary else colors.labelTertiary),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.weight(1f, fill = fullWidth),
			)
			Spacer(Modifier.width(spacing.sm))
			DshChevronDownIcon(color = colors.labelTertiary, size = dims.iconXs)
		}
		DshAnchoredPopover(
			expanded = open,
			onDismissRequest = { open = false },
			width = dims.popoverCompactWidth,
			alignEnd = alignEnd,
			offsetY = spacing.xs,
		) {
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.verticalScroll(rememberScrollState())
					.padding(vertical = spacing.xs),
			) {
				options.forEach { opt ->
					if (opt.isHeader) {
						BasicText(
							text = opt.label,
							style = typography.microStrong11(colors.labelTertiary),
							maxLines = 1,
							overflow = TextOverflow.Ellipsis,
							modifier = Modifier
								.fillMaxWidth()
								.padding(horizontal = spacing.md, vertical = spacing.xs),
						)
					} else {
						val selected = opt.id == selectedId
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.alpha(if (opt.enabled) 1f else 0.45f)
								.clip(shapes.sm)
								.background(if (selected) colors.interactiveBgHover else colors.transparent)
								.clickable(enabled = opt.enabled) {
									open = false
									onSelect(opt.id)
								}
								.padding(horizontal = spacing.md, vertical = spacing.sm),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(spacing.sm),
						) {
							BasicText(
								text = opt.label,
								style = if (selected) typography.secondaryStrong13(colors.labelPrimary) else typography.secondary13(colors.labelPrimary),
								maxLines = 1,
								overflow = TextOverflow.Ellipsis,
								modifier = Modifier.weight(1f),
							)
							if (selected) DshCheckIcon(color = colors.stateBusinessPrimary, size = dims.iconSm)
						}
					}
				}
			}
		}
	}
}

/**
 * 1:1 Official DeepSeek Harness `ModelsSection.tsx` shared by Tablet Settings Modal (`>=768dp`)
 * and Phone `< 模型` detail screen (`<768dp`).
 */
@Composable
fun NativeModelsSectionContent(
	state: NativeSettingsUiState,
	onRefreshModels: () -> Unit,
	onDiscoverModels: suspend (settingsNs: String, provider: String?, baseUrl: String?, apiProtocol: String?, apiKey: String?) -> Result<List<NativeDiscoveredModel>>,
	onSaveProvider: (
		target: NativeProviderStatusInfo,
		newKey: String,
		clearStoredKey: Boolean,
		baseUrl: String?,
		displayName: String?,
		apiProtocol: String?,
		models: List<NativeConfiguredModelDraft>?,
		resetModels: Boolean,
		onResult: (errorMessage: String?) -> Unit,
	) -> Unit,
	onCreateCustomProvider: (
		routeId: String,
		displayName: String,
		apiProtocol: String,
		baseUrl: String,
		apiKey: String,
		models: List<NativeConfiguredModelDraft>,
		onResult: (errorMessage: String?) -> Unit,
	) -> Unit,
	onDeleteProvider: (
		target: NativeProviderStatusInfo,
		onResult: (errorMessage: String?) -> Unit,
	) -> Unit,
	onSaveAuxiliary: (
		provider: String?,
		model: String?,
		effort: String?,
		onResult: (errorMessage: String?) -> Unit,
	) -> Unit,
	onClearModelsNotice: () -> Unit = {},
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val hairline = dshHairlineWidth()

	val snapshot = state.modelsSettings
	val allRows = snapshot?.providers ?: state.providerStatuses
	val configured = remember(allRows) { allRows.filter { it.configured } }
	val addable = remember(allRows) { allRows.filter { !it.configured && it.settingsNs.isNotBlank() } }
	val writable = snapshot?.writable ?: true
	val protocols = snapshot?.protocols?.takeIf { it.isNotEmpty() }
		?: listOf("openai-completions", "openai-responses", "anthropic-messages", "google-generative-ai")
	val catalogOffered = allRows.any { it.settingsNs.isNotBlank() }
	val catalogEnabled = addable.isNotEmpty()
	val customOffered = snapshot?.piAiMounted ?: true
	val customEnabled = protocols.isNotEmpty()

	var editingProviderId by remember { mutableStateOf<String?>(null) }
	var addOpen by remember { mutableStateOf(false) }
	var addMode by remember { mutableStateOf("catalog") }
	var selectedCatalogProviderId by remember { mutableStateOf<String?>(null) }
	var deleteTarget by remember { mutableStateOf<NativeProviderStatusInfo?>(null) }
	var deleting by remember { mutableStateOf(false) }
	var deleteFailure by remember { mutableStateOf<String?>(null) }
	var editorBusy by remember { mutableStateOf(false) }

	deleteTarget?.let { target ->
		val managedRef = DshDirectWireParser.deriveProviderKeyRef(target.provider)
		val hasManagedCred = target.explicitApiKeyEnv == managedRef && target.keyConfigured
		val label = providerTargetLabel(target)
		DshModalDialog(
			onDismissRequest = { if (!deleting) { deleteTarget = null; deleteFailure = null } },
			maxWidth = dims.modalFormWidth,
		) {
			BasicText("删除 $label？", style = typography.heading16(colors.labelPrimary))
			Spacer(Modifier.height(spacing.sm))
			BasicText(
				text = if (hasManagedCred) {
					"删除 $label 会移除其配置和存储的 API 密钥。"
				} else {
					"删除 $label 会移除其配置；其使用的凭证（如有）由其他位置管理，将会保留。"
				},
				style = typography.secondary13(colors.labelSecondary),
			)
			deleteFailure?.let { msg ->
				Spacer(Modifier.height(spacing.sm))
				BasicText(msg, style = typography.caption12(colors.stateErrorPrimary))
			}
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(
					label = "取消",
					variant = DshButtonVariant.Outline,
					size = DshButtonSize.Md,
					enabled = !deleting,
					onClick = { deleteTarget = null; deleteFailure = null },
				)
				Spacer(Modifier.width(spacing.sm))
				DshButton(
					label = if (deleting) "正在删除 $label…" else "删除 $label",
					variant = DshButtonVariant.Danger,
					size = DshButtonSize.Md,
					enabled = !deleting,
					onClick = {
						deleting = true
						deleteFailure = null
						onDeleteProvider(target) { err ->
							deleting = false
							if (err != null) deleteFailure = err
							else deleteTarget = null
						}
					},
				)
			}
		}
	}

	Column(
		modifier = modifier
			.fillMaxWidth()
			.widthIn(max = dims.settingsSectionMaxWidth),
		verticalArrangement = Arrangement.spacedBy(spacing.xxxl),
	) {
		Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
			BasicText("模型", style = typography.heading16(colors.labelPrimary))
			BasicText("填入各提供商的 API 密钥即可使用其模型。", style = typography.body14(colors.labelTertiary))
		}

		if (state.modelsErrorMessage != null && configured.isEmpty()) {
			Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
				BasicText("加载提供商目录失败: ${state.modelsErrorMessage}", style = typography.caption12(colors.stateErrorPrimary))
				DshButton(label = "重试", variant = DshButtonVariant.Outline, size = DshButtonSize.Sm, onClick = onRefreshModels)
			}
		}

		if (!writable) {
			BasicText("当前部署的设置文档为只读。", style = typography.caption12(colors.stateWarningPrimary))
		}
		state.modelsSavedNotice?.let { notice ->
			BasicText(notice, style = typography.caption12(colors.stateSuccessPrimary))
		}

		// Configured provider R20 cards (1:1 ModelsSection.tsx)
		if (configured.isEmpty() && state.isLoading && snapshot == null) {
			BasicText("正在加载模型提供商…", style = typography.secondary13(colors.labelTertiary))
		} else {
			Column(verticalArrangement = Arrangement.spacedBy(spacing.lg)) {
				configured.forEach { row ->
					val isOpen = !addOpen && editingProviderId == row.provider
					val isAccount = row.provider == "deepseek-account"
					Column(
						modifier = Modifier
							.fillMaxWidth()
							.clip(shapes.xl)
							.background(if (isOpen) colors.bgModulePlatform else colors.settingsCardFill)
							.then(
								if (isOpen) Modifier
								else Modifier.border(hairline, colors.settingsCardStroke, shapes.xl),
							)
							.padding(
								horizontal = if (isOpen) spacing.xl else spacing.lg + spacing.xxs,
								vertical = if (isOpen) spacing.lg + spacing.xxs else spacing.lg,
							),
						verticalArrangement = Arrangement.spacedBy(spacing.xl),
					) {
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.heightIn(min = dims.actionIconButtonSize),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(spacing.md),
						) {
							Row(
								modifier = Modifier.weight(1f),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(spacing.sm),
							) {
								BasicText(
									text = row.displayName,
									style = typography.bodyStrong14(colors.labelPrimary),
									maxLines = 1,
									overflow = TextOverflow.Ellipsis,
									modifier = Modifier.weight(1f, fill = false),
								)
								if (isOpen && row.provider != row.displayName) {
									BasicText(
										text = row.provider,
										style = typography.caption12(colors.labelTertiary),
										maxLines = 1,
										overflow = TextOverflow.Ellipsis,
									)
								}
								if (row.declared) {
									Box(
										modifier = Modifier
											.clip(shapes.xs)
											.border(hairline, colors.borderL3, shapes.xs)
											.padding(horizontal = spacing.sm, vertical = spacing.xxs),
									) {
										BasicText("自定义", style = typography.micro11(colors.labelSecondary))
									}
								}
								when {
									isAccount -> {
										Row(
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(spacing.sm),
										) {
											Box(
												modifier = Modifier
													.size(dims.statusDotSize)
													.clip(CircleShape)
													.background(colors.stateSuccessPrimary),
											)
											BasicText("已登录", style = typography.secondary13(colors.stateSuccessPrimary))
										}
									}
									row.keyConfigured -> {
										Box(
											modifier = Modifier
												.size(dims.statusDotSize)
												.clip(CircleShape)
												.background(colors.stateSuccessPrimary)
												.semantics { contentDescription = "API 密钥已配置" },
										)
									}
									row.credentialMissing -> {
										Row(
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(spacing.sm),
										) {
											Box(
												modifier = Modifier
													.size(dims.statusDotSize)
													.clip(CircleShape)
													.background(colors.stateErrorPrimary),
											)
											BasicText("未配置 API 密钥", style = typography.caption12(colors.stateErrorPrimary))
										}
									}
								}
							}
							Row(
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(spacing.xs),
							) {
								if (!isAccount && !isOpen) {
									DshButton(
										label = "编辑",
										variant = DshButtonVariant.Outline,
										size = DshButtonSize.Sm,
										enabled = !state.isSavingProvider,
										onClick = {
											onClearModelsNotice()
											addOpen = false
											editingProviderId = row.provider
										},
									)
								}
								if (row.removable) {
									DshButton(
										label = "删除",
										variant = DshButtonVariant.Ghost,
										size = DshButtonSize.Sm,
										enabled = writable && !state.isSavingProvider,
										onClick = {
											onClearModelsNotice()
											deleteFailure = null
											deleteTarget = row
										},
									)
								}
							}
						}

						row.error?.takeIf { it.isNotBlank() }?.let { errText ->
							BasicText(errText, style = typography.caption12(colors.stateErrorPrimary))
						}

						if (isOpen) {
							InlineProviderEditor(
								target = row,
								protocols = protocols,
								readOnly = !writable,
								saving = state.isSavingProvider,
								onDiscoverModels = onDiscoverModels,
								onBusyChange = { editorBusy = it },
								onCancel = { editingProviderId = null },
								onSave = { newKey, clearKey, baseUrl, displayName, apiProto, models, resetModels, onErr ->
									onSaveProvider(row, newKey, clearKey, baseUrl, displayName, apiProto, models, resetModels) { err ->
										if (err == null) editingProviderId = null
										onErr(err)
									}
								},
							)
						}
					}
				}
			}
		}

		// Add model provider block (dashed button -> catalog/custom inline card)
		if (catalogOffered || customOffered) {
			if (!addOpen) {
				val canAdd = writable && (catalogEnabled || customEnabled)
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.height(dims.settingsAddButtonHeight)
						.alpha(if (canAdd) 1f else 0.4f)
						.clip(shapes.xl)
						.dshDashedRoundedBorder(colors.borderL3, DshTheme.radii.xl, dims.borderStandard)
						.clickable(enabled = canAdd) {
							onClearModelsNotice()
							editingProviderId = null
							addMode = if (catalogEnabled) "catalog" else "custom"
							selectedCatalogProviderId = addable.firstOrNull()?.provider
							addOpen = true
						}
						.semantics { role = Role.Button },
					horizontalArrangement = Arrangement.Center,
					verticalAlignment = Alignment.CenterVertically,
				) {
					DshPlusIcon(color = colors.labelPrimary, size = dims.iconSm)
					Spacer(Modifier.width(spacing.sm))
					BasicText("添加模型提供商", style = typography.body14(colors.labelPrimary))
				}
			} else {
				val bothOffered = catalogOffered && customOffered
				val activeMode = if (bothOffered) addMode else if (customOffered) "custom" else "catalog"
				Column(
					modifier = Modifier
						.fillMaxWidth()
						.clip(shapes.xl)
						.background(colors.bgModulePlatform)
						.padding(horizontal = spacing.xl, vertical = spacing.lg + spacing.xxs),
					verticalArrangement = Arrangement.spacedBy(spacing.lg + spacing.xxs),
				) {
					Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
						if (bothOffered) {
							DshSegmentedControl(
								options = listOf("第三方模型提供商", "自定义模型 API"),
								selectedIndex = if (activeMode == "catalog") 0 else 1,
								onSelect = { idx ->
									if (!editorBusy) {
										val next = if (idx == 0) "catalog" else "custom"
										if (next == "catalog" && !catalogEnabled) return@DshSegmentedControl
										if (next == "custom" && !customEnabled) return@DshSegmentedControl
										addMode = next
									}
								},
							)
						} else {
							BasicText(
								text = if (activeMode == "catalog") "第三方模型提供商" else "自定义模型 API",
								style = typography.bodyStrong14(colors.labelPrimary),
							)
						}
						BasicText(
							text = if (activeMode == "catalog") {
								"从内置目录中选择 OpenAI、Anthropic、Kimi 等提供商，填入其 API 密钥即可使用。"
							} else {
								"连接中转站、自部署服务或其他兼容 OpenAI / Anthropic / Gemini 协议的接口，需填写 API 地址、协议和模型。"
							},
							style = typography.caption12(colors.labelTertiary),
						)
					}

					if (activeMode == "catalog") {
						val picked = addable.firstOrNull { it.provider == selectedCatalogProviderId } ?: addable.firstOrNull()
						if (picked == null) {
							BasicText("目录中的提供商都已添加。", style = typography.secondary13(colors.labelTertiary))
							Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
								DshButton(label = "取消", variant = DshButtonVariant.Outline, size = DshButtonSize.Md, onClick = { addOpen = false })
							}
						} else {
							Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
								BasicText("提供商", style = typography.captionStrong12(colors.labelSecondary))
								DshSettingsDropdownButton(
									valueLabel = picked.displayName,
									options = addable.map { SettingsDropdownOption(it.provider, it.displayName) },
									selectedId = picked.provider,
									enabled = !editorBusy && !state.isSavingProvider,
									onSelect = { selectedCatalogProviderId = it },
								)
							}
							InlineProviderEditor(
								target = picked,
								protocols = protocols,
								readOnly = !writable,
								saving = state.isSavingProvider,
								onDiscoverModels = onDiscoverModels,
								onBusyChange = { editorBusy = it },
								onCancel = { addOpen = false },
								onSave = { newKey, clearKey, baseUrl, displayName, apiProto, models, resetModels, onErr ->
									onSaveProvider(picked, newKey, clearKey, baseUrl, displayName, apiProto, models, resetModels) { err ->
										if (err == null) addOpen = false
										onErr(err)
									}
								},
							)
						}
					} else {
						InlineCustomProviderCard(
							takenIds = allRows.map { it.provider }.toSet(),
							protocols = protocols,
							readOnly = !writable,
							saving = state.isSavingProvider,
							onDiscoverModels = onDiscoverModels,
							onBusyChange = { editorBusy = it },
							onCancel = { addOpen = false },
							onCreate = { route, displayName, proto, baseUrl, apiKey, models, onErr ->
								onCreateCustomProvider(route, displayName, proto, baseUrl, apiKey, models) { err ->
									if (err == null) addOpen = false
									onErr(err)
								}
							},
						)
					}
				}
			}
		}

		// Auxiliary models card (1:1 AuxiliaryModels.tsx)
		snapshot?.auxiliary?.let { aux ->
			AuxiliaryModelsCard(
				aux = aux,
				readOnly = !writable,
				saving = state.isSavingProvider,
				onSave = onSaveAuxiliary,
			)
		}
	}
}

@Composable
private fun InlineProviderEditor(
	target: NativeProviderStatusInfo,
	protocols: List<String>,
	readOnly: Boolean,
	saving: Boolean,
	onDiscoverModels: suspend (String, String?, String?, String?, String?) -> Result<List<NativeDiscoveredModel>>,
	onBusyChange: (Boolean) -> Unit,
	onCancel: () -> Unit,
	onSave: (
		newKey: String,
		clearStoredKey: Boolean,
		baseUrl: String?,
		displayName: String?,
		apiProtocol: String?,
		models: List<NativeConfiguredModelDraft>?,
		resetModels: Boolean,
		onError: (String?) -> Unit,
	) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography

	var displayName by remember(target.provider) { mutableStateOf(target.userDisplayName.orEmpty()) }
	var apiProtocol by remember(target.provider) { mutableStateOf(target.userApiProtocol ?: target.effectiveApiProtocol ?: protocols.firstOrNull().orEmpty()) }
	var baseUrl by remember(target.provider) { mutableStateOf(target.userBaseUrl.orEmpty()) }
	var keyInput by remember(target.provider) { mutableStateOf("") }
	var replacingKey by remember(target.provider) { mutableStateOf(!target.keyConfigured) }
	var clearStoredKey by remember(target.provider) { mutableStateOf(false) }
	var revealKey by remember(target.provider) { mutableStateOf(false) }
	var modelsDraft by remember(target.provider, target.modelsOverridden, target.models) { mutableStateOf(target.models) }
	var modelsEdited by remember(target.provider) { mutableStateOf(false) }
	var modelsResetRequested by remember(target.provider) { mutableStateOf(false) }
	var saveError by remember(target.provider) { mutableStateOf<String?>(null) }

	val keyRef = target.explicitApiKeyEnv?.takeIf { it.isNotBlank() }
		?: target.nativeAuthEnvs.firstOrNull()
	val basePlaceholder = when (target.provider) {
		"deepseek-official" -> "https://api.deepseek.com/anthropic（默认使用环境 DEEPSEEK_BASE_URL）"
		else -> target.defaultBaseUrl?.takeIf { it.isNotBlank() } ?: "没有默认地址"
	}

	Column(verticalArrangement = Arrangement.spacedBy(spacing.lg + spacing.xxs)) {
		if (target.declared && target.adapterNs == "llm-pi-ai") {
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.lg)) {
				Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
					BasicText("显示名称", style = typography.captionStrong12(colors.labelSecondary))
					DshTextField(
						value = displayName,
						onValueChange = { displayName = it },
						placeholder = target.provider,
						compact = true,
						glass = false,
						enabled = !readOnly && !saving,
					)
				}
				Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
					BasicText("API 协议", style = typography.captionStrong12(colors.labelSecondary))
					DshSettingsDropdownButton(
						valueLabel = modelsProtocolLabel(apiProtocol),
						options = protocols.map { SettingsDropdownOption(it, modelsProtocolLabel(it)) },
						selectedId = apiProtocol,
						enabled = !readOnly && !saving,
						fullWidth = true,
						onSelect = { apiProtocol = it },
					)
				}
			}
		}

		// API key field
		Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
			BasicText("API 密钥", style = typography.captionStrong12(colors.labelSecondary))
			if (!replacingKey && target.keyConfigured && !clearStoredKey) {
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.heightIn(min = dims.settingsInputHeight),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(spacing.xs),
				) {
					BasicText("••••••••••••", style = typography.body14(colors.labelPrimary), modifier = Modifier.weight(1f))
					DshButton(
						label = "更换 API 密钥",
						variant = DshButtonVariant.Ghost,
						size = DshButtonSize.Sm,
						enabled = !readOnly && !saving,
						onClick = { replacingKey = true; saveError = null },
					)
					DshButton(
						label = "清除 API 密钥",
						variant = DshButtonVariant.Ghost,
						size = DshButtonSize.Sm,
						enabled = !readOnly && !saving,
						onClick = { clearStoredKey = true; saveError = null },
					)
				}
			} else {
				Row(
					modifier = Modifier.fillMaxWidth(),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(spacing.xs),
				) {
					DshTextField(
						value = keyInput,
						onValueChange = { keyInput = it; saveError = null },
						placeholder = if (target.keyConfigured) {
							"输入新的 API 密钥"
						} else if (keyRef != null) {
							"留空使用环境认证（$keyRef）"
						} else {
							"输入 API 密钥"
						},
						compact = true,
						glass = false,
						enabled = !readOnly && !saving,
						visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
						keyboardType = KeyboardType.Password,
						modifier = Modifier.weight(1f),
					)
					DshIconButton(
						contentDesc = if (revealKey) "隐藏密钥" else "显示密钥",
						onClick = { revealKey = !revealKey },
						tint = colors.labelSecondary,
						iconSize = dims.iconMd,
						containerSize = dims.actionIconButtonSize,
					) { tint, size -> DshEyeIcon(color = tint, size = size, visible = !revealKey) }
				}
				if (clearStoredKey) {
					BasicText("保存以清除已保存的 API 密钥，并改用环境认证。", style = typography.caption12(colors.labelTertiary))
				} else if (target.detectedEnvRef != null && !target.keyConfigured) {
					BasicText("已检测到环境变量（${target.detectedEnvRef}）", style = typography.caption12(colors.labelTertiary))
				} else if (target.credentialMissing && keyRef != null) {
					BasicText("未检测到环境变量。请填写 API 密钥，或设置环境变量 $keyRef。", style = typography.caption12(colors.labelTertiary))
				}
			}
		}

		// Base URL field
		Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
			BasicText("API 地址", style = typography.captionStrong12(colors.labelSecondary))
			DshTextField(
				value = baseUrl,
				onValueChange = { baseUrl = it; saveError = null },
				placeholder = basePlaceholder,
				compact = true,
				glass = false,
				enabled = !readOnly && !saving,
			)
			if (target.provider == "deepseek-official") {
				BasicText("请填写兼容 Anthropic Messages 协议的 API 地址。", style = typography.caption12(colors.labelTertiary))
			}
		}

		// Model list editor (collapsible)
		InlineModelListEditor(
			models = modelsDraft,
			overridden = target.modelsOverridden || modelsEdited,
			collapsible = true,
			isCatalogProvider = !target.declared,
			disabled = readOnly || saving,
			probeSettingsNs = target.adapterNs.ifBlank { target.settingsNs },
			probeProvider = target.provider,
			probeBaseUrl = baseUrl.trim().ifEmpty { target.effectiveBaseUrl ?: target.defaultBaseUrl },
			probeApi = apiProtocol.takeIf { it.isNotBlank() },
			probeApiKey = keyInput.trim().takeIf { it.isNotEmpty() },
			onDiscoverModels = onDiscoverModels,
			onBusyChange = onBusyChange,
			onChange = { next ->
				modelsDraft = next
				modelsEdited = true
				modelsResetRequested = false
				saveError = null
			},
			onReset = {
				modelsDraft = target.inheritedModels
				modelsEdited = false
				modelsResetRequested = true
				saveError = null
			},
		)

		// Footer
		Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
			saveError?.let { err ->
				BasicText(err, style = typography.caption12(colors.stateErrorPrimary))
			}
			Row(
				modifier = Modifier.fillMaxWidth(),
				horizontalArrangement = Arrangement.End,
				verticalAlignment = Alignment.CenterVertically,
			) {
				DshButton(
					label = "取消",
					variant = DshButtonVariant.Outline,
					size = DshButtonSize.Md,
					enabled = !saving,
					onClick = onCancel,
				)
				Spacer(Modifier.width(spacing.md))
				DshButton(
					label = if (saving) "保存中…" else "保存",
					variant = DshButtonVariant.Primary,
					size = DshButtonSize.Md,
					enabled = !readOnly && !saving,
					onClick = {
						val trimmedUrl = baseUrl.trim()
						if (trimmedUrl.isNotEmpty() && !isValidHttpUrl(trimmedUrl)) {
							saveError = "请输入有效的 HTTP 或 HTTPS 地址。"
							return@DshButton
						}
						if (modelsEdited) {
							val err = validateModelDraftList(modelsDraft)
							if (err != null) {
								saveError = err
								return@DshButton
							}
						}
						saveError = null
						onSave(
							keyInput.trim(),
							clearStoredKey,
							baseUrl,
							if (target.declared) displayName else null,
							if (target.declared) apiProtocol else null,
							if (modelsEdited) modelsDraft else null,
							modelsResetRequested,
						) { err -> saveError = err }
					},
				)
			}
		}
	}
}

@Composable
private fun InlineCustomProviderCard(
	takenIds: Set<String>,
	protocols: List<String>,
	readOnly: Boolean,
	saving: Boolean,
	onDiscoverModels: suspend (String, String?, String?, String?, String?) -> Result<List<NativeDiscoveredModel>>,
	onBusyChange: (Boolean) -> Unit,
	onCancel: () -> Unit,
	onCreate: (
		routeId: String,
		displayName: String,
		apiProtocol: String,
		baseUrl: String,
		apiKey: String,
		models: List<NativeConfiguredModelDraft>,
		onError: (String?) -> Unit,
	) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography

	var route by remember { mutableStateOf("") }
	var displayName by remember { mutableStateOf("") }
	var protocol by remember { mutableStateOf(protocols.firstOrNull() ?: "openai-completions") }
	var baseUrl by remember { mutableStateOf("") }
	var keyInput by remember { mutableStateOf("") }
	var revealKey by remember { mutableStateOf(false) }
	var models by remember { mutableStateOf<List<NativeConfiguredModelDraft>>(emptyList()) }
	var errorMsg by remember { mutableStateOf<String?>(null) }

	val routeTrimmed = route.trim()
	val routeInvalid = routeTrimmed.isNotEmpty() && !ROUTE_ID_PATTERN.matches(routeTrimmed)
	val routeTaken = routeTrimmed.isNotEmpty() && routeTrimmed in takenIds
	val baseUrlInvalid = baseUrl.isNotBlank() && !isValidHttpUrl(baseUrl)

	Column(verticalArrangement = Arrangement.spacedBy(spacing.lg + spacing.xxs)) {
		Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.lg)) {
			Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
				BasicText("Provider ID", style = typography.captionStrong12(colors.labelSecondary))
				DshTextField(
					value = route,
					onValueChange = { route = it; errorMsg = null },
					placeholder = "acme-gateway",
					compact = true,
					glass = false,
					enabled = !readOnly && !saving,
				)
				BasicText(
					text = when {
						routeTaken -> "已有提供商使用了这个 ID。"
						routeInvalid -> "需以小写字母开头，之后可用小写字母、数字和短横线。"
						else -> "以小写字母开头的标识，在请求中唯一标识该提供商，并用于派生凭据名。"
					},
					style = typography.caption12(if (routeTaken || routeInvalid) colors.stateErrorPrimary else colors.labelTertiary),
				)
			}
			Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
				BasicText("显示名称", style = typography.captionStrong12(colors.labelSecondary))
				DshTextField(
					value = displayName,
					onValueChange = { displayName = it },
					placeholder = routeTrimmed.ifEmpty { "显示名称" },
					compact = true,
					glass = false,
					enabled = !readOnly && !saving,
				)
			}
		}

		Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.lg)) {
			Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
				BasicText("API 协议", style = typography.captionStrong12(colors.labelSecondary))
				DshSettingsDropdownButton(
					valueLabel = modelsProtocolLabel(protocol),
					options = protocols.map { SettingsDropdownOption(it, modelsProtocolLabel(it)) },
					selectedId = protocol,
					enabled = !readOnly && !saving,
					fullWidth = true,
					onSelect = { protocol = it },
				)
			}
			Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
				BasicText("API 地址", style = typography.captionStrong12(colors.labelSecondary))
				DshTextField(
					value = baseUrl,
					onValueChange = { baseUrl = it; errorMsg = null },
					placeholder = modelsProtocolBaseUrlPlaceholder(protocol),
					compact = true,
					glass = false,
					enabled = !readOnly && !saving,
				)
				if (baseUrlInvalid) {
					BasicText("请输入有效的 HTTP 或 HTTPS 地址。", style = typography.caption12(colors.stateErrorPrimary))
				}
			}
		}

		Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
			BasicText("API 密钥", style = typography.captionStrong12(colors.labelSecondary))
			Row(
				modifier = Modifier.fillMaxWidth(),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.xs),
			) {
				DshTextField(
					value = keyInput,
					onValueChange = { keyInput = it; errorMsg = null },
					placeholder = "输入 API 密钥",
					compact = true,
					glass = false,
					enabled = !readOnly && !saving,
					visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
					keyboardType = KeyboardType.Password,
					modifier = Modifier.weight(1f),
				)
				DshIconButton(
					contentDesc = if (revealKey) "隐藏密钥" else "显示密钥",
					onClick = { revealKey = !revealKey },
					tint = colors.labelSecondary,
					iconSize = dims.iconMd,
					containerSize = dims.actionIconButtonSize,
				) { tint, size -> DshEyeIcon(color = tint, size = size, visible = !revealKey) }
			}
			BasicText("请输入 API 密钥；若该提供商以其他方式鉴权，可以留空。", style = typography.caption12(colors.labelTertiary))
		}

		InlineModelListEditor(
			models = models,
			overridden = false,
			collapsible = false,
			isCatalogProvider = false,
			disabled = readOnly || saving,
			probeSettingsNs = "llm-pi-ai",
			probeProvider = null,
			probeBaseUrl = baseUrl.trim().takeIf { it.isNotEmpty() },
			probeApi = protocol,
			probeApiKey = keyInput.trim().takeIf { it.isNotEmpty() },
			onDiscoverModels = onDiscoverModels,
			onBusyChange = onBusyChange,
			onChange = { models = it; errorMsg = null },
			onReset = null,
		)

		errorMsg?.let { BasicText(it, style = typography.caption12(colors.stateErrorPrimary)) }
		Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
			DshButton(label = "取消", variant = DshButtonVariant.Outline, size = DshButtonSize.Md, enabled = !saving, onClick = onCancel)
			Spacer(Modifier.width(spacing.md))
			DshButton(
				label = if (saving) "创建中…" else "创建提供商",
				variant = DshButtonVariant.Primary,
				size = DshButtonSize.Md,
				enabled = !readOnly && !saving,
				onClick = {
					when {
						routeTrimmed.isEmpty() || !ROUTE_ID_PATTERN.matches(routeTrimmed) ->
							errorMsg = "需以小写字母开头，之后可用小写字母、数字和短横线。"
						routeTaken -> errorMsg = "已有提供商使用了这个 ID。"
						baseUrl.isBlank() -> errorMsg = "自定义模型 API 需要填写 API 地址。"
						!isValidHttpUrl(baseUrl) -> errorMsg = "请输入有效的 HTTP 或 HTTPS 地址。"
						models.isEmpty() -> errorMsg = "自定义模型 API 至少需要一个模型。"
						else -> {
							val modelErr = validateModelDraftList(models)
							if (modelErr != null) {
								errorMsg = modelErr
							} else {
								onCreate(routeTrimmed, displayName, protocol, baseUrl.trim(), keyInput.trim(), models) { err ->
									errorMsg = err
								}
							}
						}
					}
				},
			)
		}
	}
}

private fun validateModelDraftList(models: List<NativeConfiguredModelDraft>): String? {
	val seen = HashSet<String>()
	models.forEachIndexed { idx, m ->
		val id = m.id.trim()
		if (id.isEmpty()) return "模型 ${idx + 1}: 模型 ID 不能为空。"
		if (!seen.add(id)) return "模型 ${idx + 1}: 模型 ID 不能重复。"
		if (m.contextWindow != null && m.contextWindow <= 0L) return "模型 ${idx + 1}: 上下文窗口必须是正数，例如 131072、256K 或 1M。"
		if (m.maxTokens != null && m.maxTokens <= 0L) return "模型 ${idx + 1}: 最大输出 token 数必须是正数，例如 8192、64K 或 1M。"
	}
	return null
}

@Composable
private fun InlineModelListEditor(
	models: List<NativeConfiguredModelDraft>,
	overridden: Boolean,
	collapsible: Boolean,
	isCatalogProvider: Boolean,
	disabled: Boolean,
	probeSettingsNs: String,
	probeProvider: String?,
	probeBaseUrl: String?,
	probeApi: String?,
	probeApiKey: String?,
	onDiscoverModels: suspend (String, String?, String?, String?, String?) -> Result<List<NativeDiscoveredModel>>,
	onBusyChange: (Boolean) -> Unit,
	onChange: (List<NativeConfiguredModelDraft>) -> Unit,
	onReset: (() -> Unit)?,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val hairline = dshHairlineWidth()
	val scope = rememberCoroutineScope()

	var listOpen by remember { mutableStateOf(!collapsible) }
	var expandedRowIdx by remember { mutableStateOf<Int?>(null) }
	var fetching by remember { mutableStateOf(false) }
	var fetchError by remember { mutableStateOf<String?>(null) }
	var candidates by remember { mutableStateOf<List<NativeDiscoveredModel>?>(null) }
	var candidateQuery by remember { mutableStateOf("") }
	var pickedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

	candidates?.let { list ->
		val filtered = remember(list, candidateQuery) {
			val q = candidateQuery.trim()
			if (q.isEmpty()) list
			else list.filter { it.id.contains(q, ignoreCase = true) || (it.name?.contains(q, ignoreCase = true) == true) }
		}
		val allVisiblePicked = filtered.isNotEmpty() && filtered.all { it.id in pickedIds }
		DshModalDialog(
			onDismissRequest = { candidates = null },
			maxWidth = dims.modalWideWidth,
		) {
			BasicText("选择模型", style = typography.heading16(colors.labelPrimary))
			Spacer(Modifier.height(spacing.xs))
			BasicText("以下是模型提供商的可用模型，勾选的模型即为模型列表。", style = typography.caption12(colors.labelTertiary))
			Spacer(Modifier.height(spacing.md))
			Row(
				modifier = Modifier.fillMaxWidth(),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.md),
			) {
				DshTextField(
					value = candidateQuery,
					onValueChange = { candidateQuery = it },
					placeholder = "搜索模型",
					compact = true,
					glass = false,
					modifier = Modifier.weight(1f),
				)
				DshButton(
					label = if (allVisiblePicked) "取消全选" else "全选",
					variant = DshButtonVariant.Outline,
					size = DshButtonSize.Sm,
					onClick = {
						pickedIds = if (allVisiblePicked) pickedIds - filtered.map { it.id }.toSet()
						else pickedIds + filtered.map { it.id }.toSet()
					},
				)
			}
			Spacer(Modifier.height(spacing.sm))
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.heightIn(max = dims.settingsCandidateListMaxHeight)
					.verticalScroll(rememberScrollState()),
				verticalArrangement = Arrangement.spacedBy(spacing.xxs),
			) {
				if (filtered.isEmpty()) {
					BasicText(
						text = "没有匹配的模型。",
						style = typography.secondary13(colors.labelSecondary),
						modifier = Modifier.padding(vertical = spacing.xl),
					)
				} else {
					filtered.forEach { cand ->
						val checked = cand.id in pickedIds
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.clip(shapes.md)
								.background(if (checked) colors.interactiveBgHover else colors.transparent)
								.clickable {
									pickedIds = if (checked) pickedIds - cand.id else pickedIds + cand.id
								}
								.padding(horizontal = spacing.md, vertical = spacing.sm),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(spacing.md),
						) {
							Box(
								modifier = Modifier
									.size(dims.iconMd)
									.clip(shapes.xs)
									.background(if (checked) colors.brandPrimary else colors.transparent)
									.border(hairline, if (checked) colors.brandPrimary else colors.borderL3, shapes.xs),
								contentAlignment = Alignment.Center,
							) {
								if (checked) DshCheckIcon(color = colors.labelPrimaryForeground, size = dims.iconXs)
							}
							Column(modifier = Modifier.weight(1f)) {
								BasicText(
									text = cand.id,
									style = typography.secondary13(colors.labelPrimary).copy(fontFamily = FontFamily.Monospace),
									maxLines = 1,
									overflow = TextOverflow.Ellipsis,
								)
								cand.name?.takeIf { it.isNotBlank() && it != cand.id }?.let { n ->
									BasicText(n, style = typography.micro11(colors.labelTertiary), maxLines = 1, overflow = TextOverflow.Ellipsis)
								}
							}
						}
					}
				}
			}
			Spacer(Modifier.height(spacing.lg))
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
				DshButton(label = "取消", variant = DshButtonVariant.Outline, size = DshButtonSize.Md, onClick = { candidates = null })
				Spacer(Modifier.width(spacing.sm))
				DshButton(
					label = "更新列表",
					variant = DshButtonVariant.Primary,
					size = DshButtonSize.Md,
					enabled = pickedIds.isNotEmpty() || models.isEmpty(),
					onClick = {
						val existingById = models.associateBy { it.id.trim() }
						val next = list.filter { it.id in pickedIds }.map { cand ->
							existingById[cand.id] ?: NativeConfiguredModelDraft(
								id = cand.id,
								name = cand.name,
								contextWindow = cand.contextWindow,
								maxTokens = cand.maxTokens,
								inputModalities = cand.inputModalities,
							)
						}
						onChange(next)
						candidates = null
					},
				)
			}
		}
	}

	val askable = probeProvider != null || !probeBaseUrl.isNullOrBlank()
	Column(
		modifier = Modifier.fillMaxWidth(),
		verticalArrangement = Arrangement.spacedBy(spacing.lg),
	) {
		DshHairlineDivider()
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.md),
		) {
			Row(
				modifier = Modifier
					.then(
						if (collapsible) Modifier.clip(shapes.sm).clickable { listOpen = !listOpen }.padding(horizontal = spacing.xs, vertical = spacing.xxs)
						else Modifier,
					),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.xxs),
			) {
				if (collapsible) {
					if (listOpen) DshChevronDownIcon(color = colors.labelSecondary, size = dims.iconXs)
					else DshChevronRightIcon(color = colors.labelSecondary, size = dims.iconXs)
				}
				BasicText("模型", style = typography.secondaryStrong13(colors.labelPrimary))
			}
			if (overridden && onReset != null) {
				BasicText("已自定义", style = typography.caption12(colors.labelTertiary))
				BasicText(
					text = "恢复默认",
					style = typography.caption12(colors.labelSecondary),
					modifier = Modifier
						.clip(shapes.xs)
						.clickable(enabled = !disabled) { onReset() }
						.padding(horizontal = spacing.xxs),
				)
			}
			Spacer(Modifier.weight(1f))
			DshButton(
				label = if (fetching) "正在询问提供商…" else "获取可用模型",
				variant = DshButtonVariant.Outline,
				size = DshButtonSize.Sm,
				enabled = !disabled && !fetching && askable,
				onClick = {
					fetching = true
					fetchError = null
					onBusyChange(true)
					scope.launch {
						val res = onDiscoverModels(probeSettingsNs, probeProvider, probeBaseUrl, probeApi, probeApiKey)
						fetching = false
						onBusyChange(false)
						res.onSuccess { found ->
							if (found.isEmpty()) {
								fetchError = "该提供商没有列出任何模型，请手动添加。"
							} else {
								val configuredIds = models.map { it.id.trim() }.filter { it.isNotEmpty() }.toSet()
								pickedIds = if (configuredIds.isEmpty()) found.map { it.id }.toSet() else configuredIds
								candidateQuery = ""
								candidates = found
								listOpen = true
							}
						}.onFailure { err ->
							fetchError = err.message ?: "获取可用模型失败"
						}
					}
				},
			)
		}

		fetchError?.let { err ->
			BasicText(err, style = typography.caption12(colors.stateErrorPrimary))
		}

		if (listOpen) {
			if (models.isEmpty() && isCatalogProvider) {
				Box(
					modifier = Modifier
						.fillMaxWidth()
						.clip(shapes.lg)
						.dshDashedRoundedBorder(colors.borderL3, DshTheme.radii.lg, dims.borderStandard)
						.padding(spacing.lg),
				) {
					BasicText(
						text = "正在使用内置目录的全部模型；挑选或添加模型后，只提供列表中的模型",
						style = typography.caption12(colors.labelTertiary),
					)
				}
			}
			Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
				models.forEachIndexed { idx, model ->
					val rowOpen = expandedRowIdx == idx
					var ctxText by remember(idx, model.contextWindow) { mutableStateOf(formatModelCapacity(model.contextWindow)) }
					var maxTokText by remember(idx, model.maxTokens) { mutableStateOf(formatModelCapacity(model.maxTokens)) }
					Column(
						modifier = Modifier
							.fillMaxWidth()
							.clip(shapes.lg)
							.border(hairline, colors.borderL4, shapes.lg)
							.padding(horizontal = spacing.lg, vertical = spacing.sm),
						verticalArrangement = Arrangement.spacedBy(spacing.sm),
					) {
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.heightIn(min = dims.settingsInputHeight)
								.clickable { expandedRowIdx = if (rowOpen) null else idx },
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(spacing.sm),
						) {
							if (rowOpen) DshChevronDownIcon(color = colors.labelTertiary, size = dims.iconXs)
							else DshChevronRightIcon(color = colors.labelTertiary, size = dims.iconXs)
							BasicText(
								text = model.id.ifBlank { "未命名模型" },
								style = typography.body14(if (model.id.isBlank()) colors.labelTertiary else colors.labelPrimary),
								maxLines = 1,
								overflow = TextOverflow.Ellipsis,
								modifier = Modifier.weight(1f),
							)
							model.name?.takeIf { it.isNotBlank() && it != model.id }?.let { n ->
								BasicText(
									text = n,
									style = typography.secondary13(colors.labelSecondary),
									maxLines = 1,
									overflow = TextOverflow.Ellipsis,
								)
							}
							DshIconButton(
								contentDesc = "删除模型",
								enabled = !disabled,
								onClick = {
									expandedRowIdx = null
									onChange(models.filterIndexed { i, _ -> i != idx })
								},
								tint = colors.stateErrorPrimary,
								iconSize = dims.iconSm,
								containerSize = dims.actionIconButtonSize,
							) { tint, size -> DshTrashIcon(tint, size) }
						}
						if (rowOpen) {
							Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
								Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
									BasicText("模型 ID", style = typography.micro11(colors.labelTertiary))
									DshTextField(
										value = model.id,
										onValueChange = { v -> onChange(models.mapIndexed { i, m -> if (i == idx) m.copy(id = v) else m }) },
										placeholder = "model-id",
										compact = true,
										glass = false,
										enabled = !disabled,
									)
								}
								Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
									BasicText("显示名称", style = typography.micro11(colors.labelTertiary))
									DshTextField(
										value = model.name.orEmpty(),
										onValueChange = { v -> onChange(models.mapIndexed { i, m -> if (i == idx) m.copy(name = v.ifEmpty { null }) else m }) },
										placeholder = "留空时使用模型 ID",
										compact = true,
										glass = false,
										enabled = !disabled,
									)
								}
							}
							Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
								Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
									BasicText("上下文窗口", style = typography.micro11(colors.labelTertiary))
									DshTextField(
										value = ctxText,
										onValueChange = { v ->
											ctxText = v
											onChange(models.mapIndexed { i, m -> if (i == idx) m.copy(contextWindow = parseModelCapacity(v)) else m })
										},
										placeholder = "使用提供商默认值",
										compact = true,
										glass = false,
										enabled = !disabled,
									)
								}
								Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
									BasicText("最大输出 token 数", style = typography.micro11(colors.labelTertiary))
									DshTextField(
										value = maxTokText,
										onValueChange = { v ->
											maxTokText = v
											onChange(models.mapIndexed { i, m -> if (i == idx) m.copy(maxTokens = parseModelCapacity(v)) else m })
										},
										placeholder = "使用提供商默认值",
										compact = true,
										glass = false,
										enabled = !disabled,
									)
								}
							}
						}
					}
				}
			}
			DshButton(
				label = "添加模型",
				variant = DshButtonVariant.Outline,
				size = DshButtonSize.Sm,
				enabled = !disabled,
				leadingIcon = { DshPlusIcon(it, dims.iconXs) },
				onClick = {
					val newIdx = models.size
					onChange(models + NativeConfiguredModelDraft(id = ""))
					expandedRowIdx = newIdx
				},
			)
		}
	}
}

@Composable
private fun AuxiliaryModelsCard(
	aux: NativeAuxiliaryModelState,
	readOnly: Boolean,
	saving: Boolean,
	onSave: (provider: String?, model: String?, effort: String?, onResult: (String?) -> Unit) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	val hairline = dshHairlineWidth()
	var errMsg by remember { mutableStateOf<String?>(null) }

	val modelOptions = remember(aux.groups) {
		buildList {
			add(SettingsDropdownOption("automatic", "自动"))
			aux.groups.forEach { g ->
				add(SettingsDropdownOption("hdr:${g.id}", g.name, isHeader = true))
				g.models.forEach { m ->
					add(SettingsDropdownOption("${g.id}\u0000${m.id}", "${m.name} · ${g.name}"))
				}
			}
		}
	}
	val selectedModelKey = if (aux.selectionKind == "route" && !aux.selectedProvider.isNullOrBlank() && !aux.selectedModel.isNullOrBlank()) {
		"${aux.selectedProvider}\u0000${aux.selectedModel}"
	} else {
		"automatic"
	}
	val selectedModelLabel = modelOptions.firstOrNull { it.id == selectedModelKey && !it.isHeader }?.label
		?: if (aux.selectionKind == "route") "不可用 · ${aux.selectedProvider}/${aux.selectedModel}" else "自动"

	val selectedModelMeta = aux.groups
		.firstOrNull { it.id == aux.selectedProvider }
		?.models
		?.firstOrNull { it.id == aux.selectedModel }
	val efforts = selectedModelMeta?.reasoningEfforts.orEmpty()
	val effortOptions = buildList {
		add(SettingsDropdownOption("", "默认"))
		efforts.forEach { e -> add(SettingsDropdownOption(e.id, e.name)) }
	}
	val selectedEffortId = aux.reasoningEffort.orEmpty()
	val selectedEffortLabel = effortOptions.firstOrNull { it.id == selectedEffortId }?.label ?: selectedEffortId.ifBlank { "默认" }

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clip(DshTheme.shapes.xl)
			.background(colors.settingsCardFill)
			.border(hairline, colors.settingsCardStroke, DshTheme.shapes.xl)
			.padding(horizontal = spacing.lg + spacing.xxs, vertical = spacing.lg),
		verticalArrangement = Arrangement.spacedBy(spacing.md),
	) {
		Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
			BasicText("辅助模型", style = typography.bodyStrong14(colors.labelPrimary))
			BasicText(
				text = "辅助模型用于生成会话标题、自动审查等任务。你可以在对应插件的设置里为某项任务单独选模型。",
				style = typography.caption12(colors.labelTertiary),
			)
		}
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.md),
		) {
			BasicText(
				text = "默认辅助模型",
				style = typography.body14(colors.labelPrimary),
				modifier = Modifier.weight(1f),
			)
			DshSettingsDropdownButton(
				valueLabel = selectedModelLabel,
				options = modelOptions,
				selectedId = selectedModelKey,
				enabled = !readOnly && !saving,
				usePlatformFill = true,
				fullWidth = true,
				modifier = Modifier.weight(1.55f),
				onSelect = { key ->
					errMsg = null
					if (key == "automatic") {
						onSave(null, null, null) { errMsg = it }
					} else {
						val parts = key.split("\u0000", limit = 2)
						if (parts.size == 2) onSave(parts[0], parts[1], null) { errMsg = it }
					}
				},
			)
			DshSettingsDropdownButton(
				valueLabel = selectedEffortLabel,
				options = effortOptions,
				selectedId = selectedEffortId,
				enabled = !readOnly && !saving && (efforts.isNotEmpty() || aux.reasoningEffort != null),
				usePlatformFill = true,
				fullWidth = true,
				alignEnd = true,
				modifier = Modifier.weight(0.85f),
				onSelect = { eff ->
					errMsg = null
					onSave(null, null, eff) { errMsg = it }
				},
			)
		}
		errMsg?.let { BasicText(it, style = typography.caption12(colors.stateErrorPrimary)) }
	}
}
