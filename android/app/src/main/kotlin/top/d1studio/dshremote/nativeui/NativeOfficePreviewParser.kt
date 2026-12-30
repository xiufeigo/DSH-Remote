package top.d1studio.dshremote.nativeui

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * Pure-JVM fallback preview extractor for OOXML Office files (.docx, .xlsx, .pptx)
 * when host-side `officeKit/render` PDF conversion is unavailable.
 */
object NativeOfficePreviewParser {
	private const val MAX_ENTRY_BYTES = 4 * 1024 * 1024
	private const val MAX_TOTAL_BYTES = 16 * 1024 * 1024
	private const val MAX_ENTRIES = 256
	private const val MAX_XLSX_ROWS = 200
	private const val MAX_XLSX_COLS = 24
	private const val MAX_OUTPUT_CHARS = 180_000

	fun extractMarkdown(extension: String, bytes: ByteArray): String? {
		if (bytes.isEmpty()) return null
		val ext = extension.lowercase(Locale.ROOT).trimStart('.')
		return when (ext) {
			"docx" -> extractDocx(bytes)
			"xlsx" -> extractXlsx(bytes)
			"pptx" -> extractPptx(bytes)
			else -> null
		}?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_OUTPUT_CHARS)
	}

	private fun unzipEntries(bytes: ByteArray, predicate: (String) -> Boolean): Map<String, ByteArray> {
		val out = LinkedHashMap<String, ByteArray>()
		var totalRead = 0
		var entryCount = 0
		val buffer = ByteArray(8192)
		ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
			while (entryCount < MAX_ENTRIES && totalRead < MAX_TOTAL_BYTES) {
				val entry = zis.nextEntry ?: break
				entryCount += 1
				val name = entry.name.replace('\\', '/')
				if (!entry.isDirectory && predicate(name)) {
					val baos = ByteArrayOutputStream()
					var entryRead = 0
					while (true) {
						val n = zis.read(buffer)
						if (n <= 0) break
						entryRead += n
						totalRead += n
						if (entryRead > MAX_ENTRY_BYTES || totalRead > MAX_TOTAL_BYTES) break
						baos.write(buffer, 0, n)
					}
					if (entryRead <= MAX_ENTRY_BYTES && totalRead <= MAX_TOTAL_BYTES) {
						out[name] = baos.toByteArray()
					}
				}
				zis.closeEntry()
			}
		}
		return out
	}

	private fun parseXml(bytes: ByteArray): Element? = runCatching {
		val factory = DocumentBuilderFactory.newInstance().apply {
			isNamespaceAware = false
			isExpandEntityReferences = false
			runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
			runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
			runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
			runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
		}
		factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes)).documentElement
	}.getOrNull()

	private fun localName(node: Node): String {
		val name = node.nodeName
		val colon = name.indexOf(':')
		return if (colon >= 0) name.substring(colon + 1) else name
	}

	private fun extractDocx(bytes: ByteArray): String? {
		val entries = unzipEntries(bytes) { it == "word/document.xml" }
		val docXml = entries["word/document.xml"] ?: return null
		val root = parseXml(docXml) ?: return null
		val body = directChildren(root, "body").firstOrNull() ?: return null
		val sb = StringBuilder()
		val children = body.childNodes
		for (i in 0 until children.length) {
			val node = children.item(i)
			if (node !is Element) continue
			when (localName(node)) {
				"p" -> {
					val line = extractWordParagraph(node).trim()
					if (line.isNotEmpty()) {
						val style = directChildren(node, "pPr").firstOrNull()
							?.let { directChildren(it, "pStyle").firstOrNull() }
							?.getAttribute("w:val")
							.orEmpty()
						val headingPrefix = when {
							style.equals("Heading1", ignoreCase = true) || style == "1" -> "# "
							style.equals("Heading2", ignoreCase = true) || style == "2" -> "## "
							style.equals("Heading3", ignoreCase = true) || style == "3" -> "### "
							else -> ""
						}
						sb.append(headingPrefix).append(line).append("\n\n")
					}
				}
				"tbl" -> {
					val rows = directChildren(node, "tr").map { tr ->
						directChildren(tr, "tc").map { tc ->
							directChildren(tc, "p").joinToString(" ") { extractWordParagraph(it).trim() }
								.replace("|", "\\|")
								.replace("\n", " ")
						}
					}.filter { it.isNotEmpty() }
					if (rows.isNotEmpty()) {
						appendMarkdownTable(sb, rows)
						sb.append('\n')
					}
				}
			}
			if (sb.length >= MAX_OUTPUT_CHARS) break
		}
		return sb.toString()
	}

	private fun extractWordParagraph(p: Element): String {
		val sb = StringBuilder()
		fun walk(node: Node) {
			val children = node.childNodes
			for (i in 0 until children.length) {
				val child = children.item(i)
				if (child !is Element) continue
				when (localName(child)) {
					"t" -> sb.append(child.textContent)
					"tab" -> sb.append('\t')
					"br", "cr" -> sb.append('\n')
					else -> walk(child)
				}
			}
		}
		walk(p)
		return sb.toString()
	}

	private fun extractXlsx(bytes: ByteArray): String? {
		val entries = unzipEntries(bytes) {
			it == "xl/workbook.xml" ||
				it == "xl/sharedStrings.xml" ||
				Regex("^xl/worksheets/sheet\\d+\\.xml$").matches(it)
		}
		val sharedStrings = entries["xl/sharedStrings.xml"]?.let(::parseXml)?.let { root ->
			directChildren(root, "si").map { si ->
				collectTextNodes(si, "t")
			}
		}.orEmpty()
		val sheetNames = entries["xl/workbook.xml"]?.let(::parseXml)?.let { root ->
			directChildren(root, "sheets").firstOrNull()?.let { sheets ->
				directChildren(sheets, "sheet").mapIndexed { idx, el ->
					el.getAttribute("name").ifBlank { "Sheet ${idx + 1}" }
				}
			}
		}.orEmpty()
		val sheetKeys = entries.keys
			.filter { it.startsWith("xl/worksheets/sheet") }
			.sortedBy { Regex("\\d+").find(it)?.value?.toIntOrNull() ?: Int.MAX_VALUE }
		if (sheetKeys.isEmpty()) return null
		val sb = StringBuilder()
		sheetKeys.forEachIndexed { idx, key ->
			val root = entries[key]?.let(::parseXml) ?: return@forEachIndexed
			val sheetData = directChildren(root, "sheetData").firstOrNull() ?: return@forEachIndexed
			val title = sheetNames.getOrNull(idx) ?: "Sheet ${idx + 1}"
			sb.append("### ").append(title).append("\n\n")
			val tableRows = ArrayList<List<String>>()
			val rows = directChildren(sheetData, "row")
			var maxCols = 0
			for (rIdx in 0 until minOf(rows.size, MAX_XLSX_ROWS)) {
				val rowEl = rows[rIdx]
				val cellMap = LinkedHashMap<Int, String>()
				var colCursor = 0
				for (cell in directChildren(rowEl, "c")) {
					val ref = cell.getAttribute("r")
					val colIdx = columnIndexFromRef(ref) ?: colCursor
					colCursor = colIdx + 1
					if (colIdx >= MAX_XLSX_COLS) continue
					val cellType = cell.getAttribute("t")
					val rawText = when (cellType) {
						"s" -> {
							val idxStr = directChildren(cell, "v").firstOrNull()?.textContent?.trim()
							idxStr?.toIntOrNull()?.let { sharedStrings.getOrNull(it) }.orEmpty()
						}
						"inlineStr" -> {
							directChildren(cell, "is").firstOrNull()?.let { collectTextNodes(it, "t") }.orEmpty()
						}
						else -> directChildren(cell, "v").firstOrNull()?.textContent.orEmpty()
					}.replace("|", "\\|").replace(Regex("\\s+"), " ").trim()
					cellMap[colIdx] = rawText
					if (colIdx + 1 > maxCols) maxCols = colIdx + 1
				}
				if (cellMap.isNotEmpty()) {
					val rowValues = (0 until maxCols.coerceAtMost(MAX_XLSX_COLS)).map { cellMap[it].orEmpty() }
					tableRows += rowValues
				}
			}
			if (tableRows.isNotEmpty()) {
				val normalizedCols = tableRows.maxOf { it.size }.coerceAtLeast(1)
				val normalizedRows = tableRows.map { r ->
					if (r.size >= normalizedCols) r.take(normalizedCols)
					else r + List(normalizedCols - r.size) { "" }
				}
				appendMarkdownTable(sb, normalizedRows)
				if (rows.size > MAX_XLSX_ROWS) {
					sb.append("\n（仅预览前 ").append(MAX_XLSX_ROWS).append(" 行，完整内容请下载查看）\n")
				}
			} else {
				sb.append("（空工作表）\n")
			}
			sb.append('\n')
			if (sb.length >= MAX_OUTPUT_CHARS) return sb.toString()
		}
		return sb.toString()
	}

	private fun extractPptx(bytes: ByteArray): String? {
		val entries = unzipEntries(bytes) {
			Regex("^ppt/slides/slide\\d+\\.xml$").matches(it)
		}
		val slideKeys = entries.keys.sortedBy { Regex("\\d+").find(it)?.value?.toIntOrNull() ?: Int.MAX_VALUE }
		if (slideKeys.isEmpty()) return null
		val sb = StringBuilder()
		slideKeys.forEachIndexed { idx, key ->
			val root = entries[key]?.let(::parseXml) ?: return@forEachIndexed
			val paragraphs = ArrayList<String>()
			collectElements(root, "p").forEach { p ->
				val text = collectTextNodes(p, "t").trim()
				if (text.isNotEmpty()) paragraphs += text
			}
			sb.append("### 幻灯片 ").append(idx + 1).append("\n\n")
			if (paragraphs.isEmpty()) {
				sb.append("（无文本内容）\n\n")
			} else {
				paragraphs.forEach { sb.append(it).append("\n\n") }
			}
			if (sb.length >= MAX_OUTPUT_CHARS) return sb.toString()
		}
		return sb.toString()
	}

	private fun appendMarkdownTable(sb: StringBuilder, rows: List<List<String>>) {
		val header = rows.first()
		val cols = header.size.coerceAtLeast(1)
		sb.append("| ").append(header.joinToString(" | ")).append(" |\n")
		sb.append("| ").append((0 until cols).joinToString(" | ") { "---" }).append(" |\n")
		for (i in 1 until rows.size) {
			sb.append("| ").append(rows[i].joinToString(" | ")).append(" |\n")
		}
	}

	private fun directChildren(parent: Element, targetLocalName: String): List<Element> {
		val out = ArrayList<Element>()
		val nodes = parent.childNodes
		for (i in 0 until nodes.length) {
			val n = nodes.item(i)
			if (n is Element && localName(n) == targetLocalName) out += n
		}
		return out
	}

	private fun collectElements(root: Element, targetLocalName: String): List<Element> {
		val out = ArrayList<Element>()
		fun walk(node: Node) {
			val nodes = node.childNodes
			for (i in 0 until nodes.length) {
				val n = nodes.item(i)
				if (n is Element) {
					if (localName(n) == targetLocalName) out += n
					else walk(n)
				}
			}
		}
		walk(root)
		return out
	}

	private fun collectTextNodes(root: Element, targetLocalName: String): String {
		val sb = StringBuilder()
		fun walk(node: Node) {
			val nodes = node.childNodes
			for (i in 0 until nodes.length) {
				val n = nodes.item(i)
				if (n is Element) {
					if (localName(n) == targetLocalName) sb.append(n.textContent)
					else walk(n)
				}
			}
		}
		walk(root)
		return sb.toString()
	}

	private fun columnIndexFromRef(ref: String): Int? {
		if (ref.isEmpty()) return null
		var col = 0
		var sawLetter = false
		for (ch in ref) {
			if (ch in 'A'..'Z') {
				col = col * 26 + (ch - 'A' + 1)
				sawLetter = true
			} else if (ch in 'a'..'z') {
				col = col * 26 + (ch - 'a' + 1)
				sawLetter = true
			} else {
				break
			}
		}
		return if (sawLetter) col - 1 else null
	}
}
