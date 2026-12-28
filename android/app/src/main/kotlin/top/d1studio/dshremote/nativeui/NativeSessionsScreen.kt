package top.d1studio.dshremote.nativeui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.d1studio.dshremote.designsystem.DshTheme
import java.text.DateFormat
import java.util.Date

internal data class NativePalette(
	val canvas: Color,
	val surface: Color,
	val surfaceRaised: Color,
	val foreground: Color,
	val secondary: Color,
	val border: Color,
	val accent: Color,
	val accentForeground: Color,
	val running: Color,
	val error: Color,
	val errorSurface: Color,
)

/**
 * Compatibility adapter over official DeepSeek Harness 0.4.0-rc.1 [DshTheme] tokens.
 * Zero hardcoded color literals remain in `nativeui/`; W2/W3 will migrate individual
 * screens directly onto [DshTheme.colors], [DshTheme.radii] and [DshTheme.typography].
 */
@Composable
internal fun nativePalette(): NativePalette {
	val tokens = DshTheme.colors
	return NativePalette(
		canvas = if (tokens.isDark) tokens.bgBase else tokens.sidebarFill, // --dsw-alias-bg-base / --dsw-specific-sidebar-fill
		surface = if (tokens.isDark) tokens.bgLayer1 else tokens.bgBase, // --dsw-alias-bg-layer-1 / --dsw-alias-bg-base
		surfaceRaised = if (tokens.isDark) tokens.bgLayer2 else tokens.cardFill, // --dsw-alias-bg-layer-2 / --dsw-alias-card-fill
		foreground = tokens.labelPrimary, // --dsw-alias-label-primary
		secondary = tokens.labelSecondary, // --dsw-alias-label-secondary
		border = tokens.borderL3, // --dsw-alias-border-l3
		accent = tokens.stateBusinessPrimary, // --dsw-alias-state-business-primary
		accentForeground = tokens.labelPrimaryForeground, // --dsw-alias-label-primary-foreground
		running = tokens.stateSuccessPrimary, // --dsw-alias-state-success-primary
		error = tokens.stateErrorPrimary, // --dsw-alias-state-error-primary
		errorSurface = tokens.stateErrorSurface, // --dsw-alias-file-diff-deleted-bg
	)
}

@Composable
fun NativeSessionsScreen(
	state: NativeSessionsUiState,
	onRefresh: () -> Unit,
	onQueryChange: (String) -> Unit,
	onOpenWebView: () -> Unit,
	onOpenConnectionSettings: () -> Unit,
	onOpenSettings: () -> Unit,
	onOpenSession: (NativeSessionSummary) -> Unit,
	onToggleCreateSession: () -> Unit,
	onCreateCwdChange: (String) -> Unit,
	onCreateSession: () -> Unit,
	onToggleDirectoryBrowser: () -> Unit,
	onBrowseDirectory: (String?) -> Unit,
	onSelectDirectory: (String) -> Unit,
	onToggleHiddenDirectories: () -> Unit,
) {
	val palette = nativePalette()
	Box(
		modifier = Modifier
			.fillMaxSize()
			.background(palette.canvas)
			.windowInsetsPadding(WindowInsets.safeDrawing),
		contentAlignment = Alignment.TopCenter,
	) {
		Column(
			modifier = Modifier
				.widthIn(max = 840.dp)
				.fillMaxSize()
				.padding(horizontal = 16.dp),
		) {
			NativeTopBar(
				palette = palette,
				refreshing = state.isLoading || state.isRefreshing,
				writesEnabled = state.snapshot?.hello?.sessionPrompt == true,
				createAvailable = state.snapshot?.hello?.sessionCreate == true,
				onToggleCreateSession = onToggleCreateSession,
				onRefresh = onRefresh,
				onOpenWebView = onOpenWebView,
				onOpenSettings = onOpenSettings,
			)
			NativeCapabilityLine(state = state, palette = palette)
			Spacer(Modifier.height(12.dp))
			NativeSearchField(
				value = state.query,
				onValueChange = onQueryChange,
				palette = palette,
			)
			Spacer(Modifier.height(12.dp))
			NativeCreateSessionPanel(
				state = state,
				palette = palette,
				onToggle = onToggleCreateSession,
				onCwdChange = onCreateCwdChange,
				onCreate = onCreateSession,
				onToggleDirectoryBrowser = onToggleDirectoryBrowser,
				onBrowseDirectory = onBrowseDirectory,
				onSelectDirectory = onSelectDirectory,
				onToggleHiddenDirectories = onToggleHiddenDirectories,
			)
			when {
				state.isLoading && state.snapshot == null -> NativeMessagePanel(
					title = "Loading sessions…",
					body = "Negotiating Native v1 and reading the server snapshot.",
					palette = palette,
				)
				state.snapshot == null -> NativeErrorPanel(
					code = state.errorCode ?: "internal-error",
					message = state.errorMessage ?: "Unable to load Native sessions",
					palette = palette,
					onRetry = onRefresh,
					onOpenConnectionSettings = onOpenConnectionSettings,
				)
				else -> NativeSessionList(
					state = state,
					palette = palette,
					onRetry = onRefresh,
					onOpenConnectionSettings = onOpenConnectionSettings,
					onOpenSession = onOpenSession,
				)
			}
		}
	}
}

@Composable
fun NativeConfigurationErrorScreen(message: String, onOpenWebView: () -> Unit) {
	val palette = nativePalette()
	Box(
		modifier = Modifier
			.fillMaxSize()
			.background(palette.canvas)
			.windowInsetsPadding(WindowInsets.safeDrawing)
			.padding(24.dp),
		contentAlignment = Alignment.Center,
	) {
		Column(modifier = Modifier.fillMaxWidth()) {
			NativeErrorPanel(
				code = "invalid-test-configuration",
				message = message,
				palette = palette,
				onRetry = null,
			)
			Spacer(Modifier.height(12.dp))
			NativeButton(
				label = "Back to WebView",
				enabled = true,
				onClick = onOpenWebView,
				palette = palette,
			)
		}
	}
}

@Composable
private fun NativeTopBar(
	palette: NativePalette,
	refreshing: Boolean,
	writesEnabled: Boolean,
	createAvailable: Boolean,
	onToggleCreateSession: () -> Unit,
	onRefresh: () -> Unit,
	onOpenWebView: () -> Unit,
	onOpenSettings: () -> Unit,
) {
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.heightIn(min = 72.dp)
			.padding(vertical = 8.dp),
	) {
		Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
			Column(modifier = Modifier.weight(1f)) {
				BasicText(
					text = "Sessions",
					style = TextStyle(color = palette.foreground, fontSize = 24.sp, fontWeight = FontWeight.SemiBold),
				)
				BasicText(
					text = if (writesEnabled) "Native conversation" else "Native read-only",
					style = TextStyle(color = palette.secondary, fontSize = 12.sp),
				)
			}
			NativeButton(label = "Settings", enabled = true, onClick = onOpenSettings, palette = palette)
		}
		Spacer(Modifier.height(8.dp))
		Row(
			modifier = Modifier.fillMaxWidth(),
			horizontalArrangement = Arrangement.End,
			verticalAlignment = Alignment.CenterVertically,
		) {
			if (createAvailable) {
				NativeButton(label = "New", enabled = true, onClick = onToggleCreateSession, palette = palette)
				Spacer(Modifier.width(8.dp))
			}
			NativeButton(label = "WebView", enabled = true, onClick = onOpenWebView, palette = palette)
			Spacer(Modifier.width(8.dp))
			NativeButton(
				label = if (refreshing) "Refreshing..." else "Refresh",
				enabled = !refreshing,
				onClick = onRefresh,
				palette = palette,
			)
		}
	}
}

@Composable
private fun NativeCapabilityLine(state: NativeSessionsUiState, palette: NativePalette) {
	val hello = state.snapshot?.hello
	val status = if (state.showingCachedReadModel) "cached" else hello?.upstreamStatus ?: "connecting"
	val detail = if (state.showingCachedReadModel) " · refresh required" else if (hello?.fallbackToWebView == true) " · WebView fallback" else ""
	val mode = if (state.showingCachedReadModel) {
		"READ ONLY CACHE"
	} else if (hello?.sessionPrompt == true) {
		"HOST INBOX WRITES"
	} else {
		"READ ONLY"
	}
	BasicText(
		text = "NATIVE v1  •  ${status.uppercase()}  •  $mode$detail",
		style = TextStyle(color = palette.secondary, fontSize = 11.sp, fontWeight = FontWeight.Medium),
		maxLines = 2,
	)
}

@Composable
private fun NativeCreateSessionPanel(
	state: NativeSessionsUiState,
	palette: NativePalette,
	onToggle: () -> Unit,
	onCwdChange: (String) -> Unit,
	onCreate: () -> Unit,
	onToggleDirectoryBrowser: () -> Unit,
	onBrowseDirectory: (String?) -> Unit,
	onSelectDirectory: (String) -> Unit,
	onToggleHiddenDirectories: () -> Unit,
) {
	if (!state.showCreateSession && state.createNotice == null) return
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(bottom = 12.dp)
			.clip(RoundedCornerShape(14.dp))
			.background(palette.surfaceRaised)
			.border(1.dp, palette.border, RoundedCornerShape(14.dp))
			.padding(12.dp),
	) {
		if (state.showCreateSession) {
			BasicText(
				text = "New session workspace",
				style = TextStyle(color = palette.foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
			)
			Spacer(Modifier.height(8.dp))
			BasicTextField(
				value = state.createCwd,
				onValueChange = onCwdChange,
				singleLine = true,
				enabled = !state.isCreatingSession,
				textStyle = TextStyle(color = palette.foreground, fontSize = 14.sp),
				cursorBrush = SolidColor(palette.accent),
				modifier = Modifier
					.fillMaxWidth()
					.height(44.dp)
					.clip(RoundedCornerShape(10.dp))
					.background(palette.surface)
					.padding(horizontal = 12.dp, vertical = 12.dp),
				decorationBox = { innerTextField ->
					Box {
						if (state.createCwd.isEmpty()) {
							BasicText(
								text = "Remote directory, for example /workspace/project",
								style = TextStyle(color = palette.secondary, fontSize = 13.sp),
							)
						}
						innerTextField()
					}
				},
			)
			if (state.directoryBrowserVisible) {
				Spacer(Modifier.height(8.dp))
				NativeDirectoryBrowser(
					state = state,
					palette = palette,
					onBrowse = onBrowseDirectory,
					onSelect = onSelectDirectory,
					onToggleHidden = onToggleHiddenDirectories,
				)
			}
			state.createError?.let {
				Spacer(Modifier.height(6.dp))
				BasicText(text = it, style = TextStyle(color = palette.error, fontSize = 11.sp))
			}
			Spacer(Modifier.height(8.dp))
			Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
				NativeButton(
					label = if (state.directoryBrowserVisible) "Close browser" else "Browse",
					enabled = state.snapshot?.hello?.directoryBrowser == true && !state.isCreatingSession,
					onClick = onToggleDirectoryBrowser,
					palette = palette,
				)
				Spacer(Modifier.weight(1f))
				NativeButton(label = "Cancel", enabled = !state.isCreatingSession, onClick = onToggle, palette = palette)
				Spacer(Modifier.width(8.dp))
				NativeButton(
					label = if (state.isCreatingSession) "Creating…" else "Create",
					enabled = state.createCwd.isNotBlank() && !state.isCreatingSession,
					onClick = onCreate,
					palette = palette,
				)
			}
		}
		state.createNotice?.let {
			BasicText(text = it, style = TextStyle(color = palette.running, fontSize = 12.sp))
		}
	}
}

@Composable
private fun NativeDirectoryBrowser(
	state: NativeSessionsUiState,
	palette: NativePalette,
	onBrowse: (String?) -> Unit,
	onSelect: (String) -> Unit,
	onToggleHidden: () -> Unit,
) {
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clip(RoundedCornerShape(10.dp))
			.background(palette.surface)
			.border(1.dp, palette.border, RoundedCornerShape(10.dp))
			.padding(10.dp),
	) {
		Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
			BasicText(
				text = "Remote directories",
				style = TextStyle(color = palette.foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
				modifier = Modifier.weight(1f),
			)
			NativeButton(label = "Home", enabled = !state.isBrowsingDirectories, onClick = { onBrowse(null) }, palette = palette)
			Spacer(Modifier.width(6.dp))
			NativeButton(
				label = if (state.showHiddenDirectories) "Hide hidden" else "Show hidden",
				enabled = true,
				onClick = onToggleHidden,
				palette = palette,
			)
		}
		if (state.isBrowsingDirectories) {
			Spacer(Modifier.height(6.dp))
			BasicText(text = "Loading remote directories…", style = TextStyle(color = palette.secondary, fontSize = 12.sp))
		}
		state.directoryError?.let { error ->
			Spacer(Modifier.height(6.dp))
			BasicText(text = error, style = TextStyle(color = palette.error, fontSize = 12.sp))
			NativeButton(
				label = "Retry directory",
				enabled = !state.isBrowsingDirectories,
				onClick = { onBrowse(state.directoryListing?.path) },
				palette = palette,
			)
		}
		val listing = state.directoryListing ?: return@Column
		Spacer(Modifier.height(6.dp))
		BasicText(
			text = listing.path,
			style = TextStyle(color = palette.secondary, fontSize = 11.sp),
			maxLines = 2,
			overflow = TextOverflow.Ellipsis,
		)
		Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
			listing.crumbs.forEach { crumb ->
				BasicText(
					text = "${crumb.name} /",
					style = TextStyle(color = palette.accent, fontSize = 12.sp),
					modifier = Modifier
						.clickable(enabled = !state.isBrowsingDirectories) { onBrowse(crumb.path) }
						.padding(horizontal = 4.dp, vertical = 4.dp),
				)
			}
		}
		NativeButton(
			label = "Select this directory",
			enabled = !state.isBrowsingDirectories,
			onClick = { onSelect(listing.path) },
			palette = palette,
		)
		Spacer(Modifier.height(6.dp))
		val entries = listing.entries.filter { state.showHiddenDirectories || !it.hidden }
		Column(modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
			if (entries.isEmpty()) {
				BasicText(text = "No visible child directories", style = TextStyle(color = palette.secondary, fontSize = 12.sp))
			}
			entries.forEach { entry ->
				BasicText(
					text = entry.name,
					style = TextStyle(color = palette.foreground, fontSize = 14.sp, fontWeight = FontWeight.Medium),
					modifier = Modifier
						.fillMaxWidth()
						.clip(RoundedCornerShape(8.dp))
						.clickable(enabled = !state.isBrowsingDirectories) { onBrowse(entry.path) }
						.padding(horizontal = 10.dp, vertical = 10.dp)
						.semantics { role = Role.Button },
				)
			}
		}
		if (listing.truncated) {
			BasicText(
				text = "Host directory results are truncated",
				style = TextStyle(color = palette.secondary, fontSize = 11.sp),
			)
		}
	}
}

@Composable
private fun NativeSearchField(
	value: String,
	onValueChange: (String) -> Unit,
	palette: NativePalette,
) {
	BasicTextField(
		value = value,
		onValueChange = onValueChange,
		singleLine = true,
		keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
		textStyle = TextStyle(color = palette.foreground, fontSize = 15.sp),
		cursorBrush = SolidColor(palette.accent),
		modifier = Modifier
			.fillMaxWidth()
			.height(48.dp)
			.clip(RoundedCornerShape(12.dp))
			.background(palette.surface)
			.border(1.dp, palette.border, RoundedCornerShape(12.dp)),
		decorationBox = { innerTextField ->
			Box(
				modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
				contentAlignment = Alignment.CenterStart,
			) {
				if (value.isEmpty()) {
					BasicText(
						text = "Search sessions or workspaces",
						style = TextStyle(color = palette.secondary, fontSize = 15.sp),
					)
				}
				innerTextField()
			}
		},
	)
}

@Composable
private fun NativeSessionList(
	state: NativeSessionsUiState,
	palette: NativePalette,
	onRetry: () -> Unit,
	onOpenConnectionSettings: () -> Unit,
	onOpenSession: (NativeSessionSummary) -> Unit,
) {
	val filtered = state.filteredSessions
	LazyColumn(
		modifier = Modifier.fillMaxSize(),
		verticalArrangement = Arrangement.spacedBy(10.dp),
	) {
		if (state.showingCachedReadModel) {
			item(key = "cached-read-model") {
				NativeCachedReadModelNotice(state.readModelCachedAt, palette)
			}
		}
		if (state.errorMessage != null) {
			item(key = "refresh-error") {
				NativeErrorPanel(
					code = state.errorCode ?: "refresh-failed",
					message = state.errorMessage,
					palette = palette,
					onRetry = onRetry,
					onOpenConnectionSettings = onOpenConnectionSettings,
				)
			}
		}
		if (filtered.isEmpty()) {
			item(key = "empty") {
				NativeMessagePanel(
					title = if (state.sessions.isEmpty()) "No sessions yet" else "No matching sessions",
					body = if (state.sessions.isEmpty()) {
						if (state.showingCachedReadModel) {
							"The last confirmed cache contains no sessions. Refresh before creating or opening Host content."
						} else if (state.snapshot?.hello?.sessionCreate == true) {
							"Use New to create a session in a remote workspace."
						} else {
							"The Host returned an empty session list and Native creation is disabled."
						}
					} else {
						"Try a different title, session id or workspace."
					},
					palette = palette,
				)
			}
		} else {
			items(items = filtered, key = { it.id }) { session ->
				NativeSessionCard(
					session = session,
					palette = palette,
					detailAvailable = state.snapshot?.hello?.sessionDetail == true,
					onClick = { onOpenSession(session) },
				)
			}
		}
		item(key = "footer") {
			BasicText(
				text = "Native BFF · Live details, history and writes when enabled; complex content stays on WebView.",
				style = TextStyle(color = palette.secondary, fontSize = 11.sp),
				modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
			)
		}
	}
}

@Composable
private fun NativeSessionCard(
	session: NativeSessionSummary,
	palette: NativePalette,
	detailAvailable: Boolean,
	onClick: () -> Unit,
) {
	val status = when {
		session.running == true -> "Running"
		session.agentAvailable == false -> "Unavailable"
		else -> session.formatStatus ?: "Ready"
	}
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clip(RoundedCornerShape(14.dp))
			.background(palette.surface)
			.border(1.dp, palette.border, RoundedCornerShape(14.dp))
			.clickable(enabled = detailAvailable, onClick = onClick)
			.padding(horizontal = 16.dp, vertical = 14.dp)
			.semantics {
				contentDescription = if (detailAvailable) {
					"Open session ${session.displayTitle} in Native conversation"
				} else {
					"Session ${session.displayTitle}, $status, read only"
				}
				if (detailAvailable) role = Role.Button
			},
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			BasicText(
				text = session.displayTitle,
				style = TextStyle(color = palette.foreground, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.weight(1f),
			)
			Spacer(Modifier.width(10.dp))
			Box(
				modifier = Modifier
					.size(8.dp)
					.clip(CircleShape)
					.background(if (session.running == true) palette.running else palette.secondary),
			)
			Spacer(Modifier.width(6.dp))
			BasicText(
				text = status,
				style = TextStyle(color = palette.secondary, fontSize = 11.sp),
				maxLines = 1,
			)
		}
		Spacer(Modifier.height(7.dp))
		BasicText(
			text = session.cwd ?: session.id,
			style = TextStyle(color = palette.secondary, fontSize = 12.sp),
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
		if (session.updatedAt != null) {
			Spacer(Modifier.height(5.dp))
			BasicText(
				text = "Updated ${session.updatedAt}",
				style = TextStyle(color = palette.secondary, fontSize = 11.sp),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
		}
	}
}

@Composable
internal fun NativeCachedReadModelNotice(savedAt: Long?, palette: NativePalette) {
	val timestamp = savedAt?.let {
		DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
	} ?: "unknown time"
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clip(RoundedCornerShape(14.dp))
			.background(palette.surfaceRaised)
			.border(1.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
			.padding(14.dp),
	) {
		BasicText(
			text = "CACHED READ MODEL · $timestamp",
			style = TextStyle(color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
		)
		Spacer(Modifier.height(5.dp))
		BasicText(
			text = "Last confirmed Host data. Read only until an authoritative refresh succeeds; no write is replayed.",
			style = TextStyle(color = palette.secondary, fontSize = 12.sp, lineHeight = 18.sp),
		)
	}
}

@Composable
internal fun NativeMessagePanel(title: String, body: String, palette: NativePalette) {
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clip(RoundedCornerShape(14.dp))
			.background(palette.surfaceRaised)
			.padding(20.dp),
	) {
		BasicText(
			text = title,
			style = TextStyle(color = palette.foreground, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
		)
		Spacer(Modifier.height(8.dp))
		BasicText(text = body, style = TextStyle(color = palette.secondary, fontSize = 13.sp, lineHeight = 19.sp))
	}
}

@Composable
private fun NativeErrorPanel(
	code: String,
	message: String,
	palette: NativePalette,
	onRetry: (() -> Unit)?,
	title: String = "Native session list unavailable",
	onOpenConnectionSettings: (() -> Unit)? = null,
) {
	val connectionIssue = nativeConnectionIssue(code)
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clip(RoundedCornerShape(14.dp))
			.background(palette.errorSurface)
			.padding(16.dp),
	) {
		BasicText(
			text = connectionIssue?.title ?: title,
			style = TextStyle(color = palette.error, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
		)
		Spacer(Modifier.height(6.dp))
		BasicText(
			text = connectionIssue?.guidance ?: message,
			style = TextStyle(color = palette.foreground, fontSize = 13.sp, lineHeight = 19.sp),
		)
		Spacer(Modifier.height(4.dp))
		BasicText(text = code, style = TextStyle(color = palette.secondary, fontSize = 11.sp))
		if (onRetry != null || (connectionIssue != null && onOpenConnectionSettings != null)) {
			Spacer(Modifier.height(12.dp))
			Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
				if (connectionIssue != null && onOpenConnectionSettings != null) {
					NativeButton(
						label = connectionIssue.actionLabel,
						enabled = true,
						onClick = onOpenConnectionSettings,
						palette = palette,
					)
				}
				if (onRetry != null) {
					NativeButton(
						label = if (connectionIssue?.stopsAutomaticReconnect == true) "Check again" else "Retry",
						enabled = true,
						onClick = onRetry,
						palette = palette,
					)
				}
			}
		}
	}
}

@Composable
internal fun NativeButton(
	label: String,
	enabled: Boolean,
	onClick: () -> Unit,
	palette: NativePalette,
) {
	Box(
		modifier = Modifier
			.heightIn(min = 44.dp)
			.clip(RoundedCornerShape(12.dp))
			.background(if (enabled) palette.accent else palette.surfaceRaised)
			.clickable(enabled = enabled, onClick = onClick)
			.padding(horizontal = 16.dp, vertical = 11.dp)
			.semantics { this.role = Role.Button },
		contentAlignment = Alignment.Center,
	) {
		BasicText(
			text = label,
			style = TextStyle(
				color = if (enabled) palette.accentForeground else palette.secondary,
				fontSize = 13.sp,
				fontWeight = FontWeight.SemiBold,
			),
		)
	}
}

@Composable
fun NativeTimelineScreen(
	fallbackTitle: String,
	state: NativeTimelineUiState,
	onBack: () -> Unit,
	onRefresh: () -> Unit,
	onOpenWebView: () -> Unit,
	onOpenConnectionSettings: () -> Unit,
	onToggleWorkspaceFiles: () -> Unit,
	onWorkspaceFilesRetry: () -> Unit,
	onWorkspaceFilesUp: () -> Unit,
	onOpenWorkspaceDirectory: (NativeWorkspaceFileEntry) -> Unit,
	onSaveWorkspaceFile: (NativeWorkspaceFileEntry) -> Unit,
	onDraftChange: (String) -> Unit,
	onSend: () -> Unit,
	onCancel: () -> Unit,
	onLoadOlder: () -> Unit,
	onApproval: (String) -> Unit,
	onQuestionOption: (String, String) -> Unit,
	onQuestionCustom: (String, String) -> Unit,
	onAnswerQuestions: () -> Unit,
	onToggleControls: (String) -> Unit,
	onModelSelect: (NativeModelSelection) -> Unit,
	onPermission: (String) -> Unit,
	onDangerConfirmChange: (Boolean) -> Unit,
	onDangerConfirm: () -> Unit,
	onAddAttachments: () -> Unit,
	onRetryAttachment: (String) -> Unit,
	onRemoveAttachment: (String) -> Unit,
	onReconcile: () -> Unit,
	onNewAttempt: () -> Unit,
	onLoadImage: suspend (NativeTimelineAttachment) -> ByteArray,
	onSaveImage: (NativeTimelineAttachment, ByteArray) -> Unit,
) {
	val palette = nativePalette()
	val title = fallbackTitle
	Box(
		modifier = Modifier
			.fillMaxSize()
			.background(palette.canvas)
			.windowInsetsPadding(WindowInsets.safeDrawing),
		contentAlignment = Alignment.TopCenter,
	) {
		Column(
			modifier = Modifier
				.widthIn(max = 960.dp)
				.fillMaxSize()
				.padding(horizontal = 16.dp),
		) {
			Row(
				modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
				verticalAlignment = Alignment.CenterVertically,
			) {
				NativeButton(label = "Back", enabled = true, onClick = onBack, palette = palette)
				Spacer(Modifier.width(12.dp))
				Column(modifier = Modifier.weight(1f)) {
					BasicText(
						text = title,
						style = TextStyle(color = palette.foreground, fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
					)
					val connectionLabel = when {
						state.showingCachedReadModel -> "CACHED SNAPSHOT · READ ONLY"
						state.liveConnected -> "LIVE${state.sessionActivity?.let { " · $it" } ?: ""}"
						nativeConnectionIssue(state.liveError)?.stopsAutomaticReconnect == true -> "ACTION REQUIRED · ${state.liveError}"
						state.liveError != null -> "RECONNECTING · ${state.liveError}"
						state.capabilities?.sessionEvents == true -> "CONNECTING LIVE EVENTS"
						else -> "SNAPSHOT · MANUAL REFRESH"
					}
					BasicText(
						text = connectionLabel,
						style = TextStyle(color = palette.secondary, fontSize = 11.sp),
					)
				}
				Spacer(Modifier.width(8.dp))
				if (state.capabilities?.workspaceFiles == true) {
					NativeButton(label = "Files", enabled = true, onClick = onToggleWorkspaceFiles, palette = palette)
					Spacer(Modifier.width(8.dp))
				}
				NativeButton(label = "WebView", enabled = true, onClick = onOpenWebView, palette = palette)
			}
			Row(
				modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
				verticalAlignment = Alignment.CenterVertically,
			) {
				BasicText(
					text = when {
						state.showingCachedReadModel -> "CACHED READ MODEL · HOST REFRESH REQUIRED"
						state.capabilities?.sessionPrompt == true -> "HOST INBOX WRITES · NO AUTOMATIC RETRY"
						else -> "READ ONLY · WRITES DISABLED BY GATEWAY"
					},
					style = TextStyle(color = palette.secondary, fontSize = 11.sp),
					modifier = Modifier.weight(1f),
				)
				NativeButton(
					label = if (state.isLoading || state.isRefreshing) "Refreshing…" else "Refresh",
					enabled = !state.isLoading && !state.isRefreshing,
					onClick = onRefresh,
					palette = palette,
				)
			}
			when {
				state.isLoading && state.snapshot == null -> NativeMessagePanel(
					title = "Loading timeline…",
					body = "Reading the user-facing message snapshot. No live stream is attached.",
					palette = palette,
				)
				state.snapshot == null -> NativeErrorPanel(
					code = state.errorCode ?: "internal-error",
					message = state.errorMessage ?: "Unable to load Native timeline",
					palette = palette,
					onRetry = onRefresh,
					onOpenConnectionSettings = onOpenConnectionSettings,
					title = "Native timeline unavailable",
				)
				else -> NativeTimelineList(
					state = state,
					palette = palette,
					onRetry = onRefresh,
					onOpenConnectionSettings = onOpenConnectionSettings,
					onLoadOlder = onLoadOlder,
					onLoadImage = onLoadImage,
					onSaveImage = onSaveImage,
					modifier = Modifier.weight(1f),
				)
			}
			when {
				state.pendingApproval != null -> NativeApprovalCard(
					approval = state.pendingApproval!!,
					submitting = state.isAnsweringApproval,
					notice = state.approvalNotice,
					palette = palette,
					onDecision = onApproval,
					modifier = Modifier.imePadding(),
				)
				state.pendingQuestion != null -> NativeQuestionCard(
					request = state.pendingQuestion!!,
					drafts = state.questionDrafts,
					submitting = state.isAnsweringQuestion,
					notice = state.questionNotice,
					palette = palette,
					onOption = onQuestionOption,
					onCustom = onQuestionCustom,
					onSubmit = onAnswerQuestions,
					modifier = Modifier.imePadding(),
				)
				state.controlsPanel != null -> NativeSessionControlsPanel(
					state = state,
					palette = palette,
					onModel = onModelSelect,
					onPermission = onPermission,
					onDangerChange = onDangerConfirmChange,
					onDangerConfirm = onDangerConfirm,
					onClose = { onToggleControls(state.controlsPanel!!) },
					modifier = Modifier.imePadding(),
				)
				else -> NativeComposer(
					state = state,
					palette = palette,
					onDraftChange = onDraftChange,
					onSend = onSend,
					onCancel = onCancel,
					onToggleControls = onToggleControls,
					onAddAttachments = onAddAttachments,
					onRetryAttachment = onRetryAttachment,
					onRemoveAttachment = onRemoveAttachment,
					onReconcile = onReconcile,
					onNewAttempt = onNewAttempt,
					modifier = Modifier.imePadding(),
				)
			}
			if (state.pendingApproval == null && state.approvalNotice != null) {
				BasicText(
					text = state.approvalNotice!!,
					style = TextStyle(color = palette.secondary, fontSize = 11.sp),
					modifier = Modifier.padding(bottom = 8.dp),
				)
			}
			if (state.pendingQuestion == null && state.questionNotice != null) {
				BasicText(
					text = state.questionNotice!!,
					style = TextStyle(color = palette.secondary, fontSize = 11.sp),
					modifier = Modifier.padding(bottom = 8.dp),
				)
			}
			if (state.controlsPanel == null && state.controlsNotice != null) {
				BasicText(
					text = state.controlsNotice!!,
					style = TextStyle(color = palette.secondary, fontSize = 11.sp),
					modifier = Modifier.padding(bottom = 8.dp),
				)
			}
		}
		if (state.workspaceFilesVisible) {
			NativeWorkspaceFilesOverlay(
				state = state,
				palette = palette,
				onClose = onToggleWorkspaceFiles,
				onRetry = onWorkspaceFilesRetry,
				onUp = onWorkspaceFilesUp,
				onOpenDirectory = onOpenWorkspaceDirectory,
				onSave = onSaveWorkspaceFile,
			)
		}
	}
}

@Composable
private fun NativeSessionControlsPanel(
	state: NativeTimelineUiState,
	palette: NativePalette,
	onModel: (NativeModelSelection) -> Unit,
	onPermission: (String) -> Unit,
	onDangerChange: (Boolean) -> Unit,
	onDangerConfirm: () -> Unit,
	onClose: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val controls = state.controls ?: return
	Column(
		modifier = modifier
			.fillMaxWidth()
			.heightIn(max = 540.dp)
			.padding(vertical = 10.dp)
			.clip(RoundedCornerShape(16.dp))
			.background(palette.surfaceRaised)
			.border(1.dp, palette.border, RoundedCornerShape(16.dp))
			.verticalScroll(rememberScrollState())
			.padding(16.dp),
	) {
		Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
			BasicText(
				text = if (state.controlsPanel == "model") "Select model" else "Select permission",
				style = TextStyle(color = palette.foreground, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
				modifier = Modifier.weight(1f),
			)
			NativeButton(label = "Close", enabled = true, onClick = onClose, palette = palette)
		}
		if (state.controlsPanel == "model") {
			controls.modelGroups.forEach { group ->
				Spacer(Modifier.height(12.dp))
				BasicText(text = group.name, style = TextStyle(color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold))
				group.models.forEach { model ->
					val selected = controls.effectiveModel.provider == group.id && controls.effectiveModel.model == model.id
					Spacer(Modifier.height(6.dp))
					Column(
						modifier = Modifier
							.fillMaxWidth()
							.clip(RoundedCornerShape(10.dp))
							.background(if (selected) palette.accent.copy(alpha = 0.14f) else palette.surface)
							.clickable(enabled = !state.isChangingModel) {
								onModel(NativeModelSelection(group.id, model.id, model.defaultReasoningEffort))
							}
							.padding(12.dp),
					) {
						BasicText(
							text = "${if (selected) "[x]" else "[ ]"} ${model.name}",
							style = TextStyle(color = palette.foreground, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
						)
						model.description?.let {
							Spacer(Modifier.height(3.dp))
							BasicText(text = it, style = TextStyle(color = palette.secondary, fontSize = 12.sp))
						}
						if (model.reasoningEfforts.isNotEmpty()) {
							Spacer(Modifier.height(3.dp))
							BasicText(
								text = "Reasoning: ${model.reasoningEfforts.joinToString { it.name }}",
								style = TextStyle(color = palette.secondary, fontSize = 11.sp),
							)
						}
					}
				}
			}
			if (controls.modelFailureCount > 0) {
				Spacer(Modifier.height(8.dp))
				BasicText(
					text = "${controls.modelFailureCount} provider catalogs unavailable",
					style = TextStyle(color = palette.secondary, fontSize = 11.sp),
				)
			}
		} else {
			controls.permissionOptions.forEach { option ->
				val selected = (controls.currentPermission ?: controls.defaultPermission) == option.value
				Spacer(Modifier.height(8.dp))
				Column(
					modifier = Modifier
						.fillMaxWidth()
						.clip(RoundedCornerShape(10.dp))
						.background(if (selected) palette.accent.copy(alpha = 0.14f) else palette.surface)
						.clickable(enabled = !state.isChangingPermission) { onPermission(option.value) }
						.padding(12.dp),
				) {
					BasicText(
						text = "${if (selected) "[x]" else "[ ]"} ${option.name}",
						style = TextStyle(color = palette.foreground, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
					)
					option.description?.let {
						Spacer(Modifier.height(3.dp))
						BasicText(text = it, style = TextStyle(color = palette.secondary, fontSize = 12.sp))
					}
				}
			}
			if (state.pendingDangerPermission != null) {
				Spacer(Modifier.height(12.dp))
				BasicText(
					text = "Full access can modify or delete any accessible data and run commands without normal workspace limits.",
					style = TextStyle(color = palette.error, fontSize = 13.sp, lineHeight = 19.sp),
				)
				Spacer(Modifier.height(8.dp))
				BasicText(
					text = "${if (state.dangerConfirmed) "[x]" else "[ ]"} I understand the risks",
					style = TextStyle(color = palette.foreground, fontSize = 14.sp),
					modifier = Modifier
						.fillMaxWidth()
						.clickable { onDangerChange(!state.dangerConfirmed) }
						.padding(vertical = 10.dp),
				)
				NativeButton(
					label = if (state.isChangingPermission) "Changing…" else "Confirm full access",
					enabled = state.dangerConfirmed && !state.isChangingPermission,
					onClick = onDangerConfirm,
					palette = palette,
				)
			}
		}
		state.controlsNotice?.let {
			Spacer(Modifier.height(8.dp))
			BasicText(text = it, style = TextStyle(color = palette.secondary, fontSize = 11.sp))
		}
	}
}

@Composable
private fun NativeQuestionCard(
	request: NativeQuestionRequest,
	drafts: Map<String, NativeQuestionDraft>,
	submitting: Boolean,
	notice: String?,
	palette: NativePalette,
	onOption: (String, String) -> Unit,
	onCustom: (String, String) -> Unit,
	onSubmit: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val canSubmit = request.questions.all { question ->
		val draft = drafts[question.id] ?: NativeQuestionDraft()
		draft.selected.isNotEmpty() || draft.custom.isNotBlank()
	}
	Column(
		modifier = modifier
			.fillMaxWidth()
			.heightIn(max = 540.dp)
			.padding(vertical = 10.dp)
			.clip(RoundedCornerShape(16.dp))
			.background(palette.surfaceRaised)
			.border(1.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
			.verticalScroll(rememberScrollState())
			.padding(16.dp),
	) {
		BasicText(
			text = "Harness input required",
			style = TextStyle(color = palette.foreground, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
		)
		request.questions.forEachIndexed { index, question ->
			val draft = drafts[question.id] ?: NativeQuestionDraft()
			if (index > 0) Spacer(Modifier.height(16.dp))
			Spacer(Modifier.height(8.dp))
			BasicText(
				text = question.header ?: if (question.planReviewApprove != null) "Plan review" else "Question ${index + 1}",
				style = TextStyle(color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
			)
			Spacer(Modifier.height(4.dp))
			BasicText(
				text = question.question,
				style = TextStyle(color = palette.foreground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp),
			)
			question.detail?.let {
				Spacer(Modifier.height(8.dp))
				SelectionContainer {
					BasicText(
						text = it,
						style = TextStyle(color = palette.secondary, fontSize = 13.sp, lineHeight = 19.sp),
					)
				}
			}
			question.options.forEach { option ->
				val selected = option.label in draft.selected
				Spacer(Modifier.height(6.dp))
				Column(
					modifier = Modifier
						.fillMaxWidth()
						.clip(RoundedCornerShape(10.dp))
						.background(if (selected) palette.accent.copy(alpha = 0.14f) else palette.surface)
						.clickable(enabled = !submitting) { onOption(question.id, option.label) }
						.padding(horizontal = 12.dp, vertical = 9.dp)
						.semantics { this.role = Role.Button },
				) {
					BasicText(
						text = "${if (selected) "[x]" else "[ ]"} ${option.label}",
						style = TextStyle(color = palette.foreground, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
					)
					option.description?.let {
						Spacer(Modifier.height(3.dp))
						BasicText(text = it, style = TextStyle(color = palette.secondary, fontSize = 12.sp))
					}
				}
			}
			Spacer(Modifier.height(8.dp))
			BasicTextField(
				value = draft.custom,
				onValueChange = { onCustom(question.id, it) },
				enabled = !submitting,
				maxLines = 3,
				textStyle = TextStyle(color = palette.foreground, fontSize = 13.sp),
				cursorBrush = SolidColor(palette.accent),
				modifier = Modifier
					.fillMaxWidth()
					.heightIn(min = 42.dp, max = 84.dp)
					.clip(RoundedCornerShape(10.dp))
					.background(palette.surface)
					.padding(horizontal = 12.dp, vertical = 10.dp),
				decorationBox = { innerTextField ->
					Box {
						if (draft.custom.isEmpty()) {
							BasicText(
								text = if (question.options.isEmpty()) "Custom answer" else "Other / custom answer (optional)",
								style = TextStyle(color = palette.secondary, fontSize = 12.sp),
							)
						}
						innerTextField()
					}
				},
			)
		}
		notice?.let {
			Spacer(Modifier.height(8.dp))
			BasicText(text = it, style = TextStyle(color = palette.secondary, fontSize = 11.sp))
		}
		Spacer(Modifier.height(12.dp))
		Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
			NativeButton(
				label = if (submitting) "Submitting…" else "Submit answers",
				enabled = canSubmit && !submitting,
				onClick = onSubmit,
				palette = palette,
			)
		}
	}
}

@Composable
private fun NativeApprovalCard(
	approval: NativeApprovalRequest,
	submitting: Boolean,
	notice: String?,
	palette: NativePalette,
	onDecision: (String) -> Unit,
	modifier: Modifier = Modifier,
) {
	Column(
		modifier = modifier
			.fillMaxWidth()
			.padding(vertical = 10.dp)
			.clip(RoundedCornerShape(16.dp))
			.background(palette.errorSurface)
			.border(1.dp, palette.error.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
			.padding(16.dp),
	) {
		BasicText(
			text = "Approval required · ${approval.toolName}",
			style = TextStyle(color = palette.foreground, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
		)
		Spacer(Modifier.height(8.dp))
		BasicText(
			text = approval.reason ?: "The Harness requests permission for this operation.",
			style = TextStyle(color = palette.foreground, fontSize = 14.sp, lineHeight = 20.sp),
		)
		approval.callId?.let {
			Spacer(Modifier.height(6.dp))
			BasicText(text = "Call $it", style = TextStyle(color = palette.secondary, fontSize = 11.sp))
		}
		notice?.let {
			Spacer(Modifier.height(6.dp))
			BasicText(text = it, style = TextStyle(color = palette.secondary, fontSize = 11.sp))
		}
		Spacer(Modifier.height(12.dp))
		Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
			NativeButton(
				label = "Reject",
				enabled = !submitting,
				onClick = { onDecision("rejected") },
				palette = palette,
			)
			Spacer(Modifier.width(8.dp))
			NativeButton(
				label = if (submitting) "Submitting…" else "Allow once",
				enabled = !submitting,
				onClick = { onDecision("allowed-once") },
				palette = palette,
			)
		}
	}
}

@Composable
private fun NativeComposer(
	state: NativeTimelineUiState,
	palette: NativePalette,
	onDraftChange: (String) -> Unit,
	onSend: () -> Unit,
	onCancel: () -> Unit,
	onToggleControls: (String) -> Unit,
	onAddAttachments: () -> Unit,
	onRetryAttachment: (String) -> Unit,
	onRemoveAttachment: (String) -> Unit,
	onReconcile: () -> Unit,
	onNewAttempt: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val writesEnabled = state.capabilities?.sessionPrompt == true
	val canEdit = writesEnabled && !state.isSending && state.pendingPrompt == null &&
		!state.isRestoringComposer && !state.persistenceBlocked
	Column(
		modifier = modifier
			.fillMaxWidth()
			.padding(vertical = 10.dp)
			.clip(RoundedCornerShape(16.dp))
			.background(palette.surface)
			.border(1.dp, palette.border, RoundedCornerShape(16.dp))
			.padding(10.dp),
	) {
		state.controls?.let { controls ->
			val selectedModel = controls.effectiveModel
			val modelName = controls.modelGroups.firstOrNull { it.id == selectedModel.provider }
				?.models?.firstOrNull { it.id == selectedModel.model }?.name ?: selectedModel.model
			val permissionValue = controls.currentPermission ?: controls.defaultPermission
			val permissionName = controls.permissionOptions.firstOrNull { it.value == permissionValue }?.name ?: permissionValue
			Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
				NativeButton(
					label = "Model: $modelName",
					enabled = state.liveConnected && state.capabilities?.modelSelection == true,
					onClick = { onToggleControls("model") },
					palette = palette,
				)
				Spacer(Modifier.width(8.dp))
				NativeButton(
					label = "Access: $permissionName",
					enabled = state.liveConnected && state.capabilities?.permissionSelection == true,
					onClick = { onToggleControls("permission") },
					palette = palette,
				)
			}
			if (state.controlsStale || state.controlsError != null) {
				Spacer(Modifier.height(4.dp))
				BasicText(
					text = state.controlsError ?: "Resyncing controls…",
					style = TextStyle(color = palette.secondary, fontSize = 11.sp),
				)
			}
			Spacer(Modifier.height(8.dp))
		}
		state.pendingPrompt?.let { pending ->
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.clip(RoundedCornerShape(10.dp))
					.background(palette.errorSurface)
					.padding(10.dp),
			) {
				BasicText(
					text = "UNKNOWN prompt outcome · ${pending.requestId}",
					style = TextStyle(color = palette.error, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
				)
				Spacer(Modifier.height(4.dp))
				BasicText(
					text = "No automatic resend. Reconcile the exact request ID with Host history, or explicitly start a new attempt.",
					style = TextStyle(color = palette.foreground, fontSize = 12.sp, lineHeight = 18.sp),
				)
				Spacer(Modifier.height(8.dp))
				Row {
					NativeButton(
						label = if (state.isReconciling) "Checking…" else "Reconcile",
						enabled = !state.isReconciling,
						onClick = onReconcile,
						palette = palette,
					)
					Spacer(Modifier.width(8.dp))
					NativeButton(label = "New attempt", enabled = !state.isReconciling, onClick = onNewAttempt, palette = palette)
				}
			}
			Spacer(Modifier.height(8.dp))
		}
		if (state.attachments.isNotEmpty()) {
			Column(modifier = Modifier.fillMaxWidth().heightIn(max = 190.dp).verticalScroll(rememberScrollState())) {
				state.attachments.forEach { attachment ->
					Row(
						modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
						verticalAlignment = Alignment.CenterVertically,
					) {
						Column(modifier = Modifier.weight(1f)) {
							BasicText(
								text = attachment.name,
								style = TextStyle(color = palette.foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
								maxLines = 1,
								overflow = TextOverflow.Ellipsis,
							)
							BasicText(
								text = "${attachment.status} · ${attachment.bytes} B${attachment.errorCode?.let { " · $it" } ?: ""}",
								style = TextStyle(color = if (attachment.status == "ready") palette.running else palette.secondary, fontSize = 11.sp),
							)
						}
						if (attachment.status == "unknown" || attachment.status == "error") {
							NativeButton(label = "Retry upload", enabled = canEdit, onClick = { onRetryAttachment(attachment.id) }, palette = palette)
							Spacer(Modifier.width(6.dp))
						}
						NativeButton(
							label = "Remove",
							enabled = canEdit && attachment.status != "uploading",
							onClick = { onRemoveAttachment(attachment.id) },
							palette = palette,
						)
					}
				}
			}
			Spacer(Modifier.height(6.dp))
		}
		if (state.isImportingAttachments) {
			BasicText(text = "Copying and uploading attachment…", style = TextStyle(color = palette.secondary, fontSize = 11.sp))
			Spacer(Modifier.height(4.dp))
		}
		state.persistenceError?.let {
			BasicText(text = it, style = TextStyle(color = palette.error, fontSize = 11.sp))
			Spacer(Modifier.height(4.dp))
		}
		BasicTextField(
			value = state.draft,
			onValueChange = onDraftChange,
			enabled = canEdit,
			minLines = 2,
			maxLines = 6,
			textStyle = TextStyle(color = palette.foreground, fontSize = 15.sp, lineHeight = 21.sp),
			cursorBrush = SolidColor(palette.accent),
			modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp, max = 140.dp),
			decorationBox = { innerTextField ->
				Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
					if (state.draft.isEmpty()) {
						BasicText(
							text = when {
								state.showingCachedReadModel -> "Refresh Host before writing"
								writesEnabled -> "Message DeepSeek Harness"
								else -> "Native writes are disabled on this gateway"
							},
							style = TextStyle(color = palette.secondary, fontSize = 14.sp),
						)
					}
					innerTextField()
				}
			},
		)
		if (state.mutationNotice != null) {
			BasicText(
				text = state.mutationNotice,
				style = TextStyle(color = palette.running, fontSize = 11.sp),
				modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
			)
		}
		Row(
			modifier = Modifier.fillMaxWidth(),
			horizontalArrangement = Arrangement.End,
			verticalAlignment = Alignment.CenterVertically,
		) {
			if (state.capabilities?.attachmentUpload == true) {
				NativeButton(
					label = if (state.isImportingAttachments) "Adding…" else "Attach",
					enabled = canEdit && !state.isImportingAttachments && state.attachments.size < 16,
					onClick = onAddAttachments,
					palette = palette,
				)
			}
			Spacer(Modifier.weight(1f))
			if (state.capabilities?.sessionCancel == true) {
				NativeButton(
					label = if (state.isCancelling) "Stopping…" else "Stop",
					enabled = !state.isCancelling,
					onClick = onCancel,
					palette = palette,
				)
				Spacer(Modifier.width(8.dp))
			}
			NativeButton(
				label = if (state.isSending) "Sending…" else "Send",
				enabled = canEdit && !state.isImportingAttachments &&
					(state.draft.isNotBlank() || state.attachments.isNotEmpty()) && state.attachments.all { it.status == "ready" },
				onClick = onSend,
				palette = palette,
			)
		}
	}
}

@Composable
private fun NativeTimelineList(
	state: NativeTimelineUiState,
	palette: NativePalette,
	onRetry: () -> Unit,
	onOpenConnectionSettings: () -> Unit,
	onLoadOlder: () -> Unit,
	onLoadImage: suspend (NativeTimelineAttachment) -> ByteArray,
	onSaveImage: (NativeTimelineAttachment, ByteArray) -> Unit,
	modifier: Modifier = Modifier,
) {
	val snapshot = state.snapshot ?: return
	LazyColumn(
		modifier = modifier.fillMaxWidth(),
		verticalArrangement = Arrangement.spacedBy(10.dp),
	) {
		if (state.showingCachedReadModel) {
			item(key = "timeline-cached-read-model") {
				NativeCachedReadModelNotice(state.readModelCachedAt, palette)
			}
		}
		if (snapshot.hasMore || state.isLoadingHistory || state.historyError != null) {
			item(key = "timeline-history") {
				Row(
					modifier = Modifier.fillMaxWidth(),
					verticalAlignment = Alignment.CenterVertically,
				) {
					NativeButton(
						label = if (state.isLoadingHistory) "Loading older…" else "Load older messages",
						enabled = snapshot.hasMore && !state.isLoadingHistory && state.capabilities?.sessionHistory == true,
						onClick = onLoadOlder,
						palette = palette,
					)
					state.historyError?.let { error ->
						Spacer(Modifier.width(10.dp))
						BasicText(
							text = error,
							style = TextStyle(color = palette.error, fontSize = 11.sp),
							maxLines = 2,
						)
					}
				}
			}
		}
		if (state.errorMessage != null) {
			item(key = "timeline-refresh-error") {
				NativeErrorPanel(
					code = state.errorCode ?: "refresh-failed",
					message = state.errorMessage,
					palette = palette,
					onRetry = onRetry,
					onOpenConnectionSettings = onOpenConnectionSettings,
					title = "Native timeline refresh failed",
				)
			}
		}
		if (snapshot.messages.isEmpty()) {
			item(key = "timeline-empty") {
				NativeMessagePanel(
					title = "No user-facing messages",
					body = "The snapshot contains no displayable user, assistant or system text. Internal records are not rendered.",
					palette = palette,
				)
			}
		} else {
			items(items = snapshot.messages, key = { it.id }) { message ->
				NativeTimelineMessageCard(
					message = message,
					palette = palette,
					imageDownload = state.capabilities?.imageDownload == true,
					onLoadImage = onLoadImage,
					onSaveImage = onSaveImage,
				)
			}
		}
		item(key = "timeline-footer") {
			val hasMore = if (snapshot.hasMore) " · older Host history available" else ""
			val ignored = if (snapshot.ignoredRecords > 0) " · ${snapshot.ignoredRecords} internal/unknown records omitted" else ""
			val omitted = if (snapshot.omittedEntries > 0) " · ${snapshot.omittedEntries} entries omitted" else ""
			val truncated = if (snapshot.truncatedTextEntries > 0) " · ${snapshot.truncatedTextEntries} texts truncated" else ""
			BasicText(
				text = "Host opening snapshot · cursor ${snapshot.cursor}$hasMore$ignored$omitted$truncated",
				style = TextStyle(color = palette.secondary, fontSize = 11.sp),
				modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
			)
		}
	}
}

@Composable
private fun NativeTimelineMessageCard(
	message: NativeTimelineMessage,
	palette: NativePalette,
	imageDownload: Boolean,
	onLoadImage: suspend (NativeTimelineAttachment) -> ByteArray,
	onSaveImage: (NativeTimelineAttachment, ByteArray) -> Unit,
) {
	val role = message.role.lowercase()
	val roleLabel = when (role) {
		"user" -> "You"
		"assistant" -> "Assistant"
		"system" -> "System"
		"tool" -> message.toolName?.let { "Tool · $it" } ?: "Tool result"
		else -> role.replaceFirstChar { it.uppercase() }
	}
	val background = when {
		role == "user" -> palette.accent.copy(alpha = 0.12f)
		message.resultIsError == true -> palette.errorSurface
		role == "tool" -> palette.surfaceRaised
		else -> palette.surface
	}
	val anyTruncated = message.textTruncated || message.reasoningTruncated || message.argumentsTruncated
	val statusText = when {
		message.status == "interrupted" && anyTruncated -> "interrupted · truncated"
		message.status == "interrupted" -> "interrupted"
		message.status == "running" -> "running"
		message.status == "error" -> "error"
		anyTruncated -> "truncated"
		else -> null
	}
	var showReasoning by remember(message.id) { mutableStateOf(false) }
	val timestampText = remember(message.timestamp) {
		DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(message.timestamp))
	}
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clip(RoundedCornerShape(14.dp))
			.background(background)
			.border(1.dp, if (role == "user") palette.accent.copy(alpha = 0.35f) else palette.border, RoundedCornerShape(14.dp))
			.padding(horizontal = 16.dp, vertical = 14.dp),
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			BasicText(
				text = roleLabel,
				style = TextStyle(
					color = if (role == "user") palette.accent else palette.foreground,
					fontSize = 13.sp,
					fontWeight = FontWeight.SemiBold,
				),
				modifier = Modifier.weight(1f),
			)
			if (statusText != null) {
				BasicText(
					text = statusText,
					style = TextStyle(color = if (message.resultIsError == true) palette.error else palette.secondary, fontSize = 11.sp),
					maxLines = 1,
				)
			}
		}
		message.reasoning?.let { reasoning ->
			Spacer(Modifier.height(8.dp))
			BasicText(
				text = if (showReasoning) "Hide thinking" else "Show thinking",
				style = TextStyle(color = palette.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
				modifier = Modifier
					.clip(RoundedCornerShape(8.dp))
					.clickable { showReasoning = !showReasoning }
					.padding(vertical = 4.dp)
					.semantics { this.role = Role.Button },
			)
			if (showReasoning) {
				Spacer(Modifier.height(4.dp))
				SelectionContainer {
					BasicText(
						text = reasoning,
						style = TextStyle(color = palette.secondary, fontSize = 13.sp, lineHeight = 19.sp),
					)
				}
			}
		}
		if (message.text.isNotEmpty()) {
			Spacer(Modifier.height(8.dp))
			SelectionContainer {
				NativeMarkdownView(markdown = message.text, palette = palette)
			}
		}
		if (message.attachments.isNotEmpty()) {
			Spacer(Modifier.height(8.dp))
			message.attachments.forEach { attachment ->
				BasicText(
					text = "${if (attachment.kind == "image") "[image]" else "[file]"} ${attachment.name ?: attachment.attachmentId} · ${attachment.bytes} B" +
						(attachment.width?.let { width -> attachment.height?.let { height -> " · ${width}x$height" } } ?: ""),
					style = TextStyle(color = palette.secondary, fontSize = 12.sp),
					modifier = Modifier.padding(vertical = 2.dp),
				)
				if (attachment.kind == "image") {
					NativeImageAttachmentView(
						attachment = attachment,
						palette = palette,
						enabled = imageDownload,
						loadImage = onLoadImage,
						onSave = onSaveImage,
					)
				}
			}
		}
		message.arguments?.let { arguments ->
			Spacer(Modifier.height(8.dp))
			BasicText(text = "Arguments", style = TextStyle(color = palette.secondary, fontSize = 11.sp))
			Spacer(Modifier.height(4.dp))
			SelectionContainer {
				BasicText(
					text = arguments,
					style = TextStyle(color = palette.foreground, fontSize = 12.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace),
				)
			}
		}
		Spacer(Modifier.height(7.dp))
		BasicText(
			text = listOfNotNull(message.callId, timestampText).joinToString(" · "),
			style = TextStyle(color = palette.secondary, fontSize = 11.sp),
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
	}
}
