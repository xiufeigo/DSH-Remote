package com.xiufeigo.dshremote.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DshEffortSliderTest {
	@Test fun `thumb follows the finger between stops and clamps at capsule ends`() {
		assertEquals(0f, effortFraction(-10f, 200f, 40f), 0f)
		assertEquals(0f, effortFraction(20f, 200f, 40f), 0f)
		assertEquals(0.375f, effortFraction(80f, 200f, 40f), 0f)
		assertEquals(1f, effortFraction(180f, 200f, 40f), 0f)
		assertEquals(1f, effortFraction(220f, 200f, 40f), 0f)
		assertTrue(effortFraction(20f, 40f, 40f).isFinite())
	}

	@Test fun `preview and release use the same nearest stop in both directions`() {
		for (count in 2..9) {
			for (i in 0 until count) {
				assertEquals(i, effortStop(i.toFloat() / (count - 1), count))
			}
		}
		assertEquals(2, effortStop(0.75f, 3))
		assertEquals(1, effortStop(0.749f, 3))
		assertEquals(0, effortStop(0.24f, 3))
	}

	@Test fun `bubble travels right with the shimmer and wraps offscreen`() {
		fun x(t: Float, offset: Float) = effortFlowX(t, offset, 240f, 36f)
		val travel = x(0.4f, 0f) - x(0.3f, 0f)
		assertTrue(travel > 0f)
		assertEquals(travel, x(0.4f, 0.2f) - x(0.3f, 0.2f), 0.001f)
		assertTrue(x(0.799f, 0.2f) > 240f)
		assertTrue(x(0.801f, 0.2f) < 0f)
		assertEquals(x(0f, 0.2f), x(1f, 0.2f), 0.001f)
	}

	@Test fun `bubbles bob vertically without jumping at the loop boundary`() {
		for (baseline in listOf(0.2f, 0.5f, 0.8f)) {
			val ys = (0..120).map { effortBubbleY(it / 120f, 1.4f, baseline) }
			assertTrue(ys.max() - ys.min() > 0.3f)
			assertTrue(ys.all { it in 0.1f..0.9f })
			assertEquals(ys.first(), ys.last(), 0.0001f)
		}
	}

	@Test fun `ultra bubbles cover full loop continuously without wraparound gap`() {
		assertTrue(ultraEffortStars.all { it.xFrac in 0f..<1f })
		val sorted = ultraEffortStars.map { it.xFrac }.sorted()
		for (i in 0 until sorted.lastIndex) {
			assertTrue("Interior gap ${sorted[i + 1] - sorted[i]} too large", sorted[i + 1] - sorted[i] <= 0.065f)
		}
		val wrapGap = (1f - sorted.last()) + sorted.first()
		assertTrue("Wrap-around gap $wrapGap too large", wrapGap <= 0.065f)

		val corridorStart = 18f
		val corridorEnd = 186f
		for (step in 0..99) {
			val t = step / 100f
			val visible = ultraEffortStars
				.map { effortFlowX(t, it.xFrac, 240f, 36f) }
				.filter { it in corridorStart..corridorEnd }
				.sorted()
			assertTrue("Expected visible bubbles at phase=$t", visible.isNotEmpty())
			val points = listOf(corridorStart) + visible + listOf(corridorEnd)
			for (i in 0 until points.lastIndex) {
				val dist = points[i + 1] - points[i]
				assertTrue("Gap $dist px too wide at phase=$t between ${points[i]} and ${points[i + 1]}", dist <= 25f)
			}
		}
	}
}
