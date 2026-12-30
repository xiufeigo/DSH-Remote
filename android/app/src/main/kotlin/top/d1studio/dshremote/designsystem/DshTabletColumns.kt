package top.d1studio.dshremote.designsystem

import kotlin.math.max
import kotlin.math.min

/**
 * Pure JVM-testable 3-column tablet layout solver matching official DeepSeek Harness 0.4.0-rc.1
 * (`packages/client/ui-layout/src/client/columns.ts`).
 *
 * Guarantees center pane minimum width (`400dp`) while allowing free drag resizing of left sidebar
 * (`264dp..420dp`, default `280dp`, collapsed rail `56dp`) and right panel (`300dp..70%`, default `45%`).
 */
object DshTabletColumnConstants {
	const val CENTER_MIN_DP = 400f
	const val SIDEBAR_MIN_DP = 264f
	const val SIDEBAR_MAX_DP = 420f
	const val SIDEBAR_DEFAULT_DP = 280f
	const val SIDEBAR_COLLAPSED_DP = 56f
	const val RIGHTBAR_MIN_DP = 300f
	const val RIGHTBAR_MAX_RATIO = 0.70f
	const val RIGHTBAR_DEFAULT_RATIO = 0.45f
}

data class DshTabletColumnWidths(
	val leftDp: Float,
	val centerDp: Float,
	val rightDp: Float,
	val leftEffectiveCollapsed: Boolean,
	val showRightPanel: Boolean,
	val rightExpanded: Boolean,
)

fun computeDshTabletColumns(
	viewportDp: Float,
	leftCollapsed: Boolean,
	preferredLeftDp: Float,
	rightOpen: Boolean,
	preferredRightDp: Float?,
	rightExpanded: Boolean = false,
	seamGapDp: Float = 8f,
): DshTabletColumnWidths {
	val safeViewport = viewportDp.coerceAtLeast(0f)
	val clampedSidebar = preferredLeftDp.coerceIn(
		DshTabletColumnConstants.SIDEBAR_MIN_DP,
		DshTabletColumnConstants.SIDEBAR_MAX_DP,
	)
	val preferredRight = preferredRightDp ?: (safeViewport * DshTabletColumnConstants.RIGHTBAR_DEFAULT_RATIO)

	if (!rightOpen) {
		val left = if (leftCollapsed) DshTabletColumnConstants.SIDEBAR_COLLAPSED_DP else clampedSidebar
		val center = (safeViewport - left - seamGapDp).coerceAtLeast(0f)
		return DshTabletColumnWidths(
			leftDp = left,
			centerDp = center,
			rightDp = 0f,
			leftEffectiveCollapsed = leftCollapsed,
			showRightPanel = false,
			rightExpanded = false,
		)
	}

	if (rightExpanded) {
		val left = if (leftCollapsed) DshTabletColumnConstants.SIDEBAR_COLLAPSED_DP else clampedSidebar
		val right = (safeViewport - left - seamGapDp).coerceAtLeast(0f)
		return DshTabletColumnWidths(
			leftDp = left,
			centerDp = 0f,
			rightDp = right,
			leftEffectiveCollapsed = leftCollapsed,
			showRightPanel = true,
			rightExpanded = true,
		)
	}

	val twoGaps = seamGapDp * 2f
	var left = if (leftCollapsed) DshTabletColumnConstants.SIDEBAR_COLLAPSED_DP else clampedSidebar
	var effectiveCollapsed = leftCollapsed

	// Mirror official AppFrame auto-collapse when portrait width cannot fit expanded sidebar + center + rightbar.
	if (!leftCollapsed &&
		(safeViewport - left - twoGaps - DshTabletColumnConstants.CENTER_MIN_DP) < DshTabletColumnConstants.RIGHTBAR_MIN_DP &&
		(safeViewport - DshTabletColumnConstants.SIDEBAR_COLLAPSED_DP - twoGaps - DshTabletColumnConstants.CENTER_MIN_DP) >= DshTabletColumnConstants.RIGHTBAR_MIN_DP
	) {
		left = DshTabletColumnConstants.SIDEBAR_COLLAPSED_DP
		effectiveCollapsed = true
	}

	val availableForRight = safeViewport - left - twoGaps - DshTabletColumnConstants.CENTER_MIN_DP
	val maxRight = min(availableForRight, safeViewport * DshTabletColumnConstants.RIGHTBAR_MAX_RATIO)
	val right = if (availableForRight < DshTabletColumnConstants.RIGHTBAR_MIN_DP) {
		0f
	} else {
		preferredRight.coerceIn(DshTabletColumnConstants.RIGHTBAR_MIN_DP, max(DshTabletColumnConstants.RIGHTBAR_MIN_DP, maxRight))
	}
	val showRight = right > 0f
	val usedGap = if (showRight) twoGaps else seamGapDp
	val center = (safeViewport - left - right - usedGap).coerceAtLeast(0f)
	return DshTabletColumnWidths(
		leftDp = left,
		centerDp = center,
		rightDp = right,
		leftEffectiveCollapsed = effectiveCollapsed,
		showRightPanel = showRight,
		rightExpanded = false,
	)
}
