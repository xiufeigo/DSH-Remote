package top.d1studio.dshremote.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeToolCardsTest {
	private fun toolMessage(
		toolName: String?,
		arguments: String? = null,
		text: String = "",
		status: String = "done",
		resultIsError: Boolean? = null,
	) = NativeTimelineMessage(
		id = "msg-${toolName ?: "none"}",
		seq = 1L,
		role = "tool",
		timestamp = 1_800_000_000_000L,
		status = status,
		text = text,
		textTruncated = false,
		toolName = toolName,
		arguments = arguments,
		resultIsError = resultIsError,
	)

	@Test
	fun `classifies high frequency tool categories`() {
		assertEquals(NativeToolKind.SHELL, classifyNativeTool("shell"))
		assertEquals(NativeToolKind.SHELL, classifyNativeTool("run_command"))
		assertEquals(NativeToolKind.READ, classifyNativeTool("read_file"))
		assertEquals(NativeToolKind.EDIT, classifyNativeTool("edit_file"))
		assertEquals(NativeToolKind.EDIT, classifyNativeTool("apply_patch"))
		assertEquals(NativeToolKind.SEARCH, classifyNativeTool("grep"))
		assertEquals(NativeToolKind.WEB, classifyNativeTool("search_web"))
		assertEquals(NativeToolKind.TODO, classifyNativeTool("todo_write"))
		assertEquals(NativeToolKind.GENERIC, classifyNativeTool("custom_plugin_tool"))
		assertEquals(NativeToolKind.GENERIC, classifyNativeTool(null))
	}

	@Test
	fun `shell card extracts command headline and expands short output`() {
		val card = parseNativeToolCard(
			toolMessage(
				toolName = "shell",
				arguments = """{"command":"pwd"}""",
				text = "/workspace/DSH-Remote",
			),
		)
		assertEquals(NativeToolKind.SHELL, card.kind)
		assertEquals("pwd", card.headline)
		assertTrue(card.defaultExpanded)
		assertFalse(card.isError)
	}

	@Test
	fun `edit card parses diff lines cleanly`() {
		val card = parseNativeToolCard(
			toolMessage(
				toolName = "edit_file",
				arguments = """{"path":"/workspace/src/Main.kt"}""",
				text = "@@ -1,2 +1,2 @@\n-val old = 1\n+val updated = 2",
			),
		)
		assertEquals(NativeToolKind.EDIT, card.kind)
		assertEquals("/workspace/src/Main.kt", card.headline)
		assertEquals(3, card.diffLines.size)
		assertEquals('@', card.diffLines[0].prefix)
		assertEquals('-', card.diffLines[1].prefix)
		assertEquals('+', card.diffLines[2].prefix)
		assertTrue(card.defaultExpanded)
	}

	@Test
	fun `todo card parses checklist items and completion summary`() {
		val card = parseNativeToolCard(
			toolMessage(
				toolName = "todo_write",
				arguments = """{"todos":[{"title":"Build","status":"done"},{"title":"Verify","status":"in_progress"}]}""",
			),
		)
		assertEquals(NativeToolKind.TODO, card.kind)
		assertEquals("1/2 completed", card.headline)
		assertEquals(2, card.todoItems.size)
		assertTrue(card.todoItems[0].done)
		assertFalse(card.todoItems[1].done)
		assertTrue(card.defaultExpanded)
	}

	@Test
	fun `malformed json does not throw and long non-error output collapses by default`() {
		val longBody = (1..20).joinToString("\n") { "line $it" }
		val card = parseNativeToolCard(
			toolMessage(
				toolName = "read_file",
				arguments = "{broken json",
				text = longBody,
			),
		)
		assertEquals(NativeToolKind.READ, card.kind)
		assertEquals("read_file", card.headline)
		assertFalse(card.defaultExpanded)

		val errCard = parseNativeToolCard(
			toolMessage(
				toolName = "read_file",
				arguments = "{broken json",
				text = longBody,
				resultIsError = true,
			),
		)
		assertTrue(errCard.isError)
		assertTrue(errCard.defaultExpanded)
		assertEquals("Error", errCard.statusLabel)
	}

	@Test
	fun `null toolName result row uses Output label and first text line as headline`() {
		val card = parseNativeToolCard(
			toolMessage(
				toolName = null,
				text = "/workspace/DSH-Remote\nsecond line",
			),
		)
		assertEquals(NativeToolKind.GENERIC, card.kind)
		assertEquals("Output", card.displayName)
		assertEquals("/workspace/DSH-Remote", card.headline)
		assertTrue(card.defaultExpanded)
	}

	@Test
	fun `mergeNativeToolMessages pairs tool call and result by callId`() {
		val call = NativeTimelineMessage(
			id = "call-1",
			seq = 1L,
			role = "tool",
			timestamp = 1L,
			status = "running",
			text = "",
			textTruncated = false,
			toolName = "shell",
			callId = "call-1",
			arguments = "{\"command\":\"echo hi\"}",
		)
		val result = NativeTimelineMessage(
			id = "res-1",
			seq = 2L,
			role = "tool",
			timestamp = 2L,
			status = "completed",
			text = "hi\n",
			textTruncated = false,
			callId = "call-1",
			resultIsError = false,
		)
		val orphan = NativeTimelineMessage(
			id = "res-2",
			seq = 3L,
			role = "tool",
			timestamp = 3L,
			status = "completed",
			text = "orphan output",
			textTruncated = false,
			callId = "call-missing",
			resultIsError = false,
		)
		val merged = mergeNativeToolMessages(listOf(call, result, orphan))
		assertEquals(2, merged.size)
		assertEquals("shell", merged[0].toolName)
		assertEquals("completed", merged[0].status)
		assertEquals("hi\n", merged[0].text)
		assertEquals("{\"command\":\"echo hi\"}", merged[0].arguments)
		assertEquals("orphan output", merged[1].text)
	}

	@Test
	fun `parseOfficialToolDisclosure localizes run_code and extracts summary`() {
		val disclosure = parseOfficialToolDisclosure(
			toolMessage(
				toolName = "run_code",
				arguments = """{"summary":"建任务并SSH巡检服务器","code":"console.log(1)"}""",
			),
		)
		assertEquals("执行代码", disclosure.verb)
		assertEquals("建任务并SSH巡检服务器", disclosure.subject)
	}
}
