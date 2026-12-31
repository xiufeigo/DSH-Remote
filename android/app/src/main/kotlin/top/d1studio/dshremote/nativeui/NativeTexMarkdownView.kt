package top.d1studio.dshremote.nativeui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.d1studio.dshremote.designsystem.DshTheme

@Composable
internal fun NativeTexDisplayMathView(block: NativeMarkdownMath) {
	val colors = DshTheme.colors
	val clipboard = LocalClipboardManager.current
	val expression = remember(block.text) { parseNativeTex(block.text) }
	var showSource by remember(block.text) { mutableStateOf(expression == null) }
	var copied by remember(block.text) { mutableStateOf(false) }
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clip(RoundedCornerShape(8.dp))
			.background(colors.inlineCodeBg)
			.padding(10.dp),
	) {
		Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
			val stateLabel = when {
				expression == null -> "Math · TeX source · unsupported"
				showSource -> "Math · TeX source"
				else -> "Math"
			}
			BasicText(
				text = stateLabel,
				style = TextStyle(color = colors.labelSecondary, fontSize = 10.sp),
				modifier = Modifier.weight(1f),
			)
			if (expression != null) {
				BasicText(
					text = if (showSource) "Rendered" else "Source",
					style = TextStyle(color = colors.labelLink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
					modifier = Modifier.clickable { showSource = !showSource }.padding(horizontal = 8.dp, vertical = 4.dp),
				)
			}
			BasicText(
				text = if (copied) "Copied" else "Copy",
				style = TextStyle(color = colors.labelLink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
				modifier = Modifier.clickable {
					clipboard.setText(AnnotatedString(block.text))
					copied = true
				}.padding(horizontal = 8.dp, vertical = 4.dp),
			)
		}
		if (expression != null && !showSource) {
			Row(
				modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 4.dp),
				horizontalArrangement = Arrangement.Center,
			) {
				NativeTexView(
					expression = expression,
					source = block.text,
					color = colors.labelPrimary,
					display = block.display,
				)
			}
		} else {
			Column(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp)) {
				BasicText(
					text = block.text,
					style = TextStyle(
						color = colors.labelLink,
						fontSize = 14.sp,
						lineHeight = 21.sp,
						fontFamily = FontFamily.Monospace,
					),
					softWrap = false,
				)
			}
		}
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NativeTexInlineMarkdownView(
	segments: List<NativeTexInlineSegment>,
	modifier: Modifier,
	baseStyle: TextStyle,
) {
	val colors = DshTheme.colors
	FlowRow(
		modifier = modifier.fillMaxWidth(),
		horizontalArrangement = Arrangement.Start,
		verticalArrangement = Arrangement.spacedBy(2.dp),
	) {
		segments.forEach { segment ->
			when (segment) {
				is NativeTexInlineSegment.Markdown -> NativeTexMarkdownSegmentText(
					inline = segment.inline,
					baseStyle = baseStyle,
					modifier = Modifier.align(Alignment.CenterVertically),
				)
				is NativeTexInlineSegment.Math -> {
					val color = when {
						segment.inline.link != null -> colors.labelLink
						baseStyle.color != Color.Unspecified -> baseStyle.color
						else -> colors.labelPrimary
					}
					val fontSize = if (baseStyle.fontSize == TextUnit.Unspecified) 15.sp else baseStyle.fontSize
					if (segment.expression != null) {
						NativeTexView(
							expression = segment.expression,
							source = segment.source,
							color = color,
							display = false,
							fontSize = fontSize,
							modifier = Modifier.align(Alignment.CenterVertically).padding(horizontal = 1.dp),
						)
					} else {
						BasicText(
							text = segment.raw,
							style = baseStyle.copy(color = colors.labelLink, fontFamily = FontFamily.Monospace),
							modifier = Modifier.align(Alignment.CenterVertically),
						)
					}
				}
			}
		}
	}
}

@Composable
private fun NativeTexMarkdownSegmentText(
	inline: NativeMarkdownInline,
	baseStyle: TextStyle,
	modifier: Modifier,
) {
	val colors = DshTheme.colors
	val text = remember(inline, colors) {
		buildAnnotatedString {
			val decorations = buildList {
				if (inline.strike) add(TextDecoration.LineThrough)
			}
			val spanStyle = SpanStyle(
				color = if (inline.link != null) colors.labelLink else Color.Unspecified,
				background = if (inline.code) colors.inlineCodeBg else Color.Unspecified,
				fontWeight = when {
					inline.bold -> FontWeight.SemiBold
					inline.link != null -> FontWeight.Medium
					else -> null
				},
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
	BasicText(
		text = text,
		modifier = modifier,
		style = baseStyle.copy(color = if (baseStyle.color == Color.Unspecified) colors.labelPrimary else baseStyle.color),
	)
}
