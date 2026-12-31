package com.xiufeigo.dshremote.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.UUID

class NativeSettingsStateTest {
	@get:Rule
	val temporary = TemporaryFolder()

	@Test
	fun `notifications are opt in foreground suppresses and background approval is deduplicated`() {
		val planner = NativeNotificationPlanner()
		val request = approval("approval-one")
		assertFalse(NativeNotificationSettings().enabled)
		assertNull(planner.plan(request, NativeNotificationSettings(enabled = true)))
		planner.setForeground(false)
		assertNull(planner.plan(request, NativeNotificationSettings()))
		val planned = planner.plan(request, NativeNotificationSettings(enabled = true))
		assertEquals(NativeNotificationKind.APPROVAL, planned?.kind)
		assertEquals("Delivery was not confirmed, so dedup must remain open", planned, planner.plan(request, NativeNotificationSettings(enabled = true)))
		planner.markDelivered(requireNotNull(planned))
		assertNull(planner.plan(request, NativeNotificationSettings(enabled = true)))
		planner.plan(NativeApprovalCancel("session-one", "approval-one"), NativeNotificationSettings(enabled = true))
		assertEquals(NativeNotificationKind.APPROVAL, planner.plan(request, NativeNotificationSettings(enabled = true))?.kind)
	}

	@Test
	fun `question and completion categories are independent and contain no Host content`() {
		val planner = NativeNotificationPlanner().apply { setForeground(false) }
		val question = NativeQuestionRequest("session-one", "client", "question-one", listOf(
			NativeQuestionItem("q", "Secret question body", null, null, false, emptyList(), null, null),
		))
		assertNull(planner.plan(question, NativeNotificationSettings(enabled = true, questions = false)))
		val plannedQuestion = planner.plan(question, NativeNotificationSettings(enabled = true, questions = true))
		assertEquals("question:question-one", plannedQuestion?.key)
		assertFalse(plannedQuestion.toString().contains("Secret question body"))
		planner.plan(NativeTimelineActivityEvent("session-one", 10, "running"), NativeNotificationSettings(enabled = true))
		assertNull(planner.plan(
			NativeTimelineActivityEvent("session-one", 11, "idle"),
			NativeNotificationSettings(enabled = true, turnCompletion = false),
		))
		val completion = planner.plan(
			NativeTimelineActivityEvent("session-one", 12, "error"),
			NativeNotificationSettings(enabled = true, turnCompletion = true),
		)
		assertNull("A second non-running transition is not a new completed turn", completion)
	}

	@Test
	fun `turn completion requires an observed running to terminal transition`() {
		val planner = NativeNotificationPlanner().apply { setForeground(false) }
		val settings = NativeNotificationSettings(enabled = true)
		assertNull(planner.plan(NativeTimelineActivityEvent("session-one", 1, "idle"), settings))
		planner.plan(NativeTimelineActivityEvent("session-one", 2, "running"), settings)
		val completed = planner.plan(NativeTimelineActivityEvent("session-one", 3, "idle"), settings)
		assertEquals(NativeNotificationKind.TURN_COMPLETED, completed?.kind)
		planner.markDelivered(requireNotNull(completed))
		planner.plan(NativeTimelineActivityEvent("session-one", 4, "running"), settings)
		val failed = planner.plan(NativeTimelineActivityEvent("session-one", 5, "error"), settings)
		assertEquals(NativeNotificationKind.TURN_ERROR, failed?.kind)
		planner.markDelivered(requireNotNull(failed))
		assertNull(planner.plan(NativeTimelineActivityEvent("session-one", 5, "error"), settings))
	}

	@Test
	fun `recovery inspector reports counts without exposing draft or attachment names`() {
		val store = NativeComposerStore(temporary.root)
		val requestId = UUID.randomUUID().toString()
		store.save("session-one", NativePersistedComposer(
			draft = "sensitive draft body",
			attachments = listOf(NativeDraftAttachment(UUID.randomUUID().toString(), "private-name.txt", 12, status = "unknown")),
			pendingPrompt = NativePendingPrompt(requestId, "sending"),
		))
		store.save("session-two", NativePersistedComposer())
		val report = NativeLocalRecoveryInspector.inspect(store, listOf(session("session-one"), session("session-two")))
		assertEquals(1, report.entries.size)
		assertEquals(1, report.unknownPromptCount)
		assertEquals(1, report.entries.single().unknownAttachmentCount)
		assertEquals("unknown", report.entries.single().pendingPromptState)
		assertFalse(report.toString().contains("sensitive draft body"))
		assertFalse(report.toString().contains("private-name.txt"))
	}

	@Test
	fun `local recovery remains enumerable when the Host is offline or deleted the session`() {
		val store = NativeComposerStore(temporary.root)
		val requestId = UUID.randomUUID().toString()
		store.save("deleted-host-session", NativePersistedComposer(
			draft = "offline recovery",
			pendingPrompt = NativePendingPrompt(requestId, "unknown"),
		))
		val report = NativeLocalRecoveryInspector.inspect(store, emptyList())
		assertEquals(1, report.entries.size)
		assertEquals("deleted-host-session", report.entries.single().sessionTitle)
		assertEquals(requestId, report.entries.single().pendingRequestId)
		assertFalse(report.toString().contains("offline recovery"))
	}

	@Test
	fun `corrupt recovery state is surfaced but not overwritten`() {
		val store = NativeComposerStore(temporary.root)
		store.save("session-one", NativePersistedComposer(draft = "preserve me"))
		val stateFile = temporary.root.walkTopDown().first { it.isFile && it.name == "composer-v1.json" }
		stateFile.writeText("{corrupt")
		val report = NativeLocalRecoveryInspector.inspect(NativeComposerStore(temporary.root), listOf(session("session-one")))
		assertEquals(1, report.unreadableCount)
		assertTrue(report.entries.single().unreadable)
		assertEquals("{corrupt", stateFile.readText())
		val offline = NativeLocalRecoveryInspector.inspect(NativeComposerStore(temporary.root), emptyList())
		assertEquals(1, offline.unreadableCount)
		assertTrue(offline.entries.isEmpty())
		assertEquals("{corrupt", stateFile.readText())
	}

	@Test
	fun `certificate failure requires explicit trust review and stops stream reconnect`() {
		withLocale(java.util.Locale.US) {
			val issue = requireNotNull(nativeConnectionIssue("certificate-untrusted"))
			assertTrue(issue.stopsAutomaticReconnect)
			assertEquals("Review certificate", issue.actionLabel)
			assertTrue(issue.guidance.contains("new fingerprint"))
			assertFalse(issue.guidance.contains("bypass", ignoreCase = true))
		}
	}

	@Test
	fun `device rejection stops reconnect and preserves local recovery state`() {
		withLocale(java.util.Locale.US) {
			val issue = requireNotNull(nativeConnectionIssue("unauthenticated"))
			assertTrue(issue.stopsAutomaticReconnect)
			assertEquals("Re-pair device", issue.actionLabel)
			assertTrue(issue.guidance.contains("expired or been revoked"))
			assertTrue(issue.guidance.contains("UNKNOWN outbox records remain preserved"))
		}
	}

	@Test
	fun `Host authentication failure is not mislabeled as device revocation`() {
		withLocale(java.util.Locale.US) {
			val issue = requireNotNull(nativeConnectionIssue("upstream-unauthorized"))
			assertFalse(issue.stopsAutomaticReconnect)
			assertTrue(issue.guidance.contains("not a device revocation"))
			assertEquals("Connection settings", issue.actionLabel)
		}
	}

	@Test
	fun `transient failures retain the existing reconnect and generic error UX`() {
		assertNull(nativeConnectionIssue("network-unavailable"))
		assertNull(nativeConnectionIssue("stream-ended"))
		assertNull(nativeConnectionIssue(null))
	}

	@Test
	fun `404 issue provides Chinese recovery guidance and WebView shortcut`() {
		withLocale(java.util.Locale.SIMPLIFIED_CHINESE) {
			val issue = requireNotNull(nativeConnectionIssue("http-404"))
			assertFalse(issue.stopsAutomaticReconnect)
			assertTrue(issue.title.contains("404"))
			assertTrue(issue.actionLabel.contains("网页"))
		}
	}

	private fun withLocale(locale: java.util.Locale, block: () -> Unit) {
		val previous = java.util.Locale.getDefault()
		java.util.Locale.setDefault(locale)
		try {
			block()
		} finally {
			java.util.Locale.setDefault(previous)
		}
	}

	private fun approval(eventId: String) = NativeApprovalRequest("session-one", "client", eventId, "secret-tool", null, "secret reason")

	private fun session(id: String) = NativeSessionSummary(id, "Session $id", null, "/work", null, false, null, null)
}
