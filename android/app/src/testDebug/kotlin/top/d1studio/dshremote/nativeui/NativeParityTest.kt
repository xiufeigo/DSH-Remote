package top.d1studio.dshremote.nativeui

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class NativeParityTest {
	@Test fun deliveryIsAttachedToItsActualTurnEvenWhenHistoryStartsAtTurnSeven() {
		val records = org.json.JSONArray("""[
			{"type":"event","event":{"type":"turn/start","seq":80,"time":1,"data":{"turn":7}}},
			{"type":"event","event":{"type":"deliverables/presented","seq":81,"time":2,"data":{"turn":7,"callId":"q","files":[{"path":"a.png"},{"path":"b.zip"}]}}},
			{"type":"event","event":{"type":"deliverables/presented","seq":82,"time":3,"data":{"turn":7,"callId":"q2","files":[{"path":"a.png","description":"封面"}]}}},
			{"type":"event","event":{"type":"assistant/message","seq":83,"time":4,"surfaceOp":"append","data":{"turn":7,"message":{"id":"a","role":"assistant","source":{"kind":"model"},"content":[{"type":"text","text":"OK"}]}}}},
			{"type":"event","event":{"type":"turn/end","seq":84,"time":5,"data":{"turn":7}}}
		]""")
		val page = DshDirectWireParser.parseTimelineRecords(records, "s", 84, false)
		val reply = buildChatRenderItems(page.messages, turnMetas = page.pageTurns, toolMetas = emptyMap(),
			streamingDraft = null, sessionRunning = false).filterIsInstance<ChatRenderItem.AssistantReply>().single()
		val turn = requireNotNull(reply.turnMeta)
		assertEquals(7, turn.turn)
		assertEquals(listOf("a.png", "b.zip"), turn.deliveries.map { it.path })
		assertEquals("封面", turn.deliveries.first().description)
		assertEquals("C:\\work\\a.png", deliveryPath("C:\\work", "a.png"))
		assertEquals("/work/a.png", deliveryPath("/work", "/work/a.png"))
		assertNull(deliveryPath("/work", "../secret"))
		assertNull(deliveryPath("/work", "/work2/file"))
		assertNull(deliveryPath("C:\\work", "D:\\a.png"))
		assertNull(deliveryPath("/work", "\\\\server\\file"))
	}

	@Test fun inspectorShowsSettledToolStatusAndRetainsUnpairedCalls() {
		val call = page(1..1).messages.single().copy(role = "tool", status = "running", callId = "x")
		val result = call.copy(id = "r", seq = 2, status = "completed", resultIsError = true)
		val other = call.copy(id = "y", seq = 3, callId = "y")
		val rows = resolveInspectorToolStates(listOf(call, result, other))
		assertEquals("error", rows.first().status)
		assertEquals("running", rows.last().status)
		assertEquals("running", call.status)
	}

	@Test fun failedEditStaysOpenUntilDepartureAndReturnsToDraftOnce() {
		val edit = NativeQueueEdit("q", "old", "  new\n ", saving = true)
		val busy = NativeTimelineUiState(
			isRestoringComposer = false, draft = "before", isUpdatingQueue = true, queueEdit = edit,
			projections = NativeSessionProjections(hasInboxProjection = true),
		)
		assertSame(busy, busy.recoverDepartedQueueEdit())
		assertNull(busy.finishQueueEdit(true).recoverDepartedQueueEdit().queueEdit)
		assertEquals("before", busy.finishQueueEdit(true).recoverDepartedQueueEdit().draft)
		val failed = busy.finishQueueEdit(false)
		assertEquals(edit.copy(saving = false), failed.queueEdit)
		val present = failed.copy(projections = failed.projections.copy(inboxItems = listOf(NativeQueuedMessageItem("q", "queue", "old"))))
		assertSame(present, present.recoverDepartedQueueEdit())
		val recovered = failed.recoverDepartedQueueEdit()
		assertEquals("before\n  new\n ", recovered.draft)
		assertNull(recovered.queueEdit)
		assertSame(recovered, recovered.recoverDepartedQueueEdit())
		assertNotNull(failed.copy(isSending = true).recoverDepartedQueueEdit().queueEdit)
		assertNotNull(failed.copy(draft = "a".repeat(MAX_DRAFT_LENGTH)).recoverDepartedQueueEdit().queueEdit)
	}

	@Test fun searchAndCapturesDistinguishInvalidPartialAndEmptyLists() {
		assertThrows(NativeContractException::class.java) { DshDirectWireParser.parseWorkspaceSearchResult(JSONObject()) }
		val empty = DshDirectWireParser.parseWorkspaceSearchResult(JSONObject("""{"matches":[]}"""))
		assertTrue(empty.matches.isEmpty())
		assertFalse(empty.incomplete)
		val partial = DshDirectWireParser.parseWorkspaceSearchResult(JSONObject("""{"matches":[{},{"path":"file"},{"path":"file"}],"truncated":true}"""))
		assertTrue(partial.incomplete)
		assertTrue(partial.truncated)
		assertEquals(1, partial.matches.size)
		assertTrue(DshDirectWireParser.parseStallCaptures("""{"items":[]}""").isEmpty())
		assertEquals("cap", DshDirectWireParser.parseStallCaptures("""[{"id":"cap"}]""").single().id)
		assertThrows(NativeContractException::class.java) { DshDirectWireParser.parseStallCaptures("{}") }
		assertThrows(NativeContractException::class.java) { DshDirectWireParser.parseStallCaptures("[{}]") }
	}

	@Test fun trailingToolsCannotBeHiddenAfterAssistantText() {
		val messages = page(1..3).messages
		val items = buildChatRenderItems(
			listOf(messages[0], messages[1].copy(role = "assistant"), messages[2].copy(role = "tool")),
			turnMetas = emptyList(), toolMetas = emptyMap(), streamingDraft = null, sessionRunning = false,
		)
		val process = items.filterIsInstance<ChatRenderItem.TurnProcess>().single()
		assertEquals(listOf("assistant", "tool"), process.timeline.map { it.role })
		assertFalse(process.hasFinalAnswer)
	}

	private fun page(range: IntRange, more: Boolean = true) = NativeTimelineSnapshot(
		"s", 1200, more, range.map { NativeTimelineMessage("m$it", it.toLong(), "user", 0, "completed", "msg", false) }, 0, 0, 0,
	)

	@Test fun expandedHistorySurvivesOverlapsLiveFramesAndRefresh() {
		val initial = page(701..1200)
		val merged = mergeNativeHistoryPage(mergeNativeHistoryPage(initial, page(301..710)), page(1..310, false))
		assertEquals(1200, merged.messages.size)
		assertFalse(merged.hasMore)
		val next = page(1201..1201).messages.single()
		val live = applyNativeTimelineEntry(merged, NativeTimelineEntryEvent("s", "append", null, null, next))
		assertEquals(1L, live.messages.first().seq)
		val refreshed = page(1101..1201).copy(cursor = 1201).withLoadedPrefix(live)
		assertEquals((1L..1201L).toList(), refreshed.messages.map { it.seq })
		assertFalse(refreshed.hasMore)
		assertEquals(10, page(2000..2009).withLoadedPrefix(live).messages.size)
	}

	@Test fun historyCursorAdvancesThroughNonMessageEventsButRejectsStalledPages() {
		val current = page(20..60)
		assertThrows(NativeApiException::class.java) { mergeNativeHistoryPage(current, page(20..30)) }
		assertThrows(NativeApiException::class.java) { mergeNativeHistoryPage(current, page(IntRange.EMPTY)) }
		val hidden = mergeNativeHistoryPage(current, page(IntRange.EMPTY).copy(pageStartSeq = 17))
		assertEquals(17L, hidden.historyBoundary())
		assertEquals(20L, hidden.messages.first().seq)
		assertFalse(mergeNativeHistoryPage(hidden, page(IntRange.EMPTY, false)).hasMore)
		assertThrows(IllegalArgumentException::class.java) { mergeNativeHistoryPage(current, page(1..19).copy(sessionId = "other")) }
	}

	@Test fun turnStartFromEarlierPageKeepsLaterStatus() {
		val end = NativeTurnEventMeta(2, 43, endedAt = 320, status = "completed")
		val start = NativeTurnEventMeta(2, 15, startedAt = 120)
		val merged = mergeHistoryTurns(listOf(end), listOf(NativeTurnEventMeta(1, 2), start))
		assertEquals(listOf(1, 2), merged.map { it.turn })
		assertEquals(15L, merged.last().seq)
		assertEquals("completed", merged.last().status)
		assertEquals(320L, merged.last().endedAt)
	}

	private fun task(id: String, status: String, parent: String? = null, weight: Double = 1.0, units: Double = 0.0) =
		NativeTimelineTask(id, parent, id, status = status, doneUnits = units, totalUnits = 5.0, timeShare = weight)

	@Test fun partialLeafAndRetiredTasksHaveOfficialWeights() {
		val progress = measureNativeTasks(listOf(task("a", "done"), task("b", "active", units = 3.0), task("c", "retired")))
		assertEquals(.8, progress.done, .00001)
		assertEquals(.2, progress.active, .00001)
		assertEquals(1, progress.completed)
		assertEquals(2, progress.count)
		assertEquals("80.00%", progress.label)
	}

	@Test fun nestedWeightsApplyWithinSiblingsAndIgnoreRetiredSubtrees() {
		val progress = measureNativeTasks(listOf(
			task("g", "active", weight = 3.0), task("x", "done", "g", 5.0),
			task("y", "blocked", "g", 5.0), task("z", "paused"), task("old", "retired"), task("child", "done", "old"),
		))
		assertEquals(.375, progress.done, .00001)
		assertEquals(.375, progress.blocked, .00001)
		assertEquals(3, progress.count)
		assertEquals(.5, progress.byId.getValue("g").done, .00001)
		assertEquals(listOf("g", "x", "y", "z"), progress.rows.map { it.task.id })
	}

	@Test fun unfinishedNeverRoundsUpAndInvalidGraphsTerminate() {
		assertEquals("99.99%", measureNativeTasks(listOf(task("a", "active", units = 5.0))).label)
		assertEquals("100.00%", measureNativeTasks(listOf(task("a", "done"))).label)
		assertEquals(0, measureNativeTasks(listOf(task("a", "retired"))).count)
		val invalid = listOf(task("x", "active", "y"), task("y", "blocked", "x"), task("z", "done", "missing"))
		assertEquals(0, measureNativeTasks(invalid).count)
		assertEquals("100.00%", measureNativeTasks(listOf(task("a", "done", weight = Double.NaN), task("a", "active"))).label)
	}
}
