package com.xiufeigo.dshremote.nativeui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeAnsiTerminalBufferTest {
	@Test
	fun `handles carriage return overwrite erase line and SGR color spans`() {
		val buf = NativeAnsiTerminalBuffer(cols = 40, rows = 6)
		buf.append("hello\rworld\r\n")
		buf.append("\u001b[32mOK\u001b[0m done\u001b[K")
		val plain = buf.plainLines()
		assertEquals("world", plain[0])
		assertEquals("OK done", plain[1])
		val annotated = buf.renderAnnotatedLines(Color.White, isDark = true)
		assertTrue(annotated[1].spanStyles.size >= 2)
		assertEquals(Color(0xFF4ADE80), annotated[1].spanStyles.first().item.color)
	}

	@Test
	fun `resetAndLoad normalizes bare LF screen snapshots`() {
		val buf = NativeAnsiTerminalBuffer(cols = 40, rows = 6)
		buf.resetAndLoad("line1\nline2")
		val plain = buf.plainLines()
		assertEquals("line1", plain[0])
		assertEquals("line2", plain[1])
	}

	@Test
	fun `strips OSC window titles and supports CSI 2J clear`() {
		val buf = NativeAnsiTerminalBuffer(cols = 40, rows = 6)
		buf.append("\u001b]0;Terminal Title\u0007old text\u001b[2J\u001b[1;1Hnew")
		assertEquals("Terminal Title", buf.windowTitle)
		val plain = buf.plainLines()
		assertEquals("new", plain[0])
	}

	@Test
	fun `handles CJK double width columns for ConPTY absolute cursor positioning`() {
		val buf = NativeAnsiTerminalBuffer(cols = 40, rows = 6)
		buf.append("C:\\周二周会>")
		// C:\ (3) + 4 CJK chars * 2 (8) + > (1) = col 12
		assertEquals(12, buf.cursorCol)
		buf.append("echo OK")
		assertEquals("C:\\周二周会>echo OK", buf.plainLines()[0])
		val snap = buf.renderFrameSnapshot()
		assertEquals(19, snap.cursorCol)
	}

	@Test
	fun `consumes charset designation without leaking B or 0`() {
		val buf = NativeAnsiTerminalBuffer(cols = 40, rows = 4)
		buf.append("\u001b(B\u001b)0hello")
		assertEquals("hello", buf.plainLines()[0])
	}

	@Test
	fun `supports ECH ICH DCH DECSTBM RI and DEC private modes`() {
		val buf = NativeAnsiTerminalBuffer(cols = 20, rows = 6)
		buf.append("abcdef\u001b[1;3H\u001b[2X")
		assertEquals("ab  ef", buf.plainLines()[0])

		buf.append("\u001b[1;3H\u001b[2P")
		assertEquals("abef", buf.plainLines()[0])

		buf.append("\u001b[1;3H\u001b[2@")
		assertEquals("ab  ef", buf.plainLines()[0])

		buf.append("\u001b[?25l\u001b[?2004h")
		assertFalse(buf.cursorVisible)
		assertTrue(buf.bracketedPasteMode)

		buf.append("\u001b[?1049h\u001b[1;1HALT")
		assertTrue(buf.isAlternateScreen)
		assertEquals("ALT", buf.plainLines()[0])
		buf.append("\u001b[?1049l")
		assertFalse(buf.isAlternateScreen)
		assertEquals("ab  ef", buf.plainLines()[0])
	}

	@Test
	fun `tracks SGR background inverse italic underline and dynamic resize`() {
		val buf = NativeAnsiTerminalBuffer(cols = 30, rows = 4)
		buf.append("\u001b[1;3;4;7;44mHI\u001b[0m")
		val snap = buf.renderFrameSnapshot()
		val cell = snap.lines[0].cells.first()
		assertEquals("H", cell.text)
		assertTrue(cell.bold && cell.italic && cell.underline && cell.inverse)
		assertTrue(cell.bgCode != 0)
		buf.resize(50, 10)
		assertEquals(50, buf.cols)
		assertEquals(10, buf.rows)
		assertEquals("HI", buf.plainLines()[0])
	}
}
