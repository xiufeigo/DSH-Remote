package com.xiufeigo.dshremote.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.xiufeigo.dshremote.glassspike.GlassMode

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
		assertEquals(Color(DshOfficial04Tokens.Light.userBubbleBg), light.userBubbleBg)
		assertEquals(Color(DshOfficial04Tokens.Dark.userBubbleBg), dark.userBubbleBg)
		assertEquals(Color(DshOfficial04Tokens.Light.buttonInfoFill), light.buttonInfoFill)
		assertEquals(Color(DshOfficial04Tokens.Dark.buttonInfoFill), dark.buttonInfoFill)
		assertEquals(Color(DshOfficial04Tokens.Light.diffAddedBg), light.diffAddedBg)
		assertEquals(Color(DshOfficial04Tokens.Dark.diffAddedBg), dark.diffAddedBg)
		assertEquals(Color(DshOfficial04Tokens.Light.brandPrimary), light.brandPrimary)
		assertEquals(Color(DshOfficial04Tokens.Dark.brandPrimary), dark.brandPrimary)
		assertEquals(Color(DshOfficial04Tokens.Light.bgMask1), light.bgMask1)
		assertEquals(Color(DshOfficial04Tokens.Dark.bgMask1), dark.bgMask1)
		assertEquals(Color(DshOfficial04Tokens.Light.labelInverted), light.labelInverted)
		assertEquals(Color(DshOfficial04Tokens.Dark.labelInverted), dark.labelInverted)
		assertEquals(Color(DshOfficial04Tokens.Light.shikiKeyword), light.shikiKeyword)
		assertEquals(Color(DshOfficial04Tokens.Dark.shikiKeyword), dark.shikiKeyword)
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
	fun `spacing and typography helpers expose paired official tokens`() {
		val spacing = DshSpacingScale()
		val typography = DshTypographyScale()
		assertEquals(4.dp, spacing.xs)
		assertEquals(8.dp, spacing.md)
		assertEquals(16.dp, spacing.xl)
		val body = typography.body14()
		assertEquals(14f, body.fontSize.value, 0.001f)
		assertEquals(22f, body.lineHeight.value, 0.001f)
		val display = typography.display24()
		assertEquals(24f, display.fontSize.value, 0.001f)
		assertEquals(32f, display.lineHeight.value, 0.001f)
	}

	@Test
	fun `hairline rounds down to whole physical pixels with minimum 1px including tablet dpr 2_2`() {
		assertEquals(1, DshHairline.physicalPx(1.0f))
		assertEquals(1, DshHairline.physicalPx(1.5f))
		assertEquals(1, DshHairline.physicalPx(2.0f))
		assertEquals(1, DshHairline.physicalPx(2.2f))
		assertEquals(1, DshHairline.physicalPx(2.625f))
		assertEquals(1, DshHairline.physicalPx(3.0f))
		assertEquals(1, DshHairline.physicalPx(3.5f))
		assertEquals(2, DshHairline.physicalPx(4.0f))
		assertEquals(1f / 2.2f, DshHairline.widthDp(2.2f).value, 0.0001f)
		assertEquals(0.5f, DshHairline.widthDp(2.0f).value, 0.0001f)
		assertEquals(0.5f, DshHairline.widthDp(4.0f).value, 0.0001f)
		assertEquals(1f / 3f, DshHairline.widthDp(3.0f).value, 0.0001f)
	}

	@Test
	fun `specialization toggle switches SV-01 SV-05 and SV-06 back to official 0_4 defaults`() {
		val specialized = dshSpecializationTokens(enabled = true)
		val pureOfficial = dshSpecializationTokens(enabled = false)
		assertTrue(specialized.enabled)
		assertTrue(specialized.tabletFrameEnabled)
		assertEquals(14.dp, specialized.tabletCardRadius)
		assertEquals(14.dp, specialized.settingsCardRadius)
		assertEquals(32.dp, specialized.serverPickerControlHeight)
		assertFalse(pureOfficial.enabled)
		assertFalse(pureOfficial.tabletFrameEnabled)
		assertEquals(0.dp, pureOfficial.tabletCardRadius)
		assertEquals(20.dp, pureOfficial.settingsCardRadius)
		assertEquals(36.dp, pureOfficial.serverPickerControlHeight)
		assertTrue(pureOfficial.tabletCardBorderUsesHairline)
	}

	@Test
	fun `glass dimensions and mode resolution keep G0 default and degrade cleanly`() {
		val dims = DshDimensions()
		assertEquals(280.dp, dims.tabletLeftSidebarDefaultWidth)
		assertEquals(56.dp, dims.tabletLeftRailWidth)
		assertEquals(34.dp, dims.floatingScrollToBottomSize)
		assertEquals(GlassMode.G0, GlassMode.G0.resolve(hasBackdrop = false, sdkInt = 37))
		assertEquals(GlassMode.G0, GlassMode.G2.resolve(hasBackdrop = false, sdkInt = 37))
		assertEquals(GlassMode.G0, GlassMode.G2.resolve(hasBackdrop = true, sdkInt = 32))
		assertEquals(GlassMode.G2, GlassMode.G2.resolve(hasBackdrop = true, sdkInt = 33))
		assertEquals(GlassMode.G1, GlassMode.G1.resolve(hasBackdrop = true, sdkInt = 31))
	}

	@Test
	fun `computeDshTabletColumns matches official 0_4 ratio and center minimum`() {
		// Landscape tablet (1454dp inner width)
		val landscapeDefault = computeDshTabletColumns(
			viewportDp = 1454f,
			leftCollapsed = false,
			preferredLeftDp = 280f,
			rightOpen = true,
			preferredRightDp = null,
		)
		assertEquals(280f, landscapeDefault.leftDp, 0.5f)
		assertEquals(1454f * 0.45f, landscapeDefault.rightDp, 0.5f)
		assertTrue(landscapeDefault.centerDp >= DshTabletColumnConstants.CENTER_MIN_DP)
		assertFalse(landscapeDefault.leftEffectiveCollapsed)

		// Dragging right panel past limit stays capped by center >= 400dp and <= 70%
		val landscapeClamped = computeDshTabletColumns(
			viewportDp = 1454f,
			leftCollapsed = false,
			preferredLeftDp = 280f,
			rightOpen = true,
			preferredRightDp = 1200f,
		)
		assertEquals(758f, landscapeClamped.rightDp, 0.5f) // 1454 - 280 - 16 - 400
		assertEquals(400f, landscapeClamped.centerDp, 0.5f)

		// Portrait tablet (970dp inner width) auto-collapses left sidebar to 0dp (no rail) when rightbar opens
		val portrait = computeDshTabletColumns(
			viewportDp = 970f,
			leftCollapsed = false,
			preferredLeftDp = 280f,
			rightOpen = true,
			preferredRightDp = null,
		)
		assertTrue(portrait.leftEffectiveCollapsed)
		assertEquals(DshTabletColumnConstants.SIDEBAR_COLLAPSED_DP, portrait.leftDp, 0.5f)
		assertEquals(0f, portrait.leftDp, 0.5f)
		assertEquals(970f, portrait.centerDp + portrait.rightDp + 8f, 0.5f)
		assertTrue(portrait.centerDp >= DshTabletColumnConstants.CENTER_MIN_DP)
		assertTrue(portrait.rightDp >= DshTabletColumnConstants.RIGHTBAR_MIN_DP)

		// Explicit collapsed left sidebar reserves zero width and zero left seam gap in all rightbar modes
		val collapsedSolo = computeDshTabletColumns(
			viewportDp = 1454f,
			leftCollapsed = true,
			preferredLeftDp = 280f,
			rightOpen = false,
			preferredRightDp = null,
		)
		assertEquals(0f, collapsedSolo.leftDp, 0.5f)
		assertEquals(1454f, collapsedSolo.centerDp, 0.5f)

		val collapsedWithRight = computeDshTabletColumns(
			viewportDp = 1454f,
			leftCollapsed = true,
			preferredLeftDp = 280f,
			rightOpen = true,
			preferredRightDp = null,
		)
		assertEquals(0f, collapsedWithRight.leftDp, 0.5f)
		assertEquals(1454f, collapsedWithRight.centerDp + collapsedWithRight.rightDp + 8f, 0.5f)

		val collapsedRightExpanded = computeDshTabletColumns(
			viewportDp = 1454f,
			leftCollapsed = true,
			preferredLeftDp = 280f,
			rightOpen = true,
			preferredRightDp = null,
			rightExpanded = true,
		)
		assertEquals(0f, collapsedRightExpanded.leftDp, 0.5f)
		assertEquals(1454f, collapsedRightExpanded.rightDp, 0.5f)

		// Expanded fullscreen right panel hides center column
		val expanded = computeDshTabletColumns(
			viewportDp = 1454f,
			leftCollapsed = false,
			preferredLeftDp = 280f,
			rightOpen = true,
			preferredRightDp = 500f,
			rightExpanded = true,
		)
		assertTrue(expanded.rightExpanded)
		assertEquals(0f, expanded.centerDp, 0.5f)
		assertEquals(1454f - 280f - 8f, expanded.rightDp, 0.5f)
	}
}
