package top.d1studio.dshremote.nativeui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun NativeHostSettingsDetailScreen(
	state: NativeSettingsUiState,
	onBack: () -> Unit,
	onRefresh: () -> Unit,
	onOpenWebView: () -> Unit,
	onSave: (NativeHostSettingField, String, () -> Unit) -> Unit,
) {
	val palette = nativePalette()
	val namespace = state.hostSettingsNamespace.orEmpty()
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
	Box(
		modifier = Modifier.fillMaxSize().background(palette.canvas).windowInsetsPadding(WindowInsets.safeDrawing),
		contentAlignment = Alignment.TopCenter,
	) {
		Column(
			modifier = Modifier.widthIn(max = 840.dp).fillMaxSize().verticalScroll(rememberScrollState())
				.padding(horizontal = 16.dp, vertical = 8.dp),
			verticalArrangement = Arrangement.spacedBy(12.dp),
		) {
			Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
				NativeButton(label = "Back", enabled = !state.hostSettingsSaving, onClick = onBack, palette = palette)
				Spacer(Modifier.width(14.dp))
				BasicText(
					text = namespace.ifEmpty { "Host settings" },
					style = TextStyle(color = palette.foreground, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
					modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
				)
				NativeButton(
					label = if (state.hostSettingsDetailLoading) "Refreshing..." else "Refresh",
					enabled = !state.hostSettingsDetailLoading && !state.hostSettingsSaving,
					onClick = onRefresh,
					palette = palette,
				)
			}
			Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
				NativeButton(label = "Open WebView", enabled = !state.hostSettingsSaving, onClick = onOpenWebView, palette = palette)
			}
			state.hostSettingsDetailErrorMessage?.let { message ->
				NativeSettingsSection("Host settings status", palette) {
					BasicText(text = hostSettingsErrorGuidance(state.hostSettingsDetailErrorCode, message), style = TextStyle(color = palette.error, fontSize = 13.sp, lineHeight = 19.sp))
					BasicText(text = state.hostSettingsDetailErrorCode ?: "internal-error", style = TextStyle(color = palette.secondary, fontSize = 11.sp))
				}
			}
			val detail = state.hostSettingsDetail
			when {
				state.hostSettingsDetailLoading -> BasicText(text = "Reading the redacted Host schema and values...", style = TextStyle(color = palette.secondary, fontSize = 13.sp))
				detail == null -> BasicText(text = "No Host settings page is loaded. No local or Host value was changed.", style = TextStyle(color = palette.secondary, fontSize = 13.sp))
				else -> {
					NativeSettingsSection("Page contract", palette) {
						NativeSettingValue("Namespace", detail.ns, palette)
						NativeSettingValue("Revision", detail.revision.toString(), palette)
						NativeSettingValue("Host document", if (detail.hostWritable) "Writable" else "Read only", palette)
						NativeSettingValue("Native mutation", if (detail.mutationsEnabled) "Enabled · explicit Save only" else "Disabled", palette)
						BasicText(
							text = "Only schema-approved scalar fields can be edited. Secrets and complex values are never downloaded; custom plugin workflows stay in WebView.",
							style = TextStyle(color = palette.secondary, fontSize = 11.sp, lineHeight = 16.sp),
						)
						if (detail.truncated) BasicText(text = "Field limit or nesting limit reached; omitted values remain unchanged and require WebView.", style = TextStyle(color = palette.error, fontSize = 11.sp))
					}
					for (field in detail.fields) {
						val editing = editingPath == field.pathKey
						NativeHostSettingCard(
							field = field,
							detail = detail,
							editing = editing,
							input = if (editing) editorInput else "",
							saving = state.hostSettingsSaving,
							palette = palette,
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
						)
					}
				}
			}
			Spacer(Modifier.height(12.dp))
		}
	}
}

private fun hostSettingsErrorGuidance(code: String?, fallback: String): String = when (code) {
	"settings-conflict" -> "Another client changed this page. Refresh to discard the stale revision; the save was not retried."
	"settings-rejected" -> "The Host rejected this value. Review the schema or use the plugin Web UI; the save was not retried."
	"submission-unknown" -> "The save outcome is unknown. Refresh and compare the authoritative value before another attempt; no automatic retry occurred."
	"capability-unavailable" -> "This namespace needs its plugin Web UI. Native did not send a write."
	else -> fallback
}

@Composable
private fun NativeHostSettingCard(
	field: NativeHostSettingField,
	detail: NativeHostSettingsDetail,
	editing: Boolean,
	input: String,
	saving: Boolean,
	palette: NativePalette,
	onEdit: () -> Unit,
	onInput: (String) -> Unit,
	onCancel: () -> Unit,
	onSave: () -> Unit,
) {
	Column(
		modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.surface)
			.border(1.dp, if (editing) palette.accent else palette.border, RoundedCornerShape(12.dp)).padding(14.dp),
		verticalArrangement = Arrangement.spacedBy(8.dp),
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			BasicText(text = field.label, style = TextStyle(color = palette.foreground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
			if (field.overridden) BasicText(text = "USER OVERRIDE", style = TextStyle(color = palette.accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold))
		}
		if (field.path.size > 1) BasicText(text = field.path.joinToString(" / "), style = TextStyle(color = palette.secondary, fontSize = 11.sp))
		field.description?.let { BasicText(text = it, style = TextStyle(color = palette.secondary, fontSize = 12.sp, lineHeight = 17.sp)) }
		BasicText(
			text = nativeHostSettingDisplayValue(field),
			style = TextStyle(color = if (field.kind == "secret" || field.kind == "unsupported") palette.secondary else palette.foreground, fontSize = 13.sp, lineHeight = 19.sp),
			maxLines = 6,
			overflow = TextOverflow.Ellipsis,
		)
		if (!editing) {
			if (field.editable) {
				NativeButton(
					label = "Edit",
					enabled = detail.mutationsEnabled && !saving,
					onClick = onEdit,
					palette = palette,
				)
			} else if (field.kind == "secret") {
				BasicText(text = "Secret values can only be managed through the trusted plugin UI.", style = TextStyle(color = palette.secondary, fontSize = 11.sp))
			}
		} else {
			when (field.kind) {
				"boolean" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					NativeButton(label = if (input == "true") "ON ✓" else "Set ON", enabled = !saving, onClick = { onInput("true") }, palette = palette)
					NativeButton(label = if (input == "false") "OFF ✓" else "Set OFF", enabled = !saving, onClick = { onInput("false") }, palette = palette)
				}
				"enum" -> Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
					for (option in field.options) {
						Row(
							modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
								.clickable(enabled = !saving) { onInput(option.value) }.padding(horizontal = 8.dp, vertical = 7.dp)
								.semantics { role = Role.RadioButton; contentDescription = "Choose ${option.label}" },
						) {
							BasicText(text = if (input == option.value) "● ${option.label}" else "○ ${option.label}", style = TextStyle(color = if (input == option.value) palette.accent else palette.foreground, fontSize = 13.sp))
						}
					}
				}
				"string", "number" -> BasicTextField(
					value = input,
					onValueChange = onInput,
					enabled = !saving,
					singleLine = field.kind == "number",
					textStyle = TextStyle(color = palette.foreground, fontSize = 14.sp, lineHeight = 20.sp),
					modifier = Modifier.fillMaxWidth().border(1.dp, palette.border, RoundedCornerShape(8.dp)).padding(10.dp)
						.semantics { contentDescription = "Edit ${field.label}" },
					decorationBox = { inner ->
						Box {
							if (input.isEmpty()) BasicText(text = if (field.kind == "number") "Number" else "Empty string", style = TextStyle(color = palette.secondary, fontSize = 13.sp))
							inner()
						}
					},
				)
			}
			Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
				NativeButton(
					label = if (saving) "Saving..." else "Save once",
					enabled = !saving && (field.kind == "string" || input.isNotEmpty()),
					onClick = onSave,
					palette = palette,
				)
				NativeButton(label = "Cancel", enabled = !saving, onClick = onCancel, palette = palette)
			}
			BasicText(text = "Save sends one revision-checked Host mutation. Unknown results are never retried automatically.", style = TextStyle(color = palette.secondary, fontSize = 10.sp, lineHeight = 15.sp))
		}
	}
}
