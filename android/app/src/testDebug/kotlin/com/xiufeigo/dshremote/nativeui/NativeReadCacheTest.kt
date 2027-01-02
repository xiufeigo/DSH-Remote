package com.xiufeigo.dshremote.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeReadCacheTest {
	@Test
	fun `session cache round trips public fields and cached hello disables live capabilities`() {
		val sessions = listOf(
			NativeSessionSummary(
				id = "session-one",
				title = "Native cache",
				updatedAt = "2026-12-28T00:00:00.000Z",
				cwd = "/workspace/project",
				agentAvailable = true,
				running = false,
				blank = false,
				formatStatus = "Ready",
			),
			NativeSessionSummary("session-two", null, null, null, null, null, null, null),
		)
		assertEquals(sessions, NativeReadCacheCodec.decodeSessions(NativeReadCacheCodec.encodeSessions(sessions)))
		val hello = nativeCachedReadOnlyHello()
		assertTrue(hello.sessionList)
		assertTrue(hello.sessionDetail)
		assertTrue(hello.fallbackToWebView)
		assertFalse(hello.sessionCreate)
		assertFalse(hello.sessionPrompt)
		assertFalse(hello.sessionCancel)
		assertFalse(hello.sessionEvents)
		assertFalse(hello.sessionHistory)
		assertFalse(hello.approvals)
		assertFalse(hello.userQuestions)
		assertFalse(hello.sessionControls)
		assertFalse(hello.attachmentUpload)
		assertFalse(hello.imageDownload)
		assertFalse(hello.workspaceFiles)
		assertFalse(hello.hostSettings)
	}

	@Test
	fun `timeline cache round trips rich entries request ids and attachments`() {
		val snapshot = NativeTimelineSnapshot(
			sessionId = "session-one",
			cursor = 42,
			hasMore = true,
			messages = listOf(
				NativeTimelineMessage(
					id = "user-one",
					seq = 41,
					role = "user",
					timestamp = 1_800_000_000_041,
					status = "completed",
					text = "Cached question",
					textTruncated = false,
					requestId = "123e4567-e89b-42d3-a456-426614174000",
					attachments = listOf(
						NativeTimelineAttachment("file", "attachment-file", "notes.txt", 11),
						NativeTimelineAttachment("image", "attachment-image", "image.png", 20, "image/png", 2, 3),
					),
				),
				NativeTimelineMessage(
					id = "tool-one",
					seq = 42,
					role = "tool",
					timestamp = 1_800_000_000_042,
					status = "error",
					text = "Visible tool result",
					textTruncated = true,
					reasoning = "Visible reasoning",
					reasoningTruncated = true,
					toolName = "shell",
					callId = "call-one",
					arguments = "{\"command\":\"pwd\"}",
					argumentsTruncated = true,
					resultIsError = true,
				),
			),
			ignoredRecords = 3,
			omittedEntries = 4,
			truncatedTextEntries = 1,
		)
		val encoded = NativeReadCacheCodec.encodeTimeline(snapshot)
		assertEquals(snapshot, NativeReadCacheCodec.decodeTimeline(encoded, "session-one"))
		assertFalse(encoded.contains("clientId"))
		assertFalse(encoded.contains("eventId"))
	}

	@Test
	fun `timeline projection keeps newest one hundred entries and preserves older history marker`() {
		val messages = (1L..105L).map { seq -> message(seq) }
		val projected = nativeTimelineCacheProjection(
			NativeTimelineSnapshot("session-one", 105, false, messages, 0, 0, 0),
		)
		assertEquals(100, projected.messages.size)
		assertEquals(6L, projected.messages.first().seq)
		assertEquals(105L, projected.messages.last().seq)
		assertTrue(projected.hasMore)
		assertEquals(projected, NativeReadCacheCodec.decodeTimeline(
			NativeReadCacheCodec.encodeTimeline(projected),
			"session-one",
		))
	}

	@Test
	fun `corrupt cross session and reflected cache payloads fail closed`() {
		val marker = "private-cache-marker"
		val corrupt = assertThrows(NativeReadCacheException::class.java) {
			NativeReadCacheCodec.decodeSessions("{\"sessions\":[\"$marker\"]")
		}
		assertFalse(corrupt.message.orEmpty().contains(marker))
		assertThrows(NativeReadCacheException::class.java) {
			NativeReadCacheCodec.decodeTimeline(
				NativeReadCacheCodec.encodeTimeline(NativeTimelineSnapshot("session-one", 1, false, listOf(message(1)), 0, 0, 0)),
				"session-two",
			)
		}
		assertThrows(NativeReadCacheException::class.java) {
			NativeReadCacheCodec.decodeSessions("not json")
		}
	}

	@Test
	fun `oversized cache payloads are skipped instead of weakening parser budgets`() {
		val messages = (1L..100L).map { seq ->
			message(seq).copy(
				text = "x",
				reasoning = "r".repeat(16_384),
				arguments = "a".repeat(16_384),
			)
		}
		val snapshot = NativeTimelineSnapshot("session-one", 100, false, messages, 0, 0, 0)
		assertThrows(NativeReadCacheException::class.java) {
			NativeReadCacheCodec.encodeTimeline(snapshot)
		}
		val decoded = NativeReadCacheCodec.decodeTimeline(
			NativeReadCacheCodec.encodeTimeline(snapshot.copy(messages = messages.take(10))),
			"session-one",
		)
		assertEquals(10, decoded.messages.size)
		assertNull(decoded.messages.first().requestId)
	}

	@Test
	fun `workspace cache round trips items archived pinned and rejects corrupt payloads`() {
		val state = NativeWorkspaceState(
			items = listOf(
				NativeWorkspaceView(
					workspaceId = "ws-1",
					path = "/work/dsh",
					title = "DSH-Remote",
					sessionIds = listOf("s-1", "s-2"),
					createdAt = "2027-01-01T00:00:00.000Z",
					updatedAt = "2027-01-02T00:00:00.000Z",
				),
			),
			archivedSessionIds = setOf("s-old"),
			pinnedSessionIds = listOf("s-1"),
			ready = false,
		)
		val encoded = NativeReadCacheCodec.encodeWorkspaceState(state)
		val decoded = NativeReadCacheCodec.decodeWorkspaceState(encoded)
		assertTrue(decoded.ready)
		assertEquals(state.items, decoded.items)
		assertEquals(state.archivedSessionIds, decoded.archivedSessionIds)
		assertEquals(state.pinnedSessionIds, decoded.pinnedSessionIds)
		assertThrows(NativeReadCacheException::class.java) {
			NativeReadCacheCodec.decodeWorkspaceState("not-json")
		}
	}

	private fun message(seq: Long) = NativeTimelineMessage(
		id = "message-$seq",
		seq = seq,
		role = "assistant",
		timestamp = 1_800_000_000_000 + seq,
		status = "completed",
		text = "Message $seq",
		textTruncated = false,
	)
}
