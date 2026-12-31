package top.d1studio.dshremote.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeTexTest {
	@Test
	fun `parses fractions radicals combined scripts and symbols into AST`() {
		val expression = parseNativeTex("""\frac{d}{dx} x^2 + \sqrt[3]{y_1} \geq \alpha""")
		assertNotNull(expression)
		val root = expression!!.root as NativeTexSequence
		val fraction = root.children.filterIsInstance<NativeTexFraction>().single()
		assertEquals("d", ((fraction.numerator as NativeTexSequence).children.single() as NativeTexGlyph).text)
		val script = root.children.filterIsInstance<NativeTexScript>().single()
		assertEquals("x", (script.base as NativeTexGlyph).text)
		assertNotNull(script.superscript)
		assertNull(script.subscript)
		val radical = root.children.filterIsInstance<NativeTexRadical>().single()
		assertNotNull(radical.index)
		assertTrue(root.children.filterIsInstance<NativeTexGlyph>().any { it.text == "≥" })
		assertTrue(root.children.filterIsInstance<NativeTexGlyph>().any { it.text == "α" })
	}

	@Test
	fun `supports either script order and rejects duplicate scripts`() {
		val first = singleNativeTexNode("x_1^2") as NativeTexScript
		val second = singleNativeTexNode("x^2_1") as NativeTexScript
		assertNotNull(first.superscript)
		assertNotNull(first.subscript)
		assertEquals(first, second)
		assertNull(parseNativeTex("x^1^2"))
		assertNull(parseNativeTex("x_1_2"))
		assertNull(parseNativeTex("^2"))
		assertNull(parseNativeTex("x^"))
	}

	@Test
	fun `big operators retain lower and upper limits`() {
		val sum = singleNativeTexNode("""\sum_{i=1}^{n}""") as NativeTexBigOperator
		assertEquals("∑", sum.symbol)
		assertTrue(sum.displayLimits)
		assertNotNull(sum.subscript)
		assertNotNull(sum.superscript)
		val product = singleNativeTexNode("""\prod_{k=1}^m""") as NativeTexBigOperator
		assertEquals("∏", product.symbol)
		val integral = singleNativeTexNode("""\int_0^1""") as NativeTexBigOperator
		assertEquals("∫", integral.symbol)
		assertFalse(integral.displayLimits)
		assertNotNull(integral.subscript)
		assertNotNull(integral.superscript)
	}

	@Test
	fun `supports delimiters text styles overline spaces and common functions`() {
		val delimited = singleNativeTexNode("""\left\{\frac{a}{b}\right|""") as NativeTexDelimited
		assertEquals("{", delimited.left)
		assertEquals("|", delimited.right)
		assertTrue((delimited.content as NativeTexSequence).children.single() is NativeTexFraction)
		assertEquals(NativeTexTextStyle.ROMAN, (singleNativeTexNode("""\text{total mass}""") as NativeTexStyled).style)
		assertEquals(NativeTexTextStyle.ROMAN, (singleNativeTexNode("""\mathrm{m}""") as NativeTexStyled).style)
		assertEquals(NativeTexTextStyle.BOLD, (singleNativeTexNode("""\mathbf{v}""") as NativeTexStyled).style)
		assertEquals(NativeTexTextStyle.ITALIC, (singleNativeTexNode("""\mathit{y}""") as NativeTexStyled).style)
		assertTrue(singleNativeTexNode("""\overline{z}""") is NativeTexOverline)
		assertTrue(singleNativeTexNode("""\quad""") is NativeTexSpace)
		assertEquals("sin", (singleNativeTexNode("""\sin""") as NativeTexGlyph).text)
		assertNotNull(parseNativeTex("""f(x) = 2.5x + \log y \quad \alpha \times \beta \to \infty"""))
	}

	@Test
	fun `source node depth and group budgets fail closed at their boundaries`() {
		val maximumLength = " ".repeat(NATIVE_TEX_MAX_SOURCE_LENGTH - 1) + "x"
		assertEquals(NATIVE_TEX_MAX_SOURCE_LENGTH, maximumLength.length)
		assertNotNull(parseNativeTex(maximumLength))
		assertNull(parseNativeTex(maximumLength + "x"))
		assertNull(parseNativeTex("x+".repeat(NATIVE_TEX_MAX_NODES)))

		val maximumGroups = "{x}".repeat(NATIVE_TEX_MAX_GROUP_ARGUMENTS)
		assertNotNull(parseNativeTex(maximumGroups))
		assertNull(parseNativeTex("{x}".repeat(NATIVE_TEX_MAX_GROUP_ARGUMENTS + 1)))

		fun nestedFractions(count: Int) = "\\frac{".repeat(count) + "x" + "}{x}".repeat(count)
		assertNotNull(parseNativeTex(nestedFractions(NATIVE_TEX_MAX_DEPTH)))
		assertNull(parseNativeTex(nestedFractions(NATIVE_TEX_MAX_DEPTH + 1)))
		assertNull(parseNativeTex(""))
		assertNull(parseNativeTex("   "))
	}

	@Test
	fun `unclosed groups malformed arguments and unsupported environments fall back`() {
		listOf(
			"{x", "\\frac{x}", "\\frac{x}{y", "\\sqrt[3]{x", "\\sqrt{x",
			"\\left(x", "\\left(x\\right", "\\right)", "x & y", "50%",
			"\\begin{matrix}x&y\\\\z&w\\end{matrix}",
		).forEach { source -> assertNull("Expected fallback for $source", parseNativeTex(source)) }
	}

	@Test
	fun `macro IO HTML execution and unknown commands are never interpreted`() {
		listOf(
			"""\def\x{x}\x""",
			"""\newcommand{\x}{x}\x""",
			"""\renewcommand{\x}{x}""",
			"""\input{/etc/passwd}""",
			"""\include{secret}""",
			"""\immediate\write18{calc.exe}""",
			"""\openout{file}""",
			"""\href{https://example.com}{x}""",
			"""\htmlClass{evil}{x}""",
			"""\unknownCommand{x}""",
		).forEach { source -> assertNull("Expected inert fallback for $source", parseNativeTex(source)) }
	}

	@Test
	fun `inline math survives markdown punctuation and restores exact source`() {
		val source = "Before ${'$'}x_{i}+y_{j}${'$'} and \\(\\frac{a}{b}\\)."
		val blocks = parseNativeMarkdownWithTex(source)
		val paragraph = blocks.single() as NativeMarkdownParagraph
		assertEquals(source, paragraph.content.joinToString("") { it.text })
		val math = splitNativeTexInline(paragraph.content).filterIsInstance<NativeTexInlineSegment.Math>()
		assertEquals(2, math.size)
		assertEquals("x_{i}+y_{j}", math[0].source)
		assertEquals("\\frac{a}{b}", math[1].source)
		assertTrue(math.all { it.expression != null })
	}

	@Test
	fun `invalid inline math remains raw and code or currency stay literal`() {
		val raw = "${'$'}\\def\\x{x}\\x${'$'}"
		val source = "Before $raw after"
		val paragraph = parseNativeMarkdownWithTex(source).single() as NativeMarkdownParagraph
		assertEquals(source, paragraph.content.joinToString("") { it.text })
		val math = splitNativeTexInline(paragraph.content).filterIsInstance<NativeTexInlineSegment.Math>().single()
		assertNull(math.expression)
		assertEquals(raw, math.raw)

		val code = parseNativeMarkdownWithTex("`${'$'}x${'$'}`").single() as NativeMarkdownParagraph
		assertTrue(code.content.single().code)
		assertFalse(splitNativeTexInline(code.content).any { it is NativeTexInlineSegment.Math })
		val currency = parseNativeMarkdownWithTex("Costs ${'$'}5 and ${'$'}10").single() as NativeMarkdownParagraph
		assertFalse(splitNativeTexInline(currency.content).any { it is NativeTexInlineSegment.Math })
	}

	@Test
	fun `display math and fenced code are not rewritten by inline protection`() {
		val blocks = parseNativeMarkdownWithTex("```text\n${'$'}x${'$'}\n```\n\n$$\n\\sum_{i=1}^n i\n$$")
		val code = blocks[0] as NativeMarkdownCode
		assertEquals("${'$'}x${'$'}", code.text)
		val display = blocks[1] as NativeMarkdownMath
		assertEquals("\\sum_{i=1}^n i", display.text)
		assertNotNull(parseNativeTex(display.text))
		val singleLine = parseNativeMarkdownWithTex("${'$'}${'$'}x^2${'$'}${'$'}").single() as NativeMarkdownMath
		assertTrue(singleLine.display)
		assertEquals("x^2", singleLine.text)
		assertNotNull(parseNativeTex(singleLine.text))
		val unsupported = parseNativeMarkdownWithTex("${'$'}${'$'}\\begin{matrix}x&y\\end{matrix}${'$'}${'$'}").single() as NativeMarkdownMath
		assertEquals("\\begin{matrix}x&y\\end{matrix}", unsupported.text)
		assertNull(parseNativeTex(unsupported.text))
	}

	private fun singleNativeTexNode(source: String): NativeTexNode {
		val expression = parseNativeTex(source)
		assertNotNull("Expected supported TeX: $source", expression)
		val root = expression!!.root as NativeTexSequence
		assertEquals("Expected one root atom in $source", 1, root.children.size)
		return root.children.single()
	}
}
