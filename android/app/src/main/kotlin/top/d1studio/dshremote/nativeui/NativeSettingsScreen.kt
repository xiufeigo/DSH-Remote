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
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
fun NativeSettingsScreen(
	state: NativeSettingsUiState,
	notifications: NativeNotificationSettings,
	notificationSystemStatus: String,
	onBack: () -> Unit,
	onRefresh: () -> Unit,
	onOpenConnectionSettings: () -> Unit,
	onOpenWebView: () -> Unit,
	onOpenSystemNotificationSettings: () -> Unit,
	onNotificationsEnabledChange: (Boolean) -> Unit,
	onApprovalsChange: (Boolean) -> Unit,
	onQuestionsChange: (Boolean) -> Unit,
	onTurnCompletionChange: (Boolean) -> Unit,
	onOpenRecovery: (NativeRecoveryEntry) -> Unit,
	onOpenHostSettings: (String) -> Unit,
	onCloseHostSettings: () -> Unit,
	onRefreshHostSettings: () -> Unit,
	onSaveHostSetting: (NativeHostSettingField, String, () -> Unit) -> Unit,
) {
	val palette = nativePalette()
	if (state.hostSettingsDetailOpen) {
		NativeHostSettingsDetailScreen(
			state = state,
			onBack = onCloseHostSettings,
			onRefresh = onRefreshHostSettings,
			onOpenWebView = onOpenWebView,
			onSave = onSaveHostSetting,
		)
		return
	}
	Box(
		modifier = Modifier.fillMaxSize().background(palette.canvas).windowInsetsPadding(WindowInsets.safeDrawing),
		contentAlignment = Alignment.TopCenter,
	) {
		Column(
			modifier = Modifier
				.widthIn(max = 840.dp)
				.fillMaxSize()
				.verticalScroll(rememberScrollState())
				.padding(horizontal = 16.dp, vertical = 8.dp),
			verticalArrangement = Arrangement.spacedBy(12.dp),
		) {
			Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
				NativeButton(label = "Back", enabled = true, onClick = onBack, palette = palette)
				Spacer(Modifier.width(14.dp))
				BasicText(
					text = "Native settings",
					style = TextStyle(color = palette.foreground, fontSize = 24.sp, fontWeight = FontWeight.SemiBold),
					modifier = Modifier.weight(1f),
				)
				NativeButton(label = if (state.isLoading) "Refreshing..." else "Refresh", enabled = !state.isLoading, onClick = onRefresh, palette = palette)
			}

			NativeSettingsSection("Connection", palette) {
				NativeSettingValue("Gateway", state.endpoint, palette)
				NativeSettingValue("Upstream", state.upstreamStatus?.uppercase() ?: if (state.isLoading) "Checking..." else "Unavailable", palette)
				NativeSettingValue("Host sessions", state.sessionCount?.toString() ?: "Unknown", palette)
				state.errorMessage?.let { message ->
					val connectionIssue = nativeConnectionIssue(state.errorCode)
					Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
						connectionIssue?.let {
							BasicText(text = it.title, style = TextStyle(color = palette.error, fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
						}
						BasicText(
							text = connectionIssue?.guidance ?: message,
							style = TextStyle(color = if (connectionIssue == null) palette.error else palette.foreground, fontSize = 12.sp, lineHeight = 18.sp),
						)
						BasicText(text = state.errorCode ?: "internal-error", style = TextStyle(color = palette.secondary, fontSize = 11.sp))
					}
				}
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					NativeButton(label = "Connection settings", enabled = true, onClick = onOpenConnectionSettings, palette = palette)
					NativeButton(label = "Open WebView", enabled = true, onClick = onOpenWebView, palette = palette)
				}
			}

			NativeSettingsSection("Host configuration", palette) {
				val directory = state.hostSettings
				when {
					state.isLoading && directory == null -> BasicText(
						text = "Reading Host configuration namespaces...",
						style = TextStyle(color = palette.secondary, fontSize = 13.sp),
					)
					directory == null -> Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
						BasicText(
							text = state.hostSettingsErrorMessage ?: "Host configuration is unavailable. Existing Native preferences and recovery remain available.",
							style = TextStyle(color = palette.error, fontSize = 12.sp, lineHeight = 18.sp),
						)
						state.hostSettingsErrorCode?.let { BasicText(text = it, style = TextStyle(color = palette.secondary, fontSize = 11.sp)) }
						NativeButton(label = "Open Host settings in WebView", enabled = true, onClick = onOpenWebView, palette = palette)
					}
					else -> {
						val nativeCount = directory.namespaces.count { it.autoGenerate }
						NativeSettingValue(
							"Host pages",
							"$nativeCount Native form(s) · ${directory.namespaces.size - nativeCount} plugin Web UI page(s)",
							palette,
						)
						NativeSettingValue(
							"Mutation gate",
							if (directory.mutationsEnabled) "Host writable · Native writes enabled" else "Read only in Native · WebView fallback available",
							palette,
						)
						state.hostSettingsErrorMessage?.let {
							BasicText(text = "Refresh failed; showing the last directory. $it", style = TextStyle(color = palette.error, fontSize = 11.sp, lineHeight = 16.sp))
						}
						for (namespace in directory.namespaces) {
							Row(
								modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(palette.surfaceRaised)
									.clickable { if (namespace.autoGenerate) onOpenHostSettings(namespace.ns) else onOpenWebView() }
									.padding(12.dp).semantics { role = Role.Button; contentDescription = "Open Host settings ${namespace.ns}" },
								verticalAlignment = Alignment.CenterVertically,
							) {
								Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
									BasicText(text = namespace.ns, style = TextStyle(color = palette.foreground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
									BasicText(
										text = buildList {
											add(if (namespace.autoGenerate) "Native form" else "Plugin Web UI")
											add("revision ${namespace.revision}")
											if (namespace.userOverride) add("user override")
											if (namespace.secretCount > 0) add("${namespace.secretCount} protected secret(s)")
										}.joinToString(" · "),
										style = TextStyle(color = palette.secondary, fontSize = 11.sp, lineHeight = 16.sp),
									)
								}
								BasicText(text = "›", style = TextStyle(color = palette.accent, fontSize = 24.sp))
							}
						}
					}
				}
			}

			NativeSettingsSection("Native preferences", palette) {
				BasicText(
					text = "Native writes remain gated by the signed-in server. WebView fallback stays available for unsupported surfaces.",
					style = TextStyle(color = palette.secondary, fontSize = 13.sp, lineHeight = 19.sp),
				)
				NativeSettingsToggle("Session notifications", notifications.enabled, true, onNotificationsEnabledChange, palette)
				NativeSettingValue("Android delivery", notificationSystemStatus, palette)
				NativeSettingsToggle("Approval requests", notifications.approvals, notifications.enabled, onApprovalsChange, palette)
				NativeSettingsToggle("Host questions", notifications.questions, notifications.enabled, onQuestionsChange, palette)
				NativeSettingsToggle("Turn completion & errors", notifications.turnCompletion, notifications.enabled, onTurnCompletionChange, palette)
				NativeButton(label = "Android notification settings", enabled = true, onClick = onOpenSystemNotificationSettings, palette = palette)
				BasicText(
					text = "Delivered while an open Native session stream is running in the background. Notifications contain no prompt, tool argument or answer text.",
					style = TextStyle(color = palette.secondary, fontSize = 11.sp, lineHeight = 16.sp),
				)
			}

			NativeSettingsSection("Certificate & device", palette) {
				NativeSettingValue("Credential", state.credentialSummary, palette)
				NativeSettingValue("TLS trust", state.certificateSummary, palette)
				BasicText(
					text = "Secrets are never displayed or copied. Certificate changes still require the existing explicit trust flow.",
					style = TextStyle(color = palette.secondary, fontSize = 12.sp, lineHeight = 18.sp),
				)
			}

			NativeSettingsSection("Local recovery", palette) {
				val report = state.recoveryReport
				when {
					state.isLoading && report == null -> BasicText(text = "Inspecting private composer state...", style = TextStyle(color = palette.secondary, fontSize = 13.sp))
					report == null -> BasicText(text = "Local recovery inspection has not completed; private state was not changed.", style = TextStyle(color = palette.secondary, fontSize = 13.sp))
					else -> {
						NativeSettingValue(
							"Recovery summary",
							"${report.entries.size} session(s) · ${report.unknownPromptCount} UNKNOWN prompt(s) · ${report.unreadableCount} unreadable",
							palette,
						)
						if (report.entries.isEmpty()) {
							BasicText(
								text = "No local drafts, attachments or unknown outbox records in the private Native store.",
								style = TextStyle(color = palette.secondary, fontSize = 12.sp),
							)
						}
						for (entry in report.entries) NativeRecoveryCard(entry, palette, onOpenRecovery)
						if (report.truncated) {
							BasicText(text = "Local index limit reached after ${report.inspectedSessions} sessions; remaining state was not deleted.", style = TextStyle(color = palette.secondary, fontSize = 11.sp))
						}
					}
				}
			}
			Spacer(Modifier.height(12.dp))
		}
	}
}

@Composable
internal fun NativeSettingsSection(title: String, palette: NativePalette, content: @Composable () -> Unit) {
	Column(
		modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(palette.surface)
			.border(1.dp, palette.border, RoundedCornerShape(14.dp)).padding(16.dp),
		verticalArrangement = Arrangement.spacedBy(10.dp),
	) {
		BasicText(text = title, style = TextStyle(color = palette.foreground, fontSize = 17.sp, fontWeight = FontWeight.SemiBold))
		content()
	}
}

@Composable
internal fun NativeSettingValue(label: String, value: String, palette: NativePalette) {
	Column {
		BasicText(text = label, style = TextStyle(color = palette.secondary, fontSize = 11.sp, fontWeight = FontWeight.Medium))
		Spacer(Modifier.height(3.dp))
		BasicText(text = value, style = TextStyle(color = palette.foreground, fontSize = 13.sp, lineHeight = 18.sp))
	}
}

@Composable
private fun NativeSettingsToggle(
	title: String,
	checked: Boolean,
	enabled: Boolean,
	onChange: (Boolean) -> Unit,
	palette: NativePalette,
) {
	Row(
		modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
			.clickable(enabled = enabled) { onChange(!checked) }
			.padding(horizontal = 4.dp, vertical = 8.dp)
			.semantics {
				role = Role.Switch
				contentDescription = "$title, ${if (checked) "on" else "off"}"
			},
		verticalAlignment = Alignment.CenterVertically,
	) {
		BasicText(text = title, style = TextStyle(color = if (enabled) palette.foreground else palette.secondary, fontSize = 14.sp), modifier = Modifier.weight(1f))
		BasicText(text = if (checked) "ON" else "OFF", style = TextStyle(color = if (checked && enabled) palette.accent else palette.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold))
	}
}

@Composable
private fun NativeRecoveryCard(entry: NativeRecoveryEntry, palette: NativePalette, onOpen: (NativeRecoveryEntry) -> Unit) {
	val status = if (entry.unreadable) {
		"State unreadable · preserved without overwrite"
	} else {
		buildList {
			if (entry.draftCharacters > 0) add("${entry.draftCharacters} draft characters")
			if (entry.attachmentCount > 0) add("${entry.attachmentCount} attachment(s), ${entry.unknownAttachmentCount} needing review")
			entry.pendingPromptState?.let { add("Prompt $it") }
		}.joinToString(" · ")
	}
	Column(
		modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(palette.surfaceRaised)
			.clickable { onOpen(entry) }.padding(12.dp).semantics { role = Role.Button },
	) {
		BasicText(
			text = entry.sessionTitle,
			style = TextStyle(color = palette.foreground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
		Spacer(Modifier.height(4.dp))
		BasicText(text = status, style = TextStyle(color = if (entry.unreadable) palette.error else palette.secondary, fontSize = 12.sp, lineHeight = 17.sp))
		entry.pendingRequestId?.let {
			Spacer(Modifier.height(3.dp))
			BasicText(text = "Request ID $it", style = TextStyle(color = palette.secondary, fontSize = 11.sp))
		}
		Spacer(Modifier.height(3.dp))
		BasicText(text = "Open to reconcile · never resend automatically", style = TextStyle(color = palette.accent, fontSize = 11.sp))
	}
}
