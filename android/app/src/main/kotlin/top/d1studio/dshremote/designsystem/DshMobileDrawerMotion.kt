package top.d1studio.dshremote.designsystem

import kotlin.math.abs

/** Pure, unit-testable motion rules for the compact-layout left drawer edge swipe. */
internal enum class DshDrawerGestureDecision {
	Wait,
	Claim,
	Reject,
}

internal object DshMobileDrawerMotion {
	const val EDGE_WIDTH_DP = 32f
	const val EXCLUSION_WIDTH_DP = 32f
	const val EXCLUSION_HEIGHT_DP = 200f
	const val DISTANCE_THRESHOLD = 0.5f
	const val FLING_VELOCITY_DP_PER_SEC = 400f
	const val HORIZONTAL_DOMINANCE = 1.2f
	const val OPEN_DURATION_MS = 220
	const val CLOSE_DURATION_MS = 180
}

/**
 * Left-edge touch target: at least 32dp, widened if the platform reports a larger
 * system gesture inset on the left. Keep an inner strip available even when
 * the system takes the entire reported inset for Back.
 */
internal fun dshDrawerEdgeWidthPx(density: Float, systemGestureLeftPx: Int): Float =
	maxOf(DshMobileDrawerMotion.EDGE_WIDTH_DP * density, systemGestureLeftPx + 8f * density)

/** Progress follows the finger from either end and clamps at 0/1. */
internal fun dshDrawerProgress(startProgress: Float, dxPx: Float, drawerWidthPx: Float): Float =
	if (drawerWidthPx <= 0f) {
		startProgress.coerceIn(0f, 1f)
	} else {
		(startProgress + dxPx / drawerWidthPx).coerceIn(0f, 1f)
	}

/**
 * Decide whether a candidate gesture should keep waiting, be claimed as a drawer drag,
 * or be rejected so child scrolling/clicks/other edges stay untouched.
 */
internal fun dshDrawerGestureDecision(
	isOpen: Boolean,
	downX: Float,
	dx: Float,
	dy: Float,
	touchSlop: Float,
	edgeWidthPx: Float,
): DshDrawerGestureDecision {
	if (abs(dx) <= touchSlop && abs(dy) <= touchSlop) return DshDrawerGestureDecision.Wait
	val clearlyHorizontal = abs(dx) > touchSlop &&
		abs(dx) > abs(dy) * DshMobileDrawerMotion.HORIZONTAL_DOMINANCE
	if (!clearlyHorizontal) return DshDrawerGestureDecision.Reject
	if (isOpen) {
		return if (dx < 0f) DshDrawerGestureDecision.Claim else DshDrawerGestureDecision.Reject
	}
	if (downX > edgeWidthPx) return DshDrawerGestureDecision.Reject
	return if (dx > 0f) DshDrawerGestureDecision.Claim else DshDrawerGestureDecision.Reject
}

/** Batched touch events can leave the tracker without enough samples for short flicks. */
internal fun dshDrawerReleaseVelocity(
	tracked: Float,
	dx: Float,
	elapsedMs: Long,
	idleMs: Long,
	reversed: Boolean,
	density: Float,
): Float {
	if (idleMs > 50L) return 0f
	if (reversed || elapsedMs !in 1L..200L || abs(dx) < 24f * density ||
		abs(tracked) >= DshMobileDrawerMotion.FLING_VELOCITY_DP_PER_SEC * density) return tracked
	return dx * 1000f / elapsedMs
}

/** Release settles open by fling velocity first, then by dragged distance. */
internal fun dshDrawerSettleOpen(
	progress: Float,
	velocityPxPerSec: Float,
	density: Float,
): Boolean {
	val thresholdPx = DshMobileDrawerMotion.FLING_VELOCITY_DP_PER_SEC * density
	if (velocityPxPerSec >= thresholdPx) return true
	if (velocityPxPerSec <= -thresholdPx) return false
	return progress.coerceIn(0f, 1f) >= DshMobileDrawerMotion.DISTANCE_THRESHOLD
}

internal fun dshDrawerSettleDurationMs(targetOpen: Boolean, reducedMotion: Boolean): Int = when {
	reducedMotion -> 0
	targetOpen -> DshMobileDrawerMotion.OPEN_DURATION_MS
	else -> DshMobileDrawerMotion.CLOSE_DURATION_MS
}
