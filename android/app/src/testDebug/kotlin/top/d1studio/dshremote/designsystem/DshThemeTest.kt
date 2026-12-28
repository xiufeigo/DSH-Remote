package top.d1studio.dshremote.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DshThemeTest {
	@Test
	fun `pinned official 0_4_0_rc1 snapshot metadata matches`() {
		assertEquals("dsh-v0.4.0-rc.1", DshOfficial04Tokens.SNAPSHOT_TAG)
		assertEquals("0.4.0-rc.1", DshOfficial04Tokens.SNAPSHOT_VERSION)
		assertEquals("a27af8b2726eccfcbdbffc1c79b5100248bb81bc", DshOfficial04Tokens.SNAPSHOT_COMMIT)
		assertEquals(2, DshOfficial04Tokens.FOCUS_RING_WIDTH_DP)
	}

	@Test
	fun `light and dark color schemes consume official snapshot tokens distinctly`() {
		val light = dshColorScheme(darkTheme = false)
		val dark = dshColorScheme(darkTheme = true)
		assertFalse(light.isDark)
		assertTrue(dark.isDark)
		assertEquals(Color(DshOfficial04Tokens.Light.bgBase), light.bgBase)
		assertEquals(Color(DshOfficial04Tokens.Dark.bgBase), dark.bgBase)
		assertNotEquals(light.bgBase, dark.bgBase)
		assertNotEquals(light.labelPrimary, dark.labelPrimary)
		assertEquals(Color(DshOfficial04Tokens.Light.borderL1), light.menuStroke)
		assertEquals(Color(DshOfficial04Tokens.Dark.borderL3), dark.menuStroke)
	}

	@Test
	fun `official radius scale matches R4 through R28`() {
		val radii = DshRadiusScale()
		assertEquals(4.dp, radii.xs)
		assertEquals(8.dp, radii.sm)
		assertEquals(12.dp, radii.md)
		assertEquals(16.dp, radii.lg)
		assertEquals(20.dp, radii.xl)
		assertEquals(28.dp, radii.panel)
	}

	@Test
	fun `hairline rounds down to whole physical pixels with minimum 1px`() {
		assertEquals(1, DshHairline.physicalPx(1.0f))
		assertEquals(1, DshHairline.physicalPx(1.5f))
		assertEquals(1, DshHairline.physicalPx(2.0f))
		assertEquals(1, DshHairline.physicalPx(2.625f))
		assertEquals(1, DshHairline.physicalPx(3.0f))
		assertEquals(1, DshHairline.physicalPx(3.5f))
		assertEquals(2, DshHairline.physicalPx(4.0f))
		assertEquals(0.5f, DshHairline.widthDp(2.0f).value, 0.0001f)
		assertEquals(0.5f, DshHairline.widthDp(4.0f).value, 0.0001f)
		assertEquals(1f / 3f, DshHairline.widthDp(3.0f).value, 0.0001f)
	}

	@Test
	fun `specialization toggle switches SV-01 and SV-05 back to official 0_4 defaults`() {
		val specialized = dshSpecializationTokens(enabled = true)
		val pureOfficial = dshSpecializationTokens(enabled = false)
		assertTrue(specialized.enabled)
		assertTrue(specialized.tabletFrameEnabled)
		assertEquals(14.dp, specialized.tabletCardRadius)
		assertEquals(14.dp, specialized.settingsCardRadius)
		assertFalse(pureOfficial.enabled)
		assertFalse(pureOfficial.tabletFrameEnabled)
		assertEquals(0.dp, pureOfficial.tabletCardRadius)
		assertEquals(20.dp, pureOfficial.settingsCardRadius)
		assertTrue(pureOfficial.tabletCardBorderUsesHairline)
	}
}
