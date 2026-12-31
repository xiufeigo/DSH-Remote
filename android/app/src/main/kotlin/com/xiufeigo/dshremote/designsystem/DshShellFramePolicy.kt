package com.xiufeigo.dshremote.designsystem

internal data class DshShellFramePolicy(
	val isTablet: Boolean,
	val useFrames: Boolean,
)

internal fun dshShellAvailableWidthPx(windowWidthPx: Int, leftInsetPx: Int, rightInsetPx: Int): Int =
	(windowWidthPx - leftInsetPx.coerceAtLeast(0) - rightInsetPx.coerceAtLeast(0)).coerceAtLeast(0)

/** Width must already exclude horizontal system insets, matching the content's constraints. */
internal fun computeDshShellFramePolicy(
	availableWidthDp: Float,
	drawerBreakpointDp: Float,
	tabletFrameEnabled: Boolean,
): DshShellFramePolicy {
	val isTablet = availableWidthDp >= drawerBreakpointDp
	return DshShellFramePolicy(isTablet, isTablet && tabletFrameEnabled)
}

internal data class DshDrawerStatusStrip(
	val maskAlpha: Float,
	val sidebarWidthPx: Float,
)

/** Same progress paints the phone drawer and scrim above and below the status-bar inset. */
internal fun dshDrawerStatusStrip(
	progress: Float,
	drawerWidthPx: Float,
): DshDrawerStatusStrip {
	val p = progress.coerceIn(0f, 1f)
	return DshDrawerStatusStrip(
		maskAlpha = p,
		sidebarWidthPx = drawerWidthPx.coerceAtLeast(0f) * p,
	)
}
