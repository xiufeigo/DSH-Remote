package com.xiufeigo.dshremote.nativeui

import java.net.URI

data class NativeMarkdownInline(
	val text: String,
	val bold: Boolean = false,
	val italic: Boolean = false,
	val strike: Boolean = false,
	val code: Boolean = false,
	val link: String? = null,
)

sealed interface NativeMarkdownBlock

data class NativeMarkdownParagraph(val content: List<NativeMarkdownInline>) : NativeMarkdownBlock
data class NativeMarkdownHeading(val level: Int, val content: List<NativeMarkdownInline>) : NativeMarkdownBlock
data class NativeMarkdownCode(val language: String?, val text: String) : NativeMarkdownBlock
data class NativeMarkdownMath(val text: String, val display: Boolean) : NativeMarkdownBlock
data class NativeMarkdownList(val ordered: Boolean, val items: List<List<NativeMarkdownInline>>) : NativeMarkdownBlock
data class NativeMarkdownQuote(val content: List<NativeMarkdownInline>) : NativeMarkdownBlock
data class NativeMarkdownImage(val alt: String, val destination: String) : NativeMarkdownBlock
data object NativeMarkdownDivider : NativeMarkdownBlock
data class NativeMarkdownTable(
	val headers: List<List<NativeMarkdownInline>>,
	val rows: List<List<List<NativeMarkdownInline>>>,
) : NativeMarkdownBlock

/** Bounded, non-HTML Markdown projection. Raw HTML and unsupported destinations remain visible text. */
fun parseNativeMarkdown(source: String): List<NativeMarkdownBlock> {
	if (source.isEmpty()) return emptyList()
	val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
	val blocks = ArrayList<NativeMarkdownBlock>()
	val paragraph = StringBuilder()
	fun flushParagraph() {
		if (paragraph.isEmpty()) return
		blocks += NativeMarkdownParagraph(parseNativeMarkdownInline(paragraph.toString()))
		paragraph.clear()
	}
	var index = 0
	while (index < lines.size) {
		val line = lines[index]
		val fence = FENCE_PATTERN.matchEntire(line)
		if (fence != null) {
			flushParagraph()
			val marker = fence.groupValues[1]
			val language = fence.groupValues[2].trim().takeIf { it.isNotEmpty() }?.take(32)
			val code = StringBuilder()
			index += 1
			while (index < lines.size && !lines[index].trimStart().startsWith(marker)) {
				if (code.isNotEmpty()) code.append('\n')
				code.append(lines[index])
				index += 1
			}
			if (index < lines.size) index += 1
			blocks += NativeMarkdownCode(language, code.toString())
			continue
		}
		if (line.trim() == "$$") {
			flushParagraph()
			val math = StringBuilder()
			index += 1
			while (index < lines.size && lines[index].trim() != "$$") {
				if (math.isNotEmpty()) math.append('\n')
				math.append(lines[index])
				index += 1
			}
			if (index < lines.size) index += 1
			blocks += NativeMarkdownMath(math.toString(), display = true)
			continue
		}
		val heading = HEADING_PATTERN.matchEntire(line)
		if (heading != null) {
			flushParagraph()
			blocks += NativeMarkdownHeading(heading.groupValues[1].length, parseNativeMarkdownInline(heading.groupValues[2].trim()))
			index += 1
			continue
		}
		if (HR_PATTERN.matches(line)) {
			flushParagraph()
			blocks += NativeMarkdownDivider
			index += 1
			continue
		}
		val imageMatch = STANDALONE_IMAGE_PATTERN.matchEntire(line.trim())
		if (imageMatch != null) {
			val alt = imageMatch.groupValues[1]
			val rawDest = imageMatch.groupValues[2].trim()
			val unwrapped = if (rawDest.startsWith("<") && rawDest.endsWith(">") && rawDest.length >= 2) {
				rawDest.substring(1, rawDest.length - 1).trim()
			} else {
				rawDest
			}
			if (isRenderableMarkdownImageDestination(unwrapped)) {
				flushParagraph()
				blocks += NativeMarkdownImage(alt = alt, destination = normalizeMarkdownImageDestination(unwrapped))
				index += 1
				continue
			}
		}
		if (index + 1 < lines.size && line.contains('|') && isNativeMarkdownTableSeparator(lines[index + 1])) {
			val headers = splitNativeMarkdownTableRow(line)
			if (headers.isNotEmpty()) {
				flushParagraph()
				val rows = ArrayList<List<List<NativeMarkdownInline>>>()
				index += 2
				while (index < lines.size && lines[index].isNotBlank() && lines[index].contains('|')) {
					val cells = splitNativeMarkdownTableRow(lines[index])
					val normalized = List(headers.size) { cellIndex ->
						parseNativeMarkdownInline(cells.getOrElse(cellIndex) { "" })
					}
					rows += normalized
					index += 1
				}
				blocks += NativeMarkdownTable(
					headers.map { parseNativeMarkdownInline(it) },
					rows,
				)
				continue
			}
		}
		if (UNORDERED_LIST_PATTERN.matches(line) || ORDERED_LIST_PATTERN.matches(line)) {
			flushParagraph()
			val ordered = ORDERED_LIST_PATTERN.matches(line)
			val items = ArrayList<List<NativeMarkdownInline>>()
			while (index < lines.size) {
				val match = if (ordered) ORDERED_LIST_PATTERN.matchEntire(lines[index]) else UNORDERED_LIST_PATTERN.matchEntire(lines[index])
				if (match == null) break
				items += parseNativeMarkdownInline(match.groupValues[1])
				index += 1
			}
			blocks += NativeMarkdownList(ordered, items)
			continue
		}
		if (QUOTE_PATTERN.matches(line)) {
			flushParagraph()
			val quote = StringBuilder()
			while (index < lines.size) {
				val match = QUOTE_PATTERN.matchEntire(lines[index]) ?: break
				if (quote.isNotEmpty()) quote.append('\n')
				quote.append(match.groupValues[1])
				index += 1
			}
			blocks += NativeMarkdownQuote(parseNativeMarkdownInline(quote.toString()))
			continue
		}
		if (line.isBlank()) {
			flushParagraph()
			index += 1
			continue
		}
		if (paragraph.isNotEmpty()) paragraph.append('\n')
		paragraph.append(line)
		index += 1
	}
	flushParagraph()
	return blocks
}

fun parseNativeMarkdownInline(source: String): List<NativeMarkdownInline> =
	parseInlineRange(source, NativeMarkdownInline(""))

private fun parseInlineRange(source: String, initialStyle: NativeMarkdownInline): List<NativeMarkdownInline> {
	val output = ArrayList<NativeMarkdownInline>()
	val plain = StringBuilder()
	fun style() = initialStyle.copy(text = "")
	fun emit(text: String, style: NativeMarkdownInline) {
		if (text.isEmpty()) return
		val previous = output.lastOrNull()
		if (previous != null && previous.copy(text = "") == style.copy(text = "")) {
			output[output.lastIndex] = previous.copy(text = previous.text + text)
		} else {
			output += style.copy(text = text)
		}
	}
	fun flush() {
		emit(plain.toString(), style())
		plain.clear()
	}
	var index = 0
	while (index < source.length) {
		val char = source[index]
		if (char == '\\' && index + 1 < source.length && ESCAPABLE.contains(source[index + 1])) {
			plain.append(source[index + 1])
			index += 2
			continue
		}
		if (char == '`') {
			val run = source.countRun(index, '`')
			val marker = "`".repeat(run)
			val closing = source.indexOf(marker, index + run)
			if (closing >= 0) {
				flush()
				var code = source.substring(index + run, closing)
				if (code.length >= 2 && code.startsWith(' ') && code.endsWith(' ') && code.any { it != ' ' }) {
					code = code.substring(1, code.lastIndex)
				}
				emit(code, style().copy(code = true))
				index = closing + run
				continue
			}
		}
		if (char == '!' && index + 1 < source.length && source[index + 1] == '[') {
			// Do not fetch Markdown images. Preserve alt text; timeline attachment DTOs own images.
			val altEnd = findUnescaped(source, "](", index + 2)
			if (altEnd >= 0) {
				val destinationEnd = source.indexOf(')', altEnd + 2)
				if (destinationEnd >= 0) {
					plain.append(source.substring(index + 2, altEnd))
					index = destinationEnd + 1
					continue
				}
			}
		}
		if (char == '[') {
			val labelEnd = findUnescaped(source, "](", index + 1)
			if (labelEnd >= 0) {
				val destinationEnd = source.indexOf(')', labelEnd + 2)
				if (destinationEnd >= 0) {
					val rawDest = source.substring(labelEnd + 2, destinationEnd).trim()
					val unwrapped = if (rawDest.startsWith("<") && rawDest.endsWith(">") && rawDest.length >= 2) {
						rawDest.substring(1, rawDest.length - 1).trim()
					} else {
						rawDest
					}
					val destination = safeNativeMarkdownLink(unwrapped)
					if (destination != null) {
						flush()
						val nested = parseInlineRange(source.substring(index + 1, labelEnd), style().copy(link = destination))
						output += nested
						index = destinationEnd + 1
						continue
					}
					if (unwrapped.isNotEmpty() && unwrapped.length <= 512 && unwrapped.none { it.isISOControl() }) {
						flush()
						val labelText = source.substring(index + 1, labelEnd).trim('`')
						if (labelText.isNotEmpty()) {
							output += NativeMarkdownInline(text = labelText, code = true)
							index = destinationEnd + 1
							continue
						}
					}
				}
			}
		}
		val token = INLINE_TOKENS.firstOrNull { source.startsWith(it, index) && (it != "_" || underscoreAllowed(source, index)) }
		if (token != null) {
			val closing = findInlineClosing(source, token, index + token.length)
			if (closing > index + token.length) {
				flush()
				val nestedStyle = when (token) {
					"***", "___" -> style().copy(bold = true, italic = true)
					"**", "__" -> style().copy(bold = true)
					"~~" -> style().copy(strike = true)
					else -> style().copy(italic = true)
				}
				output += parseInlineRange(source.substring(index + token.length, closing), nestedStyle)
				index = closing + token.length
				continue
			}
		}
		plain.append(char)
		index += 1
	}
	flush()
	return output
}

private fun findInlineClosing(source: String, token: String, start: Int): Int {
	var index = start
	while (index <= source.length - token.length) {
		val found = source.indexOf(token, index)
		if (found < 0) return -1
		if (found > 0 && source[found - 1] == '\\') {
			index = found + token.length
			continue
		}
		if (token == "_" && !underscoreAllowed(source, found)) {
			index = found + 1
			continue
		}
		return found
	}
	return -1
}

private fun underscoreAllowed(source: String, index: Int): Boolean {
	val before = source.getOrNull(index - 1)
	val after = source.getOrNull(index + 1)
	return (before == null || !before.isLetterOrDigit()) || (after == null || !after.isLetterOrDigit())
}

private fun findUnescaped(source: String, needle: String, start: Int): Int {
	var index = start
	while (index < source.length) {
		val found = source.indexOf(needle, index)
		if (found < 0) return -1
		if (found == 0 || source[found - 1] != '\\') return found
		index = found + needle.length
	}
	return -1
}

private fun safeNativeMarkdownLink(raw: String): String? {
	if (raw.isEmpty() || raw.length > 2048 || raw.any { it.isISOControl() || it.isWhitespace() }) return null
	return try {
		val uri = URI(raw)
		if ((uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)) && !uri.host.isNullOrBlank()) raw else null
	} catch (_: Exception) {
		null
	}
}

private fun normalizeMarkdownImageDestination(raw: String): String {
	val noScheme = if (raw.startsWith("file://", ignoreCase = true)) raw.substring(7) else raw
	return if (SLASH_WINDOWS_ABS_PATH_PATTERN.containsMatchIn(noScheme)) noScheme.substring(1) else noScheme
}

private fun isRenderableMarkdownImageDestination(raw: String): Boolean {
	if (raw.isEmpty() || raw.length > 2048 || raw.any { it.isISOControl() }) return false
	val normalized = normalizeMarkdownImageDestination(raw)
	if (WINDOWS_ABS_PATH_PATTERN.containsMatchIn(normalized)) return true
	if (normalized.startsWith("/") && !normalized.startsWith("//")) return true
	return safeNativeMarkdownLink(normalized) != null
}

private fun splitNativeMarkdownTableRow(line: String): List<String> {
	val value = line.trim().removePrefix("|").removeSuffix("|")
	val cells = ArrayList<String>()
	val cell = StringBuilder()
	var escaped = false
	for (char in value) {
		if (escaped) {
			cell.append(char)
			escaped = false
		} else if (char == '\\') {
			escaped = true
		} else if (char == '|') {
			cells += cell.toString().trim()
			cell.clear()
		} else {
			cell.append(char)
		}
	}
	if (escaped) cell.append('\\')
	cells += cell.toString().trim()
	return cells
}

private fun isNativeMarkdownTableSeparator(line: String): Boolean {
	val cells = splitNativeMarkdownTableRow(line)
	return cells.isNotEmpty() && cells.all { TABLE_SEPARATOR_CELL.matches(it) }
}

private fun String.countRun(start: Int, char: Char): Int {
	var end = start
	while (end < length && this[end] == char) end += 1
	return end - start
}

private val FENCE_PATTERN = Regex("^ {0,3}(```+|~~~+)(.*)$")
private val HEADING_PATTERN = Regex("^ {0,3}(#{1,6})\\s+(.+?)\\s*#*\\s*$")
private val HR_PATTERN = Regex("""^ {0,3}(?:-{3,}|\*{3,}|_{3,})\s*$""")
private val STANDALONE_IMAGE_PATTERN = Regex("""^!\[([^\]]*)]\(([^)]+)\)$""")
private val WINDOWS_ABS_PATH_PATTERN = Regex("""^[A-Za-z]:[/\\]""")
private val SLASH_WINDOWS_ABS_PATH_PATTERN = Regex("""^/[A-Za-z]:[/\\]""")
private val UNORDERED_LIST_PATTERN = Regex("^\\s*[-*+]\\s+(.+)$")
private val ORDERED_LIST_PATTERN = Regex("^\\s*\\d+[.)]\\s+(.+)$")
private val QUOTE_PATTERN = Regex("^\\s*>\\s?(.*)$")
private val TABLE_SEPARATOR_CELL = Regex("^:?-{3,}:?$")
private val INLINE_TOKENS = listOf("***", "___", "**", "__", "~~", "*", "_")
private const val ESCAPABLE = "\\`*{}[]()#+-.!_>~|"
