package top.d1studio.dshremote.nativeui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private sealed interface NativeImageUiState
private data object NativeImageLoading : NativeImageUiState
private data class NativeImageError(val code: String) : NativeImageUiState
private data class NativeImageLoaded(val bytes: ByteArray, val bitmap: ImageBitmap) : NativeImageUiState

@Composable
internal fun NativeImageAttachmentView(
	attachment: NativeTimelineAttachment,
	palette: NativePalette,
	enabled: Boolean,
	loadImage: suspend (NativeTimelineAttachment) -> ByteArray,
	onSave: (NativeTimelineAttachment, ByteArray) -> Unit,
) {
	var attempt by remember(attachment.attachmentId) { mutableIntStateOf(0) }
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
	Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
		when (val current = state) {
			is NativeImageLoading -> BasicText(
				text = "Loading image…",
				style = TextStyle(color = palette.secondary, fontSize = 12.sp),
			)
			is NativeImageError -> Row {
				BasicText(
					text = "Image unavailable · ${current.code}",
					style = TextStyle(color = palette.error, fontSize = 12.sp),
					modifier = Modifier.weight(1f),
				)
				if (enabled) {
					BasicText(
						text = "Retry image",
						style = TextStyle(color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
						modifier = Modifier.clickable { attempt += 1 }.padding(4.dp),
					)
				}
			}
			is NativeImageLoaded -> {
				val ratio = ((attachment.width ?: 1L).toFloat() / (attachment.height ?: 1L).toFloat()).coerceIn(0.1f, 10f)
				Image(
					bitmap = current.bitmap,
					contentDescription = attachment.name ?: "Harness image attachment",
					contentScale = ContentScale.Fit,
					modifier = Modifier
						.fillMaxWidth()
						.aspectRatio(ratio)
						.heightIn(max = 360.dp)
						.clip(RoundedCornerShape(10.dp))
						.background(palette.surfaceRaised),
				)
				BasicText(
					text = "Save image",
					style = TextStyle(color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
					modifier = Modifier.clickable { onSave(attachment, current.bytes) }.padding(vertical = 8.dp),
				)
			}
		}
	}
}
