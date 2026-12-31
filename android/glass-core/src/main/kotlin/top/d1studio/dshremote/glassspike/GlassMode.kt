package top.d1studio.dshremote.glassspike

/**
 * Unified glass rendering modes for the isolated Android 17 glass PoC.
 *
 * G0 = solid surface (no transparency, no backdrop sampling).
 * G1 = real backdrop capture + RenderEffect blur (Haze).
 * G2 = real backdrop capture + AGSL edge refraction + dynamic highlight.
 *
 * G1/G2 never blur the surface's own foreground content; the backdrop is sampled from
 * a separate GraphicsLayer recorded by [glassBackdropSource].
 */
enum class GlassMode(val label: String, val description: String) {
	G0(
		label = "G0",
		description = "Solid surface; no backdrop sampling",
	),
	G1(
		label = "G1",
		description = "Real backdrop blur via captured GraphicsLayer + RenderEffect",
	),
	G2(
		label = "G2",
		description = "Real backdrop sampling + AGSL edge refraction and dynamic highlight",
	),
	;

	/**
	 * Resolve the mode that can actually be rendered in the current environment.
	 * Degrades to solid G0 when no backdrop source exists or the platform lacks the
	 * required GPU APIs (RenderEffect API 31, RuntimeShader/AGSL API 33).
	 * Never fakes G1/G2 with translucent gradients.
	 */
	fun resolve(hasBackdrop: Boolean, sdkInt: Int): GlassMode {
		if (this == G0) return G0
		if (!hasBackdrop) return G0
		if (this == G1 && sdkInt < 31) return G0
		if (this == G2 && sdkInt < 33) return G0
		return this
	}

	companion object {
		fun parse(raw: String?): GlassMode? =
			entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
	}
}
