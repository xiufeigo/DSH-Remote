package com.xiufeigo.dshremote.glassspike

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

private val StaticHighlightPhase: () -> Float = { 0f }

/**
 * Single glass surface API across G0/G1/G2.
 *
 * - G0: opaque solid color, no backdrop sampling.
 * - G1: real backdrop blur (Haze captures a separate background GraphicsLayer and applies
 *   RenderEffect blur to it). Foreground content is drawn after the effect and stays sharp.
 * - G2: real backdrop sampling + AGSL edge refraction / chromatic dispersion / dynamic
 *   highlight. Only the captured backdrop layer goes through the shader; foreground content
 *   is drawn separately and stays sharp.
 *
 * If a G1/G2 request has no [backdrop] (or the GPU API is unavailable), the surface degrades
 * to the solid G0 color instead of faking glass with translucent gradients.
 */
@Composable
fun GlassSurface(
	modifier: Modifier = Modifier,
	mode: GlassMode = GlassMode.G1,
	backdrop: GlassBackdropState? = null,
	cornerRadius: Dp = GlassTokens.CornerRadius,
	solidColor: Color = GlassTokens.SolidSurface,
	fallbackColor: Color = GlassTokens.FallbackSurface,
	tintColor: Color = GlassTokens.TintColor,
	tintAlpha: Float = GlassTokens.TintAlpha,
	blurRadius: Dp = GlassTokens.BlurRadius,
	edgeWidth: Dp = GlassTokens.EdgeWidth,
	refraction: Dp = GlassTokens.Refraction,
	dispersion: Float = GlassTokens.Dispersion,
	highlight: Float = GlassTokens.Highlight,
	highlightPhase: () -> Float = StaticHighlightPhase,
	contentPadding: PaddingValues = PaddingValues(0.dp),
	content: @Composable BoxScope.() -> Unit,
) {
	val resolvedMode = mode.resolve(
		hasBackdrop = backdrop != null,
		sdkInt = Build.VERSION.SDK_INT,
	)
	val shape = RoundedCornerShape(cornerRadius)
	val density = LocalDensity.current
	val cornerRadiusPx = with(density) { cornerRadius.toPx() }
	val blurRadiusPx = with(density) { blurRadius.toPx() }
	val edgeWidthPx = with(density) { edgeWidth.toPx() }
	val refractionPx = with(density) { refraction.toPx() }

	val lensLayer = rememberGraphicsLayer()
	val opaqueBase = solidColor.copy(alpha = 1f)
	val hazeState = backdrop?.haze
	val hazeStyle = remember(opaqueBase, tintColor, tintAlpha, blurRadius) {
		HazeStyle(
			backgroundColor = opaqueBase,
			tints = listOf(HazeTint(tintColor.copy(alpha = tintAlpha), BlendMode.SrcOver)),
			blurRadius = blurRadius,
			noiseFactor = 0f,
		)
	}

	val surfaceModifier = when (resolvedMode) {
		GlassMode.G0 -> modifier
			.clip(shape)
			.background(solidColor, shape)

		GlassMode.G1 -> if (hazeState != null) {
			modifier
				.clip(shape)
				.background(opaqueBase, shape)
				.hazeEffect(state = hazeState, style = hazeStyle)
		} else {
			modifier.clip(shape).background(solidColor, shape)
		}

		GlassMode.G2 -> if (hazeState != null) {
			modifier
				.clip(shape)
				.glassLens(
					state = hazeState,
					layer = lensLayer,
					cornerRadiusPx = cornerRadiusPx,
					edgeWidthPx = edgeWidthPx,
					refractionPx = refractionPx,
					dispersion = dispersion,
					highlight = highlight,
					tintColor = tintColor,
					tintAlpha = tintAlpha,
					blurRadiusPx = blurRadiusPx,
					baseColor = opaqueBase,
					highlightPhase = highlightPhase,
				)
		} else {
			modifier.clip(shape).background(solidColor, shape)
		}
	}

	Box(
		modifier = surfaceModifier
			.padding(contentPadding)
			.then(if (resolvedMode == GlassMode.G2) Modifier.graphicsLayer() else Modifier),
		content = content,
	)
}
