package top.d1studio.dshremote.glassspike

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Design tokens for the glass PoC (dark, readable, tuned for Android 17-class devices). */
object GlassTokens {
	val SolidSurface: Color = Color(0xFF171A21)
	val FallbackSurface: Color = Color(0xEA171A21)
	val TintColor: Color = Color(0xFFFFFFFF)
	const val TintAlpha: Float = 0.16f

	val BlurRadius = 24.dp
	val CornerRadius = 24.dp
	val EdgeWidth = 20.dp
	val Refraction = 12.dp
	const val Dispersion: Float = 0.07f
	const val Highlight: Float = 0.45f

	val SceneBackground: Color = Color(0xFF0B0D12)
	val Foreground: Color = Color(0xFFF4F7FB)
	val SecondaryForeground: Color = Color(0xFFB9C2D0)
	val Accent: Color = Color(0xFF7DD3FC)
}

/** Numeric API levels referenced by [GlassMode.resolve] and the spike documentation. */
object GlassApiLevels {
	const val RENDER_EFFECT: Int = 31
	const val RUNTIME_SHADER: Int = 33

	/**
	 * Android 17 QPR2 optional native backdrop API (`RenderNode.setBackdropRenderEffect`).
	 * Only an optional future path: not available in compileSdk 36 and not assumed at runtime.
	 */
	const val OPTIONAL_NATIVE_BACKDROP_QPR2: Int = 37
}
