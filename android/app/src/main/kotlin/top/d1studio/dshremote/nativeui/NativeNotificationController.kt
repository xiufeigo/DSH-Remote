package top.d1studio.dshremote.nativeui

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import top.d1studio.dshremote.R
import java.security.MessageDigest

private const val NATIVE_NOTIFICATION_CHANNEL_ID = "native_session_events_v1"

internal object NativeNotificationAvailability {
	fun status(context: Context): String {
		val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
		if (!manager.areNotificationsEnabled()) return "Disabled in Android settings"
		if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
			return "Runtime permission required"
		}
		if (Build.VERSION.SDK_INT >= 26) {
			val channel = manager.getNotificationChannel(NATIVE_NOTIFICATION_CHANNEL_ID)
			if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) return "Harness session channel blocked"
		}
		return "Allowed"
	}

	fun canNotify(context: Context): Boolean = status(context) == "Allowed"
}

/** Posts fixed event categories. Credentials, Host titles and message content never enter notifications. */
class NativeNotificationController(
	context: Context,
	private val sessionId: String,
) {
	private val appContext = context.applicationContext
	private val preferences = NativeNotificationPreferences(appContext)
	private val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
	private val planner = NativeNotificationPlanner()
	private var postedPlan: NativeNotificationPlan? = null
	private var active = true

	fun onForeground() {
		planner.setForeground(true)
		postedPlan = null
		manager.cancel(sessionId, NOTIFICATION_ID)
	}

	fun onBackground() {
		planner.setForeground(false)
	}

	fun onEvent(event: NativeTimelineEvent) {
		if (!active) return
		val cancelledKey = when (event) {
			is NativeApprovalCancel -> "approval:${event.eventId}"
			is NativeInteractionCancel -> "question:${event.eventId}"
			else -> null
		}
		if (cancelledKey != null && postedPlan?.key == cancelledKey) {
			manager.cancel(sessionId, NOTIFICATION_ID)
			postedPlan = null
		}
		val plan = planner.plan(event, preferences.snapshot()) ?: return
		createChannel()
		if (!NativeNotificationAvailability.canNotify(appContext)) return
		val text = when (plan.kind) {
			NativeNotificationKind.APPROVAL -> "Approval required - open the Native session to review"
			NativeNotificationKind.QUESTION -> "Host question - open the Native session to answer"
			NativeNotificationKind.TURN_COMPLETED -> "Turn completed - open the Native session to review"
			NativeNotificationKind.TURN_ERROR -> "Turn needs attention - open the Native session to review"
		}
		val launch = Intent(appContext, NativeSessionDetailActivity::class.java).apply {
			putExtra(NativeSessionDetailActivity.EXTRA_SESSION_ID, sessionId)
			addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
		}
		val contentIntent = PendingIntent.getActivity(
			appContext,
			stableRequestCode(sessionId),
			launch,
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
		)
		val publicVersion = NotificationBuilder.create(appContext)
			.setSmallIcon(R.drawable.ic_stat_tunnel)
			.setContentTitle("DSH Remote")
			.setContentText("Harness session needs attention")
			.build()
		val notification = NotificationBuilder.create(appContext)
			.setSmallIcon(R.drawable.ic_stat_tunnel)
			.setContentTitle("Harness session")
			.setContentText(text)
			.setStyle(Notification.BigTextStyle().bigText(text))
			.setCategory(Notification.CATEGORY_MESSAGE)
			.setVisibility(Notification.VISIBILITY_PRIVATE)
			.setPublicVersion(publicVersion)
			.setContentIntent(contentIntent)
			.setAutoCancel(true)
			.setOnlyAlertOnce(true)
			.build()
		try {
			manager.notify(sessionId, NOTIFICATION_ID, notification)
			planner.markDelivered(plan)
			postedPlan = plan
		} catch (_: SecurityException) {
			// Permission can be revoked between the preflight and notify. Do not consume dedup state.
		}
	}

	fun close() {
		active = false
		postedPlan = null
		manager.cancel(sessionId, NOTIFICATION_ID)
	}

	private fun createChannel() {
		if (Build.VERSION.SDK_INT < 26) return
		val channel = NotificationChannel(NATIVE_NOTIFICATION_CHANNEL_ID, "Harness session events", NotificationManager.IMPORTANCE_DEFAULT)
		channel.description = "Approvals, Host questions and turn completion for Native sessions"
		channel.setShowBadge(true)
		channel.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
		manager.createNotificationChannel(channel)
	}

	private object NotificationBuilder {
		fun create(context: Context): Notification.Builder = if (Build.VERSION.SDK_INT >= 26) {
			Notification.Builder(context, NATIVE_NOTIFICATION_CHANNEL_ID)
		} else {
			@Suppress("DEPRECATION") Notification.Builder(context)
		}
	}

	private companion object {
		const val NOTIFICATION_ID = 41

		fun stableRequestCode(value: String): Int {
			val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
			return ((digest[0].toInt() and 0x7f) shl 24) or
				((digest[1].toInt() and 0xff) shl 16) or
				((digest[2].toInt() and 0xff) shl 8) or
				(digest[3].toInt() and 0xff)
		}
	}
}
