package top.d1studio.dshremote.glassspike

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.d1studio.dshremote.glassspike.benchmark.GlassBenchmarkMath
import top.d1studio.dshremote.glassspike.benchmark.GlassBenchmarkRequest
import top.d1studio.dshremote.glassspike.benchmark.GlassScenario

class GlassBenchmarkTest {
	@Test
	fun steady60HzFramesProduceNoJank() {
		val frameNanos = 16_666_667L
		val timestamps = LongArray(60) { it * frameNanos }
		val stats = GlassBenchmarkMath.stats(timestamps)
		assertEquals(60, stats.frameCount)
		assertEquals(59, stats.intervalCount)
		assertEquals(60.0, stats.avgFps, 0.05)
		assertEquals(16.6667, stats.p50FrameMs, 0.01)
		assertEquals(16.6667, stats.p99FrameMs, 0.01)
		assertEquals(0, stats.jankFrames)
		assertEquals(0.0, stats.jankRate, 0.0001)
	}

	@Test
	fun longGapCountsAsJankAndAffectsP99() {
		val timestamps = longArrayOf(
			0L,
			16_666_667L,
			33_333_334L,
			133_333_334L, // 100ms gap
			150_000_001L,
		)
		val stats = GlassBenchmarkMath.stats(timestamps)
		assertEquals(5, stats.frameCount)
		assertEquals(4, stats.intervalCount)
		assertEquals(1, stats.jankFrames)
		assertEquals(0.25, stats.jankRate, 0.0001)
		assertEquals(100.0, stats.maxFrameMs, 0.001)
		assertEquals(100.0, stats.p99FrameMs, 0.001)
		assertTrue(stats.avgFps < 60.0)
	}

	@Test
	fun fewerThanTwoFramesIsEmptyStats() {
		val empty = GlassBenchmarkMath.stats(LongArray(0))
		assertEquals(0, empty.frameCount)
		assertEquals(0.0, empty.avgFps, 0.0)
		val single = GlassBenchmarkMath.stats(longArrayOf(123L))
		assertEquals(1, single.frameCount)
		assertEquals(0, single.intervalCount)
		assertEquals(0.0, single.jankRate, 0.0)
	}

	@Test
	fun requestParseDefaultsAndClampsDuration() {
		assertNull(GlassBenchmarkRequest.parse(false, null, null, null))
		val auto = GlassBenchmarkRequest.parse(true, null, null, null)
		assertNotNull(auto)
		assertEquals(GlassMode.G2, auto!!.mode)
		assertEquals(GlassScenario.BOTH, auto.scenario)
		assertEquals(GlassBenchmarkRequest.DEFAULT_DURATION_MS, auto.durationMs)

		val clampedLow = GlassBenchmarkRequest.parse(false, "g1", "composer", 10)
		assertEquals(GlassMode.G1, clampedLow!!.mode)
		assertEquals(GlassScenario.COMPOSER, clampedLow.scenario)
		assertEquals(GlassBenchmarkRequest.MIN_DURATION_MS, clampedLow.durationMs)

		val clampedHigh = GlassBenchmarkRequest.parse(false, "G0", "topbar", 999_999)
		assertEquals(GlassMode.G0, clampedHigh!!.mode)
		assertEquals(GlassScenario.LONG_LIST_TOP_BAR, clampedHigh.scenario)
		assertEquals(GlassBenchmarkRequest.MAX_DURATION_MS, clampedHigh.durationMs)
	}
}
