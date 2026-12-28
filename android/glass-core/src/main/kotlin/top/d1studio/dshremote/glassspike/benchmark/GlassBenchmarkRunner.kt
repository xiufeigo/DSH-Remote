package top.d1studio.dshremote.glassspike.benchmark

import android.view.Choreographer
import kotlinx.coroutines.suspendCancellableCoroutine
import top.d1studio.dshremote.glassspike.GlassMode
import kotlin.coroutines.resume

/**
 * Instrumentation entry for G0/G1/G2 frame sampling. It posts a Choreographer callback
 * while the demo screen is scrolling (see GlassDemoScreen) and aggregates frame intervals.
 * Must be called on the main thread with a live Activity (e.g. from LaunchedEffect).
 * Real device results are required before claiming any fps/power outcome.
 */
object GlassBenchmarkRunner {
	const val DEFAULT_WARMUP_MS: Long = 300L

	suspend fun measure(
		mode: GlassMode,
		scenario: GlassScenario,
		durationMs: Long,
		warmupMs: Long = DEFAULT_WARMUP_MS,
	): FrameStats = suspendCancellableCoroutine { cont ->
		val choreographer = Choreographer.getInstance()
		val estimatedFrames = ((durationMs + warmupMs) / 8L).toInt().coerceAtLeast(64L.toInt()) + 32
		var samples = LongArray(estimatedFrames)
		var count = 0
		var firstFrameNanos = -1L
		var sampleStartNanos = -1L
		val warmupNanos = warmupMs * 1_000_000L
		val durationNanos = durationMs * 1_000_000L

		lateinit var callback: Choreographer.FrameCallback
		callback = object : Choreographer.FrameCallback {
			override fun doFrame(frameTimeNanos: Long) {
				if (!cont.isActive) return
				if (firstFrameNanos < 0L) firstFrameNanos = frameTimeNanos
				if (sampleStartNanos < 0L && frameTimeNanos - firstFrameNanos >= warmupNanos) {
					sampleStartNanos = frameTimeNanos
				}
				if (sampleStartNanos >= 0L) {
					if (count == samples.size) {
						samples = samples.copyOf(samples.size * 2)
					}
					samples[count++] = frameTimeNanos
					if (frameTimeNanos - sampleStartNanos >= durationNanos) {
						choreographer.removeFrameCallback(this)
						cont.resume(GlassBenchmarkMath.stats(samples.copyOf(count)))
						return
					}
				}
				choreographer.postFrameCallback(this)
			}
		}
		cont.invokeOnCancellation { choreographer.removeFrameCallback(callback) }
		choreographer.postFrameCallback(callback)
	}
}
