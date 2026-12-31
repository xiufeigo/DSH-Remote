package com.xiufeigo.dshremote.nativeui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.xiufeigo.dshremote.designsystem.*

/** Resolve only workspace paths. The Host still enforces the session's workspace file scope. */
internal fun deliveryPath(root: String?, declared: String): String? {
	if (root.isNullOrBlank() || declared.isBlank() || declared.any { it.code < 32 }) return null
	val base = root.replace('\\', '/').trimEnd('/')
	val path = declared.replace('\\', '/')
	if (path.startsWith("//") || path.endsWith('/')) return null
	val windows = base.getOrNull(1) == ':'
	val absolute = path.startsWith('/') || path.getOrNull(1) == ':'
	val relative = when {
		!absolute -> path.removePrefix("./")
		path.startsWith("$base/", ignoreCase = windows) -> path.drop(base.length + 1)
		else -> return null
	}
	if (relative.contains(':') || relative.split('/').any { it.isBlank() || it.trim() in setOf(".", "..") }) return null
	val resolved = "$base/$relative"
	return if (root.contains('\\')) resolved.replace('/', '\\') else resolved
}

@Composable
internal fun NativeDeliveryCard(
	file: NativeDelivery,
	state: NativeTimelineUiState,
	open: (String) -> Unit,
	save: (NativeWorkspaceFileEntry) -> Unit,
) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	val name = file.path.substringAfterLast('/').substringAfterLast('\\')
	val path = deliveryPath(state.workspaceRootPath ?: state.projections.workingDirectory, file.path)
	val available = state.capabilities?.workspaceFiles == true && path != null
	val archive = name.substringAfterLast('.').lowercase() in setOf("zip", "rar", "7z", "tar", "gz")
	val entry = path?.let { NativeWorkspaceFileEntry(name, it, "file") }
	val canSave = available && state.savingWorkspaceFilePath == null
	DshSurfaceCard(variant = DshSurfaceCardVariant.Standard, contentPadding = spacing.md) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.md),
		) {
			DshFileTypeIcon(name, dims.iconLg)
			Column(
				Modifier.weight(1f).clickable(enabled = if (archive) canSave else available) {
					if (archive) entry?.let(save) else path?.let(open)
				},
			) {
				BasicText(name, style = typography.secondaryStrong13(colors.labelPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
				val subtitle = when {
					!available -> "当前工作区无法访问此文件"
					path == state.savingWorkspaceFilePath -> "正在保存…"
					else -> file.description?.takeIf { it.isNotBlank() } ?: if (archive) "保存到设备" else "打开预览"
				}
				BasicText(subtitle, style = typography.caption12(colors.labelSecondary), maxLines = 2, overflow = TextOverflow.Ellipsis)
			}
			DshIconButton("保存 $name", enabled = canSave, onClick = { entry?.let(save) }) { tint, size ->
				DshDownloadIcon(tint, size)
			}
		}
	}
}
