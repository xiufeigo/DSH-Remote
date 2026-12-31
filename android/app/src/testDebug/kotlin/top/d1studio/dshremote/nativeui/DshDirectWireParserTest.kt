package top.d1studio.dshremote.nativeui

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class DshDirectWireParserTest {
	@Test
	fun `unwrapRpcResult validates envelope and propagates upstream error code`() {
		val ok = """{"type":"server-response","rpcId":"r1","result":{"ok":true,"value":{"items":[]}}}"""
		val value = DshDirectWireParser.unwrapRpcResult(ok, "r1")
		assertEquals(0, value.getJSONArray("items").length())

		val err = """{"type":"server-response","rpcId":"r2","result":{"ok":false,"error":{"code":"settings/conflict","message":"stale"}}}"""
		val ex = assertThrows(NativeApiException::class.java) {
			DshDirectWireParser.unwrapRpcResult(err, "r2")
		}
		assertEquals("settings/conflict", ex.code)

		assertThrows(NativeApiException::class.java) {
			DshDirectWireParser.unwrapRpcResult(ok, "wrong-id")
		}
	}

	@Test
	fun `parseSessionList supports 0_4 projections title and 0_3 fallback title`() {
		val value = JSONObject(
			"""
			{
				"items": [
					{
						"sessionId": "s-04",
						"updatedAt": 1735440000000,
						"cwd": "/work/proj",
						"running": true,
						"projections": { "values": { "title": "Title 0.4" } }
					},
					{
						"sessionId": "s-03",
						"title": "Legacy 0.3",
						"updatedAt": "2026-12-29T01:00:00Z",
						"cwd": "/work/legacy"
					}
				]
			}
			""".trimIndent(),
		)
		val list = DshDirectWireParser.parseSessionList(value)
		assertEquals(2, list.size)
		assertEquals("Title 0.4", list[0].title)
		assertEquals("1735440000000", list[0].updatedAt)
		assertEquals(true, list[0].running)
		assertEquals("Legacy 0.3", list[1].title)
	}

	@Test
	fun `parseSessionSnapshot maps user assistant reasoning system notice and tool records`() {
		val snapshot = JSONObject(
			"""
			{
				"type": "snapshot",
				"header": { "id": "sess-1" },
				"cursor": 5,
				"hasMore": true,
				"records": [
					{
						"type": "event",
						"event": {
							"seq": 1, "time": 100, "type": "system/message", "surfaceOp": "append",
							"data": {
								"message": {
									"id": "sys-1", "role": "system",
									"source": { "kind": "system-prompt", "sections": [{ "noticeIndex": [1] }] },
									"content": [{ "type": "text", "text": "hidden" }, { "type": "text", "text": "Visible notice" }]
								}
							}
						}
					},
					{
						"type": "event",
						"event": {
							"seq": 2, "time": 200, "type": "user/message", "surfaceOp": "append",
							"data": {
								"id": "u-1", "role": "user",
								"source": { "kind": "user", "rpcId": "11111111-1111-4111-8111-111111111111" },
								"content": [{ "type": "text", "text": "Run pwd" }]
							}
						}
					},
					{
						"type": "event",
						"event": {
							"seq": 3, "time": 300, "type": "tool/call", "surfaceOp": "append",
							"data": { "callId": "call-1", "name": "shell", "arguments": "{\"cmd\":\"pwd\"}" }
						}
					},
					{
						"type": "event",
						"event": {
							"seq": 4, "time": 400, "type": "tool/result", "surfaceOp": "append",
							"data": {
								"message": {
									"id": "tr-1", "role": "tool", "toolCallId": "call-1", "isError": false,
									"source": { "kind": "tool", "callId": "call-1" },
									"content": [{ "type": "text", "text": "/work" }]
								}
							}
						}
					},
					{
						"type": "event",
						"event": {
							"seq": 5, "time": 500, "type": "assistant/message", "surfaceOp": "append",
							"data": {
								"interrupted": false,
								"message": {
									"id": "a-1", "role": "assistant",
									"source": { "kind": "model" },
									"content": [
										{ "type": "reasoning", "text": "Thinking step" },
										{ "type": "text", "text": "Done" }
									]
								}
							}
						}
					}
				]
			}
			""".trimIndent(),
		)
		val parsed = DshDirectWireParser.parseSessionSnapshot(snapshot, "sess-1")
		assertEquals(5, parsed.messages.size)
		assertEquals("Visible notice", parsed.messages[0].text)
		assertEquals("11111111-1111-4111-8111-111111111111", parsed.messages[1].requestId)
		assertEquals("shell", parsed.messages[2].toolName)
		assertEquals("/work", parsed.messages[3].text)
		assertEquals("Thinking step", parsed.messages[4].reasoning)
		assertEquals("Done", parsed.messages[4].text)
	}

	@Test
	fun `parseLiveMuxFrame handles ready approval question replace and cancel`() {
		val ready = """{"type":"item","streamId":"ev","value":{"type":"ready","clientId":"cli-1"}}"""
		val readyRes = DshDirectWireParser.parseLiveMuxFrame(ready, "s1", "fol", "ev", null)
		assertEquals("cli-1", (readyRes as DshDirectWireParser.MuxDispatch.ClientReady).clientId)

		val approval = """{"type":"item","streamId":"ev","value":{"type":"waterfall","event":"approval/request","agentId":"s1","eventId":"e1","request":{"toolName":"shell","callId":"c1","reason":"run"}}}"""
		val appRes = DshDirectWireParser.parseLiveMuxFrame(approval, "s1", "fol", "ev", "cli-1")
		val req = (appRes as DshDirectWireParser.MuxDispatch.Timeline).event as NativeApprovalRequest
		assertEquals("cli-1", req.clientId)
		assertEquals("e1", req.eventId)
		assertEquals("shell", req.toolName)

		val replace = """{"type":"item","streamId":"fol","value":{"type":"event","event":{"seq":9,"time":900,"type":"assistant/message","surfaceOp":{"op":"replace","startSeq":8,"endSeq":9},"data":{"message":{"id":"a2","role":"assistant","source":{"kind":"model"},"content":[{"type":"text","text":"updated"}]}}}}}"""
		val repRes = DshDirectWireParser.parseLiveMuxFrame(replace, "s1", "fol", "ev", "cli-1")
		val entryEv = (repRes as DshDirectWireParser.MuxDispatch.Timeline).event as NativeTimelineEntryEvent
		assertEquals("replace", entryEv.operation)
		assertEquals(8L, entryEv.replaceStartSeq)
		assertEquals(9L, entryEv.replaceEndSeq)
		assertEquals("updated", entryEv.entry.text)

		val cancel = """{"type":"item","streamId":"ev","value":{"type":"cancel","eventId":"e1"}}"""
		val canRes = DshDirectWireParser.parseLiveMuxFrame(cancel, "s1", "fol", "ev", "cli-1")
		assertEquals("e1", ((canRes as DshDirectWireParser.MuxDispatch.Timeline).event as NativeInteractionCancel).eventId)
	}

	@Test
	fun `parseMultipartWorkspaceFileChunk decodes metadata and raw bytes`() {
		val boundary = "dsh-bound-123"
		val payloadBytes = byteArrayOf(1, 2, 3, 4, 5)
		val metadata = """{"type":"server-response","rpcId":"rpc-9","result":{"ok":true,"value":{"bytes":5,"offset":0,"eof":true,"version":"v1","absolutePath":"/work/a.bin","data":null}},"attachments":[{"codec":"bytes","part":"file0","path":["data"]}]}"""
		val out = ByteArrayOutputStream()
		out.write("--$boundary\r\nContent-Disposition: form-data; name=\"metadata\"\r\n\r\n$metadata\r\n".toByteArray(Charsets.UTF_8))
		out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file0\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray(Charsets.UTF_8))
		out.write(payloadBytes)
		out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))

		val chunk = DshDirectWireParser.parseMultipartWorkspaceFileChunk(
			contentType = "multipart/form-data; boundary=$boundary",
			bodyBytes = out.toByteArray(),
			expectedRpcId = "rpc-9",
			expectedOffset = 0L,
			expectedLength = 10,
		)
		assertArrayEquals(payloadBytes, chunk.data)
		assertTrue(chunk.eof)
		assertEquals(64, chunk.version.length)
	}

	@Test
	fun `parseSettingsDetail projects scalar enum and secret fields safely`() {
		val value = JSONObject(
			"""
			{
				"writable": true,
				"namespaces": [
					{
						"ns": "core",
						"autoGenerate": true,
						"revision": 3,
						"applies": "live",
						"value": { "mode": "fast", "enabled": true, "apiKey": "SHOULD_NOT_LEAK" },
						"secrets": [{ "path": ["apiKey"], "set": true }],
						"schema": {
							"uid": 0,
							"refs": {
								"0": { "type": "object", "dict": { "mode": 1, "enabled": 2, "apiKey": 3 } },
								"1": { "type": "union", "list": [4, 5], "meta": { "title": "Mode" } },
								"2": { "type": "boolean", "meta": { "title": "Enabled" } },
								"3": { "type": "string", "meta": { "title": "API Key" } },
								"4": { "type": "const", "value": "fast" },
								"5": { "type": "const", "value": "deep" }
							}
						}
					}
				]
			}
			""".trimIndent(),
		)
		val dir = DshDirectWireParser.parseSettingsDirectory(value)
		assertEquals(1, dir.namespaces.size)
		val detail = DshDirectWireParser.parseSettingsDetail(value, "core")
		assertEquals(3, detail.fields.size)
		val mode = detail.fields.first { it.path == listOf("mode") }
		assertEquals("enum", mode.kind)
		assertEquals("\"fast\"", mode.valueJson)
		val secret = detail.fields.first { it.path == listOf("apiKey") }
		assertEquals("secret", secret.kind)
		assertNull(secret.valueJson)
		assertEquals(true, secret.secretSet)
		assertFalse(secret.editable)
		assertNotNull(detail.fields.first { it.path == listOf("enabled") }.valueJson)
	}

	@Test
	fun `nativeConnectionConfig accepts bare dr_device cookie and formats clean origin`() {
		val config = NativeConnectionConfig.fromStoredCredential(
			rawBaseUrl = "https://8.138.19.15/",
			rawCookie = "foo=bar; dr_device=secret123",
			storedCertificateSha256 = null,
		)
		assertEquals("dr_device=secret123", config.cookieHeader())
		assertEquals("https://8.138.19.15", config.originHeader())
	}

	@Test
	fun `parseSessionSnapshot and live mux enrich tool_result from assistant tool-call blocks`() {
		val snapshot = JSONObject(
			"""
			{
				"type": "snapshot",
				"header": { "id": "sess-04" },
				"cursor": 2,
				"hasMore": false,
				"records": [
					{
						"type": "event",
						"event": {
							"seq": 1, "time": 100, "type": "assistant/message", "surfaceOp": "append",
							"data": {
								"interrupted": false,
								"message": {
									"id": "a-04", "role": "assistant",
									"source": { "kind": "model" },
									"content": [
										{ "type": "text", "text": "Checking directory." },
										{ "type": "tool-call", "id": "call-04", "name": "shell", "arguments": "{\"command\":\"ls -la\"}" }
									]
								}
							}
						}
					},
					{
						"type": "event",
						"event": {
							"seq": 2, "time": 200, "type": "tool/result", "surfaceOp": "append",
							"data": {
								"message": {
									"id": "tr-04", "role": "tool", "toolCallId": "call-04", "isError": false,
									"source": { "kind": "tool", "callId": "call-04" },
									"content": [{ "type": "text", "text": "total 0" }]
								}
							}
						}
					}
				]
			}
			""".trimIndent(),
		)
		val sharedMeta = LinkedHashMap<String, DshDirectWireParser.ToolCallMeta>()
		val parsed = DshDirectWireParser.parseSessionSnapshot(snapshot, "sess-04", sharedMeta)
		assertEquals(2, parsed.messages.size)
		assertEquals("shell", parsed.messages[1].toolName)
		assertEquals("{\"command\":\"ls -la\"}", parsed.messages[1].arguments)
		assertEquals("total 0", parsed.messages[1].text)

		val liveAssistant = """{"type":"item","streamId":"fol","value":{"type":"event","event":{"seq":3,"time":300,"type":"assistant/message","surfaceOp":"append","data":{"message":{"id":"a-05","role":"assistant","source":{"kind":"model"},"content":[{"type":"tool-call","id":"call-05","name":"read_file","arguments":"{\"path\":\"README.md\"}"}]}}}}}"""
		DshDirectWireParser.parseLiveMuxFrame(liveAssistant, "sess-04", "fol", "ev", null, sharedMeta)
		val liveResult = """{"type":"item","streamId":"fol","value":{"type":"event","event":{"seq":4,"time":400,"type":"tool/result","surfaceOp":"append","data":{"message":{"id":"tr-05","role":"tool","toolCallId":"call-05","isError":false,"source":{"kind":"tool","callId":"call-05"},"content":[{"type":"text","text":"hello"}]}}}}}"""
		val resDispatch = DshDirectWireParser.parseLiveMuxFrame(liveResult, "sess-04", "fol", "ev", null, sharedMeta)
		val entry = ((resDispatch as DshDirectWireParser.MuxDispatch.Timeline).event as NativeTimelineEntryEvent).entry
		assertEquals("read_file", entry.toolName)
		assertEquals("{\"path\":\"README.md\"}", entry.arguments)
		assertEquals("hello", entry.text)
	}

	@Test
	fun `parseTimelineRecords retains newest tail and marks hasMore when truncated`() {
		val arr = org.json.JSONArray()
		for (i in 1..205) {
			arr.put(
				JSONObject(
					"""{"type":"event","event":{"seq":$i,"time":${i * 10},"type":"user/message","surfaceOp":"append","data":{"id":"u-$i","role":"user","source":{"kind":"user"},"content":[{"type":"text","text":"msg-$i"}]}}}""",
				),
			)
		}
		val snap = DshDirectWireParser.parseTimelineRecords(arr, "s-long", 205L, false)
		assertEquals(200, snap.messages.size)
		assertEquals("msg-6", snap.messages.first().text)
		assertEquals("msg-205", snap.messages.last().text)
		assertTrue(snap.hasMore)
		assertEquals(5, snap.omittedEntries)
	}

	@Test
	fun `parseLiveMuxFrameEvents handles assistant-stream tool-call without surfaceOp and turn error`() {
		val toolCall = """{"type":"item","streamId":"fol","value":{"type":"event","event":{"seq":1,"time":100,"type":"tool/call","data":{"callId":"c-live","name":"pwsh","arguments":"{\"command\":\"dir\"}"}}}}"""
		val tcEvents = DshDirectWireParser.parseLiveMuxFrameEvents(toolCall, "s1", "fol", "ev", null)
		val tcEntry = tcEvents.filterIsInstance<DshDirectWireParser.MuxDispatch.Timeline>()
			.map { it.event }
			.filterIsInstance<NativeTimelineEntryEvent>()
			.first().entry
		assertEquals("pwsh", tcEntry.toolName)
		assertEquals("running", tcEntry.status)

		val streamChunk = """{"type":"item","streamId":"fol","value":{"type":"assistant-stream","frame":{"type":"chunk","attemptId":"att-1","chunk":{"type":"text-delta","text":"Hi "}}}}"""
		val scEvents = DshDirectWireParser.parseLiveMuxFrameEvents(streamChunk, "s1", "fol", "ev", null)
		val sc = ((scEvents.first() as DshDirectWireParser.MuxDispatch.Timeline).event as NativeTimelineAssistantStreamEvent)
		assertEquals("chunk", sc.kind)
		assertEquals("Hi ", sc.textDelta)

		val turnErr = """{"type":"item","streamId":"fol","value":{"type":"event","event":{"seq":2,"time":200,"type":"turn/end","data":{"turn":1,"reason":{"kind":"error","code":"MISSING_CREDENTIAL","message":"API key missing","retryable":false}}}}}"""
		val teEvents = DshDirectWireParser.parseLiveMuxFrameEvents(turnErr, "s1", "fol", "ev", null)
		val te = teEvents.filterIsInstance<DshDirectWireParser.MuxDispatch.Timeline>()
			.map { it.event }
			.filterIsInstance<NativeTimelineTurnEvent>()
			.first()
		assertEquals("error", te.meta.status)
		assertEquals("MISSING_CREDENTIAL", te.meta.errorCode)
	}

	@Test
	fun `parseWorkspaceFollowFrame parses baseline and archive updates`() {
		val base = """{"type":"item","streamId":"ws-1","value":{"type":"baseline","value":{"items":[{"workspaceId":"w1","path":"/repo/a","title":"a","sessionIds":["s1"]}],"archivedSessionIds":["s2"],"pinnedSessionIds":["s1"]}}}"""
		val ev = DshDirectWireParser.parseWorkspaceFollowFrame(base, "ws-1") as NativeWorkspaceFollowEvent.Baseline
		assertEquals(1, ev.state.items.size)
		assertEquals(setOf("s2"), ev.state.archivedSessionIds)
		assertEquals(listOf("s1"), ev.state.pinnedSessionIds)
	}

	@Test
	fun `parseSettingsDirectory keeps non-live namespaces`() {
		val value = JSONObject(
			"""{"writable":true,"namespaces":[{"ns":"startup-only","autoGenerate":true,"revision":1,"applies":"restart","value":{"x":1},"secrets":[],"schema":{"uid":0,"refs":{"0":{"type":"object","dict":{"x":1}},"1":{"type":"number"}}}}]}""",
		)
		val dir = DshDirectWireParser.parseSettingsDirectory(value)
		assertEquals(1, dir.namespaces.size)
		assertEquals("startup-only", dir.namespaces[0].ns)
	}

	@Test
	fun `parseSessionControls supports 0_4 modelSelection next and orders deepseek-account first`() {
		val projection = JSONObject(
			"""
			{
				"asOfSeq": 12,
				"values": {
					"modelSelection": {
						"lastUsed": { "provider": "xiaomi", "model": "mimo-v2.6-pro", "reasoningEffort": "high" },
						"next": { "provider": "deepseek-account", "model": "deepseek-v4.1-flash", "reasoningEffort": "low" }
					},
					"permissions": { "currentValue": "workspace-write" }
				}
			}
			""".trimIndent(),
		)
		val models = JSONObject(
			"""
			{
				"default": { "provider": "deepseek-account", "model": "deepseek-v4.1-flash" },
				"groups": [
					{ "id": "deepseek-official", "name": "DeepSeek API", "models": [{ "id": "ds-api", "name": "DS API" }] },
					{ "id": "xiaomi", "name": "xiaomi-token-plan-cn", "models": [{ "id": "mimo-v2.6-pro", "name": "MiMo-V2.6-Pro" }] },
					{ "id": "deepseek-account", "name": "DeepSeek Account", "models": [{ "id": "deepseek-v4.1-flash", "name": "DeepSeek-V4.1-Flash" }] }
				]
			}
			""".trimIndent(),
		)
		val perms = JSONObject(
			"""
			{
				"defaultPreset": "workspace-write",
				"options": [{ "value": "workspace-write", "name": "工作区内修改" }]
			}
			""".trimIndent(),
		)
		val controls = DshDirectWireParser.parseSessionControls("s1", projection, models, perms)
		assertEquals("deepseek-account", controls.effectiveModel.provider)
		assertEquals("deepseek-v4.1-flash", controls.effectiveModel.model)
		assertEquals("low", controls.effectiveModel.reasoningEffort)
		assertEquals("deepseek-account", controls.modelGroups[0].id)
		assertEquals("DeepSeek 账号", controls.modelGroups[0].name)
		assertEquals("deepseek-official", controls.modelGroups[1].id)
		assertEquals("xiaomi", controls.modelGroups[2].id)
	}

	@Test
	fun `unwrapRpcArray and parsePluginBundles support raw 0_4 array with LocalizedText and void rpc`() {
		val bundlesEnvelope = """{"type":"server-response","rpcId":"b1","result":{"ok":true,"value":[{"name":"my-plugin","official":false,"availability":"profile","enabled":true,"installed":true,"optional":false,"removable":true,"version":"1.2.0","meta":{"title":{"zh-CN":"我的插件","en":"My Plugin"},"description":{"zh-CN":"自定义说明","en":"Custom desc"}},"rows":[{"rowId":"r1","moduleName":"my-plugin/client","entryId":"e1"}]}]}}"""
		val arr = DshDirectWireParser.unwrapRpcArray(bundlesEnvelope, "b1")
		val parsed = DshDirectWireParser.parsePluginBundles(arr)
		assertEquals(1, parsed.size)
		assertEquals("我的插件", parsed[0].displayName)
		assertEquals("自定义说明", parsed[0].description)
		assertTrue(parsed[0].removable)
		assertEquals(1, parsed[0].rows.size)
		assertEquals("e1", parsed[0].rows[0].entryId)

		val voidEnvelope = """{"type":"server-response","rpcId":"v1","result":{"ok":true}}"""
		DshDirectWireParser.unwrapRpcUnit(voidEnvelope, "v1")
	}

	@Test
	fun `parseSessionProjections extracts timeline trees and reports`() {
		val value = JSONObject(
			"""
			{
				"values": {
					"timeline": {
						"activeTreeId": "tree-1",
						"trees": [
							{
								"id": "tree-1",
								"title": "Build parity",
								"description": "Ship 1:1 UI",
								"tasks": [
									{ "id": "t1", "title": "Wave 1", "status": "done", "done": [1, 1] },
									{ "id": "t2", "parent": "t1", "title": "Wave 2", "status": "running", "done": [0.5, 1] }
								]
							}
						],
						"reports": [
							{ "id": "r1", "level": 0, "start": 1000, "end": 2000, "summary": { "progress": ["Did Wave 1"], "uncertainties": ["Live check pending"] } }
						]
					}
				}
			}
			""".trimIndent(),
		)
		val proj = DshDirectWireParser.parseSessionProjections(value)
		val timeline = proj.timeline
		assertNotNull(timeline)
		assertEquals("tree-1", timeline!!.activeTreeId)
		assertEquals(1, timeline.trees.size)
		assertEquals(2, timeline.trees[0].tasks.size)
		assertEquals("t1", timeline.trees[0].tasks[1].parent)
		assertEquals(1, timeline.reports.size)
		assertEquals(listOf("Did Wave 1"), timeline.reports[0].progressItems)
	}

	@Test
	fun `parseScheduleCatalog and parseScheduleHistory preserve rich timing fields`() {
		val catalog = org.json.JSONArray(
			"""
			[
				{
					"id": "sch-1",
					"status": "paused",
					"nextRunAt": "2026-12-30T09:00:00Z",
					"record": {
						"title": "每日简报",
						"prompt": "汇总变化",
						"kind": "weekly",
						"time": "09:00",
						"timeZone": "Asia/Shanghai",
						"weekdays": [1, 2, 3, 4, 5]
					}
				}
			]
			""".trimIndent(),
		)
		val entries = DshDirectWireParser.parseScheduleCatalog(catalog)
		assertEquals(1, entries.size)
		assertEquals("paused", entries[0].status)
		assertEquals("weekly", entries[0].kind)
		assertEquals(listOf(1, 2, 3, 4, 5), entries[0].weekdays)
		assertEquals("Asia/Shanghai", entries[0].timeZone)

		val history = JSONObject(
			"""
			{
				"records": [
					{
						"scheduledAt": "2026-12-29T09:00:00Z",
						"deliveredAt": "2026-12-29T09:00:02Z",
						"messageId": "m-1",
						"targetSessionId": "s-1",
						"prompt": "汇总变化"
					}
				]
			}
			""".trimIndent(),
		)
		val records = DshDirectWireParser.parseScheduleHistory(history)
		assertEquals(1, records.size)
		assertEquals("m-1", records[0].messageId)
		assertEquals("汇总变化", records[0].prompt)
	}

	@Test
	fun `parseProviderStatuses joins registered configurable credentials and custom providers`() {
		val registered = org.json.JSONArray("""[{"id":"deepseek-official","name":"DeepSeek"}]""")
		val configurable = org.json.JSONArray("""[{"provider":"openai","name":"OpenAI","defaultBaseURL":"https://api.openai.com/v1"}]""")
		val creds = org.json.JSONArray("""[{"ref":"DEEPSEEK_API_KEY","configured":true},{"ref":"OPENAI_API_KEY","configured":false}]""")
		val settings = JSONObject("""{"namespaces":[]}""")
		val list = DshDirectWireParser.parseProviderStatuses(registered, configurable, creds, settings)
		assertTrue(list.any { it.provider == "deepseek-official" && it.keyConfigured })
		assertTrue(list.any { it.provider == "openai" && !it.keyConfigured })
	}

	@Test
	fun `parseProviderStatusesRaw supports official map-shaped credentials and custom apiKeyEnv`() {
		val registered = org.json.JSONArray("""[{"id":"opencode-go","name":"OpenCode Go"}]""")
		val configurable = org.json.JSONArray("""[
			{"provider":"openai","displayName":"OpenAI","settingsNs":"llm-pi-ai","settingsPath":["providers","openai"]},
			{"provider":"unconfigured-p","displayName":"Unconfigured","settingsNs":"llm-pi-ai","settingsPath":["providers","unconfigured-p"]}
		]""")
		val credsMap = JSONObject("""{
			"OPENCODE_GO_API_KEY": {"configured": true, "source": "store", "writable": true},
			"CUSTOM_OPENAI_KEY": {"configured": false, "source": "env", "writable": false},
			"UNCONFIGURED_P_API_KEY": {"configured": false, "writable": true}
		}""")
		val settings = JSONObject("""{
			"namespaces": [{
				"ns": "llm-pi-ai",
				"value": {
					"providers": {
						"openai": {"apiKeyEnv": "CUSTOM_OPENAI_KEY"}
					}
				}
			}]
		}""")
		val list = DshDirectWireParser.parseProviderStatusesRaw(registered, configurable, credsMap, settings)
		assertTrue(list.first { it.provider == "opencode-go" }.keyConfigured)
		assertTrue(list.first { it.provider == "openai" }.keyConfigured)
		assertEquals("CUSTOM_OPENAI_KEY", list.first { it.provider == "openai" }.apiKeyEnv)
		assertTrue(!list.first { it.provider == "unconfigured-p" }.keyConfigured)
	}

	@Test
	fun `parseSessionProjections reads official contextPressure and object contextBreakdown`() {
		val frame = JSONObject("""{
			"values": {
				"contextPressure": {"pressureTokens": 12000, "projectedTokens": 13000, "contextWindow": 100000},
				"contextBreakdown": {"systemTokens": 2000, "toolsTokens": 3000, "messageTokens": 8000}
			}
		}""")
		val proj = DshDirectWireParser.parseSessionProjections(frame)
		assertEquals(13_000L, proj.contextPressure?.usedTokens)
		assertEquals(100_000L, proj.contextPressure?.limitTokens)
		assertEquals(13, proj.contextPressure?.percent)
		assertEquals(3, proj.contextBreakdown.size)
		assertEquals("system", proj.contextBreakdown[0].key)
		assertEquals(2_000L, proj.contextBreakdown[0].tokens)
		assertEquals("tools", proj.contextBreakdown[1].key)
		assertEquals(3_000L, proj.contextBreakdown[1].tokens)
		assertEquals("messages", proj.contextBreakdown[2].key)
		assertEquals(8_000L, proj.contextBreakdown[2].tokens)
	}
}
