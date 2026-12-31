package com.xiufeigo.dshremote.glassspike

import android.graphics.RuntimeShader
import android.util.Log
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import dev.chrisbanes.haze.HazeArea
import dev.chrisbanes.haze.HazeState
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * G2 modifier: samples the captured backdrop GraphicsLayer, applies the cached AGSL
 * RenderEffect to a dedicated lens layer, then draws this node's own content (foreground
 * text/composer) on top, completely outside the shader/blur.
 */
internal fun Modifier.glassLens(
	state: HazeState?,
	layer: GraphicsLayer?,
	cornerRadiusPx: Float,
	edgeWidthPx: Float,
	refractionPx: Float,
	dispersion: Float,
	highlight: Float,
	tintColor: Color,
	tintAlpha: Float,
	blurRadiusPx: Float,
	baseColor: Color,
	highlightPhase: () -> Float,
): Modifier = this then GlassLensElement(
	state = state,
	layer = layer,
	cornerRadiusPx = cornerRadiusPx,
	edgeWidthPx = edgeWidthPx,
	refractionPx = refractionPx,
	dispersion = dispersion,
	highlight = highlight,
	tintColor = tintColor,
	tintAlpha = tintAlpha,
	blurRadiusPx = blurRadiusPx,
	baseColor = baseColor,
	highlightPhase = highlightPhase,
)

private data class GlassLensElement(
	val state: HazeState?,
	val layer: GraphicsLayer?,
	val cornerRadiusPx: Float,
	val edgeWidthPx: Float,
	val refractionPx: Float,
	val dispersion: Float,
	val highlight: Float,
	val tintColor: Color,
	val tintAlpha: Float,
	val blurRadiusPx: Float,
	val baseColor: Color,
	val highlightPhase: () -> Float,
) : ModifierNodeElement<GlassLensNode>() {

	override fun create(): GlassLensNode = GlassLensNode(
		state = state,
		layer = layer,
		cornerRadiusPx = cornerRadiusPx,
		edgeWidthPx = edgeWidthPx,
		refractionPx = refractionPx,
		dispersion = dispersion,
		highlight = highlight,
		tintColor = tintColor,
		tintAlpha = tintAlpha,
		blurRadiusPx = blurRadiusPx,
		baseColor = baseColor,
		highlightPhase = highlightPhase,
	)

	override fun update(node: GlassLensNode) {
		var effectChanged = false
		if (node.state != state) node.state = state
		if (node.layer != layer) node.layer = layer
		if (node.cornerRadiusPx != cornerRadiusPx) {
			node.cornerRadiusPx = cornerRadiusPx
			effectChanged = true
		}
		if (node.edgeWidthPx != edgeWidthPx) {
			node.edgeWidthPx = edgeWidthPx
			effectChanged = true
		}
		if (node.refractionPx != refractionPx) {
			node.refractionPx = refractionPx
			effectChanged = true
		}
		if (node.dispersion != dispersion) {
			node.dispersion = dispersion
			effectChanged = true
		}
		if (node.highlight != highlight) {
			node.highlight = highlight
			effectChanged = true
		}
		if (node.tintColor != tintColor) {
			node.tintColor = tintColor
			effectChanged = true
		}
		if (node.tintAlpha != tintAlpha) {
			node.tintAlpha = tintAlpha
			effectChanged = true
		}
		if (node.blurRadiusPx != blurRadiusPx) {
			node.blurRadiusPx = blurRadiusPx
			effectChanged = true
		}
		if (node.baseColor != baseColor) node.baseColor = baseColor
		node.highlightPhase = highlightPhase
		if (effectChanged) node.markEffectDirty()
	}

	override fun InspectorInfo.inspectableProperties() {
		name = "glassLens"
		properties["glassMode"] = "G2"
		properties["refractionPx"] = refractionPx
		properties["dispersion"] = dispersion
	}
}

private class GlassLensNode(
	var state: HazeState?,
	var layer: GraphicsLayer?,
	var cornerRadiusPx: Float,
	var edgeWidthPx: Float,
	var refractionPx: Float,
	var dispersion: Float,
	var highlight: Float,
	var tintColor: Color,
	var tintAlpha: Float,
	var blurRadiusPx: Float,
	var baseColor: Color,
	var highlightPhase: () -> Float,
) : Modifier.Node(),
	GlobalPositionAwareModifierNode,
	DrawModifierNode {

	private var positionOnScreen: Offset = Offset.Unspecified
	private var nodeSize: Size = Size.Unspecified

	// Cached GPU objects: created on first draw / parameter change, reused every frame.
	private var runtimeShader: RuntimeShader? = null
	private var renderEffect: RenderEffect? = null
	private var appliedEffect: RenderEffect? = null
	private var effectDirty: Boolean = true
	private var effectWidth: Int = -1
	private var effectHeight: Int = -1
	private var shaderFailed: Boolean = false

	fun markEffectDirty() {
		effectDirty = true
		invalidateDraw()
	}

	override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
		if (!isAttached) return
		positionOnScreen = coordinates.positionOnScreen()
		nodeSize = coordinates.size.toSize()
	}

	override fun ContentDrawScope.draw() {
		val lensLayer = layer
		val backdrop = state
		if (lensLayer == null || backdrop == null || shaderFailed) {
			drawRect(color = baseColor)
			drawContent()
			return
		}
		val width = nodeSize.width.roundToInt()
		val height = nodeSize.height.roundToInt()
		if (width <= 0 || height <= 0 || !positionOnScreen.isSpecified) {
			drawRect(color = baseColor)
			drawContent()
			return
		}

		// Only the backdrop is sampled; this surface's own content is never in the lens layer.
		val area = findSourceArea(backdrop)
		val areaLayer = area?.contentLayer
		if (area == null || areaLayer == null || areaLayer.isReleased) {
			// Honest fallback: paint opaque base color before foreground content.
			drawRect(color = baseColor)
			drawContent()
			return
		}

		val effect = ensureEffect(width, height)
		if (effect == null) {
			drawRect(color = baseColor)
			drawContent()
			return
		}

		// Dynamic highlight phase: mutate the cached shader uniform, no per-frame object creation.
		runtimeShader?.setFloatUniform(GlassAgsSource.U_HIGHLIGHT_PHASE, highlightPhase())

		val areaPosition = area.positionOnScreen
		val dx = areaPosition.x - positionOnScreen.x
		val dy = areaPosition.y - positionOnScreen.y
		lensLayer.record(IntSize(width, height)) {
			drawRect(color = baseColor)
			translate(left = dx, top = dy) {
				drawLayer(areaLayer)
			}
		}
		if (appliedEffect !== effect) {
			lensLayer.renderEffect = effect
			appliedEffect = effect
		}
		lensLayer.alpha = 1f
		drawLayer(lensLayer)
		drawContent()
	}

	private fun ensureEffect(width: Int, height: Int): RenderEffect? {
		if (!effectDirty && renderEffect != null && effectWidth == width && effectHeight == height) {
			return renderEffect
		}
		val shader = runtimeShader ?: try {
			RuntimeShader(GlassAgsSource.SOURCE).also { runtimeShader = it }
		} catch (t: Throwable) {
			// AGSL compile failure must not crash the app; fall back to solid surface.
			shaderFailed = true
			Log.e(TAG, "AGSL RuntimeShader compile failed; falling back to solid surface", t)
			return null
		}
		return try {
			GlassLensEffectFactory.create(
				shader = shader,
				widthPx = width,
				heightPx = height,
				cornerRadiusPx = cornerRadiusPx,
				edgeWidthPx = edgeWidthPx,
				refractionPx = refractionPx,
				dispersion = dispersion,
				highlight = highlight,
				tintColor = tintColor,
				tintAlpha = tintAlpha,
				blurRadiusPx = blurRadiusPx,
			).also {
				renderEffect = it
				effectDirty = false
				effectWidth = width
				effectHeight = height
			}
		} catch (t: Throwable) {
			shaderFailed = true
			Log.e(TAG, "AGSL RenderEffect creation failed; falling back to solid surface", t)
			null
		}
	}

	/** Pick the captured backdrop area that overlaps this glass node the most. */
	private fun findSourceArea(state: HazeState): HazeArea? {
		val areas = state.areas
		val gl = positionOnScreen.x
		val gt = positionOnScreen.y
		val gr = gl + nodeSize.width
		val gb = gt + nodeSize.height
		var best: HazeArea? = null
		var bestScore = 0f
		for (i in 0 until areas.size) {
			val area = areas[i]
			val layer = area.contentLayer ?: continue
			if (layer.isReleased) continue
			val ap = area.positionOnScreen
			val asz = area.size
			if (!ap.isSpecified || !asz.isSpecified) continue
			if (asz.width <= 0f || asz.height <= 0f) continue
			val overlapX = min(gr, ap.x + asz.width) - max(gl, ap.x)
			val overlapY = min(gb, ap.y + asz.height) - max(gt, ap.y)
			if (overlapX <= 0f || overlapY <= 0f) continue
			val score = overlapX * overlapY
			if (score > bestScore) {
				bestScore = score
				best = area
			}
		}
		return best
	}

	private companion object {
		const val TAG = "GlassSpike"
	}
}
