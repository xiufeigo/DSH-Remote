package top.d1studio.dshremote.nativeui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import top.d1studio.dshremote.designsystem.DshButton
import top.d1studio.dshremote.designsystem.DshButtonSize
import top.d1studio.dshremote.designsystem.DshButtonVariant
import top.d1studio.dshremote.designsystem.DshCloseIcon
import top.d1studio.dshremote.designsystem.DshDownloadIcon
import top.d1studio.dshremote.designsystem.DshFileTypeIcon
import top.d1studio.dshremote.designsystem.DshIconButton
import top.d1studio.dshremote.designsystem.DshModalDialog
import top.d1studio.dshremote.designsystem.DshSpinningArc
import top.d1studio.dshremote.designsystem.DshTheme
import top.d1studio.dshremote.designsystem.dshHairlineWidth
import java.util.Locale

private sealed interface NativeImageUiState
private data object NativeImageLoading : NativeImageUiState
private data class NativeImageError(val code: String) : NativeImageUiState
private data class NativeImageLoaded(val bytes: ByteArray, val bitmap: ImageBitmap) : NativeImageUiState

internal fun formatCompactFileSize(bytes: Long): String = when {
	bytes < 1024L -> "${bytes.coerceAtLeast(0L)} B"
	bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
	else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

@Composable
internal fun NativeImageAttachmentView(
	attachment: NativeTimelineAttachment,
	enabled: Boolean,
	compactThumb: Boolean = false,
	loadImage: suspend (NativeTimelineAttachment) -> ByteArray,
	onSave: (NativeTimelineAttachment, ByteArray) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	var attempt by remember(attachment.attachmentId) { mutableIntStateOf(0) }
	var lightboxOpen by remember(attachment.attachmentId) { mutableStateOf(false) }
	val state by produceState<NativeImageUiState>(NativeImageLoading, attachment.attachmentId, attempt, enabled) {
		if (!enabled) {
			value = NativeImageError("capability-unavailable")
			return@produceState
		}
		value = try {
			val bytes = loadImage(attachment)
			val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
			if (bitmap == null) NativeImageError("invalid-image") else NativeImageLoaded(bytes, bitmap)
		} catch (error: Exception) {
			NativeImageError((error as? NativeApiException)?.code ?: "image-load-failed")
		}
	}

	when (val current = state) {
		is NativeImageLoading -> {
			Box(
				modifier = Modifier
					.then(
						if (compactThumb) Modifier.size(dims.attachmentThumbSize)
						else Modifier.widthIn(max = dims.attachmentSingleImageMax).fillMaxWidth().height(dims.attachmentThumbSize),
					)
					.clip(shapes.md)
					.background(colors.selectorBg),
				contentAlignment = Alignment.Center,
			) {
				Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
					DshSpinningArc(size = dims.iconSm, color = colors.labelTertiary)
					if (!compactThumb) {
						BasicText("正在加载图片…", style = typography.caption12(colors.labelSecondary))
					}
				}
			}
		}
		is NativeImageError -> Row(
			modifier = Modifier
				.clip(shapes.md)
				.background(colors.stateErrorSurface)
				.padding(horizontal = spacing.md, vertical = spacing.sm),
			verticalAlignment = Alignment.CenterVertically,
		) {
			BasicText(
				text = "图片暂不可用",
				style = typography.caption12(colors.stateErrorPrimary),
				modifier = Modifier.weight(1f, fill = false),
			)
			if (enabled) {
				Spacer(Modifier.width(spacing.sm))
				DshButton(
					label = "重试",
					onClick = { attempt += 1 },
					variant = DshButtonVariant.Outline,
					size = DshButtonSize.Sm,
				)
			}
		}
		is NativeImageLoaded -> {
			val ratio = ((attachment.width ?: 1L).toFloat() / (attachment.height ?: 1L).toFloat()).coerceIn(0.35f, 3f)
			val thumbModifier = if (compactThumb) {
				Modifier.size(dims.attachmentThumbSize)
			} else {
				Modifier
					.widthIn(max = dims.attachmentSingleImageMax)
					.aspectRatio(ratio)
					.heightIn(max = dims.attachmentSingleImageMax)
			}
			Image(
				bitmap = current.bitmap,
				contentDescription = attachment.name ?: "图片附件",
				contentScale = ContentScale.Crop,
				modifier = thumbModifier
					.clip(shapes.md)
					.background(if (colors.isDark) colors.bgLayer2 else colors.cardFill)
					.border(dshHairlineWidth(), colors.borderL2, shapes.md)
					.clickable { lightboxOpen = true },
			)
			if (lightboxOpen) {
				DshModalDialog(
					onDismissRequest = { lightboxOpen = false },
					maxWidth = dims.modalWideWidth,
				) {
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.sm),
					) {
						BasicText(
							text = attachment.name ?: "图片预览",
							style = typography.bodyStrong14(colors.labelPrimary),
							maxLines = 1,
							overflow = TextOverflow.Ellipsis,
							modifier = Modifier.weight(1f),
						)
						DshButton(
							label = "保存图片",
							variant = DshButtonVariant.Outline,
							size = DshButtonSize.Sm,
							leadingIcon = { DshDownloadIcon(it, dims.iconSm) },
							onClick = { onSave(attachment, current.bytes) },
						)
						DshIconButton(
							contentDesc = NativeStrings.close,
							onClick = { lightboxOpen = false },
							tint = colors.labelTertiary,
							containerSize = dims.sidebarActionButtonSize,
						) { tint, size -> DshCloseIcon(tint, size) }
					}
					Spacer(Modifier.height(spacing.md))
					Image(
						bitmap = current.bitmap,
						contentDescription = attachment.name ?: "图片预览",
						contentScale = ContentScale.Fit,
						modifier = Modifier
							.fillMaxWidth()
							.heightIn(max = dims.modalTallMaxHeight)
							.clip(shapes.md)
							.background(colors.bgBase),
					)
				}
			}
		}
	}
}

@Composable
internal fun NativeFileAttachmentCard(
	attachment: NativeTimelineAttachment,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val name = attachment.name ?: "附件"
	Row(
		modifier = modifier
			.widthIn(max = dims.fileCardWidth)
			.heightIn(min = dims.fileCardHeight)
			.clip(shapes.md)
			.background(colors.bgBase)
			.border(dshHairlineWidth(), colors.borderL2, shapes.md)
			.padding(horizontal = spacing.md, vertical = spacing.sm),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(spacing.md),
	) {
		DshFileTypeIcon(fileName = name, size = dims.fileTypeIconSize)
		Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
			BasicText(
				text = name,
				style = typography.secondaryStrong13(colors.labelPrimary),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
			BasicText(
				text = formatCompactFileSize(attachment.bytes),
				style = typography.micro11(colors.labelTertiary),
				maxLines = 1,
			)
		}
	}
}
