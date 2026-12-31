package top.d1studio.dshremote.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DshMobileDrawerMotionTest {
	@Test
	fun `edge target is at least 32dp and follows larger system insets`() {
		assertEquals(32f * 2.75f, dshDrawerEdgeWidthPx(2.75f, 0), 0.001f)
		assertEquals(32f * 2.75f, dshDrawerEdgeWidthPx(2.75f, 54), 0.001f)
		assertEquals(162f, dshDrawerEdgeWidthPx(2.75f, 140), 0.001f)
	}

	@Test
	fun `progress follows drag and clamps at both ends including reverse`() {
		assertEquals(0.25f, dshDrawerProgress(0f, 100f, 400f), 0.0001f)
		assertEquals(0f, dshDrawerProgress(0f, -80f, 400f), 0.0001f)
		assertEquals(0.5f, dshDrawerProgress(1f, -200f, 400f), 0.0001f)
		assertEquals(1f, dshDrawerProgress(1f, 80f, 400f), 0.0001f)
		assertEquals(0.4f, dshDrawerProgress(0.4f, 50f, 0f), 0.0001f)
	}

	@Test
	fun `closed drawer claims only clear rightward drags starting at the left edge`() {
		val slop = 8f
		assertEquals(
			DshDrawerGestureDecision.Wait,
			dshDrawerGestureDecision(false, 20f, 6f, 4f, slop, 88f),
		)
		assertEquals(
			DshDrawerGestureDecision.Claim,
			dshDrawerGestureDecision(false, 20f, 40f, 5f, slop, 88f),
		)
		assertEquals(
			DshDrawerGestureDecision.Reject,
			dshDrawerGestureDecision(false, 20f, -40f, 5f, slop, 88f),
		)
		assertEquals(
			DshDrawerGestureDecision.Reject,
			dshDrawerGestureDecision(false, 20f, 40f, 40f, slop, 88f),
		)
		assertEquals(
			DshDrawerGestureDecision.Reject,
			dshDrawerGestureDecision(false, 120f, 40f, 5f, slop, 88f),
		)
	}

	@Test
	fun `open drawer claims clear leftward drags and ignores rightward drags`() {
		val slop = 8f
		assertEquals(
			DshDrawerGestureDecision.Claim,
			dshDrawerGestureDecision(true, 200f, -40f, 5f, slop, 88f),
		)
		assertEquals(
			DshDrawerGestureDecision.Reject,
			dshDrawerGestureDecision(true, 200f, 40f, 5f, slop, 88f),
		)
		assertEquals(
			DshDrawerGestureDecision.Reject,
			dshDrawerGestureDecision(true, 200f, -40f, 40f, slop, 88f),
		)
	}

	@Test
	fun `release settles by velocity first then by half distance`() {
		// density 2.75 => fling threshold 1100 px/s
		assertTrue(dshDrawerSettleOpen(0.1f, 1200f, 2.75f))
		assertFalse(dshDrawerSettleOpen(0.9f, -1200f, 2.75f))
		assertFalse(dshDrawerSettleOpen(0.49f, 100f, 2.75f))
		assertTrue(dshDrawerSettleOpen(0.5f, 100f, 2.75f))
		assertTrue(dshDrawerSettleOpen(0.7f, -100f, 2.75f))
	}

	@Test
	fun `short flicks survive sparse samples in both directions`() {
		val open = dshDrawerReleaseVelocity(0f, 292f, 122, 8, false, 2.75f)
		val close = dshDrawerReleaseVelocity(-91f, -352f, 145, 12, false, 2.75f)
		assertTrue(dshDrawerSettleOpen(0.35f, open, 2.75f))
		assertFalse(dshDrawerSettleOpen(0.6f, close, 2.75f))
	}

	@Test
	fun `pauses reversals and small movements do not trigger a fallback fling`() {
		assertEquals(0f, dshDrawerReleaseVelocity(2400f, 292f, 180, 80, false, 2.75f), 0f)
		assertEquals(-80f, dshDrawerReleaseVelocity(-80f, 292f, 122, 8, true, 2.75f), 0f)
		assertEquals(0f, dshDrawerReleaseVelocity(0f, 32f, 20, 8, false, 2.75f), 0f)
		assertEquals(-2000f, dshDrawerReleaseVelocity(-2000f, 292f, 122, 8, true, 2.75f), 0f)
	}

	@Test
	fun `settle duration honours reduced motion`() {
		assertEquals(220, dshDrawerSettleDurationMs(targetOpen = true, reducedMotion = false))
		assertEquals(180, dshDrawerSettleDurationMs(targetOpen = false, reducedMotion = false))
		assertEquals(0, dshDrawerSettleDurationMs(targetOpen = true, reducedMotion = true))
		assertEquals(0, dshDrawerSettleDurationMs(targetOpen = false, reducedMotion = true))
	}
}
