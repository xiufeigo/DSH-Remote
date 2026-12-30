package top.d1studio.dshremote.nativeui

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Dsh041AdaptationTest {

	@Test
	fun agentPresetRosterAndLabelsHandle041And040Hosts() {
		val roster041 = DshDirectWireParser.parseAgentPresetRoster(
			JSONObject().put("legacyEnabled", true).put(
				"presets",
				JSONArray()
					.put(JSONObject().put("id", "ptc").put("isDefault", true))
					.put(JSONObject().put("id", "chat").put("isDefault", false))
					.put(JSONObject().put("id", "standard").put("isDefault", false))
					.put(JSONObject().put("id", "broken-one").put("isDefault", false).put("broken", "missing tool")),
			),
		)
		val selectable = selectableAgentPresets(roster041)
		assertEquals(listOf("ptc", "chat", "standard"), selectable.map { it.id })
		assertEquals("智能体模式", resolveAgentPresetLabel("ptc", roster041))
		assertEquals("聊天模式", resolveAgentPresetLabel("chat", roster041))
		assertEquals("传统模式", resolveAgentPresetLabel("standard", roster041))

		// Legacy 0.4.0-rc.1 host fallback without ptc
		assertEquals("标准模式", resolveAgentPresetLabel("standard", null))
		val implicitDefault = NativeAppearanceSettings(defaultAgentPreset = "standard", defaultAgentPresetExplicit = false)
		assertEquals("ptc", resolveDefaultAgentPreset(implicitDefault, roster041))
		val explicitChat = NativeAppearanceSettings(defaultAgentPreset = "chat", defaultAgentPresetExplicit = true)
		assertEquals("chat", resolveDefaultAgentPreset(explicitChat, roster041))
	}

	@Test
	fun sessionProjectionsParseSelectableAutoReviewInboxAndAdmitting() {
		val raw = JSONObject().put(
			"values",
			JSONObject()
				.put("agentPreset", "ptc")
				.put("agentPresetSelectable", "recorded")
				.put(
					"autoReview",
					JSONObject().put(
						"responses",
						JSONArray()
							.put(
								JSONObject()
									.put("kind", "exempt")
									.put("calls", JSONArray().put(JSONObject().put("callId", "c1").put("name", "read"))),
							)
							.put(
								JSONObject()
									.put("kind", "reviewed")
									.put(
										"calls",
										JSONArray()
											.put(JSONObject().put("callId", "c2").put("name", "rm").put("risk", "high").put("userApproval", "forbidden").put("outcome", "deny"))
											.put(JSONObject().put("callId", "c3").put("name", "ls").put("risk", "low").put("outcome", "allow")),
									),
							)
							.put(
								JSONObject()
									.put("kind", "failed")
									.put("attended", false)
									.put("calls", JSONArray().put(JSONObject().put("callId", "c4").put("name", "exec"))),
							),
					),
				)
				.put(
					"inbox",
					JSONObject()
						.put(
							"next-step",
							JSONArray().put(
								JSONObject()
									.put("id", "q1")
									.put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "steer now"))),
							),
						)
						.put(
							"next-turn",
							JSONArray().put(
								JSONObject()
									.put("id", "q2")
									.put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "next turn"))),
							),
						),
				)
				.put(
					"admitting",
					JSONObject().put(
						"admitting",
						JSONArray().put(
							JSONObject()
								.put("id", "adm1")
								.put("timestamp", 1700000000000L)
								.put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "hello admitting"))),
						),
					),
				),
		)

		val proj = DshDirectWireParser.parseSessionProjections(raw)
		assertEquals("ptc", proj.agentPreset)
		assertEquals("recorded", proj.agentPresetSelectable)
		assertTrue(proj.hasAutoReviewProjection)
		assertEquals("safe-call", proj.autoReviewByCallId["c1"]?.decider)
		assertEquals("已拒绝", proj.autoReviewByCallId["c2"]?.markLabel)
		assertEquals("已拒绝：与指令冲突", proj.autoReviewByCallId["c2"]?.summary)
		assertEquals("已停止", proj.autoReviewByCallId["c3"]?.markLabel)
		assertEquals("失败", proj.autoReviewByCallId["c4"]?.markLabel)
		assertEquals("nobody", proj.autoReviewByCallId["c4"]?.decider)

		assertTrue(proj.hasInboxProjection)
		assertEquals(2, proj.inboxItems.size)
		assertEquals("q1", proj.inboxItems[0].id)
		assertEquals("steer now", proj.inboxItems[0].text)
		assertEquals("next-step", proj.inboxItems[0].lane)
		assertEquals("q2", proj.inboxItems[1].id)

		assertTrue(proj.hasAdmittingProjection)
		assertEquals(1, proj.admittingMessages.size)
		assertEquals("hello admitting", proj.admittingMessages[0].text)
		assertEquals("admitting", proj.admittingMessages[0].status)

		val cleared = DshDirectWireParser.parseSessionProjections(
			JSONObject().put("values", JSONObject().put("inbox", JSONObject())),
		)
		assertTrue(cleared.hasInboxProjection)
		assertTrue(cleared.inboxItems.isEmpty())
	}

	@Test
	fun permissionRequiresConfirmationAndAutoReviewFallback() {
		val controls = DshDirectWireParser.parseSessionControls(
			sessionId = "s1",
			projection = JSONObject().put("values", JSONObject()),
			models = JSONObject()
				.put("default", JSONObject().put("provider", "p").put("model", "m"))
				.put("groups", JSONArray()),
			permissions = JSONObject()
				.put("defaultPreset", "workspace-write")
				.put(
					"options",
					JSONArray()
						.put(JSONObject().put("value", "read-only").put("name", "Read"))
						.put(JSONObject().put("value", "auto").put("name", "Auto").put("requiresConfirmation", true)),
				),
		)
		assertFalse(controls.permissionOptions[0].requiresConfirmation)
		assertTrue(controls.permissionOptions[1].requiresConfirmation)

		val fallbackDenied = DshDirectWireParser.synthesizeAutoReviewFallback(NativeToolResultMeta(errorCode = "AUTO_REVIEW_DENIED"))
		assertEquals("已拒绝", fallbackDenied?.markLabel)
		val fallbackStopped = DshDirectWireParser.synthesizeAutoReviewFallback(NativeToolResultMeta(errorCode = "AUTO_REVIEW_STOPPED"))
		assertEquals("已停止", fallbackStopped?.markLabel)
		assertNull(DshDirectWireParser.synthesizeAutoReviewFallback(NativeToolResultMeta(errorCode = "OTHER")))
	}

	@Test
	fun agentPresetSelectedLiveEventEmitsProjectionAndInvalidation() {
		val frame = JSONObject()
			.put("streamId", "follow")
			.put("type", "item")
			.put(
				"value",
				JSONObject()
					.put("type", "event")
					.put(
						"event",
						JSONObject()
							.put("type", "agent-preset/selected")
							.put("seq", 5)
							.put("data", JSONObject().put("agentPreset", "chat")),
					),
			)
		val dispatches = DshDirectWireParser.parseLiveMuxFrameEvents(
			frameJson = frame.toString(),
			sessionId = "s1",
			followStreamId = "follow",
			eventsStreamId = "events",
			currentClientId = null,
		)
		val projEvent = dispatches.filterIsInstance<DshDirectWireParser.MuxDispatch.Timeline>()
			.map { it.event }
			.filterIsInstance<NativeTimelineProjectionsEvent>()
			.firstOrNull()
		assertEquals("chat", projEvent?.projections?.agentPreset)
	}

	@Test
	fun officePreviewParserExtractsDocxXlsxAndPptxMarkdown() {
		val docx = zipOf(
			"word/document.xml" to """<w:document><w:body><w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Hello Word</w:t></w:r></w:p><w:p><w:r><w:t>Paragraph text</w:t></w:r></w:p></w:body></w:document>""",
		)
		val docxMd = NativeOfficePreviewParser.extractMarkdown("docx", docx)
		assertNotNull(docxMd)
		assertTrue(docxMd!!.contains("# Hello Word"))
		assertTrue(docxMd.contains("Paragraph text"))

		val xlsx = zipOf(
			"xl/workbook.xml" to """<workbook><sheets><sheet name="Sales"/></sheets></workbook>""",
			"xl/sharedStrings.xml" to """<sst><si><t>Item</t></si><si><t>Qty</t></si><si><t>Pen</t></si></sst>""",
			"xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row><row><c r="A2" t="s"><v>2</v></c><c r="B2"><v>42</v></c></row></sheetData></worksheet>""",
		)
		val xlsxMd = NativeOfficePreviewParser.extractMarkdown("xlsx", xlsx)
		assertNotNull(xlsxMd)
		assertTrue(xlsxMd!!.contains("### Sales"))
		assertTrue(xlsxMd.contains("| Item | Qty |"))
		assertTrue(xlsxMd.contains("| Pen | 42 |"))

		val pptx = zipOf(
			"ppt/slides/slide1.xml" to """<p:sld><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Slide Title</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>""",
		)
		val pptxMd = NativeOfficePreviewParser.extractMarkdown("pptx", pptx)
		assertNotNull(pptxMd)
		assertTrue(pptxMd!!.contains("### 幻灯片 1"))
		assertTrue(pptxMd.contains("Slide Title"))
	}

	@Test
	fun verbatim041PresetHelpersPluginFallbackAndAccountNotifications() {
		val roster = NativeAgentPresetRoster(
			presets = listOf(
				NativeAgentPresetOption(id = "ptc", isDefault = true),
				NativeAgentPresetOption(id = "chat", isDefault = false),
				NativeAgentPresetOption(id = "custom-review", isDefault = false, name = "Comment review"),
			),
		)
		assertTrue(isBuiltInAgentPreset(roster.presets[0]))
		assertTrue(isBuiltInAgentPreset(roster.presets[1]))
		assertFalse(isBuiltInAgentPreset(roster.presets[2]))
		assertEquals(
			"编写代码、撰写文档、分析数据。开启「自动电脑操作」后，智能体还可以操作你授权的应用。",
			resolveAgentPresetDescription("ptc", roster),
		)
		assertEquals("暂无描述。", resolveAgentPresetDescription("custom-review", roster))
		assertEquals(
			"Agent 直接调用工具来检索资料、编辑文件和运行命令，适用于依赖直接调用工具的工作流。",
			resolveAgentPresetDescription("standard", roster),
		)

		val bundles = DshDirectWireParser.parsePluginBundles(
			JSONArray().put(
				JSONObject()
					.put("name", "dsh-remote-plugin")
					.put("enabled", true)
					.put("installed", true),
			),
		)
		assertEquals("DSH Remote 远程网关", bundles.first().displayName)
		assertEquals("为 DSH Desktop 提供移动端与平板端远程访问网关连接支持。", bundles.first().description)

		val nowMs = 1_700_000_000_000L
		val notifs = DshDirectWireParser.parseAccountNotifications(
			JSONObject().put(
				"notifications",
				JSONArray()
					.put(
						JSONObject()
							.put("id", "expired")
							.put("title", "Old")
							.put("displayUntil", "2020-01-01T00:00:00Z"),
					)
					.put(
						JSONObject()
							.put("id", "live")
							.put("title", "Fresh")
							.put("body", "Details")
							.put("displayUntil", "2030-01-01T00:00:00Z")
							.put(
								"actions",
								JSONArray().put(
									JSONObject()
										.put("label", "查看")
										.put("style", "primary")
										.put("target", JSONObject().put("type", "app_route")),
								),
							),
					),
			),
			nowMs = nowMs,
		)
		assertEquals(1, notifs.size)
		assertEquals("live", notifs[0].id)
		assertEquals("查看", notifs[0].actions[0].label)
		assertEquals("primary", notifs[0].actions[0].style)
		assertEquals("app_route", notifs[0].actions[0].targetType)

		assertEquals("智能体协作团队", resolveHostNamespaceLabel("agent-team"))
		assertEquals("DeepSeek 联网搜索", resolveHostNamespaceLabel("web-search-deepseek"))
		assertEquals("自动权限审查", resolveHostNamespaceLabel("auto-review"))
		assertEquals("快捷键设置", resolveHostNamespaceLabel("shortcuts"))
		assertEquals("MCP 服务管理", resolveHostNamespaceLabel("mcp-manager"))
	}

	private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
		val baos = ByteArrayOutputStream()
		ZipOutputStream(baos).use { zos ->
			for ((name, content) in entries) {
				zos.putNextEntry(ZipEntry(name))
				zos.write(content.toByteArray(Charsets.UTF_8))
				zos.closeEntry()
			}
		}
		return baos.toByteArray()
	}
}
