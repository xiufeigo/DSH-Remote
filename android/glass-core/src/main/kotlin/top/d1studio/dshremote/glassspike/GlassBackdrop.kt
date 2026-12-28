package top.d1studio.dshremote.glassspike

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/**
 * Opaque wrapper around Haze's [HazeState] so the public glass API stays stable even if
 * the underlying backdrop-capture library is replaced.
 */
@Stable
class GlassBackdropState internal constructor(internal val haze: HazeState)

@Composable
fun rememberGlassBackdropState(): GlassBackdropState {
	val haze = rememberHazeState(blurEnabled = true)
	return remember(haze) { GlassBackdropState(haze) }
}

/**
 * Marks background content as the backdrop source for [GlassSurface] G1/G2.
 * Apply this only to the content BEHIND glass surfaces (never to the glass surface itself).
 */
fun Modifier.glassBackdropSource(state: GlassBackdropState): Modifier =
	this.then(hazeSource(state.haze))
