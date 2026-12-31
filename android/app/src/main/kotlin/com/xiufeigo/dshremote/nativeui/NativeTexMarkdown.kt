package com.xiufeigo.dshremote.nativeui

private const val NATIVE_TEX_MAX_INLINE_MATH = 64

/** Protects math from Markdown punctuation parsing, then restores the exact delimited source. */
internal fun parseNativeMarkdownWithTex(markdown: String): List<NativeMarkdownBlock> {
	val protectedMarkdown = protectNativeTexInline(markdown)
	val blocks = parseNativeMarkdown(protectedMarkdown.text)
	if (protectedMarkdown.replacements.isEmpty()) return blocks
	return blocks.map { block -> restoreNativeTexBlock(block, protectedMarkdown.replacements) }
}

internal sealed interface NativeTexInlineSegment {
	data class Markdown(val inline: NativeMarkdownInline) : NativeTexInlineSegment
	data class Math(
		val raw: String,
		val source: String,
		val expression: NativeTexExpression?,
		val inline: NativeMarkdownInline,
	) : NativeTexInlineSegment
}

internal fun splitNativeTexInline(content: List<NativeMarkdownInline>): List<NativeTexInlineSegment> {
	val output = ArrayList<NativeTexInlineSegment>()
	for (inline in content) {
		if (inline.code || inline.text.isEmpty()) {
			if (inline.text.isNotEmpty()) output += NativeTexInlineSegment.Markdown(inline)
			continue
		}
		val text = inline.text
		var index = 0
		var plainStart = 0
		while (index < text.length) {
			val end = findNativeTexInlineEnd(text, index)
			if (end < 0) {
				index += 1
				continue
			}
			if (plainStart < index) {
				output += NativeTexInlineSegment.Markdown(inline.copy(text = text.substring(plainStart, index)))
			}
			val delimiterLength = if (text[index] == '\\') 2 else 1
			val raw = text.substring(index, end)
			val source = raw.substring(delimiterLength, raw.length - delimiterLength)
			output += NativeTexInlineSegment.Math(raw, source, parseNativeTex(source), inline.copy(text = ""))
			index = end
			plainStart = end
		}
		if (plainStart < text.length) {
			output += NativeTexInlineSegment.Markdown(inline.copy(text = text.substring(plainStart)))
		}
	}
	return output
}

private data class ProtectedNativeTexMarkdown(
	val text: String,
	val replacements: List<Pair<String, String>>,
)

private fun protectNativeTexInline(source: String): ProtectedNativeTexMarkdown {
	val marker = (0xE000..0xE0FF).firstOrNull { code -> !source.contains(code.toChar()) }?.toChar()
		?: return ProtectedNativeTexMarkdown(source, emptyList())
	val replacements = ArrayList<Pair<String, String>>()
	val output = StringBuilder(source.length)
	val lines = source.split('\n')
	var fence: String? = null
	var displayMath = false
	lines.forEachIndexed { lineIndex, line ->
		val currentFence = fence
		val singleLineDisplay = nativeTexSingleLineDisplay(line)
		when {
			currentFence != null -> {
				output.append(line)
				if (line.trimStart().startsWith(currentFence)) fence = null
			}
			displayMath -> {
				output.append(line)
				if (line.trim() == "$$") displayMath = false
			}
			line.trim() == "$$" -> {
				output.append(line)
				displayMath = true
			}
			singleLineDisplay != null -> {
				output.append("$$\n").append(singleLineDisplay).append("\n$$")
			}
			else -> {
				val openingFence = nativeTexFenceMarker(line)
				if (openingFence != null) {
					output.append(line)
					fence = openingFence
				} else if (replacements.size < NATIVE_TEX_MAX_INLINE_MATH) {
					var index = 0
					while (index < line.length) {
						val end = if (replacements.size < NATIVE_TEX_MAX_INLINE_MATH) {
							findNativeTexInlineEnd(line, index)
						} else {
							-1
						}
						if (end < 0) {
							output.append(line[index++])
						} else {
							val token = "$marker${replacements.size}$marker"
							replacements += token to line.substring(index, end)
							output.append(token)
							index = end
						}
					}
				} else {
					output.append(line)
				}
			}
		}
		if (lineIndex < lines.lastIndex) output.append('\n')
	}
	return ProtectedNativeTexMarkdown(output.toString(), replacements)
}

private fun restoreNativeTexBlock(
	block: NativeMarkdownBlock,
	replacements: List<Pair<String, String>>,
): NativeMarkdownBlock = when (block) {
	is NativeMarkdownParagraph -> block.copy(content = restoreNativeTexInlines(block.content, replacements))
	is NativeMarkdownHeading -> block.copy(content = restoreNativeTexInlines(block.content, replacements))
	is NativeMarkdownList -> block.copy(items = block.items.map { restoreNativeTexInlines(it, replacements) })
	is NativeMarkdownQuote -> block.copy(content = restoreNativeTexInlines(block.content, replacements))
	is NativeMarkdownTable -> block.copy(
		headers = block.headers.map { restoreNativeTexInlines(it, replacements) },
		rows = block.rows.map { row -> row.map { restoreNativeTexInlines(it, replacements) } },
	)
	is NativeMarkdownCode, is NativeMarkdownMath, is NativeMarkdownImage, is NativeMarkdownDivider -> block
}

private fun restoreNativeTexInlines(
	content: List<NativeMarkdownInline>,
	replacements: List<Pair<String, String>>,
): List<NativeMarkdownInline> = content.map { inline ->
	var text = inline.text
	for ((token, raw) in replacements) {
		if (text.contains(token)) text = text.replace(token, raw)
	}
	if (text == inline.text) inline else inline.copy(text = text)
}

/** Returns the exclusive end of an inline $...$ or \(...\) range, or -1 at ordinary text. */
private fun findNativeTexInlineEnd(text: String, start: Int): Int {
	if (start >= text.length || nativeTexIsEscaped(text, start)) return -1
	if (text[start] == '\\') {
		if (text.getOrNull(start + 1) != '(') return -1
		var index = start + 2
		while (index < text.length - 1) {
			val char = text[index]
			if (char == '\n' || char == '\r') return -1
			if (char == '\\' && text[index + 1] == ')' && !nativeTexIsEscaped(text, index)) {
				return if (index == start + 2) -1 else index + 2
			}
			index += 1
		}
		return -1
	}
	if (text[start] != '$' || text.getOrNull(start + 1) == '$' || text.getOrNull(start - 1) == '$') return -1
	if (text.getOrNull(start + 1)?.isWhitespace() != false) return -1
	var index = start + 1
	while (index < text.length) {
		val char = text[index]
		if (char == '\n' || char == '\r') return -1
		if (char == '$' && text.getOrNull(index - 1) != '$' && text.getOrNull(index + 1) != '$' &&
			!nativeTexIsEscaped(text, index) && !text[index - 1].isWhitespace()
		) {
			return if (index == start + 1) -1 else index + 1
		}
		index += 1
	}
	return -1
}

private fun nativeTexIsEscaped(text: String, index: Int): Boolean {
	var backslashes = 0
	var cursor = index - 1
	while (cursor >= 0 && text[cursor] == '\\') {
		backslashes += 1
		cursor -= 1
	}
	return backslashes % 2 == 1
}

private fun nativeTexSingleLineDisplay(line: String): String? {
	val trimmed = line.trim()
	if (trimmed.length <= 4 || !trimmed.startsWith("$$") || !trimmed.endsWith("$$")) return null
	return trimmed.substring(2, trimmed.length - 2).takeIf { it.isNotBlank() }
}

private fun nativeTexFenceMarker(line: String): String? {
	val trimmed = line.trimStart()
	if (line.length - trimmed.length > 3 || trimmed.length < 3) return null
	val char = trimmed[0]
	if (char != '`' && char != '~') return null
	var count = 0
	while (count < trimmed.length && trimmed[count] == char) count += 1
	return if (count >= 3) trimmed.substring(0, count) else null
}
