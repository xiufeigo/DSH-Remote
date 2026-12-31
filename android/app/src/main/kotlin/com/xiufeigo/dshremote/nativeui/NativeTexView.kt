package com.xiufeigo.dshremote.nativeui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun NativeTexView(
	expression: NativeTexExpression,
	source: String,
	color: Color,
	display: Boolean,
	modifier: Modifier = Modifier,
	fontSize: TextUnit = if (display) 21.sp else 16.sp,
) {
	Box(modifier = modifier.semantics { contentDescription = "TeX math: $source" }) {
		NativeTexNodeView(
			node = expression.root,
			color = color,
			display = display,
			fontSize = fontSize,
			textStyle = NativeTexTextStyle.DEFAULT,
		)
	}
}

@Composable
private fun NativeTexNodeView(
	node: NativeTexNode,
	color: Color,
	display: Boolean,
	fontSize: TextUnit,
	textStyle: NativeTexTextStyle,
	modifier: Modifier = Modifier,
) {
	when (node) {
		is NativeTexSequence -> Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
			node.children.forEach { child ->
				NativeTexNodeView(child, color, display, fontSize, textStyle)
			}
		}
		is NativeTexGlyph -> NativeTexGlyphView(node, color, fontSize, textStyle, modifier)
		is NativeTexSpace -> Spacer(modifier.width(nativeTexEm(fontSize, node.em)))
		is NativeTexFraction -> NativeTexFractionView(node, color, display, fontSize, textStyle, modifier)
		is NativeTexRadical -> NativeTexRadicalView(node, color, display, fontSize, textStyle, modifier)
		is NativeTexScript -> Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
			NativeTexNodeView(node.base, color, display, fontSize, textStyle)
			NativeTexLimitColumn(node.superscript, node.subscript, color, display, fontSize, textStyle)
		}
		is NativeTexBigOperator -> NativeTexBigOperatorView(node, color, display, fontSize, modifier)
		is NativeTexDelimited -> NativeTexDelimitedView(node, color, display, fontSize, textStyle, modifier)
		is NativeTexStyled -> NativeTexNodeView(node.content, color, display, fontSize, node.style, modifier)
		is NativeTexOverline -> Column(
			modifier = modifier.width(IntrinsicSize.Max),
			horizontalAlignment = Alignment.CenterHorizontally,
		) {
			Box(Modifier.fillMaxWidth().height(1.dp).background(color))
			Spacer(Modifier.height(nativeTexEm(fontSize, 0.08f)))
			NativeTexNodeView(node.content, color, display, fontSize, textStyle)
		}
	}
}

@Composable
private fun NativeTexGlyphView(
	glyph: NativeTexGlyph,
	color: Color,
	fontSize: TextUnit,
	textStyle: NativeTexTextStyle,
	modifier: Modifier,
) {
	val horizontalPadding = when (glyph.kind) {
		NativeTexGlyphKind.RELATION -> nativeTexEm(fontSize, 0.18f)
		NativeTexGlyphKind.BINARY -> nativeTexEm(fontSize, 0.14f)
		else -> 0.dp
	}
	val endPadding = if (glyph.kind == NativeTexGlyphKind.FUNCTION) nativeTexEm(fontSize, 0.12f) else 0.dp
	val italic = when (textStyle) {
		NativeTexTextStyle.ITALIC -> true
		NativeTexTextStyle.ROMAN, NativeTexTextStyle.BOLD -> false
		NativeTexTextStyle.DEFAULT -> glyph.kind == NativeTexGlyphKind.VARIABLE
	}
	BasicText(
		text = glyph.text,
		modifier = modifier.padding(start = horizontalPadding, end = horizontalPadding + endPadding),
		style = TextStyle(
			color = color,
			fontSize = fontSize,
			lineHeight = fontSize * 1.15f,
			fontFamily = FontFamily.Serif,
			fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
			fontWeight = if (textStyle == NativeTexTextStyle.BOLD) FontWeight.Bold else FontWeight.Normal,
		),
		softWrap = false,
		maxLines = 1,
	)
}

@Composable
private fun NativeTexFractionView(
	fraction: NativeTexFraction,
	color: Color,
	display: Boolean,
	fontSize: TextUnit,
	textStyle: NativeTexTextStyle,
	modifier: Modifier,
) {
	Column(
		modifier = modifier.width(IntrinsicSize.Max).padding(horizontal = nativeTexEm(fontSize, 0.12f)),
		horizontalAlignment = Alignment.CenterHorizontally,
	) {
		NativeTexNodeView(fraction.numerator, color, display, fontSize * 0.94f, textStyle)
		Spacer(Modifier.height(nativeTexEm(fontSize, 0.10f)))
		Box(Modifier.fillMaxWidth().height(1.dp).background(color))
		Spacer(Modifier.height(nativeTexEm(fontSize, 0.10f)))
		NativeTexNodeView(fraction.denominator, color, display, fontSize * 0.94f, textStyle)
	}
}

@Composable
private fun NativeTexRadicalView(
	radical: NativeTexRadical,
	color: Color,
	display: Boolean,
	fontSize: TextUnit,
	textStyle: NativeTexTextStyle,
	modifier: Modifier,
) {
	if (radical.index != null) {
		Row(modifier = modifier, verticalAlignment = Alignment.Top) {
			Box(Modifier.padding(top = nativeTexEm(fontSize, 0.02f))) {
				NativeTexNodeView(radical.index, color, display, fontSize * 0.62f, textStyle)
			}
			NativeTexRadicalBody(radical.radicand, color, display, fontSize, textStyle, Modifier)
		}
	} else {
		NativeTexRadicalBody(radical.radicand, color, display, fontSize, textStyle, modifier)
	}
}

@Composable
private fun NativeTexRadicalBody(
	radicand: NativeTexNode,
	color: Color,
	display: Boolean,
	fontSize: TextUnit,
	textStyle: NativeTexTextStyle,
	modifier: Modifier,
) {
	val radicalWidth = nativeTexEm(fontSize, 0.62f)
	Box(modifier = modifier) {
		Box(
			Modifier.padding(
				start = radicalWidth,
				top = nativeTexEm(fontSize, 0.13f),
				end = nativeTexEm(fontSize, 0.08f),
			),
		) {
			NativeTexNodeView(radicand, color, display, fontSize, textStyle)
		}
		Canvas(Modifier.matchParentSize()) {
			val strokeWidth = 1.15.dp.toPx()
			val left = radicalWidth.toPx()
			val top = strokeWidth / 2f
			val bottom = size.height - strokeWidth
			val path = Path().apply {
				moveTo(0f, size.height * 0.50f)
				lineTo(left * 0.22f, size.height * 0.57f)
				lineTo(left * 0.45f, bottom)
				lineTo(left, top)
				lineTo(size.width, top)
			}
			drawPath(path, color, style = Stroke(width = strokeWidth))
		}
	}
}

@Composable
private fun NativeTexLimitColumn(
	superscript: NativeTexNode?,
	subscript: NativeTexNode?,
	color: Color,
	display: Boolean,
	fontSize: TextUnit,
	textStyle: NativeTexTextStyle,
	modifier: Modifier = Modifier,
) {
	Column(
		modifier = modifier.padding(start = nativeTexEm(fontSize, 0.06f)),
		horizontalAlignment = Alignment.Start,
	) {
		if (superscript != null) {
			NativeTexNodeView(superscript, color, display, fontSize * 0.68f, textStyle)
		}
		if (superscript == null && subscript != null) {
			Spacer(Modifier.height(nativeTexEm(fontSize, 0.38f)))
		}
		if (subscript != null) {
			NativeTexNodeView(subscript, color, display, fontSize * 0.68f, textStyle)
		}
		if (superscript != null && subscript == null) {
			Spacer(Modifier.height(nativeTexEm(fontSize, 0.38f)))
		}
	}
}

@Composable
private fun NativeTexBigOperatorView(
	operator: NativeTexBigOperator,
	color: Color,
	display: Boolean,
	fontSize: TextUnit,
	modifier: Modifier,
) {
	val operatorSize = fontSize * if (display) 1.55f else 1.30f
	val operatorText: @Composable () -> Unit = {
		BasicText(
			text = operator.symbol,
			style = TextStyle(
				color = color,
				fontSize = operatorSize,
				lineHeight = operatorSize * 1.05f,
				fontFamily = FontFamily.Serif,
				fontStyle = FontStyle.Normal,
			),
			softWrap = false,
			maxLines = 1,
		)
	}
	if (display && operator.displayLimits) {
		Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
			operator.superscript?.let {
				NativeTexNodeView(it, color, display, fontSize * 0.68f, NativeTexTextStyle.DEFAULT)
			}
			operatorText()
			operator.subscript?.let {
				NativeTexNodeView(it, color, display, fontSize * 0.68f, NativeTexTextStyle.DEFAULT)
			}
		}
	} else {
		Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
			operatorText()
			if (operator.superscript != null || operator.subscript != null) {
				NativeTexLimitColumn(
					operator.superscript,
					operator.subscript,
					color,
					display,
					fontSize,
					NativeTexTextStyle.DEFAULT,
				)
			}
		}
	}
}

@Composable
private fun NativeTexDelimitedView(
	delimited: NativeTexDelimited,
	color: Color,
	display: Boolean,
	fontSize: TextUnit,
	textStyle: NativeTexTextStyle,
	modifier: Modifier,
) {
	val leftWidth = if (delimited.left == null) 0.dp else nativeTexEm(fontSize, 0.48f)
	val rightWidth = if (delimited.right == null) 0.dp else nativeTexEm(fontSize, 0.48f)
	Box(modifier = modifier) {
		Row(
			modifier = Modifier.padding(start = leftWidth, end = rightWidth),
			verticalAlignment = Alignment.CenterVertically,
		) {
			NativeTexNodeView(delimited.content, color, display, fontSize, textStyle)
		}
		Canvas(Modifier.matchParentSize()) {
			val strokeWidth = 1.15.dp.toPx()
			drawNativeTexDelimiter(delimited.left, leftWidth.toPx() / 2f, leftWidth.toPx(), color, strokeWidth)
			drawNativeTexDelimiter(
				delimited.right,
				size.width - rightWidth.toPx() / 2f,
				rightWidth.toPx(),
				color,
				strokeWidth,
			)
		}
	}
}

private fun DrawScope.drawNativeTexDelimiter(
	symbol: String?,
	centerX: Float,
	width: Float,
	color: Color,
	strokeWidth: Float,
) {
	if (symbol == null || width <= 0f) return
	val top = strokeWidth / 2f
	val bottom = size.height - strokeWidth / 2f
	val middle = (top + bottom) / 2f
	val half = width * 0.28f
	val stroke = Stroke(width = strokeWidth)
	fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
		drawLine(color, androidx.compose.ui.geometry.Offset(x1, y1), androidx.compose.ui.geometry.Offset(x2, y2), strokeWidth)
	}
	when (symbol) {
		"(", ")" -> {
			val direction = if (symbol == "(") 1f else -1f
			val path = Path().apply {
				moveTo(centerX + direction * half * 0.65f, top)
				cubicTo(
					centerX - direction * half, top + size.height * 0.24f,
					centerX - direction * half, bottom - size.height * 0.24f,
					centerX + direction * half * 0.65f, bottom,
				)
			}
			drawPath(path, color, style = stroke)
		}
		"[", "]", "{", "}" -> {
			val opening = symbol == "[" || symbol == "{"
			val direction = if (opening) 1f else -1f
			val x = centerX - direction * half * 0.35f
			if (symbol == "{" || symbol == "}") {
				val path = Path().apply {
					moveTo(x + direction * half, top)
					cubicTo(x, top, x, middle - size.height * 0.12f, x, middle - size.height * 0.06f)
					cubicTo(x, middle, x - direction * half, middle, x - direction * half, middle)
					cubicTo(x - direction * half, middle, x, middle, x, middle + size.height * 0.06f)
					cubicTo(x, middle + size.height * 0.12f, x, bottom, x + direction * half, bottom)
				}
				drawPath(path, color, style = stroke)
			} else {
				line(x, top, x, bottom)
				line(x, top, x + direction * half, top)
				line(x, bottom, x + direction * half, bottom)
			}
		}
		"|" -> line(centerX, top, centerX, bottom)
		"‖" -> {
			line(centerX - strokeWidth, top, centerX - strokeWidth, bottom)
			line(centerX + strokeWidth, top, centerX + strokeWidth, bottom)
		}
		"⟨", "⟩" -> {
			val direction = if (symbol == "⟨") 1f else -1f
			line(centerX + direction * half, top, centerX - direction * half, middle)
			line(centerX - direction * half, middle, centerX + direction * half, bottom)
		}
		"⌊", "⌋", "⌈", "⌉" -> {
			val direction = if (symbol == "⌊" || symbol == "⌈") 1f else -1f
			val x = centerX - direction * half * 0.35f
			val y = if (symbol == "⌊" || symbol == "⌋") bottom else top
			line(x, top, x, bottom)
			line(x, y, x + direction * half, y)
		}
	}
}

@Composable
private fun nativeTexEm(fontSize: TextUnit, em: Float): Dp =
	with(androidx.compose.ui.platform.LocalDensity.current) { (fontSize * em).toDp() }
