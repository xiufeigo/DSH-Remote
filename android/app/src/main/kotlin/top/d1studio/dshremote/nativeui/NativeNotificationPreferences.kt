package top.d1studio.dshremote.nativeui

import android.content.Context
import androidx.compose.runtime.Immutable

/** User-owned Native notification switches. No server value can enable notifications. */
@Immutable
data class NativeNotificationSettings(
	val enabled: Boolean = false,
	val approvals: Boolean = true,
	val questions: Boolean = true,
	val turnCompletion: Boolean = true,
)

enum class NativeNotificationKind {
	APPROVAL,
	QUESTION,
	TURN_COMPLETED,
	TURN_ERROR,
}

/** Fixed, non-content notification plan. Tool arguments and message text never enter this DTO. */
data class NativeNotificationPlan(
	val kind: NativeNotificationKind,
	val key: String,
)

/**
 * Ordered SSE reducer for local notifications. State transitions are tracked even while foreground
 * or disabled, so leaving the App cannot manufacture a completion event from an old running state.
 */
class NativeNotificationPlanner {
	private var foreground = true
	private var previousActivity: String? = null
	private val deliveredKeys = LinkedHashSet<String>()

	fun setForeground(value: Boolean) {
		foreground = value
	}

	fun plan(event: NativeTimelineEvent, settings: NativeNotificationSettings): NativeNotificationPlan? {
		val candidate = when (event) {
			is NativeTimelineActivityEvent -> {
				val previous = previousActivity
				previousActivity = event.state
				if (previous == "running" && event.state != "running") {
					val kind = if (event.state == "error") NativeNotificationKind.TURN_ERROR else NativeNotificationKind.TURN_COMPLETED
					NativeNotificationPlan(kind, "turn:${event.seq}:${event.state}")
				} else {
					null
				}
			}
			is NativeApprovalRequest -> NativeNotificationPlan(NativeNotificationKind.APPROVAL, "approval:${event.eventId}")
			is NativeApprovalCancel -> {
				deliveredKeys.remove("approval:${event.eventId}")
				null
			}
			is NativeQuestionRequest -> NativeNotificationPlan(NativeNotificationKind.QUESTION, "question:${event.eventId}")
			is NativeInteractionCancel -> {
				deliveredKeys.remove("question:${event.eventId}")
				null
			}
			else -> null
		}
		if (candidate == null || foreground || !settings.enabled) return null
		val categoryEnabled = when (candidate.kind) {
			NativeNotificationKind.APPROVAL -> settings.approvals
			NativeNotificationKind.QUESTION -> settings.questions
			NativeNotificationKind.TURN_COMPLETED, NativeNotificationKind.TURN_ERROR -> settings.turnCompletion
		}
		if (!categoryEnabled || candidate.key in deliveredKeys) return null
		return candidate
	}

	fun markDelivered(plan: NativeNotificationPlan) {
		deliveredKeys += plan.key
		while (deliveredKeys.size > MAX_DELIVERED_KEYS) {
			val eldest = deliveredKeys.firstOrNull() ?: break
			deliveredKeys.remove(eldest)
		}
	}

	private companion object {
		const val MAX_DELIVERED_KEYS = 64
	}
}

class NativeNotificationPreferences(context: Context) {
	private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

	fun snapshot(): NativeNotificationSettings = NativeNotificationSettings(
		enabled = prefs.getBoolean(KEY_ENABLED, false),
		approvals = prefs.getBoolean(KEY_APPROVALS, true),
		questions = prefs.getBoolean(KEY_QUESTIONS, true),
		turnCompletion = prefs.getBoolean(KEY_TURN_COMPLETION, true),
	)

	fun setEnabled(value: Boolean) {
		prefs.edit().putBoolean(KEY_ENABLED, value).apply()
	}

	fun setApprovals(value: Boolean) {
		prefs.edit().putBoolean(KEY_APPROVALS, value).apply()
	}

	fun setQuestions(value: Boolean) {
		prefs.edit().putBoolean(KEY_QUESTIONS, value).apply()
	}

	fun setTurnCompletion(value: Boolean) {
		prefs.edit().putBoolean(KEY_TURN_COMPLETION, value).apply()
	}

	private companion object {
		const val PREFS_NAME = "native_ui_preferences"
		const val KEY_ENABLED = "notifications_enabled"
		const val KEY_APPROVALS = "notifications_approvals"
		const val KEY_QUESTIONS = "notifications_questions"
		const val KEY_TURN_COMPLETION = "notifications_turn_completion"
	}
}
