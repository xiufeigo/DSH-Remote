package com.xiufeigo.dshremote.glassspike.benchmark

import com.xiufeigo.dshremote.glassspike.GlassMode

enum class GlassScenario(val label: String) {
	LONG_LIST_TOP_BAR("topbar"),
	COMPOSER("composer"),
	BOTH("both"),
	;

	companion object {
		fun parse(raw: String?): GlassScenario? =
			entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) || it.label.equals(raw?.trim(), ignoreCase = true) }
	}
}

/**
 * In-app benchmark request parsed from Activity intent extras (pure; unit-testable on JVM).
 * ADB entry: am start ... --ez glass_auto_benchmark true --es glass_mode G2
 *            --es glass_scenario both --ei glass_benchmark_ms 5000
 */
data class GlassBenchmarkRequest(
	val mode: GlassMode,
	val scenario: GlassScenario,
	val durationMs: Long,
) {
	companion object {
		const val DEFAULT_DURATION_MS: Long = 5_000L
		const val MIN_DURATION_MS: Long = 1_000L
		const val MAX_DURATION_MS: Long = 30_000L

		fun parse(
			autoBenchmark: Boolean,
			modeRaw: String?,
			scenarioRaw: String?,
			durationMs: Int?,
		): GlassBenchmarkRequest? {
			val hasSignal = autoBenchmark ||
				!modeRaw.isNullOrBlank() ||
				!scenarioRaw.isNullOrBlank() ||
				(durationMs != null && durationMs > 0)
			if (!hasSignal) return null
			val mode = GlassMode.parse(modeRaw) ?: GlassMode.G2
			val scenario = GlassScenario.parse(scenarioRaw) ?: GlassScenario.BOTH
			val requested = durationMs?.takeIf { it > 0 }?.toLong() ?: DEFAULT_DURATION_MS
			return GlassBenchmarkRequest(
				mode = mode,
				scenario = scenario,
				durationMs = requested.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS),
			)
		}
	}
}

/**
 * Frame-time statistics from Choreographer vsync timestamps (nanoseconds).
 * This is an instrumentation measurement entry, not a frame-rate claim: results only mean
 * something when actually run on a target device.
 */
data class FrameStats(
	val frameCount: Int,
	val intervalCount: Int,
	val durationMs: Double,
	val avgFps: Double,
	val p50FrameMs: Double,
	val p90FrameMs: Double,
	val p99FrameMs: Double,
	val maxFrameMs: Double,
	val jankFrames: Int,
	val jankRate: Double,
) {
	fun toLogLine(mode: GlassMode, scenario: GlassScenario): String = String.format(
		java.util.Locale.US,
		"glass_bench mode=%s scenario=%s frames=%d intervals=%d durationMs=%.1f avgFps=%.2f p50Ms=%.2f p90Ms=%.2f p99Ms=%.2f maxMs=%.2f jankFrames=%d jankRate=%.4f",
		mode.name,
		scenario.label,
		frameCount,
		intervalCount,
		durationMs,
		avgFps,
		p50FrameMs,
		p90FrameMs,
		p99FrameMs,
		maxFrameMs,
		jankFrames,
		jankRate,
	)

	fun summary(): String = String.format(
		java.util.Locale.US,
		"%.1f fps · p50 %.1fms · p99 %.1fms · jank %.1f%%",
		avgFps,
		p50FrameMs,
		p99FrameMs,
		jankRate * 100.0,
	)
}

object GlassBenchmarkMath {
	/**
	 * Jank threshold: one missed 60Hz vsync (1.5 × 16.6667ms) to avoid flagging normal
	 * vsync jitter on 60Hz devices.
	 */
	const val JANK_THRESHOLD_MS: Double = 25.0

	fun stats(frameTimesNanos: LongArray): FrameStats {
		val n = frameTimesNanos.size
		if (n < 2) {
			return FrameStats(
				frameCount = n,
				intervalCount = 0,
				durationMs = 0.0,
				avgFps = 0.0,
				p50FrameMs = 0.0,
				p90FrameMs = 0.0,
				p99FrameMs = 0.0,
				maxFrameMs = 0.0,
				jankFrames = 0,
				jankRate = 0.0,
			)
		}
		val intervals = DoubleArray(n - 1)
		var jankFrames = 0
		var maxInterval = 0.0
		for (i in 0 until n - 1) {
			val dtMs = (frameTimesNanos[i + 1] - frameTimesNanos[i]) / 1_000_000.0
			val interval = if (dtMs < 0.0) 0.0 else dtMs
			intervals[i] = interval
			if (interval > JANK_THRESHOLD_MS) jankFrames++
			if (interval > maxInterval) maxInterval = interval
		}
		val sorted = intervals.copyOf()
		sorted.sort()
		val durationMs = (frameTimesNanos[n - 1] - frameTimesNanos[0]) / 1_000_000.0
		val avgFps = if (durationMs > 0.0) intervals.size * 1000.0 / durationMs else 0.0
		return FrameStats(
			frameCount = n,
			intervalCount = intervals.size,
			durationMs = durationMs,
			avgFps = avgFps,
			p50FrameMs = percentile(sorted, 0.50),
			p90FrameMs = percentile(sorted, 0.90),
			p99FrameMs = percentile(sorted, 0.99),
			maxFrameMs = maxInterval,
			jankFrames = jankFrames,
			jankRate = jankFrames.toDouble() / intervals.size,
		)
	}

	private fun percentile(sorted: DoubleArray, p: Double): Double {
		if (sorted.isEmpty()) return 0.0
		val index = kotlin.math.ceil(p * sorted.size).toInt() - 1
		return sorted[index.coerceIn(0, sorted.size - 1)]
	}
}
