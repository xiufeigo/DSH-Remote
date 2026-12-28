package top.d1studio.dshremote.nativeui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun NativeMarkdownView(
	markdown: String,
	palette: NativePalette,
	modifier: Modifier = Modifier,
) {
	val blocks = remember(markdown) { parseNativeMarkdownWithTex(markdown) }
	Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
		blocks.forEach { block ->
			when (block) {
				is NativeMarkdownParagraph -> NativeMarkdownInlineText(block.content, palette)
				is NativeMarkdownHeading -> NativeMarkdownInlineText(
					block.content,
					palette,
					baseStyle = TextStyle(
						fontSize = when (block.level) { 1 -> 23.sp; 2 -> 20.sp; 3 -> 18.sp; else -> 16.sp },
						fontWeight = FontWeight.SemiBold,
						lineHeight = when (block.level) { 1 -> 30.sp; 2 -> 27.sp; else -> 24.sp },
					),
				)
				is NativeMarkdownCode -> NativeMarkdownCodeView(block, palette)
				is NativeMarkdownMath -> NativeMarkdownMathView(block, palette)
				is NativeMarkdownList -> NativeMarkdownListView(block, palette)
				is NativeMarkdownQuote -> NativeMarkdownInlineText(
					block.content,
					palette,
					modifier = Modifier
						.fillMaxWidth()
						.clip(RoundedCornerShape(8.dp))
						.background(palette.accent.copy(alpha = 0.07f))
						.border(1.dp, palette.accent.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
						.padding(10.dp),
					baseStyle = TextStyle(color = palette.secondary, fontSize = 14.sp, lineHeight = 20.sp),
				)
				is NativeMarkdownTable -> NativeMarkdownTableView(block, palette)
			}
		}
	}
}

@Composable
private fun NativeMarkdownInlineText(
	content: List<NativeMarkdownInline>,
	palette: NativePalette,
	modifier: Modifier = Modifier,
	baseStyle: TextStyle = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
) {
	val texSegments = remember(content) { splitNativeTexInline(content) }
	if (texSegments.any { it is NativeTexInlineSegment.Math }) {
		NativeTexInlineMarkdownView(texSegments, palette, modifier, baseStyle)
		return
	}
	val text = remember(content, palette) {
		buildAnnotatedString {
			for (inline in content) {
				val decorations = buildList {
					if (inline.link != null) add(TextDecoration.Underline)
					if (inline.strike) add(TextDecoration.LineThrough)
				}
				val spanStyle = SpanStyle(
					color = if (inline.link != null) palette.accent else Color.Unspecified,
					background = if (inline.code) palette.accent.copy(alpha = 0.10f) else Color.Unspecified,
					fontWeight = if (inline.bold) FontWeight.SemiBold else null,
					fontStyle = if (inline.italic) FontStyle.Italic else null,
					fontFamily = if (inline.code) FontFamily.Monospace else null,
					textDecoration = if (decorations.isEmpty()) null else TextDecoration.combine(decorations),
				)
				if (inline.link != null) {
					withLink(LinkAnnotation.Url(inline.link)) { withStyle(spanStyle) { append(inline.text) } }
				} else {
					withStyle(spanStyle) { append(inline.text) }
				}
			}
		}
	}
	BasicText(
		text = text,
		modifier = modifier.fillMaxWidth(),
		style = baseStyle.copy(color = if (baseStyle.color == Color.Unspecified) palette.foreground else baseStyle.color),
	)
}

@Composable
private fun NativeMarkdownCodeView(block: NativeMarkdownCode, palette: NativePalette) {
	val clipboard = LocalClipboardManager.current
	var copied by remember(block) { mutableStateOf(false) }
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clip(RoundedCornerShape(10.dp))
			.background(palette.surfaceRaised)
			.border(1.dp, palette.border, RoundedCornerShape(10.dp))
			.padding(10.dp),
	) {
		Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
			BasicText(
				text = block.language?.takeIf { it.isNotBlank() } ?: "code",
				style = TextStyle(color = palette.secondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace),
				modifier = Modifier.weight(1f),
			)
			BasicText(
				text = if (copied) "Copied" else "Copy",
				style = TextStyle(color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
				modifier = Modifier.clickable {
					clipboard.setText(AnnotatedString(block.text))
					copied = true
				}.padding(horizontal = 8.dp, vertical = 4.dp),
			)
		}
		Column(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp)) {
			val lines = block.text.split('\n')
			lines.forEach { line ->
				val diff = block.language.equals("diff", ignoreCase = true) || block.language.equals("patch", ignoreCase = true)
				val color = if (diff) when {
					line.startsWith("+") && !line.startsWith("+++") -> palette.running
					line.startsWith("-") && !line.startsWith("---") -> palette.error
					line.startsWith("@@") -> palette.accent
					else -> palette.foreground
				} else palette.foreground
				BasicText(
					text = line.ifEmpty { " " },
					style = TextStyle(color = color, fontSize = 12.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace),
					softWrap = false,
				)
			}
		}
	}
}

@Composable
private fun NativeMarkdownMathView(block: NativeMarkdownMath, palette: NativePalette) {
	NativeTexDisplayMathView(block, palette)
}

@Composable
private fun NativeMarkdownListView(block: NativeMarkdownList, palette: NativePalette) {
	Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
		block.items.forEachIndexed { index, item ->
			Row {
				BasicText(
					text = if (block.ordered) "${index + 1}. " else "• ",
					style = TextStyle(color = palette.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
				)
				NativeMarkdownInlineText(item, palette, modifier = Modifier.weight(1f))
			}
		}
	}
}

@Composable
private fun NativeMarkdownTableView(block: NativeMarkdownTable, palette: NativePalette) {
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.horizontalScroll(rememberScrollState())
			.clip(RoundedCornerShape(8.dp))
			.border(1.dp, palette.border, RoundedCornerShape(8.dp)),
	) {
		Row(modifier = Modifier.background(palette.surfaceRaised).padding(vertical = 6.dp)) {
			block.headers.forEach { cell -> NativeMarkdownTableCell(cell, palette, header = true) }
		}
		block.rows.forEach { row ->
			Row(modifier = Modifier.border(1.dp, palette.border).padding(vertical = 6.dp)) {
				row.forEach { cell -> NativeMarkdownTableCell(cell, palette, header = false) }
			}
		}
	}
}

@Composable
private fun NativeMarkdownTableCell(content: List<NativeMarkdownInline>, palette: NativePalette, header: Boolean) {
	NativeMarkdownInlineText(
		content,
		palette,
		modifier = Modifier.width(150.dp).padding(horizontal = 8.dp),
		baseStyle = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontWeight = if (header) FontWeight.SemiBold else null),
	)
}
