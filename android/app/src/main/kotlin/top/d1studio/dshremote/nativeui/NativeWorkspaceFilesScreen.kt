package top.d1studio.dshremote.nativeui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

@Composable
internal fun NativeWorkspaceFilesOverlay(
	state: NativeTimelineUiState,
	palette: NativePalette,
	onClose: () -> Unit,
	onRetry: () -> Unit,
	onUp: () -> Unit,
	onOpenDirectory: (NativeWorkspaceFileEntry) -> Unit,
	onSave: (NativeWorkspaceFileEntry) -> Unit,
	modifier: Modifier = Modifier,
) {
	Box(modifier = modifier.fillMaxSize().background(palette.canvas), contentAlignment = Alignment.TopCenter) {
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
				NativeButton(label = "Close", enabled = true, onClick = onClose, palette = palette)
				Spacer(Modifier.width(12.dp))
				Column(modifier = Modifier.weight(1f)) {
					BasicText(
						text = "Workspace files",
						style = TextStyle(color = palette.foreground, fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
					)
					BasicText(
						text = "HOST-AUTHORIZED · READ ONLY · SAF SAVE",
						style = TextStyle(color = palette.secondary, fontSize = 11.sp),
					)
				}
				NativeButton(label = "Up", enabled = state.workspaceFilesCanGoUp && !state.isLoadingWorkspaceFiles, onClick = onUp, palette = palette)
				Spacer(Modifier.width(8.dp))
				NativeButton(
					label = if (state.isLoadingWorkspaceFiles) "Loading…" else "Refresh",
					enabled = !state.isLoadingWorkspaceFiles,
					onClick = onRetry,
					palette = palette,
				)
			}
			BasicText(
				text = state.workspaceFileListing?.path ?: "Session workspace",
				style = TextStyle(color = palette.secondary, fontSize = 12.sp),
				maxLines = 2,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.padding(bottom = 8.dp),
			)
			state.workspaceFileNotice?.let { notice ->
				BasicText(
					text = notice,
					style = TextStyle(color = if (notice.startsWith("File saved")) palette.running else palette.error, fontSize = 12.sp),
					modifier = Modifier.padding(bottom = 8.dp),
				)
			}
			when {
				state.isLoadingWorkspaceFiles && state.workspaceFileListing == null -> NativeMessagePanel(
					title = "Loading workspace…",
					body = "Reading direct children through the session's Host-authorized file scope.",
					palette = palette,
				)
				state.workspaceFilesError != null && state.workspaceFileListing == null -> {
					Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(palette.errorSurface).padding(16.dp)) {
						BasicText(
							text = "Workspace files unavailable (${state.workspaceFilesError})",
							style = TextStyle(color = palette.error, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
						)
						Spacer(Modifier.height(12.dp))
						NativeButton(label = "Retry", enabled = true, onClick = onRetry, palette = palette)
					}
				}
				else -> {
					val listing = state.workspaceFileListing
					if (listing == null || listing.entries.isEmpty()) {
						NativeMessagePanel(title = "No files", body = "This authorized workspace directory is empty.", palette = palette)
					} else {
						if (listing.truncated) {
							BasicText(
								text = "Host or Native entry limit reached; some children are not shown.",
								style = TextStyle(color = palette.secondary, fontSize = 11.sp),
								modifier = Modifier.padding(bottom = 8.dp),
							)
						}
						LazyColumn(
							modifier = Modifier.weight(1f).fillMaxWidth(),
							verticalArrangement = Arrangement.spacedBy(8.dp),
						) {
							items(listing.entries, key = { it.path }) { entry ->
								NativeWorkspaceFileRow(
									entry = entry,
									savingPath = state.savingWorkspaceFilePath,
									palette = palette,
									onOpenDirectory = onOpenDirectory,
									onSave = onSave,
								)
							}
						}
					}
				}
			}
			Spacer(Modifier.height(12.dp))
		}
	}
}

@Composable
private fun NativeWorkspaceFileRow(
	entry: NativeWorkspaceFileEntry,
	savingPath: String?,
	palette: NativePalette,
	onOpenDirectory: (NativeWorkspaceFileEntry) -> Unit,
	onSave: (NativeWorkspaceFileEntry) -> Unit,
) {
	Row(
		modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.surfaceRaised).padding(12.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Column(modifier = Modifier.weight(1f)) {
			BasicText(
				text = if (entry.type == "directory") "▸ ${entry.name}" else entry.name,
				style = TextStyle(color = palette.foreground, fontSize = 14.sp, fontWeight = FontWeight.Medium),
				maxLines = 2,
				overflow = TextOverflow.Ellipsis,
			)
			BasicText(
				text = when {
					entry.type == "directory" -> "Directory"
					entry.size != null -> formatNativeWorkspaceFileSize(entry.size)
					else -> entry.type.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
				},
				style = TextStyle(color = palette.secondary, fontSize = 11.sp),
			)
		}
		Spacer(Modifier.width(8.dp))
		when (entry.type) {
			"directory" -> NativeButton(label = "Open", enabled = savingPath == null, onClick = { onOpenDirectory(entry) }, palette = palette)
			"file" -> {
				val supported = entry.size != null && entry.size in 0..NATIVE_WORKSPACE_FILE_MAX_BYTES
				NativeButton(
					label = when {
						savingPath == entry.path -> "Saving…"
						entry.size == null -> "No size"
						!supported -> "Too large"
						else -> "Save"
					},
					enabled = supported && savingPath == null,
					onClick = { onSave(entry) },
					palette = palette,
				)
			}
			else -> BasicText(text = "Unsupported", style = TextStyle(color = palette.secondary, fontSize = 12.sp))
		}
	}
}

private fun formatNativeWorkspaceFileSize(bytes: Long): String = when {
	bytes < 1024L -> "$bytes B"
	bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KiB", bytes / 1024.0)
	else -> String.format(Locale.US, "%.1f MiB", bytes / (1024.0 * 1024.0))
}
