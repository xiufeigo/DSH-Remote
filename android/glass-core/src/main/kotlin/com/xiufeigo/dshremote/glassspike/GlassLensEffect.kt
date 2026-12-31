package com.xiufeigo.dshremote.glassspike

import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import android.graphics.RenderEffect as AndroidRenderEffect

/**
 * Android-side factory for the G2 AGSL effect. API 33+ (RuntimeShader / AGSL).
 * Not a Compose shader; applied as a RenderEffect on a dedicated GraphicsLayer that
 * contains only captured backdrop content, so foreground text is never blurred.
 */
internal object GlassLensEffectFactory {
	const val MIN_API: Int = 33

	fun create(
		shader: RuntimeShader,
		widthPx: Int,
		heightPx: Int,
		cornerRadiusPx: Float,
		edgeWidthPx: Float,
		refractionPx: Float,
		dispersion: Float,
		highlight: Float,
		tintColor: Color,
		tintAlpha: Float,
		blurRadiusPx: Float,
	): RenderEffect {
		shader.setFloatUniform(GlassAgsSource.U_SIZE, widthPx.toFloat(), heightPx.toFloat())
		shader.setFloatUniform(GlassAgsSource.U_CORNER_RADIUS, cornerRadiusPx)
		shader.setFloatUniform(GlassAgsSource.U_EDGE_WIDTH, edgeWidthPx)
		shader.setFloatUniform(GlassAgsSource.U_REFRACTION, refractionPx)
		shader.setFloatUniform(GlassAgsSource.U_DISPERSION, dispersion)
		shader.setFloatUniform(GlassAgsSource.U_HIGHLIGHT, highlight)
		shader.setFloatUniform(GlassAgsSource.U_TINT_COLOR, tintColor.red, tintColor.green, tintColor.blue)
		shader.setFloatUniform(GlassAgsSource.U_TINT_ALPHA, tintAlpha)

		val lens = AndroidRenderEffect.createRuntimeShaderEffect(shader, GlassAgsSource.INPUT_SHADER_NAME)
		val androidEffect = if (blurRadiusPx > 0.01f) {
			// Chain: runtime shader (outer) receives the blurred captured backdrop (inner).
			AndroidRenderEffect.createChainEffect(
				lens,
				AndroidRenderEffect.createBlurEffect(
					blurRadiusPx,
					blurRadiusPx,
					Shader.TileMode.CLAMP,
				),
			)
		} else {
			lens
		}
		return androidEffect.asComposeRenderEffect()
	}
}
