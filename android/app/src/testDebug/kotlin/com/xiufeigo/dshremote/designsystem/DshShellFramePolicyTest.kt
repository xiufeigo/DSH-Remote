package com.xiufeigo.dshremote.designsystem

import org.junit.Assert.assertEquals
import org.junit.Test

class DshShellFramePolicyTest {
	@Test
	fun `phone uses compact content with specialization on or off`() {
		for (frameEnabled in listOf(false, true)) {
			for (widthDp in listOf(320f, 393f, 767.99f)) {
				val policy = computeDshShellFramePolicy(widthDp, 768f, frameEnabled)
				assertEquals(false, policy.isTablet)
				assertEquals(false, policy.useFrames)
			}
		}
	}

	@Test
	fun `tablet keeps its original frame decision`() {
		for (widthDp in listOf(768f, 1280f)) {
			val framed = computeDshShellFramePolicy(widthDp, 768f, true)
			assertEquals(true, framed.isTablet)
			assertEquals(true, framed.useFrames)

			val flat = computeDshShellFramePolicy(widthDp, 768f, false)
			assertEquals(true, flat.isTablet)
			assertEquals(false, flat.useFrames)
		}
	}

	@Test
	fun `breakpoint uses inset-safe available width instead of physical window width`() {
		// A 792dp window with 24dp cutout/navigation insets on each side has 744dp available.
		val narrow = computeDshShellFramePolicy(792f - 48f, 768f, true)
		assertEquals(false, narrow.isTablet)
		assertEquals(false, narrow.useFrames)

		val wide = computeDshShellFramePolicy(816f - 48f, 768f, true)
		assertEquals(true, wide.isTablet)
		assertEquals(true, wide.useFrames)
	}

	@Test
	fun `available width subtracts both landscape insets and clamps invalid values`() {
		assertEquals(744, dshShellAvailableWidthPx(792, 24, 24))
		assertEquals(768, dshShellAvailableWidthPx(816, 24, 24))
		assertEquals(0, dshShellAvailableWidthPx(20, 24, 24))
		assertEquals(100, dshShellAvailableWidthPx(100, -10, 0))
	}

	@Test
	fun `status strip follows drawer progress at both ends and in between`() {
		assertEquals(DshDrawerStatusStrip(0f, 0f), dshDrawerStatusStrip(0f, 336f))
		val quarter = dshDrawerStatusStrip(0.25f, 336f)
		assertEquals(0.25f, quarter.maskAlpha, 0.0001f)
		assertEquals(84f, quarter.sidebarWidthPx, 0.0001f)
		assertEquals(DshDrawerStatusStrip(1f, 336f), dshDrawerStatusStrip(1f, 336f))
	}

	@Test
	fun `status strip clamps overshoot and adapts to landscape drawer width`() {
		assertEquals(DshDrawerStatusStrip(0f, 0f), dshDrawerStatusStrip(-0.2f, 400f))
		assertEquals(DshDrawerStatusStrip(1f, 400f), dshDrawerStatusStrip(1.2f, 400f))
		val landscape = dshDrawerStatusStrip(0.5f, 280f)
		assertEquals(0.5f, landscape.maskAlpha, 0.0001f)
		assertEquals(140f, landscape.sidebarWidthPx, 0.0001f)
	}

	@Test
	fun `status strip handles zero width without invalid geometry`() {
		assertEquals(DshDrawerStatusStrip(0.5f, 0f), dshDrawerStatusStrip(0.5f, -1f))
	}
}
