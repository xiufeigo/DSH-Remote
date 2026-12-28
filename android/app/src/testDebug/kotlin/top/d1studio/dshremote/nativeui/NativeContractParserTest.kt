package top.d1studio.dshremote.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeContractParserTest {
	@Test
	fun `parses hello and strict whitelist session fields`() {
		val hello = NativeContractParser.parseHello(HELLO)
		assertEquals("v1", hello.apiVersion)
		assertTrue(hello.sessionList)
		assertFalse(hello.sessionDetail)
		assertTrue(hello.sessionPrompt)
		assertTrue(hello.sessionCancel)
		assertTrue(hello.attachmentUpload)
		assertTrue(hello.imageDownload)
		assertTrue(hello.directoryBrowser)
		assertTrue(hello.workspaceFiles)
		assertTrue(hello.hostSettings)
		assertFalse(hello.hostSettingsMutation)
		assertTrue(hello.fallbackToWebView)
		assertEquals("ready", hello.upstreamStatus)

		val page = NativeContractParser.parseSessions(SESSIONS)
		assertEquals(2, page.sessions.size)
		val first = page.sessions[0]
		assertEquals("session-one", first.id)
		assertEquals("Native rewrite", first.title)
		assertEquals("Native rewrite", first.displayTitle)
		assertEquals("2026-12-28T00:00:00.000Z", first.updatedAt)
		assertTrue(first.running == true)
		assertNull(first.agentAvailable)
		assertEquals("workspace", page.sessions[1].displayTitle)
	}

	@Test
	fun `rejects wrong version count mismatch and malformed required fields`() {
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseHello(HELLO.replace("\"v1\"", "\"v2\""))
		}
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseSessions(SESSIONS.replace("\"count\":2", "\"count\":3"))
		}
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseSessions(SESSIONS.replace("\"id\":\"session-one\"", "\"id\":42"))
		}
	}

	@Test
	fun `extracts fixed error code without reflecting response body`() {
		assertEquals("unauthenticated", NativeContractParser.errorCode(ERROR, 401))
		assertEquals("http-500", NativeContractParser.errorCode("secret upstream body", 500))
	}

	@Test
	fun `parses bounded session snapshot and required diagnostics`() {
		val snapshot = NativeContractParser.parseSessionSnapshot(SNAPSHOT, "session-one")
		assertEquals("session-one", snapshot.sessionId)
		assertEquals(11L, snapshot.cursor)
		assertTrue(snapshot.hasMore)
		assertEquals(2, snapshot.messages.size)
		assertEquals(1L, snapshot.messages[0].seq)
		assertEquals("user", snapshot.messages[0].role)
		assertEquals(1800000000001L, snapshot.messages[0].timestamp)
		assertEquals("interrupted", snapshot.messages[1].status)
		assertTrue(snapshot.messages[1].textTruncated)
		assertEquals(3, snapshot.ignoredRecords)
		assertEquals(4, snapshot.omittedEntries)
		assertEquals(1, snapshot.truncatedTextEntries)
	}

	@Test
	fun `parses mutation receipts and rejects request correlation mismatch`() {
		val body = """{"ok":true,"apiVersion":"v1","sessionId":"session-one","requestId":"123e4567-e89b-42d3-a456-426614174000","accepted":true}"""
		val receipt = NativeContractParser.parseMutation(body, "session-one", "123e4567-e89b-42d3-a456-426614174000")
		assertTrue(receipt.accepted)
		assertEquals("session-one", receipt.sessionId)
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseMutation(body, "session-one", "00000000-0000-4000-8000-000000000000")
		}
		val created = NativeContractParser.parseCreatedSession("""{"ok":true,"apiVersion":"v1","sessionId":"session-created","accepted":true}""")
		assertEquals("session-created", created.sessionId)
		assertTrue(created.accepted)
	}

	@Test
	fun `rejects mismatched snapshot id invalid roles count and oversized text`() {
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseSessionSnapshot(SNAPSHOT, "session-two")
		}
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseSessionSnapshot(SNAPSHOT.replace("\"role\":\"user\"", "\"role\":\"developer\""), "session-one")
		}
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseSessionSnapshot(SNAPSHOT.replace("\"count\":2", "\"count\":3"), "session-one")
		}
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseSessionSnapshot(SNAPSHOT.replace("Native answer", "x".repeat(16_385)), "session-one")
		}
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseSessionSnapshot(SNAPSHOT, "../escape")
		}
	}

	@Test
	fun `parses live events and reduces replacement without duplicates`() {
		val body = """
			{"ok":true,"apiVersion":"v1","sessionId":"session-one","type":"entry","operation":"replace","replaceStartSeq":1,"replaceEndSeq":1,"entry":{"id":"live-message","seq":12,"role":"user","timestamp":1800000000012,"status":"completed","text":"Live native update","textTruncated":false}}
		"""
		val event = NativeContractParser.parseTimelineEvent("entry", body, "session-one") as NativeTimelineEntryEvent
		val snapshot = NativeContractParser.parseSessionSnapshot(SNAPSHOT, "session-one")
		val updated = applyNativeTimelineEntry(snapshot, event)
		assertEquals(2, updated.messages.size)
		assertEquals(12L, updated.cursor)
		assertEquals("live-message", updated.messages.last().id)
		assertEquals(2, applyNativeTimelineEntry(updated, event).messages.size)
		val activity = NativeContractParser.parseTimelineEvent("activity", """{"ok":true,"apiVersion":"v1","sessionId":"session-one","type":"activity","seq":13,"state":"idle"}""", "session-one")
		assertEquals("idle", (activity as NativeTimelineActivityEvent).state)
		val error = NativeContractParser.parseTimelineEvent("stream-error", """{"code":"not-found"}""", "session-one")
		assertEquals("not-found", (error as NativeTimelineStreamError).code)
		val older = snapshot.copy(
			messages = listOf(event.entry.copy(id = "older-message", seq = 0L)),
			hasMore = false,
		)
		val merged = mergeNativeHistoryPage(snapshot, older)
		assertEquals(3, merged.messages.size)
		assertEquals("older-message", merged.messages.first().id)
		assertFalse(merged.hasMore)
		assertEquals(3, mergeNativeHistoryPage(merged, older).messages.size)
	}

	@Test
	fun `parses rich tool and reasoning fields`() {
		val tool = NativeContractParser.parseTimelineEvent("entry", """
			{"ok":true,"apiVersion":"v1","sessionId":"session-one","type":"entry","operation":"append","entry":{"id":"call-1","seq":15,"role":"tool","timestamp":1800000000015,"status":"running","text":"","textTruncated":false,"toolName":"shell","callId":"call-1","arguments":"{\"command\":\"pwd\"}","argumentsTruncated":false}}
		""", "session-one") as NativeTimelineEntryEvent
		assertEquals("shell", tool.entry.toolName)
		assertEquals("running", tool.entry.status)
		assertEquals("{\"command\":\"pwd\"}", tool.entry.arguments)
		val snapshot = NativeContractParser.parseSessionSnapshot(SNAPSHOT.replace(
			"\"textTruncated\":true}",
			"\"textTruncated\":true,\"reasoning\":\"Visible thinking\",\"reasoningTruncated\":false}",
		), "session-one")
		assertEquals("Visible thinking", snapshot.messages[1].reasoning)
	}

	@Test
	fun `parses current approval and non closure receipt`() {
		val approval = NativeContractParser.parseTimelineEvent("approval", """
			{"ok":true,"apiVersion":"v1","sessionId":"session-one","type":"approval","clientId":"client-1","eventId":"event-1","toolName":"shell","callId":"call-1","reason":"Allow this command"}
		""", "session-one") as NativeApprovalRequest
		assertEquals("event-1", approval.eventId)
		assertEquals("shell", approval.toolName)
		val cancel = NativeContractParser.parseTimelineEvent("approval-cancel", """{"ok":true,"apiVersion":"v1","sessionId":"session-one","type":"approval-cancel","eventId":"event-1"}""", "session-one")
		assertEquals("event-1", (cancel as NativeApprovalCancel).eventId)
		val receipt = NativeContractParser.parseInteractionReceipt("""{"ok":true,"apiVersion":"v1","sessionId":"session-one","eventId":"event-1","accepted":true,"closureObserved":false}""", "session-one", "event-1")
		assertTrue(receipt.accepted)
		assertFalse(receipt.closureObserved)
	}

	@Test
	fun `parses question options multi select custom plan metadata and cancel`() {
		val request = NativeContractParser.parseTimelineEvent("question", """
			{"ok":true,"apiVersion":"v1","sessionId":"session-one","type":"question","clientId":"client-1","eventId":"question-1","questions":[{"id":"single","question":"Choose one","multiSelect":false,"options":[{"label":"Android","description":"Native app"},{"label":"Web"}]},{"id":"multi","question":"Choose many","multiSelect":true,"options":[{"label":"Kotlin"},{"label":"Compose"}]},{"id":"plan","question":"Review plan","detail":"# Plan","multiSelect":false,"options":[{"label":"Approve plan"},{"label":"Revise"}],"planReview":{"approve":"Approve plan","callId":"call-1"}}]}
		""", "session-one") as NativeQuestionRequest
		assertEquals(3, request.questions.size)
		assertEquals("Native app", request.questions[0].options[0].description)
		assertTrue(request.questions[1].multiSelect)
		assertEquals("Approve plan", request.questions[2].planReviewApprove)
		assertEquals("call-1", request.questions[2].planReviewCallId)
		val cancel = NativeContractParser.parseTimelineEvent("interaction-cancel", """{"ok":true,"apiVersion":"v1","sessionId":"session-one","type":"interaction-cancel","eventId":"question-1"}""", "session-one")
		assertEquals("question-1", (cancel as NativeInteractionCancel).eventId)
	}

	@Test
	fun `parses session controls model and permission mutations and invalidation`() {
		val body = """
			{"ok":true,"apiVersion":"v1","sessionId":"session-one","asOfSeq":7,"lastUsedModel":{"provider":"fixture","model":"fast"},"pendingModel":{"provider":"fixture","model":"pro","reasoningEffort":"high"},"currentPermission":"workspace-write","defaultModel":{"provider":"fixture","model":"fast"},"modelGroups":[{"id":"fixture","name":"Fixture AI","models":[{"id":"fast","name":"Fast model","reasoningEfforts":[]},{"id":"pro","name":"Pro model","description":"Reasoning model","reasoningEfforts":[{"id":"low","name":"Low"},{"id":"high","name":"High"}],"defaultReasoningEffort":"low"}]}],"modelFailureCount":1,"defaultPermission":"workspace-write","permissionOptions":[{"value":"read-only","name":"Read only"},{"value":"workspace-write","name":"Workspace write"},{"value":"danger-full-access","name":"Full access","description":"Unrestricted"}]}
		"""
		val controls = NativeContractParser.parseSessionControls(body, "session-one")
		assertEquals("pro", controls.effectiveModel.model)
		assertEquals("high", controls.effectiveModel.reasoningEffort)
		assertEquals("High", controls.modelGroups[0].models[1].reasoningEfforts[1].name)
		assertEquals("workspace-write", controls.currentPermission)
		assertEquals(3, controls.permissionOptions.size)
		val model = NativeContractParser.parseModelMutation("""{"ok":true,"apiVersion":"v1","sessionId":"session-one","selected":{"provider":"fixture","model":"pro","reasoningEffort":"high"},"accepted":true}""", "session-one")
		assertEquals("pro", model.selected.model)
		val permission = NativeContractParser.parsePermissionMutation("""{"ok":true,"apiVersion":"v1","sessionId":"session-one","currentValue":"danger-full-access","accepted":true}""", "session-one")
		assertEquals("danger-full-access", permission.currentValue)
		val invalidate = NativeContractParser.parseTimelineEvent("controls-invalidate", """{"ok":true,"apiVersion":"v1","sessionId":"session-one","type":"controls-invalidate","seq":12}""", "session-one")
		assertEquals(12L, (invalidate as NativeControlsInvalidate).seq)
	}

	@Test
	fun `parses durable request id timeline attachments and upload receipts`() {
		val requestId = "11111111-1111-4111-8111-111111111111"
		val snapshot = NativeContractParser.parseSessionSnapshot("""
			{"ok":true,"apiVersion":"v1","sessionId":"session-one","cursor":8,"hasMore":false,"entries":[{"id":"user-message-8","seq":8,"role":"user","timestamp":1800000000008,"status":"completed","text":"","textTruncated":false,"requestId":"$requestId","attachments":[{"kind":"file","attachmentId":"file-1","name":"notes.txt","bytes":42},{"kind":"image","attachmentId":"image-1","name":"diagram.png","bytes":99,"mediaType":"image/png","width":20,"height":10}]}],"count":1,"diagnostics":{"ignoredRecords":0,"omittedEntries":0,"truncatedTextEntries":0}}
		""", "session-one")
		val message = snapshot.messages.single()
		assertEquals(requestId, message.requestId)
		assertEquals(2, message.attachments.size)
		assertEquals("notes.txt", message.attachments[0].name)
		assertEquals(20L, message.attachments[1].width)
		val receipt = NativeContractParser.parseAttachmentUpload("""
			{"ok":true,"apiVersion":"v1","sessionId":"session-one","receiptId":"$requestId","kind":"file","attachmentId":"file-1","name":"notes.txt","bytes":42}
		""", "session-one")
		assertEquals(requestId, receipt.receiptId)
		assertEquals("file-1", receipt.attachmentId)
	}

	@Test
	fun `parses remote directory listing and rejects malformed entries`() {
		val body = """
			{"ok":true,"apiVersion":"v1","path":"/workspace","home":"/home","crumbs":[{"name":"workspace","path":"/workspace","hidden":false}],"entries":[{"name":"child","path":"/workspace/child","hidden":false},{"name":".hidden","path":"/workspace/.hidden","hidden":true}],"truncated":false}
		"""
		val listing = NativeContractParser.parseDirectoryListing(body)
		assertEquals("/workspace", listing.path)
		assertEquals(2, listing.entries.size)
		assertTrue(listing.entries[1].hidden)
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseDirectoryListing(body.replace("\"hidden\":false", "\"hidden\":\"no\""))
		}
	}

	@Test
	fun `parses workspace file listing and rejects invalid size or session`() {
		val body = """
			{"ok":true,"apiVersion":"v1","sessionId":"session-one","path":"/work/project","root":true,"entries":[{"name":"data.bin","path":"/work/project/data.bin","type":"file","size":11},{"name":"child","path":"/work/project/child","type":"directory"}],"count":2,"truncated":false}
		"""
		val listing = NativeContractParser.parseWorkspaceFileListing(body, "session-one")
		assertTrue(listing.root)
		assertEquals(2, listing.entries.size)
		assertEquals(11L, listing.entries[0].size)
		assertEquals("directory", listing.entries[1].type)
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseWorkspaceFileListing(body, "session-two")
		}
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseWorkspaceFileListing(body.replace("\"size\":11", "\"size\":-1"), "session-one")
		}
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseWorkspaceFileListing(body.replace("\"count\":2", "\"count\":3"), "session-one")
		}
	}

	private companion object {
		const val HELLO = """
			{"ok":true,"apiVersion":"v1","features":{"hello":true,"sessions":{"list":true,"detail":false,"events":false,"create":true,"prompt":true,"cancel":true},"eventAck":false,"eventResume":false,"realtimeTokenDelta":false,"attachmentUpload":true,"imageDownload":true,"directoryBrowser":true,"workspaceFiles":true,"hostSettings":true,"hostSettingsMutation":false},"fallbackToWebView":true,"upstream":{"status":"ready","managedSession":true}}
		"""
		const val SESSIONS = """
			{"ok":true,"apiVersion":"v1","count":2,"sessions":[{"id":"session-one","title":"Native rewrite","updatedAt":"2026-12-28T00:00:00.000Z","cwd":"/work/project","running":true,"unknown":"ignored"},{"id":"session-two","cwd":"/work/workspace/","running":false}]}
		"""
		const val SNAPSHOT = """
			{"ok":true,"apiVersion":"v1","sessionId":"session-one","cursor":11,"hasMore":true,"entries":[{"id":"user-message-1","seq":1,"role":"user","timestamp":1800000000001,"status":"completed","text":"Hello native","textTruncated":false},{"id":"assistant-message","seq":5,"role":"assistant","timestamp":1800000000005,"status":"interrupted","text":"Native answer","textTruncated":true}],"count":2,"diagnostics":{"ignoredRecords":3,"omittedEntries":4,"truncatedTextEntries":1}}
		"""
		const val ERROR = """{"ok":false,"error":{"code":"unauthenticated","message":"do not reflect secret"}}"""
	}
}
