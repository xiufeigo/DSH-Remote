package top.d1studio.dshremote.nativeui

internal const val NATIVE_TEX_MAX_SOURCE_LENGTH = 4096
internal const val NATIVE_TEX_MAX_NODES = 384
internal const val NATIVE_TEX_MAX_DEPTH = 24
internal const val NATIVE_TEX_MAX_GROUP_ARGUMENTS = 128

internal sealed interface NativeTexNode

internal data class NativeTexSequence(val children: List<NativeTexNode>) : NativeTexNode
internal data class NativeTexGlyph(
	val text: String,
	val kind: NativeTexGlyphKind = NativeTexGlyphKind.ORDINARY,
) : NativeTexNode
internal data class NativeTexSpace(val em: Float) : NativeTexNode
internal data class NativeTexFraction(val numerator: NativeTexNode, val denominator: NativeTexNode) : NativeTexNode
internal data class NativeTexRadical(val radicand: NativeTexNode, val index: NativeTexNode? = null) : NativeTexNode
internal data class NativeTexScript(
	val base: NativeTexNode,
	val superscript: NativeTexNode? = null,
	val subscript: NativeTexNode? = null,
) : NativeTexNode
internal data class NativeTexBigOperator(
	val symbol: String,
	val superscript: NativeTexNode? = null,
	val subscript: NativeTexNode? = null,
	val displayLimits: Boolean = true,
) : NativeTexNode
internal data class NativeTexDelimited(
	val left: String?,
	val content: NativeTexNode,
	val right: String?,
) : NativeTexNode
internal data class NativeTexStyled(val content: NativeTexNode, val style: NativeTexTextStyle) : NativeTexNode
internal data class NativeTexOverline(val content: NativeTexNode) : NativeTexNode

internal enum class NativeTexGlyphKind { VARIABLE, NUMBER, ORDINARY, RELATION, BINARY, FUNCTION }
internal enum class NativeTexTextStyle { DEFAULT, ROMAN, BOLD, ITALIC }
internal data class NativeTexExpression(val root: NativeTexNode)

/**
 * Parses a deliberately small TeX math subset. Null means that the caller must show the original source.
 * There is no expansion, evaluation, file access, or dispatch for unknown commands.
 */
internal fun parseNativeTex(source: String): NativeTexExpression? {
	if (source.isBlank() || source.length > NATIVE_TEX_MAX_SOURCE_LENGTH) return null
	return try {
		NativeTexParser(source).parse()
	} catch (_: NativeTexParseFailure) {
		null
	}
}

private class NativeTexParseFailure : Exception()

private class NativeTexParser(private val source: String) {
	private var index = 0
	private var nodes = 0
	private var groupArguments = 0

	fun parse(): NativeTexExpression? {
		val root = parseSequence(depth = 0)
		if (index != source.length) return null
		return NativeTexExpression(root)
	}

	private fun parseSequence(
		depth: Int,
		stopChar: Char? = null,
		stopAtRight: Boolean = false,
	): NativeTexSequence {
		val children = ArrayList<NativeTexNode>()
		while (index < source.length) {
			val char = source[index]
			if (char == '}' || char == stopChar || (stopAtRight && isRightCommand())) break
			if (char == '^' || char == '_') fail()
			val atom = parseAtom(depth)
			children += parseScripts(atom, depth)
		}
		return emit(NativeTexSequence(children))
	}

	private fun parseAtom(depth: Int): NativeTexNode {
		if (index >= source.length) fail()
		val char = source[index]
		if (char == '{') return parseRequiredGroup(depth)
		if (char == '\\') return parseCommand(depth)
		if (char.isWhitespace()) {
			while (index < source.length && source[index].isWhitespace()) index += 1
			return emit(NativeTexSpace(0.25f))
		}
		if (char.isLetter()) {
			val start = index++
			while (index < source.length && source[index].isLetter()) index += 1
			return emit(NativeTexGlyph(source.substring(start, index), NativeTexGlyphKind.VARIABLE))
		}
		if (char.isDigit()) {
			val start = index++
			while (index < source.length && source[index].isDigit()) index += 1
			return emit(NativeTexGlyph(source.substring(start, index), NativeTexGlyphKind.NUMBER))
		}
		if (char == '~') {
			index += 1
			return emit(NativeTexSpace(0.25f))
		}
		if (char.isISOControl() || char in "{}^_$&%") fail()
		index += 1
		val kind = when (char) {
			'=', '<', '>' -> NativeTexGlyphKind.RELATION
			'+', '-', '*', '/' -> NativeTexGlyphKind.BINARY
			else -> NativeTexGlyphKind.ORDINARY
		}
		return emit(NativeTexGlyph(char.toString(), kind))
	}

	private fun parseCommand(depth: Int): NativeTexNode {
		val command = readCommand()
		when (command) {
			"frac", "dfrac", "tfrac" -> {
				val numerator = parseRequiredGroup(depth)
				val denominator = parseRequiredGroup(depth)
				return emit(NativeTexFraction(numerator, denominator))
			}
			"sqrt" -> {
				val radicalIndex = parseOptionalIndex(depth)
				val radicand = parseRequiredGroup(depth)
				return emit(NativeTexRadical(radicand, radicalIndex))
			}
			"overline" -> return emit(NativeTexOverline(parseRequiredGroup(depth)))
			"text", "mathrm" -> return emit(NativeTexStyled(parseRequiredGroup(depth), NativeTexTextStyle.ROMAN))
			"mathbf" -> return emit(NativeTexStyled(parseRequiredGroup(depth), NativeTexTextStyle.BOLD))
			"mathit" -> return emit(NativeTexStyled(parseRequiredGroup(depth), NativeTexTextStyle.ITALIC))
			"left" -> return parseDelimited(depth)
			"right" -> fail()
			"quad" -> return emit(NativeTexSpace(1f))
			"qquad" -> return emit(NativeTexSpace(2f))
			",", " " -> return emit(NativeTexSpace(0.167f))
			":" -> return emit(NativeTexSpace(0.222f))
			";" -> return emit(NativeTexSpace(0.278f))
		}
		NATIVE_TEX_BIG_OPERATORS[command]?.let { operator ->
			return emit(NativeTexBigOperator(operator.symbol, displayLimits = operator.displayLimits))
		}
		NATIVE_TEX_GLYPHS[command]?.let { glyph ->
			return emit(NativeTexGlyph(glyph.text, glyph.kind))
		}
		if (command in NATIVE_TEX_FUNCTIONS) {
			return emit(NativeTexGlyph(command, NativeTexGlyphKind.FUNCTION))
		}
		fail()
	}

	private fun parseScripts(atom: NativeTexNode, depth: Int): NativeTexNode {
		var superscript: NativeTexNode? = null
		var subscript: NativeTexNode? = null
		while (index < source.length && (source[index] == '^' || source[index] == '_')) {
			val script = source[index++]
			if (script == '^') {
				if (superscript != null) fail()
				superscript = parseScriptArgument(depth)
			} else {
				if (subscript != null) fail()
				subscript = parseScriptArgument(depth)
			}
		}
		if (superscript == null && subscript == null) return atom
		if (atom is NativeTexBigOperator) {
			return atom.copy(superscript = superscript, subscript = subscript)
		}
		if (atom is NativeTexSpace) fail()
		return emit(NativeTexScript(atom, superscript, subscript))
	}

	private fun parseScriptArgument(depth: Int): NativeTexNode {
		if (index >= source.length || source[index] == '^' || source[index] == '_') fail()
		return if (source[index] == '{') parseRequiredGroup(depth) else parseAtom(depth + 1)
	}

	private fun parseRequiredGroup(depth: Int): NativeTexSequence {
		if (index >= source.length || source[index] != '{') fail()
		enterGroup(depth)
		index += 1
		val content = parseSequence(depth + 1, stopChar = '}')
		if (index >= source.length || source[index] != '}') fail()
		index += 1
		return content
	}

	private fun parseOptionalIndex(depth: Int): NativeTexSequence? {
		if (index >= source.length || source[index] != '[') return null
		enterGroup(depth)
		index += 1
		val content = parseSequence(depth + 1, stopChar = ']')
		if (index >= source.length || source[index] != ']') fail()
		index += 1
		return content
	}

	private fun enterGroup(depth: Int) {
		groupArguments += 1
		if (groupArguments > NATIVE_TEX_MAX_GROUP_ARGUMENTS || depth >= NATIVE_TEX_MAX_DEPTH) fail()
	}

	private fun parseDelimited(depth: Int): NativeTexNode {
		if (depth >= NATIVE_TEX_MAX_DEPTH) fail()
		val left = parseDelimiter()
		val content = parseSequence(depth + 1, stopAtRight = true)
		if (!isRightCommand()) fail()
		index += "\\right".length
		val right = parseDelimiter()
		return emit(NativeTexDelimited(left, content, right))
	}

	private fun parseDelimiter(): String? {
		if (index >= source.length) fail()
		if (source[index] != '\\') {
			val char = source[index++]
			return when (char) {
				'.' -> null
				'(', ')', '[', ']', '|' -> char.toString()
				else -> fail()
			}
		}
		val command = readCommand()
		return NATIVE_TEX_DELIMITERS[command] ?: fail()
	}

	private fun isRightCommand(): Boolean {
		if (!source.startsWith("\\right", index)) return false
		val end = index + "\\right".length
		return end >= source.length || !source[end].isLetter()
	}

	private fun readCommand(): String {
		if (index >= source.length || source[index] != '\\') fail()
		index += 1
		if (index >= source.length) fail()
		if (!source[index].isLetter()) return source[index++].toString()
		val start = index++
		while (index < source.length && source[index].isLetter()) index += 1
		return source.substring(start, index)
	}

	private fun <T : NativeTexNode> emit(node: T): T {
		nodes += 1
		if (nodes > NATIVE_TEX_MAX_NODES) fail()
		return node
	}

	private fun fail(): Nothing = throw NativeTexParseFailure()
}

private data class NativeTexGlyphSpec(val text: String, val kind: NativeTexGlyphKind = NativeTexGlyphKind.ORDINARY)
private data class NativeTexBigOperatorSpec(val symbol: String, val displayLimits: Boolean = true)

private val NATIVE_TEX_BIG_OPERATORS = mapOf(
	"sum" to NativeTexBigOperatorSpec("∑"),
	"prod" to NativeTexBigOperatorSpec("∏"),
	"coprod" to NativeTexBigOperatorSpec("∐"),
	"bigcup" to NativeTexBigOperatorSpec("⋃"),
	"bigcap" to NativeTexBigOperatorSpec("⋂"),
	"bigvee" to NativeTexBigOperatorSpec("⋁"),
	"bigwedge" to NativeTexBigOperatorSpec("⋀"),
	"lim" to NativeTexBigOperatorSpec("lim"),
	"int" to NativeTexBigOperatorSpec("∫", displayLimits = false),
	"iint" to NativeTexBigOperatorSpec("∬", displayLimits = false),
	"iiint" to NativeTexBigOperatorSpec("∭", displayLimits = false),
	"oint" to NativeTexBigOperatorSpec("∮", displayLimits = false),
)

private val NATIVE_TEX_FUNCTIONS = setOf(
	"sin", "cos", "tan", "sec", "csc", "cot", "arcsin", "arccos", "arctan",
	"sinh", "cosh", "tanh", "log", "ln", "exp", "min", "max", "sup", "inf", "det", "gcd",
)

private val NATIVE_TEX_DELIMITERS = mapOf(
	"{" to "{",
	"}" to "}",
	"|" to "‖",
	"langle" to "⟨",
	"rangle" to "⟩",
	"lfloor" to "⌊",
	"rfloor" to "⌋",
	"lceil" to "⌈",
	"rceil" to "⌉",
)

private val NATIVE_TEX_GLYPHS = buildMap {
	fun glyph(command: String, text: String, kind: NativeTexGlyphKind = NativeTexGlyphKind.ORDINARY) {
		put(command, NativeTexGlyphSpec(text, kind))
	}
	listOf(
		"alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ",
		"epsilon" to "ϵ", "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η",
		"theta" to "θ", "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ",
		"lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
		"pi" to "π", "rho" to "ρ", "sigma" to "σ", "tau" to "τ",
		"upsilon" to "υ", "phi" to "ϕ", "varphi" to "φ", "chi" to "χ",
		"psi" to "ψ", "omega" to "ω", "Gamma" to "Γ", "Delta" to "Δ",
		"Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ", "Pi" to "Π",
		"Sigma" to "Σ", "Upsilon" to "Υ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
	).forEach { (command, text) -> glyph(command, text, NativeTexGlyphKind.VARIABLE) }
	listOf(
		"leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥", "neq" to "≠", "ne" to "≠",
		"approx" to "≈", "sim" to "∼", "simeq" to "≃", "equiv" to "≡", "ll" to "≪", "gg" to "≫",
		"in" to "∈", "notin" to "∉", "ni" to "∋", "subset" to "⊂", "subseteq" to "⊆",
		"supset" to "⊃", "supseteq" to "⊇", "propto" to "∝",
	).forEach { (command, text) -> glyph(command, text, NativeTexGlyphKind.RELATION) }
	listOf(
		"pm" to "±", "mp" to "∓", "times" to "×", "div" to "÷", "cdot" to "⋅",
		"ast" to "∗", "star" to "⋆", "circ" to "∘", "bullet" to "∙", "oplus" to "⊕",
		"ominus" to "⊖", "otimes" to "⊗", "odot" to "⊙", "cup" to "∪", "cap" to "∩",
		"setminus" to "∖", "land" to "∧", "lor" to "∨",
	).forEach { (command, text) -> glyph(command, text, NativeTexGlyphKind.BINARY) }
	listOf(
		"to" to "→", "rightarrow" to "→", "leftarrow" to "←", "Rightarrow" to "⇒",
		"Leftarrow" to "⇐", "leftrightarrow" to "↔", "Leftrightarrow" to "⇔", "mapsto" to "↦",
	).forEach { (command, text) -> glyph(command, text, NativeTexGlyphKind.RELATION) }
	glyph("infty", "∞")
	glyph("partial", "∂", NativeTexGlyphKind.VARIABLE)
	glyph("nabla", "∇")
	glyph("forall", "∀")
	glyph("exists", "∃")
	glyph("emptyset", "∅")
	glyph("varnothing", "∅")
	glyph("neg", "¬")
	glyph("angle", "∠")
	glyph("ldots", "…")
	glyph("cdots", "⋯")
	glyph("dots", "…")
	glyph("{", "{")
	glyph("}", "}")
	glyph("%", "%")
	glyph("$", "$")
	glyph("#", "#")
	glyph("&", "&")
	glyph("_", "_")
	glyph("|", "‖")
	glyph("langle", "⟨")
	glyph("rangle", "⟩")
	glyph("lfloor", "⌊")
	glyph("rfloor", "⌋")
	glyph("lceil", "⌈")
	glyph("rceil", "⌉")
}
