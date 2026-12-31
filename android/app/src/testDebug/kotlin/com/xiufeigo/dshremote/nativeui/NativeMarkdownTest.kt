package com.xiufeigo.dshremote.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeMarkdownTest {
	@Test
	fun `parses heading inline emphasis code and safe links without interpreting html`() {
		val blocks = parseNativeMarkdown("""
			# Native title

			Hello **bold** and *italic* with `code` and [site](https://example.com/docs).
			[bad](javascript:alert(1)) <b>raw html</b>
		""".trimIndent())
		val heading = blocks[0] as NativeMarkdownHeading
		assertEquals(1, heading.level)
		assertEquals("Native title", heading.content.single().text)
		val inline = (blocks[1] as NativeMarkdownParagraph).content
		assertTrue(inline.any { it.text == "bold" && it.bold })
		assertTrue(inline.any { it.text == "italic" && it.italic })
		assertTrue(inline.any { it.text == "code" && it.code })
		assertEquals("https://example.com/docs", inline.first { it.text == "site" }.link)
		assertTrue(inline.none { it.link?.startsWith("javascript:") == true })
		assertTrue(inline.joinToString("") { it.text }.contains("<b>raw html</b>"))
	}

	@Test
	fun `fenced diff stays literal and preserves code markers`() {
		val block = parseNativeMarkdown("""
			```diff
			@@ -1 +1 @@
			-old
			+new
			**not bold**
			```
		""".trimIndent()).single() as NativeMarkdownCode
		assertEquals("diff", block.language)
		assertEquals("@@ -1 +1 @@\n-old\n+new\n**not bold**", block.text)
	}

	@Test
	fun `parses tables lists quotes and display math blocks`() {
		val blocks = parseNativeMarkdown("""
			| Name | Value |
			|---|---:|
			| **A** | 1 |
			| B | 2 |

			- one
			- two

			> quoted text

			$$
			x^2 + y^2
			$$
		""".trimIndent())
		val table = blocks[0] as NativeMarkdownTable
		assertEquals(2, table.headers.size)
		assertEquals(2, table.rows.size)
		assertTrue(table.rows[0][0].any { it.bold && it.text == "A" })
		val list = blocks[1] as NativeMarkdownList
		assertFalse(list.ordered)
		assertEquals(2, list.items.size)
		assertEquals("quoted text", (blocks[2] as NativeMarkdownQuote).content.single().text)
		assertEquals("x^2 + y^2", (blocks[3] as NativeMarkdownMath).text)
	}

	@Test
	fun `unclosed delimiters and escapes remain visible without dropping input`() {
		val source = "snake_case_name **unclosed \\*literal\\*"
		val inline = parseNativeMarkdownInline(source)
		val text = inline.joinToString("") { it.text }
		assertTrue(text.contains("snake_case_name **unclosed"))
		assertTrue(text.endsWith("*literal*"))
		assertFalse(inline.any { it.code || it.link != null })
	}

	@Test
	fun `standalone absolute and http images become NativeMarkdownImage while relative stays alt text`() {
		val blocks = parseNativeMarkdown("""
			![POSIX](/tmp/shot.png)

			![Win](<C:\Users\demo\my shot.png>)

			![WinSlash](/C:\Users\demo\shot.png)

			![Relative](relative.png)
		""".trimIndent())
		val posix = blocks[0] as NativeMarkdownImage
		assertEquals("POSIX", posix.alt)
		assertEquals("/tmp/shot.png", posix.destination)
		val win = blocks[1] as NativeMarkdownImage
		assertEquals("Win", win.alt)
		assertEquals("""C:\Users\demo\my shot.png""", win.destination)
		val winSlash = blocks[2] as NativeMarkdownImage
		assertEquals("WinSlash", winSlash.alt)
		assertEquals("""C:\Users\demo\shot.png""", winSlash.destination)
		val rel = blocks[3] as NativeMarkdownParagraph
		assertEquals("Relative", rel.content.single().text)
	}
}
