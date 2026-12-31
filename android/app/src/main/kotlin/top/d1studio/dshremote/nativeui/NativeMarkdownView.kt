package top.d1studio.dshremote.nativeui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.ui.unit.sp
import top.d1studio.dshremote.designsystem.DshCheckIcon
import top.d1studio.dshremote.designsystem.DshColorScheme
import top.d1studio.dshremote.designsystem.DshCopyIcon
import top.d1studio.dshremote.designsystem.DshHairlineDivider
import top.d1studio.dshremote.designsystem.DshIconButton
import top.d1studio.dshremote.designsystem.DshSpinningArc
import top.d1studio.dshremote.designsystem.DshTheme
import top.d1studio.dshremote.designsystem.DshWrapToggleIcon
import top.d1studio.dshremote.designsystem.dshHairlineWidth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun NativeMarkdownView(
	markdown: String,
	modifier: Modifier = Modifier,
	bodyFontSizeSp: Int = 14,
	codeFontSizeSp: Int = 11,
	onLoadLocalImage: (suspend (String) -> ByteArray?)? = null,
	onOpenFilePreview: ((String) -> Unit)? = null,
) {
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	val colors = DshTheme.colors
	val blocks = remember(markdown) { parseNativeMarkdownWithTex(markdown) }
	val bodyStyle = remember(bodyFontSizeSp, colors.labelPrimary) {
		typography.markdownBody().copy(
			fontSize = bodyFontSizeSp.sp,
			lineHeight = (bodyFontSizeSp + 8).sp,
			color = colors.labelPrimary,
		)
	}
	Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
		blocks.forEach { block ->
			when (block) {
				is NativeMarkdownParagraph -> NativeMarkdownInlineText(block.content, baseStyle = bodyStyle)
				is NativeMarkdownHeading -> NativeMarkdownInlineText(
					block.content,
					baseStyle = when (block.level) {
						1 -> typography.markdownH1(colors.labelPrimary)
						2 -> typography.markdownH2(colors.labelPrimary)
						3 -> typography.markdownH3(colors.labelPrimary)
						else -> typography.markdownH4(colors.labelPrimary)
					},
				)
				is NativeMarkdownCode -> NativeMarkdownCodeView(block, codeFontSizeSp = codeFontSizeSp)
				is NativeMarkdownMath -> NativeTexDisplayMathView(block)
				is NativeMarkdownList -> NativeMarkdownListView(block, bodyStyle = bodyStyle)
				is NativeMarkdownQuote -> Row(
					modifier = Modifier
						.fillMaxWidth()
						.height(IntrinsicSize.Min)
						.padding(vertical = spacing.xxs),
					verticalAlignment = Alignment.Top,
				) {
					Box(
						modifier = Modifier
							.width(DshTheme.dimensions.quoteBorderWidth)
							.fillMaxHeight()
							.background(colors.labelCaption),
					)
					Spacer(Modifier.width(spacing.lg + spacing.xxs))
					NativeMarkdownInlineText(
						block.content,
						modifier = Modifier.weight(1f),
						baseStyle = bodyStyle.copy(color = colors.labelSecondary),
					)
				}
				is NativeMarkdownImage -> NativeMarkdownImageView(
					block = block,
					onLoadLocalImage = onLoadLocalImage,
					onOpenFilePreview = onOpenFilePreview,
				)
				is NativeMarkdownDivider -> DshHairlineDivider(color = colors.borderL3)
				is NativeMarkdownTable -> NativeMarkdownTableView(block)
			}
		}
	}
}

@Composable
private fun NativeMarkdownInlineText(
	content: List<NativeMarkdownInline>,
	modifier: Modifier = Modifier,
	baseStyle: TextStyle = DshTheme.typography.markdownBody(),
) {
	val colors = DshTheme.colors
	val hasTexHint = remember(content) {
		content.any { span -> span.text.indexOf('$') >= 0 || span.text.contains("\\(") }
	}
	if (hasTexHint) {
		val texSegments = remember(content) { splitNativeTexInline(content) }
		if (texSegments.any { it is NativeTexInlineSegment.Math }) {
			NativeTexInlineMarkdownView(texSegments, modifier, baseStyle)
			return
		}
	}
	val style = if (baseStyle.color == Color.Unspecified) baseStyle.copy(color = colors.labelPrimary) else baseStyle
	val plain = content.singleOrNull()
	if (plain != null && !plain.bold && !plain.italic && !plain.strike && !plain.code && plain.link == null) {
		// Use the single-paragraph path. Don't force short lines (especially
		// headings) to lay out again at each intermediate pane width.
		BasicText(text = plain.text, modifier = modifier, style = style)
		return
	}
	val text = remember(content, colors) {
		buildAnnotatedString {
			for (inline in content) {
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
	}
	BasicText(
		text = text,
		modifier = modifier,
		style = style,
	)
}

@Composable
internal fun NativeMarkdownCodeView(
	block: NativeMarkdownCode,
	codeFontSizeSp: Int = 11,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val dims = DshTheme.dimensions
	val context = LocalContext.current
	var copied by remember(block) { mutableStateOf(false) }
	var wrapEnabled by remember(block) { mutableStateOf(false) }
	LaunchedEffect(copied) {
		if (copied) {
			kotlinx.coroutines.delay(1_500L)
			copied = false
		}
	}
	val isDiff = block.language.equals("diff", ignoreCase = true) || block.language.equals("patch", ignoreCase = true)
	val codeTextStyle = remember(codeFontSizeSp, colors.labelPrimary) {
		typography.code11(colors.labelPrimary).copy(
			fontSize = codeFontSizeSp.sp,
			lineHeight = (codeFontSizeSp + 6).sp,
		)
	}

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.clip(shapes.lg)
			.background(colors.codeBlockBg),
	) {
		Row(
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.xs),
			modifier = Modifier
				.fillMaxWidth()
				.background(colors.codeBlockBannerBg)
				.padding(start = spacing.lg + spacing.xxs, end = spacing.sm, top = spacing.xs, bottom = spacing.xs),
		) {
			BasicText(
				text = block.language?.takeIf { it.isNotBlank() } ?: "代码",
				style = typography.codeBanner11(colors.labelPrimary),
				modifier = Modifier.weight(1f),
			)
			DshIconButton(
				contentDesc = if (wrapEnabled) "取消自动换行" else "自动换行",
				onClick = { wrapEnabled = !wrapEnabled },
				tint = if (wrapEnabled) colors.brandPrimary else colors.labelTertiary,
				iconSize = dims.iconSm,
				containerSize = dims.codeToolbarIconButtonSize,
			) { tint, size -> DshWrapToggleIcon(wrapEnabled, tint, size) }
			DshIconButton(
				contentDesc = if (copied) "已复制" else "复制",
				onClick = {
					val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
					cm.setPrimaryClip(ClipData.newPlainText("code", block.text))
					copied = true
				},
				tint = if (copied) colors.stateSuccessPrimary else colors.labelTertiary,
				iconSize = dims.iconSm,
				containerSize = dims.codeToolbarIconButtonSize,
			) { tint, size ->
				if (copied) DshCheckIcon(color = tint, size = size)
				else DshCopyIcon(color = tint, size = size)
			}
		}
		val scrollMod = if (wrapEnabled) Modifier else Modifier.horizontalScroll(rememberScrollState())
		Column(
			modifier = Modifier
				.fillMaxWidth()
				.then(scrollMod)
				.padding(vertical = if (isDiff) spacing.md else spacing.lg),
		) {
			val lines = remember(block.text) { block.text.split('\n') }
			lines.forEach { line ->
				val isAdded = isDiff && line.startsWith("+") && !line.startsWith("+++")
				val isDeleted = isDiff && line.startsWith("-") && !line.startsWith("---")
				val isHunk = isDiff && line.startsWith("@@")
				val isMeta = isDiff && (line.startsWith("+++") || line.startsWith("---"))
				val lineBg = when {
					isAdded -> colors.diffAddedBg
					isDeleted -> colors.stateErrorSurface
					else -> Color.Unspecified
				}
				val markerColor = when {
					isAdded -> colors.diffAddedMarker
					isDeleted -> colors.diffDeletedMarker
					else -> Color.Unspecified
				}
				val textColor = when {
					isHunk -> colors.labelSecondary
					isMeta -> colors.labelTertiary
					else -> colors.labelPrimary
				}
				val highlighted = remember(line, isDiff, colors) {
					if (isDiff) AnnotatedString(line.ifEmpty { " " }) else highlightShikiLine(line.ifEmpty { " " }, colors)
				}
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.height(IntrinsicSize.Min)
						.then(if (lineBg != Color.Unspecified) Modifier.background(lineBg) else Modifier),
					verticalAlignment = Alignment.CenterVertically,
				) {
					if (isDiff) {
						Box(
							modifier = Modifier
								.width(dims.diffMarkerWidth)
								.fillMaxHeight()
								.then(if (markerColor != Color.Unspecified) Modifier.background(markerColor) else Modifier),
						)
						Spacer(Modifier.width(spacing.lg))
					} else {
						Spacer(Modifier.width(spacing.lg))
					}
					BasicText(
						text = highlighted,
						style = codeTextStyle.copy(color = textColor),
						softWrap = wrapEnabled,
						modifier = Modifier.padding(end = spacing.lg),
					)
				}
			}
		}
	}
}

private val shikiKeywords = setOf(
	"fun", "val", "var", "class", "object", "interface", "data", "sealed", "enum", "override",
	"return", "if", "else", "when", "for", "while", "try", "catch", "finally", "import", "package",
	"const", "let", "function", "async", "await", "export", "default", "type", "def", "from", "true", "false", "null", "undefined",
)
private val shikiTokenRegex = Regex("""(//.*$|#.*$|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|\b[A-Za-z_][A-Za-z0-9_]*\b|\b\d+(?:\.\d+)?\b)""")

internal fun highlightShikiLine(line: String, colors: DshColorScheme): AnnotatedString {
	if (line.length > 400) return AnnotatedString(line)
	val trimmed = line.trimStart()
	if (trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("* ")) {
		return buildAnnotatedString {
			withStyle(SpanStyle(color = colors.shikiComment)) { append(line) }
		}
	}
	return buildAnnotatedString {
		var cursor = 0
		for (match in shikiTokenRegex.findAll(line)) {
			if (match.range.first > cursor) append(line.substring(cursor, match.range.first))
			val token = match.value
			val color = when {
				token.startsWith("//") || token.startsWith("#") -> colors.shikiComment
				token.startsWith("\"") || token.startsWith("'") -> colors.shikiString
				token[0].isDigit() -> colors.shikiConstant
				token in shikiKeywords -> colors.shikiKeyword
				match.range.last + 1 < line.length && line[match.range.last + 1] == '(' -> colors.shikiFunction
				else -> Color.Unspecified
			}
			if (color != Color.Unspecified) withStyle(SpanStyle(color = color)) { append(token) }
			else append(token)
			cursor = match.range.last + 1
		}
		if (cursor < line.length) append(line.substring(cursor))
	}
}

@Composable
private fun NativeMarkdownListView(block: NativeMarkdownList, bodyStyle: TextStyle) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
		block.items.forEachIndexed { index, item ->
			Row(verticalAlignment = Alignment.Top) {
				BasicText(
					text = if (block.ordered) "${index + 1}. " else "• ",
					style = bodyStyle.copy(fontWeight = FontWeight.Medium, color = colors.labelSecondary),
				)
				NativeMarkdownInlineText(item, modifier = Modifier.weight(1f, fill = false), baseStyle = bodyStyle)
			}
		}
	}
}

@Composable
private fun NativeMarkdownTableView(block: NativeMarkdownTable) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.horizontalScroll(rememberScrollState()),
	) {
		Row(modifier = Modifier.padding(vertical = spacing.sm)) {
			block.headers.forEach { cell -> NativeMarkdownTableCell(cell, header = true) }
		}
		DshHairlineDivider(color = colors.borderL3)
		block.rows.forEachIndexed { index, row ->
			Row(modifier = Modifier.padding(vertical = spacing.sm)) {
				row.forEach { cell -> NativeMarkdownTableCell(cell, header = false) }
			}
			DshHairlineDivider(color = colors.borderL2)
		}
	}
}

@Composable
private fun NativeMarkdownTableCell(content: List<NativeMarkdownInline>, header: Boolean) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	val dims = DshTheme.dimensions
	NativeMarkdownInlineText(
		content,
		modifier = Modifier
			.widthIn(min = dims.tableCellMinWidth, max = dims.tableCellMaxWidth)
			.padding(horizontal = spacing.md),
		baseStyle = if (header) {
			typography.secondaryStrong13(colors.labelPrimary)
		} else {
			typography.secondary13(colors.labelPrimary)
		},
	)
}

@Composable
private fun NativeMarkdownImageView(
	block: NativeMarkdownImage,
	onLoadLocalImage: (suspend (String) -> ByteArray?)?,
	onOpenFilePreview: ((String) -> Unit)?,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val isLocalPath = remember(block.destination) {
		!block.destination.startsWith("http://", ignoreCase = true) &&
			!block.destination.startsWith("https://", ignoreCase = true)
	}
	val latestLoader by rememberUpdatedState(onLoadLocalImage)
	var bitmap by remember(block.destination) { mutableStateOf<ImageBitmap?>(null) }
	var loading by remember(block.destination) { mutableStateOf(isLocalPath && onLoadLocalImage != null) }
	var failed by remember(block.destination) { mutableStateOf(!isLocalPath || onLoadLocalImage == null) }

	LaunchedEffect(block.destination) {
		val loader = latestLoader
		if (!isLocalPath || loader == null) {
			loading = false
			failed = true
			return@LaunchedEffect
		}
		loading = true
		failed = false
		val decoded = try {
			val bytes = withContext(Dispatchers.IO) { loader(block.destination) }
			if (bytes == null || bytes.isEmpty()) {
				null
			} else {
				withContext(Dispatchers.IO) { decodeDownsampledBitmap(bytes, maxEdgePx = 1600) }
			}
		} catch (cancel: CancellationException) {
			throw cancel
		} catch (_: Exception) {
			null
		}
		bitmap = decoded?.asImageBitmap()
		loading = false
		failed = decoded == null
	}

	val loaded = bitmap
	if (loaded != null) {
		Image(
			bitmap = loaded,
			contentDescription = block.alt.ifBlank { "图片" },
			contentScale = ContentScale.Fit,
			modifier = Modifier
				.fillMaxWidth()
				.heightIn(max = dims.markdownImageMaxHeight)
				.clip(shapes.md)
				.border(dshHairlineWidth(), colors.borderL2, shapes.md)
				.background(colors.bgLayer1)
				.then(
					if (isLocalPath && onOpenFilePreview != null) {
						Modifier.clickable { onOpenFilePreview(block.destination) }
					} else {
						Modifier
					},
				),
		)
	} else if (loading) {
		// Reserve the preview slot so a decoded tall image doesn't push the
		// question out of view just after jumping to a turn.
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.height(dims.markdownImageMaxHeight)
				.clip(shapes.md)
				.border(dshHairlineWidth(), colors.borderL2, shapes.md)
				.background(colors.bgLayer1)
				.padding(horizontal = spacing.md, vertical = spacing.sm),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.sm),
		) {
			DshSpinningArc(size = dims.iconSm, color = colors.labelTertiary)
			BasicText(
				text = block.alt.ifBlank { "加载图片中…" },
				style = typography.caption12(colors.labelTertiary),
				maxLines = 1,
			)
		}
	} else if (failed && block.alt.isNotBlank()) {
		BasicText(
			text = block.alt,
			style = typography.caption12(colors.labelTertiary),
		)
	}
}

internal fun decodeDownsampledBitmap(bytes: ByteArray, maxEdgePx: Int): android.graphics.Bitmap? {
	if (bytes.isEmpty()) return null
	return runCatching {
		val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
		BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
		var sample = 1
		val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
		while (maxDim / sample > maxEdgePx) sample *= 2
		val opts = BitmapFactory.Options().apply { inSampleSize = sample }
		BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
	}.getOrNull()
}
