package top.d1studio.dshremote.glassspike

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlassModeTest {
	@Test
	fun g0AlwaysResolvesToSolid() {
		assertEquals(GlassMode.G0, GlassMode.G0.resolve(hasBackdrop = true, sdkInt = 36))
		assertEquals(GlassMode.G0, GlassMode.G0.resolve(hasBackdrop = false, sdkInt = 24))
	}

	@Test
	fun g1NeedsBackdropAndRenderEffectApi() {
		assertEquals(GlassMode.G0, GlassMode.G1.resolve(hasBackdrop = false, sdkInt = 36))
		assertEquals(GlassMode.G0, GlassMode.G1.resolve(hasBackdrop = true, sdkInt = 30))
		assertEquals(GlassMode.G1, GlassMode.G1.resolve(hasBackdrop = true, sdkInt = 31))
		assertEquals(GlassMode.G1, GlassMode.G1.resolve(hasBackdrop = true, sdkInt = 36))
	}

	@Test
	fun g2NeedsBackdropAndRuntimeShaderApi() {
		assertEquals(GlassMode.G0, GlassMode.G2.resolve(hasBackdrop = false, sdkInt = 36))
		assertEquals(GlassMode.G0, GlassMode.G2.resolve(hasBackdrop = true, sdkInt = 32))
		assertEquals(GlassMode.G2, GlassMode.G2.resolve(hasBackdrop = true, sdkInt = 33))
		assertEquals(GlassMode.G2, GlassMode.G2.resolve(hasBackdrop = true, sdkInt = 36))
	}

	@Test
	fun parseIsCaseInsensitiveAndRejectsUnknown() {
		assertEquals(GlassMode.G0, GlassMode.parse("g0"))
		assertEquals(GlassMode.G1, GlassMode.parse(" G1 "))
		assertEquals(GlassMode.G2, GlassMode.parse("G2"))
		assertNull(GlassMode.parse("G3"))
		assertNull(GlassMode.parse(null))
	}
}
