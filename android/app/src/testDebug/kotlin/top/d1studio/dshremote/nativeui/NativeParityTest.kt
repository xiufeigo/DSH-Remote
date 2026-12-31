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
}
