package top.d1studio.dshremote.nativeui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import top.d1studio.dshremote.designsystem.DshTerminalCell
import top.d1studio.dshremote.designsystem.DshTerminalLine
import top.d1studio.dshremote.designsystem.DshTerminalSnapshot
import top.d1studio.dshremote.designsystem.dshAnsiArgbToColor

/**
 * Full pure-Kotlin VT100/xterm screen & scrollback emulator for DSH-Remote's Plan B remote terminal.
 * Handles:
 * - East Asian Wide / CJK / Fullwidth double-column cells (width=2 + continuation cell) & combining marks (width=0)
 * - Surrogate pairs (emoji / supplementary Unicode)
 * - Windows ConPTY & `@xterm/addon-serialize` CSI/ESC/OSC/DCS sequences
 * - `ESC (`/`ESC )`/`ESC *`/`ESC +` charset designation (never leaks `'B'`/`'0'`)
 * - `CSI A/B/C/D/E/F/G/'/H/f/d/J/K/X/@/P/L/M/S/T/r/s/u/b/m`
 * - `ESC 7`/`8`, `ESC D`, `ESC E`, `ESC M` (RI), `ESC c` (RIS)
 * - DEC private modes: `?25h/?25l` cursor visibility, `?1h/?1l` app cursor keys,
 *   `?7h/?7l` autowrap, `?2004h/?2004l` bracketed paste, `?1049h/?1049l`/`?47`/`?1047` alt screen
 * - Full SGR: bold, italic, underline, inverse, 16-color/256-color/truecolor fg & bg
 * - Dynamic `resize(newCols, newRows)` preserving screen content & scrollback
 */
internal class NativeAnsiTerminalBuffer(
	cols: Int = 80,
	rows: Int = 24,
	private val maxScrollback: Int = 1000,
) {
	var cols: Int = cols.coerceIn(2, 500)
		private set
	var rows: Int = rows.coerceIn(1, 200)
		private set

	var cursorRow: Int = 0
		private set
	var cursorCol: Int = 0
		private set
	var cursorVisible: Boolean = true
		private set
	var applicationCursorKeys: Boolean = false
		private set
	var bracketedPasteMode: Boolean = false
		private set
	var windowTitle: String = ""
		private set

	private var autoWrap: Boolean = true
	private var pendingWrap: Boolean = false
	private var scrollTop: Int = 0
	private var scrollBottom: Int = this.rows - 1
	private var lastPrintedText: String = " "
	private var lastPrintedWidth: Int = 1

	private data class Cell(
		val text: String = " ",
		val width: Int = 1,
		val fgArgb: Int = 0,
		val bgArgb: Int = 0,
		val bold: Boolean = false,
		val italic: Boolean = false,
		val underline: Boolean = false,
		val inverse: Boolean = false,
		val continuation: Boolean = false,
	)

	private var screen = Array(this.rows) { Array(this.cols) { Cell() } }
	private var altScreen: Array<Array<Cell>>? = null
	private var altCursorRow = 0
	private var altCursorCol = 0
	private var altSavedFg = 0
	private var altSavedBg = 0
	private var altSavedBold = false
	private var altSavedItalic = false
	private var altSavedUnderline = false
	private var altSavedInverse = false
	private var altSavedWrap = true

	private var savedCursorRow = 0
	private var savedCursorCol = 0
	private var savedFg = 0
	private var savedBg = 0
	private var savedBold = false
	private var savedItalic = false
	private var savedUnderline = false
	private var savedInverse = false

	private val scrollback = ArrayDeque<Array<Cell>>()

	private var curFgArgb = 0
	private var curBgArgb = 0
	private var curBold = false
	private var curItalic = false
	private var curUnderline = false
	private var curInverse = false

	private var parseState = ParseState.NORMAL
	private val csiBuf = StringBuilder()
	private val oscBuf = StringBuilder()
	private var oscEscPending = false

	private enum class ParseState { NORMAL, ESC, CHARSET, CSI, OSC, STR_IGNORE }

	val scrollbackCount: Int
		get() = if (altScreen != null) 0 else scrollback.size

	val isAlternateScreen: Boolean
		get() = altScreen != null

	fun resetAndLoad(text: String) {
		resetState()
		// `@xterm/addon-serialize` emits `\r\n`, while plain snapshot fixtures may emit bare `\n`.
		val normalized = if (text.contains('\r')) text else text.replace("\n", "\r\n")
		append(normalized)
	}

	private fun resetState() {
		screen = Array(rows) { Array(cols) { Cell() } }
		altScreen = null
		scrollback.clear()
		cursorRow = 0
		cursorCol = 0
		cursorVisible = true
		applicationCursorKeys = false
		bracketedPasteMode = false
		autoWrap = true
		pendingWrap = false
		scrollTop = 0
		scrollBottom = rows - 1
		savedCursorRow = 0
		savedCursorCol = 0
		curFgArgb = 0
		curBgArgb = 0
		curBold = false
		curItalic = false
		curUnderline = false
		curInverse = false
		parseState = ParseState.NORMAL
		csiBuf.clear()
		oscBuf.clear()
		oscEscPending = false
		lastPrintedText = " "
		lastPrintedWidth = 1
	}

	fun resize(newCols: Int, newRows: Int) {
		val targetCols = newCols.coerceIn(2, 500)
		val targetRows = newRows.coerceIn(1, 200)
		if (targetCols == cols && targetRows == rows) return

		val oldScreen = screen
		val oldRows = rows
		val oldCols = cols

		val resized = Array(targetRows) { Array(targetCols) { Cell() } }
		// Anchor bottom content if shrinking vertically on primary screen, top-left on alt screen.
		val rowOffset = if (altScreen == null && targetRows < oldRows) {
			(cursorRow - targetRows + 1).coerceAtLeast(0).coerceAtMost(oldRows - targetRows)
		} else {
			0
		}
		if (altScreen == null && rowOffset > 0) {
			for (r in 0 until rowOffset) pushScrollback(oldScreen[r])
		}
		val copyRows = minOf(targetRows, oldRows - rowOffset)
		for (r in 0 until copyRows) {
			val srcRow = oldScreen[r + rowOffset]
			val dstRow = resized[r]
			val copyCols = minOf(targetCols, oldCols)
			for (c in 0 until copyCols) {
				val cell = srcRow[c]
				if (cell.width == 2 && c == targetCols - 1) {
					dstRow[c] = Cell()
				} else if (cell.continuation && c == 0) {
					dstRow[c] = Cell()
				} else {
					dstRow[c] = cell
				}
			}
		}

		screen = resized
		cols = targetCols
		rows = targetRows
		cursorRow = (cursorRow - rowOffset).coerceIn(0, rows - 1)
		cursorCol = cursorCol.coerceIn(0, cols - 1)
		scrollTop = 0
		scrollBottom = rows - 1
		pendingWrap = false
		savedCursorRow = savedCursorRow.coerceIn(0, rows - 1)
		savedCursorCol = savedCursorCol.coerceIn(0, cols - 1)
	}

	fun append(data: String) {
		var i = 0
		val len = data.length
		while (i < len) {
			val cp = data.codePointAt(i)
			val charCount = Character.charCount(cp)
			when (parseState) {
				ParseState.NORMAL -> handleNormalCodePoint(cp)
				ParseState.ESC -> handleEscChar(data[i])
				ParseState.CHARSET -> parseState = ParseState.NORMAL
				ParseState.CSI -> handleCsiChar(data[i])
				ParseState.OSC -> handleOscChar(data[i])
				ParseState.STR_IGNORE -> handleStrIgnoreChar(data[i])
			}
			i += charCount
		}
	}

	private fun handleNormalCodePoint(cp: Int) {
		when (cp) {
			0x1B -> parseState = ParseState.ESC
			0x0D -> { // CR
				cursorCol = 0
				pendingWrap = false
			}
			0x0A, 0x0B, 0x0C -> { // LF / VT / FF
				pendingWrap = false
				lineFeed()
			}
			0x08 -> { // BS
				pendingWrap = false
				if (cursorCol > 0) cursorCol -= 1
			}
			0x09 -> { // TAB
				pendingWrap = false
				val nextStop = ((cursorCol / 8) + 1) * 8
				cursorCol = nextStop.coerceAtMost(cols - 1)
			}
			0x07, 0x00, 0x0E, 0x0F -> { /* bell / nul / shift */ }
			else -> {
				if (cp >= 0x20 && cp != 0x7F && cp !in 0x80..0x9F) {
					val w = charDisplayWidth(cp)
					if (w == 0) {
						appendCombiningMark(String(Character.toChars(cp)))
					} else {
						val s = String(Character.toChars(cp))
						putPrintable(s, w)
						lastPrintedText = s
						lastPrintedWidth = w
					}
				}
			}
		}
	}

	private fun handleEscChar(ch: Char) {
		when (ch) {
			'[' -> {
				csiBuf.clear()
				parseState = ParseState.CSI
			}
			']' -> {
				oscBuf.clear()
				oscEscPending = false
				parseState = ParseState.OSC
			}
			'P', 'X', '^', '_' -> {
				oscEscPending = false
				parseState = ParseState.STR_IGNORE
			}
			'(', ')', '*', '+' -> parseState = ParseState.CHARSET
			'7' -> {
				saveCursor()
				parseState = ParseState.NORMAL
			}
			'8' -> {
				restoreCursor()
				parseState = ParseState.NORMAL
			}
			'D' -> { // IND
				pendingWrap = false
				lineFeed()
				parseState = ParseState.NORMAL
			}
			'E' -> { // NEL
				pendingWrap = false
				cursorCol = 0
				lineFeed()
				parseState = ParseState.NORMAL
			}
			'M' -> { // RI
				pendingWrap = false
				reverseIndex()
				parseState = ParseState.NORMAL
			}
			'c' -> { // RIS
				resetState()
			}
			else -> parseState = ParseState.NORMAL
		}
	}

	private fun handleOscChar(ch: Char) {
		if (ch == '\u0007') {
			commitOsc()
			parseState = ParseState.NORMAL
			oscEscPending = false
			return
		}
		if (oscEscPending && ch == '\\') {
			if (oscBuf.isNotEmpty() && oscBuf[oscBuf.lastIndex] == '\u001b') {
				oscBuf.deleteCharAt(oscBuf.lastIndex)
			}
			commitOsc()
			parseState = ParseState.NORMAL
			oscEscPending = false
			return
		}
		oscEscPending = (ch == '\u001b')
		if (oscBuf.length < 512) oscBuf.append(ch)
	}

	private fun commitOsc() {
		val text = oscBuf.toString()
		val semi = text.indexOf(';')
		if (semi > 0) {
			val code = text.substring(0, semi)
			if (code == "0" || code == "2") {
				windowTitle = text.substring(semi + 1).trim().take(120)
			}
		}
		oscBuf.clear()
	}

	private fun handleStrIgnoreChar(ch: Char) {
		if (ch == '\u0007') {
			parseState = ParseState.NORMAL
			oscEscPending = false
			return
		}
		if (oscEscPending && ch == '\\') {
			parseState = ParseState.NORMAL
			oscEscPending = false
			return
		}
		oscEscPending = (ch == '\u001b')
	}

	private fun handleCsiChar(ch: Char) {
		if (ch.code in 0x40..0x7E) {
			executeCsi(csiBuf.toString(), ch)
			csiBuf.clear()
			parseState = ParseState.NORMAL
		} else if (csiBuf.length < 64) {
			csiBuf.append(ch)
		}
	}

	private fun executeCsi(rawParams: String, cmd: Char) {
		val isPrivate = rawParams.startsWith("?")
		val isSecondary = rawParams.startsWith(">") || rawParams.startsWith("=") || rawParams.startsWith("!")
		if (isSecondary) return
		val paramBody = if (isPrivate) rawParams.drop(1) else rawParams
		val params = if (paramBody.isEmpty()) emptyList() else paramBody.split(';').map { it.toIntOrNull() ?: 0 }
		val p0 = params.getOrNull(0) ?: 0
		val p1 = params.getOrNull(1) ?: 0

		if (isPrivate) {
			when (cmd) {
				'h' -> params.forEach { setDecPrivateMode(it, true) }
				'l' -> params.forEach { setDecPrivateMode(it, false) }
			}
			return
		}

		when (cmd) {
			'A' -> { // CUU
				pendingWrap = false
				cursorRow = (cursorRow - p0.coerceAtLeast(1)).coerceAtLeast(0)
			}
			'B' -> { // CUD
				pendingWrap = false
				cursorRow = (cursorRow + p0.coerceAtLeast(1)).coerceAtMost(rows - 1)
			}
			'C' -> { // CUF
				pendingWrap = false
				cursorCol = (cursorCol + p0.coerceAtLeast(1)).coerceAtMost(cols - 1)
			}
			'D' -> { // CUB
				pendingWrap = false
				cursorCol = (cursorCol - p0.coerceAtLeast(1)).coerceAtLeast(0)
			}
			'E' -> { // CNL
				pendingWrap = false
				cursorRow = (cursorRow + p0.coerceAtLeast(1)).coerceAtMost(rows - 1)
				cursorCol = 0
			}
			'F' -> { // CPL
				pendingWrap = false
				cursorRow = (cursorRow - p0.coerceAtLeast(1)).coerceAtLeast(0)
				cursorCol = 0
			}
			'G', '`' -> { // CHA / HPA
				pendingWrap = false
				cursorCol = (p0.coerceAtLeast(1) - 1).coerceIn(0, cols - 1)
			}
			'd' -> { // VPA
				pendingWrap = false
				cursorRow = (p0.coerceAtLeast(1) - 1).coerceIn(0, rows - 1)
			}
			'H', 'f' -> { // CUP / HVP
				pendingWrap = false
				cursorRow = (p0.coerceAtLeast(1) - 1).coerceIn(0, rows - 1)
				cursorCol = (p1.coerceAtLeast(1) - 1).coerceIn(0, cols - 1)
			}
			'J' -> eraseDisplay(p0)
			'K' -> eraseLine(p0)
			'X' -> eraseChars(p0.coerceAtLeast(1))
			'@' -> insertChars(p0.coerceAtLeast(1))
			'P' -> deleteChars(p0.coerceAtLeast(1))
			'L' -> insertLines(p0.coerceAtLeast(1))
			'M' -> deleteLines(p0.coerceAtLeast(1))
			'S' -> scrollUpRegion(p0.coerceAtLeast(1), scrollTop, scrollBottom, recordScrollback = altScreen == null && scrollTop == 0)
			'T' -> scrollDownRegion(p0.coerceAtLeast(1), scrollTop, scrollBottom)
			'r' -> { // DECSTBM
				val top = (if (p0 <= 0) 1 else p0) - 1
				val bottom = (if (p1 <= 0) rows else p1) - 1
				if (top in 0 until bottom && bottom < rows) {
					scrollTop = top
					scrollBottom = bottom
				} else {
					scrollTop = 0
					scrollBottom = rows - 1
				}
				cursorRow = 0
				cursorCol = 0
				pendingWrap = false
			}
			'b' -> { // REP
				val count = p0.coerceIn(1, 512)
				repeat(count) { putPrintable(lastPrintedText, lastPrintedWidth) }
			}
			'm' -> applySgr(if (params.isEmpty()) listOf(0) else params)
			's' -> saveCursor()
			'u' -> restoreCursor()
		}
	}

	private fun setDecPrivateMode(mode: Int, enabled: Boolean) {
		when (mode) {
			1 -> applicationCursorKeys = enabled
			7 -> autoWrap = enabled
			25 -> cursorVisible = enabled
			2004 -> bracketedPasteMode = enabled
			47, 1047, 1049 -> {
				if (enabled && altScreen == null) {
					if (mode == 1049) {
						altCursorRow = cursorRow
						altCursorCol = cursorCol
						altSavedFg = curFgArgb
						altSavedBg = curBgArgb
						altSavedBold = curBold
						altSavedItalic = curItalic
						altSavedUnderline = curUnderline
						altSavedInverse = curInverse
						altSavedWrap = autoWrap
					}
					altScreen = screen
					screen = Array(rows) { Array(cols) { Cell() } }
					cursorRow = 0
					cursorCol = 0
					scrollTop = 0
					scrollBottom = rows - 1
					pendingWrap = false
				} else if (!enabled && altScreen != null) {
					screen = altScreen!!
					altScreen = null
					if (mode == 1049) {
						cursorRow = altCursorRow.coerceIn(0, rows - 1)
						cursorCol = altCursorCol.coerceIn(0, cols - 1)
						curFgArgb = altSavedFg
						curBgArgb = altSavedBg
						curBold = altSavedBold
						curItalic = altSavedItalic
						curUnderline = altSavedUnderline
						curInverse = altSavedInverse
						autoWrap = altSavedWrap
					}
					scrollTop = 0
					scrollBottom = rows - 1
					pendingWrap = false
				}
			}
		}
	}

	private fun saveCursor() {
		savedCursorRow = cursorRow
		savedCursorCol = cursorCol
		savedFg = curFgArgb
		savedBg = curBgArgb
		savedBold = curBold
		savedItalic = curItalic
		savedUnderline = curUnderline
		savedInverse = curInverse
	}

	private fun restoreCursor() {
		cursorRow = savedCursorRow.coerceIn(0, rows - 1)
		cursorCol = savedCursorCol.coerceIn(0, cols - 1)
		curFgArgb = savedFg
		curBgArgb = savedBg
		curBold = savedBold
		curItalic = savedItalic
		curUnderline = savedUnderline
		curInverse = savedInverse
		pendingWrap = false
	}

	private fun blankCell(): Cell = Cell(bgArgb = curBgArgb)

	private fun clearWidePartner(row: Array<Cell>, col: Int) {
		if (col !in 0 until cols) return
		val existing = row[col]
		if (existing.continuation && col > 0) {
			row[col - 1] = Cell()
		} else if (existing.width == 2 && col + 1 < cols) {
			row[col + 1] = Cell()
		}
	}

	private fun eraseDisplay(mode: Int) {
		when (mode) {
			2 -> {
				for (r in 0 until rows) {
					for (c in 0 until cols) screen[r][c] = blankCell()
				}
			}
			3 -> {
				for (r in 0 until rows) {
					for (c in 0 until cols) screen[r][c] = blankCell()
				}
				if (altScreen == null) scrollback.clear()
			}
			0 -> {
				eraseLine(0)
				for (r in (cursorRow + 1) until rows) {
					for (c in 0 until cols) screen[r][c] = blankCell()
				}
			}
			1 -> {
				eraseLine(1)
				for (r in 0 until cursorRow) {
					for (c in 0 until cols) screen[r][c] = blankCell()
				}
			}
		}
	}

	private fun eraseLine(mode: Int) {
		val row = screen[cursorRow]
		when (mode) {
			0 -> {
				if (cursorCol in 0 until cols) clearWidePartner(row, cursorCol)
				for (c in cursorCol until cols) row[c] = blankCell()
			}
			1 -> {
				val end = cursorCol.coerceAtMost(cols - 1)
				if (end in 0 until cols) clearWidePartner(row, end)
				for (c in 0..end) row[c] = blankCell()
			}
			2 -> for (c in 0 until cols) row[c] = blankCell()
		}
	}

	private fun eraseChars(count: Int) {
		val row = screen[cursorRow]
		val end = (cursorCol + count).coerceAtMost(cols)
		if (cursorCol in 0 until cols) clearWidePartner(row, cursorCol)
		if (end - 1 in 0 until cols) clearWidePartner(row, end - 1)
		for (c in cursorCol until end) row[c] = blankCell()
	}

	private fun insertChars(count: Int) {
		val row = screen[cursorRow]
		val n = count.coerceAtMost(cols - cursorCol)
		if (n <= 0) return
		clearWidePartner(row, cursorCol)
		for (c in cols - 1 downTo cursorCol + n) {
			row[c] = row[c - n]
		}
		for (c in cursorCol until (cursorCol + n).coerceAtMost(cols)) {
			row[c] = blankCell()
		}
		if (row[cols - 1].width == 2) row[cols - 1] = Cell()
	}

	private fun deleteChars(count: Int) {
		val row = screen[cursorRow]
		val n = count.coerceAtMost(cols - cursorCol)
		if (n <= 0) return
		clearWidePartner(row, cursorCol)
		for (c in cursorCol until cols - n) {
			row[c] = row[c + n]
		}
		for (c in (cols - n).coerceAtLeast(cursorCol) until cols) {
			row[c] = blankCell()
		}
		if (row[cursorCol].continuation) row[cursorCol] = Cell()
	}

	private fun insertLines(count: Int) {
		if (cursorRow !in scrollTop..scrollBottom) return
		scrollDownRegion(count, cursorRow, scrollBottom)
	}

	private fun deleteLines(count: Int) {
		if (cursorRow !in scrollTop..scrollBottom) return
		scrollUpRegion(count, cursorRow, scrollBottom, recordScrollback = false)
	}

	private fun scrollUpRegion(count: Int, top: Int, bottom: Int, recordScrollback: Boolean) {
		val regionHeight = bottom - top + 1
		if (regionHeight <= 0) return
		val n = count.coerceAtMost(regionHeight)
		repeat(n) {
			if (recordScrollback && top == 0) pushScrollback(screen[0])
			for (r in top until bottom) screen[r] = screen[r + 1]
			screen[bottom] = Array(cols) { blankCell() }
		}
	}

	private fun scrollDownRegion(count: Int, top: Int, bottom: Int) {
		val regionHeight = bottom - top + 1
		if (regionHeight <= 0) return
		val n = count.coerceAtMost(regionHeight)
		repeat(n) {
			for (r in bottom downTo top + 1) screen[r] = screen[r - 1]
			screen[top] = Array(cols) { blankCell() }
		}
	}

	private fun pushScrollback(evicted: Array<Cell>) {
		if (scrollback.size >= maxScrollback) scrollback.removeFirst()
		scrollback.addLast(evicted)
	}

	private fun applySgr(params: List<Int>) {
		var i = 0
		while (i < params.size) {
			when (val code = params[i]) {
				0 -> {
					curFgArgb = 0
					curBgArgb = 0
					curBold = false
					curItalic = false
					curUnderline = false
					curInverse = false
				}
				1 -> curBold = true
				3 -> curItalic = true
				4 -> curUnderline = true
				7 -> curInverse = true
				22 -> curBold = false
				23 -> curItalic = false
				24 -> curUnderline = false
				27 -> curInverse = false
				39 -> curFgArgb = 0
				49 -> curBgArgb = 0
				in 30..37 -> curFgArgb = ansi16Token(code - 30)
				in 90..97 -> curFgArgb = ansi16Token(code - 90 + 8)
				in 40..47 -> curBgArgb = ansi16Token(code - 40)
				in 100..107 -> curBgArgb = ansi16Token(code - 100 + 8)
				38 -> {
					val mode = params.getOrNull(i + 1)
					if (mode == 5 && i + 2 < params.size) {
						curFgArgb = ansi256Color(params[i + 2].coerceIn(0, 255))
						i += 2
					} else if (mode == 2 && i + 4 < params.size) {
						curFgArgb = packRgb(
							params[i + 2].coerceIn(0, 255),
							params[i + 3].coerceIn(0, 255),
							params[i + 4].coerceIn(0, 255),
						)
						i += 4
					}
				}
				48 -> {
					val mode = params.getOrNull(i + 1)
					if (mode == 5 && i + 2 < params.size) {
						curBgArgb = ansi256Color(params[i + 2].coerceIn(0, 255))
						i += 2
					} else if (mode == 2 && i + 4 < params.size) {
						curBgArgb = packRgb(
							params[i + 2].coerceIn(0, 255),
							params[i + 3].coerceIn(0, 255),
							params[i + 4].coerceIn(0, 255),
						)
						i += 4
					}
				}
			}
			i += 1
		}
	}

	private fun appendCombiningMark(mark: String) {
		val targetCol = if (pendingWrap) cursorCol else (cursorCol - 1).coerceAtLeast(0)
		val row = screen[cursorRow]
		val idx = if (row[targetCol].continuation && targetCol > 0) targetCol - 1 else targetCol
		val existing = row[idx]
		if (!existing.continuation && existing.text.length < 8) {
			row[idx] = existing.copy(text = existing.text + mark)
		}
	}

	private fun putPrintable(text: String, width: Int) {
		if (pendingWrap && autoWrap) {
			cursorCol = 0
			pendingWrap = false
			lineFeed()
		}
		if (width == 2 && cursorCol >= cols - 1) {
			if (autoWrap) {
				screen[cursorRow][cursorCol] = Cell()
				cursorCol = 0
				pendingWrap = false
				lineFeed()
			} else {
				return
			}
		}
		val row = screen[cursorRow]
		clearWidePartner(row, cursorCol)
		if (width == 2 && cursorCol + 1 < cols) {
			clearWidePartner(row, cursorCol + 1)
		}
		row[cursorCol] = Cell(
			text = text,
			width = width,
			fgArgb = curFgArgb,
			bgArgb = curBgArgb,
			bold = curBold,
			italic = curItalic,
			underline = curUnderline,
			inverse = curInverse,
		)
		if (width == 2 && cursorCol + 1 < cols) {
			row[cursorCol + 1] = Cell(
				text = "",
				width = 0,
				fgArgb = curFgArgb,
				bgArgb = curBgArgb,
				bold = curBold,
				italic = curItalic,
				underline = curUnderline,
				inverse = curInverse,
				continuation = true,
			)
		}
		val nextCol = cursorCol + width
		if (nextCol >= cols) {
			cursorCol = cols - 1
			pendingWrap = autoWrap
		} else {
			cursorCol = nextCol
		}
	}

	private fun lineFeed() {
		if (cursorRow == scrollBottom) {
			scrollUpRegion(1, scrollTop, scrollBottom, recordScrollback = altScreen == null && scrollTop == 0)
		} else if (cursorRow < rows - 1) {
			cursorRow += 1
		}
	}

	private fun reverseIndex() {
		if (cursorRow == scrollTop) {
			scrollDownRegion(1, scrollTop, scrollBottom)
		} else if (cursorRow > 0) {
			cursorRow -= 1
		}
	}

	fun plainLines(): List<String> {
		val out = ArrayList<String>(scrollbackCount + rows)
		if (altScreen == null) {
			for (row in scrollback) out += cellsToPlainString(row)
		}
		var lastNonEmpty = -1
		for (r in rows - 1 downTo 0) {
			if (screen[r].any { !it.continuation && it.text != " " }) {
				lastNonEmpty = r
				break
			}
		}
		for (r in 0..lastNonEmpty.coerceAtLeast(0)) {
			out += cellsToPlainString(screen[r])
		}
		return out
	}

	fun renderAnnotatedLines(defaultFg: Color, isDark: Boolean = true): List<AnnotatedString> {
		val out = ArrayList<AnnotatedString>(scrollbackCount + rows)
		if (altScreen == null) {
			for (row in scrollback) out += cellsToAnnotated(row, defaultFg, isDark)
		}
		var lastNonEmpty = -1
		for (r in rows - 1 downTo 0) {
			if (screen[r].any { !it.continuation && it.text != " " }) {
				lastNonEmpty = r
				break
			}
		}
		for (r in 0..lastNonEmpty.coerceAtLeast(0)) {
			out += cellsToAnnotated(screen[r], defaultFg, isDark)
		}
		return out
	}

	/**
	 * Produces a strict column-indexed viewport snapshot for Canvas rendering.
	 * `scrollOffsetRows == 0` shows the live bottom screen with cursor; higher values scroll back.
	 */
	fun renderFrameSnapshot(scrollOffsetRows: Int = 0): DshTerminalSnapshot {
		val sbSize = if (altScreen == null) scrollback.size else 0
		val clampedOffset = scrollOffsetRows.coerceIn(0, sbSize)
		val lines = ArrayList<DshTerminalLine>(rows)
		for (r in 0 until rows) {
			val absIdx = sbSize + r - clampedOffset
			val srcRow = when {
				absIdx < 0 -> emptyArray()
				absIdx < sbSize -> scrollback[absIdx]
				absIdx - sbSize in 0 until rows -> screen[absIdx - sbSize]
				else -> emptyArray()
			}
			val cells = ArrayList<DshTerminalCell>(srcRow.size)
			for (c in srcRow.indices) {
				val cell = srcRow[c]
				if (cell.continuation) continue
				if (cell.text == " " && cell.fgArgb == 0 && cell.bgArgb == 0 && !cell.inverse && !cell.underline) continue
				cells += DshTerminalCell(
					col = c,
					text = cell.text,
					width = cell.width,
					fgCode = cell.fgArgb,
					bgCode = cell.bgArgb,
					bold = cell.bold,
					italic = cell.italic,
					underline = cell.underline,
					inverse = cell.inverse,
				)
			}
			lines += DshTerminalLine(cells)
		}
		return DshTerminalSnapshot(
			cols = cols,
			rows = rows,
			lines = lines,
			cursorRow = cursorRow + clampedOffset,
			cursorCol = cursorCol,
			cursorVisible = cursorVisible && clampedOffset == 0,
			scrollbackSize = sbSize,
			scrollOffset = clampedOffset,
			bracketedPaste = bracketedPasteMode,
		)
	}

	private fun cellsToPlainString(row: Array<Cell>): String {
		var end = row.size
		while (end > 0 && (row[end - 1].continuation || row[end - 1].text == " ")) end -= 1
		val sb = StringBuilder(end)
		for (i in 0 until end) {
			if (!row[i].continuation) sb.append(row[i].text)
		}
		return sb.toString()
	}

	private fun cellsToAnnotated(row: Array<Cell>, defaultFg: Color, isDark: Boolean): AnnotatedString {
		var end = row.size
		while (end > 0 && (row[end - 1].continuation || row[end - 1].text == " ")) end -= 1
		if (end == 0) return AnnotatedString("")
		return buildAnnotatedString {
			for (i in 0 until end) {
				val c = row[i]
				if (c.continuation) continue
				val fg = dshAnsiArgbToColor(c.fgArgb, defaultFg, isDark)
				pushStyle(
					SpanStyle(
						color = fg,
						fontWeight = if (c.bold) FontWeight.SemiBold else FontWeight.Normal,
						fontStyle = if (c.italic) FontStyle.Italic else FontStyle.Normal,
						textDecoration = if (c.underline) TextDecoration.Underline else TextDecoration.None,
					),
				)
				append(c.text)
				pop()
			}
		}
	}

	companion object {
		private fun packRgb(r: Int, g: Int, b: Int): Int =
			(0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

		// Encodes ANSI 0..15 indices with 0x01 tag so Canvas/theme resolves light vs dark palettes cleanly.
		private fun ansi16Token(idx: Int): Int = 0x01000000 or idx.coerceIn(0, 15)

		private fun ansi256Color(idx: Int): Int {
			if (idx < 16) return ansi16Token(idx)
			if (idx >= 232) {
				val v = (8 + (idx - 232) * 10).coerceIn(0, 255)
				return packRgb(v, v, v)
			}
			val n = idx - 16
			val r = n / 36
			val g = (n % 36) / 6
			val b = n % 6
			val levels = intArrayOf(0, 95, 135, 175, 215, 255)
			return packRgb(levels[r], levels[g], levels[b])
		}

		fun charDisplayWidth(cp: Int): Int {
			if (cp == 0) return 0
			val type = Character.getType(cp)
			if (type == Character.NON_SPACING_MARK.toInt() ||
				type == Character.ENCLOSING_MARK.toInt() ||
				type == Character.FORMAT.toInt()
			) {
				return 0
			}
			if (cp in 0x1100..0x115F ||
				cp in 0x2E80..0x303E ||
				cp in 0x3040..0xA4CF ||
				cp in 0xAC00..0xD7A3 ||
				cp in 0xF900..0xFAFF ||
				cp in 0xFE10..0xFE6F ||
				cp in 0xFF01..0xFF60 ||
				cp in 0xFFE0..0xFFE6 ||
				cp in 0x1F300..0x1FAFF ||
				cp in 0x20000..0x3FFFD
			) {
				return 2
			}
			return 1
		}
	}
}
