package top.d1studio.dshremote.designsystem

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange

/** Shared drag/animation state for the compact-layout left drawer. */
internal class DshMobileDrawerDragState(initiallyOpen: Boolean) {
	var progress by mutableFloatStateOf(if (initiallyOpen) 1f else 0f)
	val visible by derivedStateOf { progress > 0f }
	private var dragging = false
	// A short drag can start and end within one frame without changing the open flag.
	var releases by mutableIntStateOf(0)
		private set

	fun dragTo(value: Float) {
		dragging = true
		progress = value
	}

	fun release() {
		dragging = false
		releases++
	}

	suspend fun settle(open: Boolean, reducedMotion: Boolean) {
		val target = if (open) 1f else 0f
		val duration = dshDrawerSettleDurationMs(open, reducedMotion)
		if (dragging || progress == target) return
		if (duration == 0) {
			progress = target
			return
		}
		val generation = releases
		animate(progress, target, animationSpec = tween(duration, easing = FastOutSlowInEasing)) { value, _ ->
			if (!dragging && generation == releases) progress = value
		}
	}
}

/**
 * Observe pointer events in the Initial pass so a consuming child (turn navigator,
 * horizontal scroller, clickable) cannot hide the candidate gesture. Nothing is
 * consumed before a clear horizontal drag crosses touchSlop. Outside the edge
 * strip all drags on the closed drawer belong to the content.
 */
internal suspend fun PointerInputScope.detectDshMobileDrawerGestures(
	controller: DshMobileDrawerDragState,
	open: Boolean,
	drawerWidthPx: Float,
	edgeWidthPx: Float,
	onChange: (Boolean) -> Unit,
) {
	val touchSlop = viewConfiguration.touchSlop
	awaitEachGesture {
		val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
		if (down.isConsumed || (!open && down.position.x > edgeWidthPx)) return@awaitEachGesture
		val tracker = VelocityTracker()
		tracker.addPointerInputChange(down)
		var startProgress = controller.progress
		var lastMove = down.uptimeMillis
		var reversed = false
		var claimed = false
		try {
			while (true) {
				val event = awaitPointerEvent(PointerEventPass.Initial)
				val change = event.changes.singleOrNull() ?: break
				// Compose delivers a consumed up when the platform cancels a stream.
				if (change.id != down.id || change.isConsumed) break
				val dx = change.position.x - down.position.x
				val dy = change.position.y - down.position.y
				tracker.addPointerInputChange(change)
				if (!claimed) {
					if (!change.pressed) break
					when (dshDrawerGestureDecision(open, down.position.x, dx, dy, touchSlop, edgeWidthPx)) {
						DshDrawerGestureDecision.Wait -> continue
						DshDrawerGestureDecision.Reject -> break
						DshDrawerGestureDecision.Claim -> {
							startProgress = controller.progress
							claimed = true
						}
					}
				}
				change.consume()
				controller.dragTo(dshDrawerProgress(startProgress, dx, drawerWidthPx))
				val step = change.position.x - change.previousPosition.x
				if (step != 0f && change.pressed) lastMove = change.uptimeMillis
				if ((open && step > 0f) || (!open && step < 0f)) reversed = true
				if (!change.pressed) {
					val velocity = dshDrawerReleaseVelocity(
						tracker.calculateVelocity().x, dx, change.uptimeMillis - down.uptimeMillis,
						change.uptimeMillis - lastMove, reversed, density,
					)
					val target = dshDrawerSettleOpen(controller.progress, velocity, density)
					if (target != open) onChange(target)
					break
				}
			}
		} finally {
			if (claimed) controller.release()
		}
	}
}
