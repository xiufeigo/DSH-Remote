package com.xiufeigo.dshremote.nativeui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException

// Tool-heavy histories can exceed the direct RPC byte limit. Keep the same
// cursor and byte budget; only retry this read with fewer messages.
internal fun readBoundedHistoryPage(fetch: (Int) -> JSONObject): JSONObject {
	var limit = 100
	while (true) {
		try {
			return fetch(limit)
		} catch (failure: NativeApiException) {
			if (failure.code != "response-too-large" || limit == 1) throw failure
			limit = (limit / 4).coerceAtLeast(1)
		}
	}
}

/**
 * Direct DeepSeek Harness wire client over DSH-Remote's transparent /api RPC and /api/remote.mux
 * reverse proxy. Works against any existing or default-configured gateway without requiring the
 * optional `nativeApi.enabled` BFF endpoints.
 */
class DshDirectSessionApi(
	private val config: NativeConnectionConfig,
) : NativeSessionApi, NativeTimelineApi {
	private val clientLazy = lazy {
		OkHttpClient.Builder()
			.connectTimeout(8, TimeUnit.SECONDS)
			.readTimeout(15, TimeUnit.SECONDS)
			.writeTimeout(15, TimeUnit.SECONDS)
			.callTimeout(20, TimeUnit.SECONDS)
			.followRedirects(false)
			.followSslRedirects(false)
			.retryOnConnectionFailure(false)
			.apply {
				NativePinnedTls.configure(
					this,
					config.certificateSha256(),
					config.systemTrustAllowed(),
				)
			}
			.build()
	}
	private val client: OkHttpClient get() = clientLazy.value

	private val wsClientLazy = lazy {
		client.newBuilder()
			.readTimeout(0, TimeUnit.SECONDS)
			.callTimeout(0, TimeUnit.SECONDS)
			.pingInterval(20, TimeUnit.SECONDS)
			.build()
	}
	private val wsClient: OkHttpClient get() = wsClientLazy.value

	private val uploadClientLazy = lazy {
		client.newBuilder()
			.readTimeout(35, TimeUnit.SECONDS)
			.writeTimeout(35, TimeUnit.SECONDS)
			.callTimeout(35, TimeUnit.SECONDS)
			.build()
	}
	private val uploadClient: OkHttpClient get() = uploadClientLazy.value

	private val pluginBundleClientLazy = lazy {
		client.newBuilder()
			.readTimeout(90, TimeUnit.SECONDS)
			.callTimeout(150, TimeUnit.SECONDS)
			.build()
	}
	private val pluginBundleClient: OkHttpClient get() = pluginBundleClientLazy.value

	private val sessionToolCallMeta = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, DshDirectWireParser.ToolCallMeta>>()
	private val cachedSessionCwd = java.util.concurrent.ConcurrentHashMap<String, String>()
	private val cachedSessionHost = java.util.concurrent.ConcurrentHashMap<String, String>()

	private fun toolMetaFor(sessionId: String): java.util.concurrent.ConcurrentHashMap<String, DshDirectWireParser.ToolCallMeta> =
		sessionToolCallMeta.getOrPut(sessionId) { java.util.concurrent.ConcurrentHashMap() }

	override suspend fun loadSnapshot(): NativeSessionSnapshot = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("session/list", JSONObject().put("_request", JSONObject()), wrapRequest = false)
			val sessions = DshDirectWireParser.parseSessionList(value)
			for (s in sessions) {
				s.cwd?.takeIf { it.isNotBlank() }?.let { cachedSessionCwd[s.id] = it }
			}
			NativeSessionSnapshot(hello = DshDirectWireParser.directHello(), sessions = sessions)
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid session/list response")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Session list request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun loadCapabilities(): NativeHello = DshDirectWireParser.directHello()

	override suspend fun listDirectories(path: String?): NativeDirectoryListing = withContext(Dispatchers.IO) {
		try {
			if (path != null && (path.isEmpty() || path.length > MAX_CWD_LENGTH || path.contains('\u0000'))) {
				throw NativeApiException("invalid-request", 400, "Invalid directory path")
			}
			try {
				val args = JSONObject().apply { if (path != null) put("path", path) }
				val value = callRpc("directoryPicker/list", args, wrapRequest = false)
				return@withContext DshDirectWireParser.parseDirectoryPickerList(value)
			} catch (error: NativeApiException) {
				if (error.code != "upstream-rpc-unavailable" && error.code != "directory-picker/unavailable") {
					throw error
				}
			}
			val fsUrl = config.baseUrl.resolve("/__dsh_remote__/fs/list")
				?: throw NativeApiException("invalid-endpoint", null, "Invalid directory fallback endpoint")
			val url = fsUrl.newBuilder().apply { if (path != null) addQueryParameter("path", path) }.build()
			DshDirectWireParser.parseGatewayFsList(getUrl(url))
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid directory response")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Directory request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun createSession(cwd: String): NativeMutationReceipt =
		createSessionInWorkspace(workspaceId = null, cwd = cwd, agentPreset = null)

	override suspend fun createSessionInWorkspace(
		workspaceId: String?,
		cwd: String?,
		agentPreset: String?,
	): NativeMutationReceipt = withContext(Dispatchers.IO) {
		try {
			if (workspaceId.isNullOrBlank() && (cwd.isNullOrBlank() || cwd.length > MAX_CWD_LENGTH)) {
				throw NativeApiException("invalid-request", 400, "Invalid workspace path")
			}
			val requestObj = JSONObject().apply {
				if (!workspaceId.isNullOrBlank()) {
					put("workspaceId", workspaceId)
				} else if (!cwd.isNullOrBlank()) {
					put("cwd", cwd)
				}
				if (!agentPreset.isNullOrBlank()) put("agentPreset", agentPreset)
			}
			val value = callRpc("session/create", requestObj, wrapRequest = true)
			val sessionId = value.optString("sessionId")
			if (!SESSION_ID_PATTERN.matches(sessionId)) {
				throw NativeApiException("invalid-response", null, "Invalid sessionId from session/create")
			}
			if (!cwd.isNullOrBlank()) cachedSessionCwd[sessionId] = cwd
			NativeMutationReceipt(sessionId = sessionId, requestId = null, accepted = true)
		} catch (error: NativeApiException) {
			if (isUnknownCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Create outcome is unknown and was not retried")
			}
			throw error
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Create outcome is unknown and was not retried")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Create outcome is unknown and was not retried")
		}
	}

	override suspend fun createDirectory(path: String, name: String): String = withContext(Dispatchers.IO) {
		val trimmedName = name.trim()
		if (path.isBlank() || trimmedName.isEmpty() || trimmedName == "." || trimmedName == ".." ||
			trimmedName.contains('/') || trimmedName.contains('\\')
		) {
			throw NativeApiException("invalid-request", 400, "无效的文件夹名称")
		}
		try {
			try {
				val args = JSONObject().put("path", path).put("name", trimmedName)
				val value = callRpc("directoryPicker/createDirectory", args, wrapRequest = false)
				return@withContext value.optString("path").ifBlank { path.trimEnd('/', '\\') + "/" + trimmedName }
			} catch (error: NativeApiException) {
				if (error.code != "upstream-rpc-unavailable" && error.code != "directory-picker/unavailable") {
					throw error
				}
			}
			val endpoint = config.baseUrl.resolve("/__dsh_remote__/fs/mkdir")
				?: throw NativeApiException("invalid-endpoint", null, "Invalid mkdir endpoint")
			val body = JSONObject().put("path", path).put("name", trimmedName).toString()
			val req = Request.Builder()
				.url(endpoint)
				.post(body.toRequestBody(JSON_MEDIA_TYPE))
				.header("Accept", "application/json")
				.header("Origin", config.originHeader())
				.header("Cookie", config.cookieHeader())
				.build()
			client.newCall(req).execute().use { resp ->
				val text = resp.body?.let { readBoundedBytes(it.contentLength(), it.source(), MAX_BODY_BYTES).toString(Charsets.UTF_8) }.orEmpty()
				if (!resp.isSuccessful) throw classifyHttpFailure(resp.code, text)
				val json = JSONObject(text)
				json.optString("path").ifBlank { path.trimEnd('/', '\\') + "/" + trimmedName }
			}
		} catch (error: NativeApiException) {
			throw error
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "网络不可用")
		}
	}

	override suspend fun loadHostSettingsDirectory(): NativeHostSettingsDirectory = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("settings/describe", null, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			DshDirectWireParser.parseSettingsDirectory(value)
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid Host settings directory")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Host settings request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun loadHostSettingsDetail(ns: String): NativeHostSettingsDetail = withContext(Dispatchers.IO) {
		try {
			if (!SESSION_ID_PATTERN.matches(ns)) throw NativeApiException("invalid-request", 400, "Invalid settings namespace")
			val value = callRpc("settings/describe", null, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			DshDirectWireParser.parseSettingsDetail(value, ns)
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid Host settings detail")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Host settings request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun mutateHostSetting(
		ns: String,
		path: List<String>,
		valueJson: String,
		expectedRevision: Long,
	): NativeHostSettingsDetail = withContext(Dispatchers.IO) {
		if (!SESSION_ID_PATTERN.matches(ns) || path.isEmpty() || path.size > 16 || expectedRevision < 0L) {
			throw NativeApiException("invalid-request", 400, "Invalid Host setting mutation")
		}
		val scalar = decodeNativeHostSettingJson(valueJson)
		try {
			val described = callRpc("settings/describe", null, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			val detail = DshDirectWireParser.parseSettingsDetail(described, ns)
			if (!detail.hostWritable) throw NativeApiException("writes-disabled", 403, "Host settings are read-only")
			if (detail.revision != expectedRevision) {
				throw NativeApiException("settings-conflict", 409, "Settings changed on another client; refresh and retry")
			}
			val op = JSONObject()
				.put("op", "set")
				.put("path", JSONArray(path))
				.put("value", scalar)
			val args = JSONObject()
				.put("ns", ns)
				.put("ops", JSONArray().put(op))
				.put("expectedRevision", expectedRevision)
			val written = callRpc("settings/mutate", args, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			DshDirectWireParser.parseSettingsMutatedDetail(written, ns, detail.hostWritable, detail.revision, path, scalar)
		} catch (error: NativeApiException) {
			if (error.code == "settings/conflict") {
				throw NativeApiException("settings-conflict", 409, "Settings changed on another client; refresh and retry")
			}
			if (error.code == "settings/rejected") {
				throw NativeApiException("settings-rejected", 422, "Host rejected this setting change")
			}
			if (isUnknownCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Setting save outcome is unknown; refresh first")
			}
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("submission-unknown", null, error.message ?: "Setting save response invalid")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Setting save outcome is unknown; refresh first")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Setting save outcome is unknown; refresh first")
		}
	}

	override suspend fun unsetHostSetting(
		ns: String,
		path: List<String>,
		expectedRevision: Long,
	): NativeHostSettingsDetail = withContext(Dispatchers.IO) {
		if (!SESSION_ID_PATTERN.matches(ns) || path.isEmpty() || path.size > 16 || expectedRevision < 0L) {
			throw NativeApiException("invalid-request", 400, "Invalid Host setting reset")
		}
		try {
			val described = callRpc("settings/describe", null, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			val detail = DshDirectWireParser.parseSettingsDetail(described, ns)
			if (!detail.hostWritable) throw NativeApiException("writes-disabled", 403, "Host settings are read-only")
			if (detail.revision != expectedRevision) {
				throw NativeApiException("settings-conflict", 409, "Settings changed on another client; refresh and retry")
			}
			val op = JSONObject()
				.put("op", "unset")
				.put("path", JSONArray(path))
			val args = JSONObject()
				.put("ns", ns)
				.put("ops", JSONArray().put(op))
				.put("expectedRevision", expectedRevision)
			val written = callRpc("settings/mutate", args, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			DshDirectWireParser.parseSettingsDetail(
				JSONObject().put("writable", detail.hostWritable).put("namespaces", JSONArray().put(written)),
				ns,
			)
		} catch (error: NativeApiException) {
			if (error.code == "settings/conflict") {
				throw NativeApiException("settings-conflict", 409, "Settings changed on another client; refresh and retry")
			}
			throw error
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Setting reset outcome is unknown; refresh first")
		}
	}

	override suspend fun loadTimeline(sessionId: String): NativeTimelineSnapshot = withContext(Dispatchers.IO) {
		if (!SESSION_ID_PATTERN.matches(sessionId)) {
			throw NativeApiException("invalid-session-id", 400, "Invalid session id")
		}
		val deferred = CompletableDeferred<NativeTimelineSnapshot>()
		val streamId = "snap-" + UUID.randomUUID().toString().take(8)
		val ws = wsClient.newWebSocket(buildMuxRequest(), object : WebSocketListener() {
			override fun onOpen(webSocket: WebSocket, response: Response) {
				val open = JSONObject()
					.put("type", "open")
					.put("streamId", streamId)
					.put("endpoint", "session/follow")
					.put(
						"payload",
						JSONObject().put(
							"args",
							JSONObject().put(
								"request",
								JSONObject().put(
									"address",
									JSONObject().put("kind", "session").put("sessionId", sessionId),
								),
							),
						),
					)
				webSocket.send(open.toString())
			}

			override fun onMessage(webSocket: WebSocket, text: String) {
				if (deferred.isCompleted) return
				when (val dispatch = DshDirectWireParser.parseLiveMuxFrame(text, sessionId, streamId, "", null)) {
					is DshDirectWireParser.MuxDispatch.Timeline -> {
						if (dispatch.event is NativeTimelineSnapshotEvent) {
							deferred.complete(dispatch.event.snapshot)
							webSocket.close(1000, "snapshot-received")
						}
					}
					is DshDirectWireParser.MuxDispatch.FatalError -> {
						deferred.completeExceptionally(NativeApiException(dispatch.code, null, dispatch.message))
						webSocket.close(1000, "error")
					}
					else -> Unit
				}
			}

			override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
				if (deferred.isCompleted) return
				val err = when {
					response?.code == 401 -> NativeApiException("unauthenticated", 401, "Device authorization required")
					response?.code == 404 -> NativeApiException("upstream-rpc-unavailable", 404, "Mux endpoint unavailable")
					t is SSLException -> NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
					t is SocketTimeoutException -> NativeApiException("timeout", null, "Timeline request timed out")
					else -> NativeApiException("network-unavailable", null, "Gateway stream unavailable")
				}
				deferred.completeExceptionally(err)
			}

			override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
				if (!deferred.isCompleted) {
					deferred.completeExceptionally(NativeApiException("network-unavailable", null, "Stream closed before snapshot"))
				}
			}
		})
		try {
			withTimeoutOrNull(TIMELINE_BOOTSTRAP_TIMEOUT_MS) { deferred.await() }
				?: throw NativeApiException("timeout", null, "Timeline request timed out")
		} finally {
			ws.cancel()
		}
	}

	override fun streamEvents(sessionId: String): Flow<NativeTimelineEvent> = callbackFlow {
		if (!SESSION_ID_PATTERN.matches(sessionId)) {
			close(NativeApiException("invalid-session-id", 400, "Invalid session id"))
			return@callbackFlow
		}
		val followStreamId = "follow-" + UUID.randomUUID().toString().take(8)
		val eventsStreamId = "events-" + UUID.randomUUID().toString().take(8)
		val clientIdRef = AtomicReference<String?>(null)
		val liveToolCallMeta = java.util.concurrent.ConcurrentHashMap<String, DshDirectWireParser.ToolCallMeta>()
		val ws = wsClient.newWebSocket(buildMuxRequest(), object : WebSocketListener() {
			override fun onOpen(webSocket: WebSocket, response: Response) {
				val followOpen = JSONObject()
					.put("type", "open")
					.put("streamId", followStreamId)
					.put("endpoint", "session/follow")
					.put(
						"payload",
						JSONObject().put(
							"args",
							JSONObject().put(
								"request",
								JSONObject()
									.put("address", JSONObject().put("kind", "session").put("sessionId", sessionId))
									.put("activate", true)
									.put("assistantStream", true),
							),
						),
					)
				val eventsOpen = JSONObject()
					.put("type", "open")
					.put("streamId", eventsStreamId)
					.put("endpoint", "\$events")
					.put("payload", JSONObject().put("args", JSONObject()))
				webSocket.send(followOpen.toString())
				webSocket.send(eventsOpen.toString())
			}

			override fun onMessage(webSocket: WebSocket, text: String) {
				val dispatches = DshDirectWireParser.parseLiveMuxFrameEvents(
					frameJson = text,
					sessionId = sessionId,
					followStreamId = followStreamId,
					eventsStreamId = eventsStreamId,
					currentClientId = clientIdRef.get(),
					toolCallMeta = toolMetaFor(sessionId),
					emitBootstrap = true,
				)
				for (dispatch in dispatches) {
					when (dispatch) {
						is DshDirectWireParser.MuxDispatch.ClientReady -> clientIdRef.set(dispatch.clientId)
						is DshDirectWireParser.MuxDispatch.Timeline -> {
							if (dispatch.event is NativeTimelineBootstrapEvent) {
								dispatch.event.projections?.workingDirectory?.let { cachedSessionCwd[sessionId] = it }
								dispatch.event.projections?.workingDirectoryHost?.let { cachedSessionHost[sessionId] = it }
							}
							val res = trySend(dispatch.event)
							if (!res.isSuccess && !isClosedForSend) {
								close(NativeApiException("backpressure-resync", null, "Event consumer too slow"))
								webSocket.cancel()
								return
							}
						}
						is DshDirectWireParser.MuxDispatch.SessionList -> Unit
						is DshDirectWireParser.MuxDispatch.FatalError -> {
							trySend(NativeTimelineStreamError(dispatch.code))
							close(NativeApiException(dispatch.code, null, dispatch.message))
							webSocket.close(1000, "stream-error")
							return
						}
						DshDirectWireParser.MuxDispatch.Ignored -> Unit
					}
				}
			}

			override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
				val err = when {
					response?.code == 401 -> NativeApiException("unauthenticated", 401, "Device authorization required")
					response?.code == 404 -> NativeApiException("upstream-rpc-unavailable", 404, "Mux endpoint unavailable")
					t is SSLException -> NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
					else -> NativeApiException("network-unavailable", null, "Event stream disconnected")
				}
				close(err)
			}

			override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
				close()
			}
		})
		awaitClose {
			ws.close(1000, "client-closed")
			ws.cancel()
		}
	}

	override suspend fun loadHistory(sessionId: String, beforeSeq: Long, throughSeq: Long): NativeTimelineSnapshot = withContext(Dispatchers.IO) {
		try {
			if (!SESSION_ID_PATTERN.matches(sessionId) || beforeSeq < 0L || throughSeq < beforeSeq) {
				throw NativeApiException("invalid-request", 400, "Invalid history cursor")
			}
			val request = JSONObject()
				.put("address", JSONObject().put("kind", "session").put("sessionId", sessionId))
				.put("throughSeq", throughSeq)
				.put("beforeSeq", beforeSeq)
			val value = readBoundedHistoryPage { limit ->
				callRpc("session/events", request.put("maxMessages", limit), wrapRequest = true)
			}
			val records = value.optJSONArray("records")
				?: throw NativeApiException("invalid-response", null, "History response missing records")
			DshDirectWireParser.parseTimelineRecords(
				records = records,
				sessionId = sessionId,
				rawCursor = value.opt("cursor"),
				rawHasMore = value.opt("hasMore"),
				toolCallMeta = toolMetaFor(sessionId),
			)
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid history response")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "History request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun loadControls(sessionId: String): NativeSessionControls = withContext(Dispatchers.IO) {
		try {
			val projection = callRpc("session/projections", JSONObject().put("sessionId", sessionId), wrapRequest = true)
			val models = callRpc("models/catalog", null, wrapRequest = false)
			val permissions = callRpc("permissionPresets/catalog", null, wrapRequest = false)
			DshDirectWireParser.parseSessionControls(sessionId, projection, models, permissions)
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid controls response")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Controls request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun selectModel(sessionId: String, selection: NativeModelSelection): NativeModelMutationReceipt = withContext(Dispatchers.IO) {
		try {
			val request = JSONObject()
				.put("sessionId", sessionId)
				.put("provider", selection.provider)
				.put("model", selection.model)
				.apply { if (selection.reasoningEffort != null) put("reasoningEffort", selection.reasoningEffort) }
			val value = callRpc("session/selectModel", request, wrapRequest = true)
			val selected = value.optJSONObject("selected")?.let(DshDirectWireParser::parseModelSelection)
				?: throw NativeApiException("invalid-response", null, "Invalid model selection receipt")
			NativeModelMutationReceipt(sessionId, selected)
		} catch (error: NativeApiException) {
			if (isUnknownCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Model selection outcome unknown")
			}
			throw error
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Model selection outcome unknown")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Model selection outcome unknown")
		}
	}

	override suspend fun selectPermission(
		sessionId: String,
		preset: String,
		dangerConfirmed: Boolean,
	): NativePermissionMutationReceipt = withContext(Dispatchers.IO) {
		try {
			if ((preset == "danger-full-access" || preset == "auto") && !dangerConfirmed) {
				throw NativeApiException("invalid-request", 400, "Preset requires explicit confirmation")
			}
			val request = JSONObject().put("sessionId", sessionId).put("preset", preset)
			val value = callRpc("permissionPresets/set", request, wrapRequest = true)
			val currentValue = value.optString("currentValue").takeIf { it.isNotEmpty() }
				?: throw NativeApiException("invalid-response", null, "Invalid permission receipt")
			NativePermissionMutationReceipt(sessionId, currentValue)
		} catch (error: NativeApiException) {
			if (isUnknownCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Permission outcome unknown")
			}
			throw error
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Permission outcome unknown")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Permission outcome unknown")
		}
	}

	override suspend fun sendPrompt(
		sessionId: String,
		text: String,
		clientRequestId: String,
		attachmentReceiptIds: List<String>,
	): NativeMutationReceipt = sendPromptWithMode(sessionId, text, clientRequestId, attachmentReceiptIds, "queue")

	override suspend fun sendPromptWithMode(
		sessionId: String,
		text: String,
		clientRequestId: String,
		attachmentReceiptIds: List<String>,
		mode: String,
	): NativeMutationReceipt = withContext(Dispatchers.IO) {
		try {
			val effectiveMode = if (mode == "steer") "steer" else "queue"
			if (!SESSION_ID_PATTERN.matches(sessionId) || text.length > MAX_PROMPT_TEXT_LENGTH ||
				attachmentReceiptIds.size > 16 || (text.isBlank() && attachmentReceiptIds.isEmpty())
			) {
				throw NativeApiException("invalid-request", 400, "Invalid prompt input")
			}
			val content = JSONArray()
			for (receiptId in attachmentReceiptIds) {
				content.put(JSONObject().put("type", "file").put("receiptId", receiptId))
			}
			if (text.isNotEmpty()) content.put(JSONObject().put("type", "text").put("text", text))
			val request = JSONObject()
				.put("requestId", clientRequestId)
				.put("sessionId", sessionId)
				.put("mode", effectiveMode)
				.put("content", content)
			val value = callRpc("session/prompt", request, wrapRequest = true)
			if (value.optBoolean("accepted", false) != true) {
				throw NativeApiException("invalid-response", null, "Prompt not accepted by Host")
			}
			NativeMutationReceipt(sessionId = sessionId, requestId = clientRequestId, accepted = true)
		} catch (error: NativeApiException) {
			if (isUnknownCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Prompt outcome unknown; draft retained")
			}
			throw error
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Prompt outcome unknown; draft retained")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Prompt outcome unknown; draft retained")
		}
	}

	override suspend fun uploadAttachment(
		sessionId: String,
		file: File,
		name: String,
		imageMediaType: String?,
	): NativeAttachmentUploadReceipt = withContext(Dispatchers.IO) {
		try {
			val endpoint = config.baseUrl.resolve("/api/session/uploadFileBinary")
				?: throw NativeApiException("invalid-endpoint", null, "Invalid upload endpoint")
			val url = endpoint.newBuilder()
				.addQueryParameter("sessionId", sessionId)
				.addQueryParameter("name", name)
				.apply { if (imageMediaType != null) addQueryParameter("mediaType", imageMediaType) }
				.build()
			val request = Request.Builder()
				.url(url)
				.post(file.asRequestBody(OCTET_STREAM_MEDIA_TYPE))
				.header("Accept", "application/json")
				.header("Origin", config.originHeader())
				.header("Cache-Control", "no-store")
				.header("Cookie", config.cookieHeader())
				.build()
			val body = uploadClient.newCall(request).execute().use { response ->
				val responseBody = response.body
					?: throw NativeApiException("invalid-response", response.code, "Empty upload response")
				val text = readBoundedBytes(responseBody.contentLength(), responseBody.source(), MAX_BODY_BYTES).toString(Charsets.UTF_8)
				if (!response.isSuccessful) throw classifyHttpFailure(response.code, text)
				text
			}
			DshDirectWireParser.parseAttachmentUploadReceipt(body, sessionId)
		} catch (error: NativeApiException) {
			if (isUnknownCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Attachment upload outcome unknown")
			}
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid attachment receipt")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Attachment upload outcome unknown")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Attachment upload outcome unknown")
		}
	}

	override suspend fun loadImage(sessionId: String, attachment: NativeTimelineAttachment): ByteArray = withContext(Dispatchers.IO) {
		try {
			val attObj = JSONObject()
				.put("attachmentId", attachment.attachmentId)
				.put("mediaType", attachment.mediaType)
				.put("bytes", attachment.bytes)
				.put("width", attachment.width)
				.put("height", attachment.height)
				.apply { if (attachment.name != null) put("name", attachment.name) }
			val request = JSONObject().put("sessionId", sessionId).put("attachment", attObj)
			val value = callRpc("session/attachment", request, wrapRequest = true, maxBytes = MAX_IMAGE_RPC_BYTES)
			DshDirectWireParser.parseSessionImageResponse(value, attachment)
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid image response")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Image request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun loadLocalMedia(path: String): ByteArray? = withContext(Dispatchers.IO) {
		val trimmed = path.trim()
		if (trimmed.isEmpty() || trimmed.length > MAX_CWD_LENGTH || trimmed.contains('\u0000')) return@withContext null
		val base = config.baseUrl.resolve("/api/file") ?: return@withContext null
		fun fetchOne(rawPath: String): Pair<Int, ByteArray?> {
			val url = base.newBuilder()
				.addQueryParameter("path", rawPath)
				.build()
			fun buildReq(target: HttpUrl): Request = Request.Builder()
				.url(target)
				.get()
				.header("Accept", "image/*,*/*;q=0.5")
				.header("Cache-Control", "no-cache")
				.header("User-Agent", "DSHRemoteAndroid/native-direct")
				.header("Cookie", config.cookieHeader())
				.build()
			client.newCall(buildReq(url)).execute().use { response ->
				if (response.isSuccessful) {
					val body = response.body ?: return response.code to null
					return response.code to readBoundedBytes(body.contentLength(), body.source(), MAX_LOCAL_MEDIA_BYTES)
				}
				if (response.code in setOf(301, 302, 303, 307, 308)) {
					val location = response.header("Location")?.takeIf { it.isNotBlank() } ?: return response.code to null
					val nextUrl = url.resolve(location) ?: return response.code to null
					val sameOriginAndPath = nextUrl.scheme == config.baseUrl.scheme &&
						nextUrl.host == config.baseUrl.host &&
						nextUrl.port == config.baseUrl.port &&
						nextUrl.encodedPath == base.encodedPath
					if (!sameOriginAndPath) return response.code to null
					client.newCall(buildReq(nextUrl)).execute().use { redirected ->
						if (!redirected.isSuccessful) return redirected.code to null
						val rBody = redirected.body ?: return redirected.code to null
						return redirected.code to readBoundedBytes(rBody.contentLength(), rBody.source(), MAX_LOCAL_MEDIA_BYTES)
					}
				}
				return response.code to null
			}
		}
		try {
			val (status, bytes) = fetchOne(trimmed)
			if (bytes != null) return@withContext bytes
			if (status == 404 && trimmed.contains('%')) {
				val decoded = runCatching { java.net.URLDecoder.decode(trimmed, "UTF-8") }.getOrNull()
				if (!decoded.isNullOrBlank() && decoded != trimmed) {
					return@withContext fetchOne(decoded).second
				}
			}
			null
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun listWorkspaceFiles(sessionId: String, path: String?): NativeWorkspaceFileListing = withContext(Dispatchers.IO) {
		try {
			val isRoot = path == null
			val targetPath = path ?: cachedSessionCwd[sessionId]
				?: loadSnapshot().sessions.firstOrNull { it.id == sessionId }?.cwd?.also { cachedSessionCwd[sessionId] = it }
				?: throw NativeApiException("not-found", 404, "Session workspace root unavailable")
			val location = JSONObject().put("path", targetPath).apply {
				cachedSessionHost[sessionId]?.let { put("hostId", it) }
			}
			val args = JSONObject()
				.put("workspaceFileScopeId", sessionId)
				.put("location", location)
			val value = callRpc("workspaceFiles/list", args, wrapRequest = false)
			DshDirectWireParser.parseWorkspaceFilesList(sessionId, targetPath, isRoot, value)
		} catch (error: NativeApiException) {
			throw mapWorkspaceFileError(error)
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid workspace listing")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Workspace listing timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun readWorkspaceFile(sessionId: String, path: String, offset: Long, length: Int): NativeWorkspaceFileChunk = withContext(Dispatchers.IO) {
		try {
			val rpcId = UUID.randomUUID().toString()
			val args = JSONObject()
				.put("workspaceFileScopeId", sessionId)
				.put("location", JSONObject().put("path", path).apply {
					cachedSessionHost[sessionId]?.let { put("hostId", it) }
				})
				.put("options", JSONObject().put("range", JSONObject().put("offset", offset).put("length", length)))
			val payload = JSONObject()
				.put("type", "client-request")
				.put("rpcId", rpcId)
				.put("method", "workspaceFiles/readBytes")
				.put("payload", JSONObject().put("args", args))
				.toString()
			val url = config.baseUrl.resolve("/api/workspaceFiles/readBytes")
				?: throw NativeApiException("invalid-endpoint", null, "Invalid workspace file endpoint")
			val request = Request.Builder()
				.url(url)
				.post(payload.toRequestBody(JSON_MEDIA_TYPE))
				.header("Accept", "multipart/form-data, application/json")
				.header("Origin", config.originHeader())
				.header("Cache-Control", "no-store")
				.header("Cookie", config.cookieHeader())
				.build()
			uploadClient.newCall(request).readWorkspaceChunk { response ->
				val responseBody = response.body
					?: throw NativeApiException("invalid-response", response.code, "Empty workspace file response")
				val bytes = readBoundedBytes(responseBody.contentLength(), responseBody.source(), MAX_FILE_RPC_BYTES)
				if (!response.isSuccessful) {
					throw classifyHttpFailure(response.code, bytes.toString(Charsets.UTF_8))
				}
				val contentType = response.header("Content-Type").orEmpty()
				if (contentType.substringBefore(';').trim().equals("multipart/form-data", ignoreCase = true)) {
					return@readWorkspaceChunk DshDirectWireParser.parseMultipartWorkspaceFileChunk(contentType, bytes, rpcId, offset, length)
				}
				// JSON envelope error (e.g. ok=false)
				DshDirectWireParser.unwrapRpcResult(bytes.toString(Charsets.UTF_8), rpcId)
				throw NativeApiException("invalid-response", response.code, "Expected multipart file chunk")
			}
		} catch (error: NativeApiException) {
			throw mapWorkspaceFileError(error)
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid workspace file chunk")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Workspace file request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun cancel(sessionId: String): NativeMutationReceipt = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("session/cancel", JSONObject().put("sessionId", sessionId), wrapRequest = true)
			if (value.optBoolean("accepted", false) != true) {
				throw NativeApiException("invalid-response", null, "Cancel not accepted")
			}
			NativeMutationReceipt(sessionId = sessionId, requestId = null, accepted = true)
		} catch (error: NativeApiException) {
			throw error
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Cancel request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun answerApproval(request: NativeApprovalRequest, decision: String): NativeInteractionReceipt = withContext(Dispatchers.IO) {
		try {
			if (decision != "allowed-once" && decision != "rejected") {
				throw NativeApiException("invalid-request", 400, "Invalid approval decision")
			}
			callEventResult(request.clientId, request.eventId, decision)
			NativeInteractionReceipt(request.sessionId, request.eventId, accepted = true, closureObserved = false)
		} catch (error: NativeApiException) {
			if (isUnknownCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Approval outcome unknown")
			}
			throw error
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Approval outcome unknown")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Approval outcome unknown")
		}
	}

	override suspend fun answerQuestions(
		request: NativeQuestionRequest,
		answers: List<NativeQuestionAnswer>,
	): NativeInteractionReceipt = withContext(Dispatchers.IO) {
		try {
			val answerArray = JSONArray()
			for (answer in answers) {
				answerArray.put(
					JSONObject()
						.put("id", answer.id)
						.put("selected", JSONArray(answer.selected))
						.apply { if (answer.custom != null) put("custom", answer.custom) },
				)
			}
			callEventResult(request.clientId, request.eventId, JSONObject().put("answers", answerArray))
			NativeInteractionReceipt(request.sessionId, request.eventId, accepted = true, closureObserved = false)
		} catch (error: NativeApiException) {
			if (isUnknownCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Question outcome unknown")
			}
			throw error
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Question outcome unknown")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Question outcome unknown")
		}
	}

	override fun streamWorkspaces(): Flow<NativeWorkspaceFollowEvent> = callbackFlow {
		val streamId = "ws-" + UUID.randomUUID().toString().take(8)
		val ws = wsClient.newWebSocket(buildMuxRequest(), object : WebSocketListener() {
			override fun onOpen(webSocket: WebSocket, response: Response) {
				val open = JSONObject()
					.put("type", "open")
					.put("streamId", streamId)
					.put("endpoint", "workspace/follow")
					.put("payload", JSONObject().put("args", JSONObject()))
				webSocket.send(open.toString())
			}

			override fun onMessage(webSocket: WebSocket, text: String) {
				val event = DshDirectWireParser.parseWorkspaceFollowFrame(text, streamId) ?: return
				trySend(event)
			}

			override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
				close(t)
			}

			override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
				close()
			}
		})
		awaitClose {
			ws.close(1000, "client-closed")
			ws.cancel()
		}
	}

	override fun streamSessionListEvents(): Flow<NativeSessionListEvent> = callbackFlow {
		val streamId = "ev-list-" + UUID.randomUUID().toString().take(8)
		val ws = wsClient.newWebSocket(buildMuxRequest(), object : WebSocketListener() {
			override fun onOpen(webSocket: WebSocket, response: Response) {
				val open = JSONObject()
					.put("type", "open")
					.put("streamId", streamId)
					.put("endpoint", "\$events")
					.put("payload", JSONObject().put("args", JSONObject()))
				webSocket.send(open.toString())
			}

			override fun onMessage(webSocket: WebSocket, text: String) {
				val list = DshDirectWireParser.parseLiveMuxFrameEvents(text, "", "", streamId, null, null, false)
				for (d in list) {
					if (d is DshDirectWireParser.MuxDispatch.SessionList) {
						trySend(d.event)
					}
				}
			}

			override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
				close(t)
			}

			override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
				close()
			}
		})
		awaitClose {
			ws.close(1000, "client-closed")
			ws.cancel()
		}
	}

	override suspend fun selectAgentPreset(sessionId: String, agentPreset: String): String? = withContext(Dispatchers.IO) {
		try {
			val args = JSONObject().put("agentId", sessionId).put("agentPreset", agentPreset)
			val res = callRpcAny("agentPresets/select", args, wrapRequest = false)
			(res as? String)?.takeIf { it.isNotBlank() }
		} catch (error: NativeApiException) {
			if (error.code == "gateway/bad-request" || error.code == "invalid-request") {
				val fallback = runCatching {
					callRpcAny("agentPresets/select", JSONObject().put("sessionId", sessionId).put("agentPreset", agentPreset), wrapRequest = false)
				}.getOrNull()
				(fallback as? String)?.takeIf { it.isNotBlank() }
			} else {
				throw error
			}
		}
	}

	override suspend fun loadAgentPresets(): NativeAgentPresetRoster? = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("agentPresets/list", null, wrapRequest = false)
			DshDirectWireParser.parseAgentPresetRoster(value)
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun loadSessionProjections(sessionId: String): NativeSessionProjections? = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("session/projections", JSONObject().put("sessionId", sessionId), wrapRequest = true)
			DshDirectWireParser.parseSessionProjections(value)
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun updateQueueItem(
		sessionId: String,
		itemId: String,
		actionKind: String,
		editedText: String?,
	): Boolean = withContext(Dispatchers.IO) {
		try {
			val action = when (actionKind) {
				"edit" -> JSONObject()
					.put("kind", "edit")
					.put("content", JSONArray().put(JSONObject().put("type", "text").put("text", editedText.orEmpty())))
				"remove" -> JSONObject().put("kind", "remove")
				"steer" -> JSONObject().put("kind", "steer")
				else -> return@withContext false
			}
			val request = JSONObject()
				.put("sessionId", sessionId)
				.put("itemId", itemId)
				.put("action", action)
			callRpcAny("session/updateQueue", request, wrapRequest = true)
			true
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun resumeQueue(sessionId: String): Boolean = withContext(Dispatchers.IO) {
		try {
			callRpcAny("session/resumeQueue", JSONObject().put("sessionId", sessionId), wrapRequest = true)
			true
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun loadAccountNotifications(locale: String): List<NativeAccountNotification> = withContext(Dispatchers.IO) {
		try {
			val raw = callRpcAny("accountNotifications/getNotifications", JSONObject().put("client", buildAccountClientMeta(locale)), wrapRequest = false)
			DshDirectWireParser.parseAccountNotifications(raw)
		} catch (_: Exception) {
			emptyList()
		}
	}

	override suspend fun dismissAccountNotification(id: String): Boolean = withContext(Dispatchers.IO) {
		try {
			callRpcAny("accountNotifications/dismiss", JSONObject().put("id", id), wrapRequest = false)
			true
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun readAgentPresetSource(id: String): String? = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("agentPresets/read", JSONObject().put("id", id), wrapRequest = false)
			value.optString("content").takeIf { it.isNotBlank() }
				?: value.optString("yaml").takeIf { it.isNotBlank() }
				?: value.optString("source").takeIf { it.isNotBlank() }
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun loadAutoReviewSafeCalls(): Pair<Boolean, Boolean>? = withContext(Dispatchers.IO) {
		try {
			val detail = loadHostSettingsDetail("auto-review")
			val field = detail.fields.firstOrNull { it.path == listOf("safeCalls") || it.path.lastOrNull() == "safeCalls" }
				?: return@withContext null
			val checked = field.valueJson?.trim() == "true"
			val writable = detail.hostWritable && detail.mutationsEnabled
			checked to writable
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun setAutoReviewSafeCalls(enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
		try {
			val detail = loadHostSettingsDetail("auto-review")
			val field = detail.fields.firstOrNull { it.path == listOf("safeCalls") || it.path.lastOrNull() == "safeCalls" }
				?: return@withContext false
			mutateHostSetting("auto-review", field.path, if (enabled) "true" else "false", detail.revision)
			true
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun renderOfficeDocumentPdf(sessionId: String, path: String): ByteArray? = withContext(Dispatchers.IO) {
		try {
			val rpcId = UUID.randomUUID().toString()
			val location = JSONObject().put("path", path).apply {
				cachedSessionHost[sessionId]?.let { put("hostId", it) }
			}
			val args = JSONObject()
				.put("workspaceFileScopeId", sessionId)
				.put("location", location)
				.put("priority", "foreground")
			val payload = JSONObject()
				.put("type", "client-request")
				.put("rpcId", rpcId)
				.put("method", "officeKit/render")
				.put("payload", JSONObject().put("args", args))
				.toString()
			val url = config.baseUrl.resolve("/api/officeKit/render") ?: return@withContext null
			val request = Request.Builder()
				.url(url)
				.post(payload.toRequestBody(JSON_MEDIA_TYPE))
				.header("Accept", "multipart/form-data, application/json")
				.header("Origin", config.originHeader())
				.header("Cache-Control", "no-store")
				.header("Cookie", config.cookieHeader())
				.build()
			uploadClient.newCall(request).execute().use { response ->
				if (!response.isSuccessful) return@withContext null
				val responseBody = response.body ?: return@withContext null
				val bytes = readBoundedBytes(responseBody.contentLength(), responseBody.source(), MAX_IMAGE_RPC_BYTES)
				val contentType = response.header("Content-Type").orEmpty()
				if (!contentType.substringBefore(';').trim().equals("multipart/form-data", ignoreCase = true)) {
					return@withContext null
				}
				DshDirectWireParser.parseMultipartOfficePdf(contentType, bytes, rpcId)
			}
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun createWorkspace(path: String, acceptInstallationDirectory: Boolean): NativeWorkspaceView? = withContext(Dispatchers.IO) {
		try {
			val req = JSONObject().put("path", path).apply {
				if (acceptInstallationDirectory) put("acceptInstallationDirectory", true)
			}
			val value = callRpc("workspace/create", req, wrapRequest = true)
			value.optJSONObject("workspace")?.let(DshDirectWireParser::parseWorkspaceView)
		} catch (error: NativeApiException) {
			if (error.code == "workspace/installation-directory") throw error
			null
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun renameWorkspace(workspaceId: String, title: String): NativeWorkspaceView? = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("workspace/rename", JSONObject().put("workspaceId", workspaceId).put("title", title), wrapRequest = true)
			value.optJSONObject("workspace")?.let(DshDirectWireParser::parseWorkspaceView)
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun deleteWorkspace(workspaceId: String): Boolean = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("workspace/delete", JSONObject().put("workspaceId", workspaceId), wrapRequest = true)
			value.optBoolean("deleted", true)
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun archiveAllWorkspaceSessions(workspaceId: String): Set<String>? = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("workspace/archiveAllSessions", JSONObject().put("workspaceId", workspaceId), wrapRequest = true)
			parseIdSet(value.optJSONArray("archivedSessionIds"))
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun pinSession(sessionId: String): List<String>? = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("workspace/pinSession", JSONObject().put("sessionId", sessionId), wrapRequest = true)
			parseIdList(value.optJSONArray("pinnedSessionIds"))
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun unpinSession(sessionId: String): List<String>? = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("workspace/unpinSession", JSONObject().put("sessionId", sessionId), wrapRequest = true)
			parseIdList(value.optJSONArray("pinnedSessionIds"))
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun archiveSession(sessionId: String, stopActivity: Boolean): Set<String>? = withContext(Dispatchers.IO) {
		try {
			val req = JSONObject().put("sessionId", sessionId).apply { if (stopActivity) put("stopActivity", true) }
			val value = callRpc("workspace/archiveSession", req, wrapRequest = true)
			parseIdSet(value.optJSONArray("archivedSessionIds"))
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun unarchiveSession(sessionId: String): Set<String>? = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("workspace/unarchiveSession", JSONObject().put("sessionId", sessionId), wrapRequest = true)
			parseIdSet(value.optJSONArray("archivedSessionIds"))
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun renameSession(sessionId: String, title: String): String? = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("session/rename", JSONObject().put("sessionId", sessionId).put("title", title), wrapRequest = true)
			value.optString("title").takeIf { it.isNotBlank() }
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun renameTimelineSession(sessionId: String, title: String): String? =
		renameSession(sessionId, title)

	override suspend fun forkSession(sessionId: String, atSeq: Long?): String? = withContext(Dispatchers.IO) {
		try {
			val req = JSONObject().put("sessionId", sessionId).apply { if (atSeq != null) put("atSeq", atSeq) }
			val value = callRpc("session/fork", req, wrapRequest = true)
			value.optString("sessionId").takeIf { it.isNotBlank() }
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun forkTimelineSession(sessionId: String, atSeq: Long?): String? =
		forkSession(sessionId, atSeq)

	override suspend fun readWorkspaceFileText(
		sessionId: String,
		path: String,
		offset: Int,
		limit: Int,
	): NativeWorkspaceFileText? = withContext(Dispatchers.IO) {
		try {
			val location = JSONObject().put("path", path).apply {
				cachedSessionHost[sessionId]?.let { put("hostId", it) }
			}
			val args = JSONObject()
				.put("workspaceFileScopeId", sessionId)
				.put("location", location)
				.put("range", JSONObject().put("offset", offset).put("limit", limit))
			val value = callRpc("workspaceFiles/read", args, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			DshDirectWireParser.parseWorkspaceFileText(value)
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun searchWorkspaceFiles(
		sessionId: String,
		rootPath: String,
		query: String,
		includeHidden: Boolean,
	): NativeWorkspaceSearchResult? = withContext(Dispatchers.IO) {
		try {
			val location = JSONObject().put("path", rootPath).apply {
				cachedSessionHost[sessionId]?.let { put("hostId", it) }
			}
			val req = JSONObject()
				.put("query", query.trim())
				.put("excludedPaths", JSONArray())
				.put("includeHidden", includeHidden)
				.put("respectGitignore", true)
			val args = JSONObject()
				.put("workspaceFileScopeId", sessionId)
				.put("location", location)
				.put("request", req)
			val value = callRpc("workspaceFiles/search", args, wrapRequest = false)
			DshDirectWireParser.parseWorkspaceSearchResult(value)
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, "Invalid search result")
		}
	}

	override suspend fun listMessageFeedback(sessionId: String): Map<String, NativeFeedbackItem> = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("messageFeedback/list", JSONObject().put("sessionId", sessionId), wrapRequest = true)
			DshDirectWireParser.parseMessageFeedbackList(value)
		} catch (_: Exception) {
			emptyMap()
		}
	}

	override suspend fun putMessageFeedback(
		sessionId: String,
		messageId: String,
		rating: String,
		ifVersion: String?,
	): NativeFeedbackItem? = withContext(Dispatchers.IO) {
		try {
			val req = JSONObject()
				.put("sessionId", sessionId)
				.put("messageId", messageId)
				.put("rating", rating)
				.put("ifVersion", ifVersion ?: JSONObject.NULL)
			val value = callRpc("messageFeedback/put", req, wrapRequest = true)
			val ver = value.optString("version").takeIf { it.isNotBlank() } ?: return@withContext null
			NativeFeedbackItem(messageId, rating, value.optString("note").takeIf { it.isNotBlank() }, ver)
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun deleteMessageFeedback(sessionId: String, messageId: String, ifVersion: String): Boolean = withContext(Dispatchers.IO) {
		try {
			val req = JSONObject()
				.put("sessionId", sessionId)
				.put("messageId", messageId)
				.put("ifVersion", ifVersion)
			callRpcUnit("messageFeedback/delete", req, wrapRequest = true)
			true
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun loadAccountState(): NativeAccountState? = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("account/getState", null, wrapRequest = false)
			DshDirectWireParser.parseAccountState(value)
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun loadAccountProfile(locale: String): NativeAccountProfile? = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("account/getProfile", JSONObject().put("client", buildAccountClientMeta(locale)), wrapRequest = false)
			DshDirectWireParser.parseAccountProfile(value)
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun loadAccountBalance(locale: String): NativeAccountBalance? = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("account/getBalance", JSONObject().put("client", buildAccountClientMeta(locale)), wrapRequest = false)
			DshDirectWireParser.parseAccountBalance(value)
		} catch (_: Exception) {
			null
		}
	}

	private fun buildAccountClientMeta(locale: String): JSONObject = JSONObject()
		.put("version", "0.4.0-rc.1")
		.put("locale", locale)
		.put("timezoneOffsetSeconds", java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000)

	override suspend fun signOutAccount(): Boolean = withContext(Dispatchers.IO) {
		try {
			callRpcUnit("account/signOut", JSONObject().put("client", buildAccountClientMeta("zh-CN")), wrapRequest = false)
			true
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun listPluginBundles(): List<NativePluginBundleInfo> = withContext(Dispatchers.IO) {
		try {
			val value = callRpcAny("pluginManager/listBundles", null, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			DshDirectWireParser.parsePluginBundles(value)
		} catch (_: Exception) {
			emptyList()
		}
	}

	override suspend fun listRuntimePlugins(): List<NativeRuntimePluginInfo> = withContext(Dispatchers.IO) {
		try {
			val arr = callRpcArray("pluginManager/listPlugins", null, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			DshDirectWireParser.parseRuntimePlugins(arr)
		} catch (_: Exception) {
			emptyList()
		}
	}

	override suspend fun readPluginBundleDetail(name: String, language: String): NativePluginBundleDetail = withContext(Dispatchers.IO) {
		try {
			val args = JSONObject().put("name", name).put("language", language)
			val value = callRpc("pluginManager/readBundleDetail", args, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			DshDirectWireParser.parsePluginBundleDetail(value)
		} catch (_: Exception) {
			NativePluginBundleDetail(found = false)
		}
	}

	override suspend fun setPluginBundleEnabled(name: String, enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("pluginManager/setBundleEnabled", JSONObject().put("name", name).put("enabled", enabled), wrapRequest = false)
			val result = DshDirectWireParser.parsePluginChangeResult(value)
			result.application != "failed"
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun setPluginRowEnabled(entryId: String, enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("pluginManager/setPluginEnabled", JSONObject().put("id", entryId).put("enabled", enabled), wrapRequest = false)
			val result = DshDirectWireParser.parsePluginChangeResult(value)
			result.application != "failed"
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun installPluginBundle(spec: String, registry: String?): NativePluginChangeResult = withContext(Dispatchers.IO) {
		try {
			val args = JSONObject().put("spec", spec.trim())
			if (!registry.isNullOrBlank()) {
				args.put("options", JSONObject().put("registry", registry.trim()))
			}
			val value = callRpc("pluginManager/installBundle", args, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES, useUploadTimeout = true)
			DshDirectWireParser.parsePluginChangeResult(value)
		} catch (error: NativeApiException) {
			NativePluginChangeResult(changed = false, application = "failed", stage = "install", target = spec, errorCode = error.code, errorDiagnostic = error.message)
		} catch (error: Exception) {
			NativePluginChangeResult(changed = false, application = "failed", stage = "install", target = spec, errorCode = "network-unavailable", errorDiagnostic = error.message)
		}
	}

	override suspend fun removePluginBundle(name: String): NativePluginChangeResult = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("pluginManager/removeBundle", JSONObject().put("name", name), wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES, useUploadTimeout = true)
			DshDirectWireParser.parsePluginChangeResult(value)
		} catch (error: NativeApiException) {
			NativePluginChangeResult(changed = false, application = "failed", stage = "remove", target = name, errorCode = error.code, errorDiagnostic = error.message)
		} catch (error: Exception) {
			NativePluginChangeResult(changed = false, application = "failed", stage = "remove", target = name, errorCode = "network-unavailable", errorDiagnostic = error.message)
		}
	}

	override suspend fun listPluginMarketIndexes(): List<NativeMarketIndexSummary> = withContext(Dispatchers.IO) {
		try {
			val arr = callRpcArray("pluginMarket/listIndexes", null, wrapRequest = false)
			DshDirectWireParser.parseMarketIndexes(arr)
		} catch (_: Exception) {
			emptyList()
		}
	}

	override suspend fun searchPluginMarket(url: String, queryText: String, offset: Int, limit: Int): List<NativeMarketEntry> = withContext(Dispatchers.IO) {
		try {
			val query = JSONObject().put("offset", offset).put("limit", limit)
			if (queryText.isNotBlank()) query.put("text", queryText.trim())
			val args = JSONObject().put("url", url).put("query", query)
			val value = callRpc("pluginMarket/search", args, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			DshDirectWireParser.parseMarketEntries(value)
		} catch (_: Exception) {
			emptyList()
		}
	}

	override suspend fun readPluginMarketDetail(url: String, name: String, version: String, language: String): NativePluginBundleDetail = withContext(Dispatchers.IO) {
		try {
			val args = JSONObject().put("url", url).put("name", name).put("version", version).put("language", language)
			val value = callRpc("pluginMarket/readEntryDetail", args, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			DshDirectWireParser.parsePluginBundleDetail(value)
		} catch (_: Exception) {
			NativePluginBundleDetail(found = false)
		}
	}

	override suspend fun listSchedules(): List<NativeScheduleEntry> = withContext(Dispatchers.IO) {
		try {
			val arr = callRpcArray("schedule/catalog", null, wrapRequest = false)
			DshDirectWireParser.parseScheduleCatalog(arr)
		} catch (_: Exception) {
			emptyList()
		}
	}

	override suspend fun createSchedule(
		title: String,
		prompt: String,
		timingJson: String,
		targetJson: String?,
	): NativeScheduleEntry? = withContext(Dispatchers.IO) {
		try {
			val req = JSONObject()
				.put("title", title.trim())
				.put("prompt", prompt.trim())
				.put("timing", JSONObject(timingJson))
			if (!targetJson.isNullOrBlank()) {
				req.put("target", JSONObject(targetJson))
			}
			val value = callRpc("schedule/create", req, wrapRequest = false)
			DshDirectWireParser.parseScheduleEntry(value)
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun editSchedule(
		id: String,
		action: String,
		patchJson: String?,
		expectedUpdatedAt: String?,
	): Boolean = withContext(Dispatchers.IO) {
		try {
			val req = JSONObject()
				.put("id", id)
				.put("action", action)
			if (!patchJson.isNullOrBlank()) req.put("patch", JSONObject(patchJson))
			if (expectedUpdatedAt != null) req.put("expectedUpdatedAt", expectedUpdatedAt)
			val value = callRpc("schedule/edit", req, wrapRequest = false)
			!value.has("code")
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun runSchedule(id: String): Boolean = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("schedule/run", JSONObject().put("id", id), wrapRequest = false)
			!value.has("code")
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun loadScheduleHistory(id: String, limit: Int): List<NativeScheduleDeliveryRecord> = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("schedule/history", JSONObject().put("id", id).put("limit", limit.coerceIn(1, 100)), wrapRequest = false)
			DshDirectWireParser.parseScheduleHistory(value)
		} catch (_: Exception) {
			emptyList()
		}
	}

	override suspend fun deleteInactiveSchedules(): Int = withContext(Dispatchers.IO) {
		try {
			val value = callRpc("schedule/deleteInactive", null, wrapRequest = false)
			value.optInt("deleted", 0)
		} catch (_: Exception) {
			0
		}
	}

	override suspend fun setPluginMarketIndexes(urls: List<String>): Boolean = withContext(Dispatchers.IO) {
		try {
			callRpcUnit("pluginMarket/setIndexes", JSONObject().put("urls", JSONArray(urls)), wrapRequest = false)
			true
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun loadProviderStatuses(): List<NativeProviderStatusInfo> = loadModelsSettingsSnapshot().providers

	override suspend fun loadModelsSettingsSnapshot(): NativeModelsSettingsSnapshot = withContext(Dispatchers.IO) {
		val registered = runCatching { callRpcArray("llm/listProviders", null, wrapRequest = false) }.getOrNull()
		val configurable = runCatching { callRpcArray("llm/listConfigurableProviders", null, wrapRequest = false) }.getOrNull()
		val settingsDoc = runCatching { callRpc("settings/describe", null, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES) }.getOrNull()
		val catalogDoc = runCatching { callRpc("models/catalog", null, wrapRequest = false) }.getOrNull()
		val validRefRegex = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
		val refs = LinkedHashSet<String>()
		fun addRef(candidate: String?) {
			val clean = candidate?.trim().orEmpty()
			if (validRefRegex.matches(clean)) refs += clean
		}
		addRef("DEEPSEEK_API_KEY")
		addRef("OPENAI_API_KEY")
		addRef("ANTHROPIC_API_KEY")
		val nsMap = HashMap<String, JSONObject>()
		settingsDoc?.optJSONArray("namespaces")?.let { arr ->
			for (i in 0 until arr.length()) {
				val nsObj = arr.optJSONObject(i) ?: continue
				val nsName = nsObj.optString("ns")
				if (nsName.isNotEmpty()) nsMap[nsName] = nsObj
			}
		}
		nsMap["llm-pi-ai"]?.optJSONObject("value")?.optJSONObject("providers")?.let { providersObj ->
			val keys = providersObj.keys()
			while (keys.hasNext()) {
				val pKey = keys.next()
				addRef(providersObj.optJSONObject(pKey)?.optString("apiKeyEnv"))
			}
		}
		if (configurable != null) {
			for (i in 0 until configurable.length()) {
				val item = configurable.optJSONObject(i) ?: continue
				val prov = item.optString("provider").takeIf { it.isNotBlank() } ?: continue
				if (prov == "deepseek-account") continue
				addRef(DshDirectWireParser.deriveProviderKeyRef(prov))
				item.optJSONObject("nativeAuth")?.optJSONArray("env")?.let { envArr ->
					for (e in 0 until envArr.length()) {
						addRef(envArr.optString(e))
					}
				}
				val settingsNs = item.optString("settingsNs")
				val settingsPath = item.optJSONArray("settingsPath")
				if (settingsNs.isNotEmpty() && settingsPath != null) {
					var cursor: Any? = nsMap[settingsNs]?.optJSONObject("value")
					for (pIdx in 0 until settingsPath.length()) {
						val seg = settingsPath.optString(pIdx)
						cursor = (cursor as? JSONObject)?.opt(seg)
					}
					addRef((cursor as? JSONObject)?.optString("apiKeyEnv"))
				}
			}
		}
		val mergedMap = JSONObject()
		val mergedArr = JSONArray()
		var sawObjectMap = false
		var sawArray = false
		refs.toList().chunked(64).forEach { chunk ->
			val raw = runCatching {
				callRpcAny("credentials/describe", JSONObject().put("refs", JSONArray(chunk)), wrapRequest = false)
			}.getOrNull()
			when (raw) {
				is JSONArray -> {
					sawArray = true
					for (i in 0 until raw.length()) mergedArr.put(raw.opt(i))
				}
				is JSONObject -> {
					val wrapped = raw.optJSONArray("items") ?: raw.optJSONArray("credentials")
					if (wrapped != null) {
						sawArray = true
						for (i in 0 until wrapped.length()) mergedArr.put(wrapped.opt(i))
					} else {
						sawObjectMap = true
						val keys = raw.keys()
						while (keys.hasNext()) {
							val k = keys.next()
							mergedMap.put(k, raw.opt(k))
						}
					}
				}
			}
		}
		val credentialsRaw: Any? = when {
			sawObjectMap -> mergedMap
			sawArray -> mergedArr
			else -> null
		}
		DshDirectWireParser.parseModelsSettingsSnapshot(
			registeredArr = registered,
			configurableArr = configurable,
			credentialsRaw = credentialsRaw,
			settingsValue = settingsDoc,
			catalogValue = catalogDoc,
		)
	}

	override suspend fun mutateSettingsOps(
		ns: String,
		opsJsonArray: String,
		expectedRevision: Long?,
	): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
		try {
			val ops = JSONArray(opsJsonArray)
			val args = JSONObject()
				.put("ns", ns)
				.put("ops", ops)
			if (expectedRevision != null && expectedRevision >= 0L) {
				args.put("expectedRevision", expectedRevision)
			}
			callRpc("settings/mutate", args, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			true to null
		} catch (error: NativeApiException) {
			val msg = when (error.code) {
				"settings/conflict" -> "这张卡片打开期间，这些设置已被其他地方改动。请关闭后重新打开，在当前值上编辑。"
				else -> error.message ?: "保存设置失败"
			}
			false to msg
		} catch (error: Exception) {
			false to (error.message ?: "保存设置失败")
		}
	}

	override suspend fun discoverProviderModels(
		settingsNs: String,
		provider: String?,
		baseUrl: String?,
		apiProtocol: String?,
		apiKey: String?,
	): Result<List<NativeDiscoveredModel>> = withContext(Dispatchers.IO) {
		try {
			val req = JSONObject()
			provider?.trim()?.takeIf { it.isNotEmpty() }?.let { req.put("provider", it) }
			baseUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { req.put("baseURL", it) }
			apiProtocol?.trim()?.takeIf { it.isNotEmpty() }?.let { req.put("api", it) }
			apiKey?.trim()?.takeIf { it.isNotEmpty() }?.let { req.put("apiKey", it) }
			val args = JSONObject()
				.put("settingsNs", settingsNs)
				.put("request", req)
			val arr = callRpcArray("llm/discoverModels", args, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			Result.success(DshDirectWireParser.parseDiscoveredModels(arr))
		} catch (error: NativeApiException) {
			Result.failure(error)
		} catch (error: Exception) {
			Result.failure(error)
		}
	}

	override suspend fun saveCustomProvider(
		providerId: String,
		apiProtocol: String,
		baseUrl: String,
		apiKeyRef: String?,
		modelId: String,
	): Boolean = withContext(Dispatchers.IO) {
		val cleanId = providerId.trim()
		if (cleanId.isEmpty() || baseUrl.isBlank() || modelId.isBlank()) return@withContext false
		try {
			val described = callRpc("settings/describe", null, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			val nsArr = described.optJSONArray("namespaces") ?: return@withContext false
			var rev = -1L
			for (i in 0 until nsArr.length()) {
				val ns = nsArr.optJSONObject(i) ?: continue
				if (ns.optString("ns") == "llm-pi-ai") {
					rev = ns.optLong("revision", -1L)
					break
				}
			}
			if (rev < 0L) return@withContext false
			val modelObj = JSONObject().put("id", modelId.trim())
			val profile = JSONObject()
				.put("api", apiProtocol)
				.put("baseURL", baseUrl.trim())
				.put("models", JSONArray().put(modelObj))
				.apply {
					if (!apiKeyRef.isNullOrBlank()) put("apiKeyEnv", apiKeyRef.trim())
				}
			val op = JSONObject()
				.put("op", "set")
				.put("path", JSONArray(listOf("providers", cleanId)))
				.put("value", profile)
			val args = JSONObject()
				.put("ns", "llm-pi-ai")
				.put("ops", JSONArray().put(op))
				.put("expectedRevision", rev)
			callRpc("settings/mutate", args, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			true
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun removeCustomProvider(providerId: String): Boolean = withContext(Dispatchers.IO) {
		try {
			val described = callRpc("settings/describe", null, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			val nsArr = described.optJSONArray("namespaces") ?: return@withContext false
			var rev = -1L
			for (i in 0 until nsArr.length()) {
				val ns = nsArr.optJSONObject(i) ?: continue
				if (ns.optString("ns") == "llm-pi-ai") {
					rev = ns.optLong("revision", -1L)
					break
				}
			}
			if (rev < 0L) return@withContext false
			val op = JSONObject()
				.put("op", "unset")
				.put("path", JSONArray(listOf("providers", providerId)))
			val args = JSONObject()
				.put("ns", "llm-pi-ai")
				.put("ops", JSONArray().put(op))
				.put("expectedRevision", rev)
			callRpc("settings/mutate", args, wrapRequest = false, maxBytes = MAX_SETTINGS_BYTES)
			true
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun loadStallCaptures(): List<NativeStallCaptureSummary> = withContext(Dispatchers.IO) {
		val url = config.baseUrl.resolve("/api/inspector/stalls") ?: throw UnsupportedOperationException()
		DshDirectWireParser.parseStallCaptures(getUrl(url))
	}

	override suspend fun loadGlobalControls(): NativeSessionControls? = withContext(Dispatchers.IO) {
		try {
			val models = callRpc("models/catalog", null, wrapRequest = false)
			val permissions = callRpc("permissionPresets/catalog", null, wrapRequest = false)
			val emptyProjection = JSONObject().put("values", JSONObject())
			DshDirectWireParser.parseSessionControls("__hero__", emptyProjection, models, permissions)
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun listTerminals(sessionId: String): List<NativeTerminalInfo> = withContext(Dispatchers.IO) {
		try {
			val arr = callRpcArray("terminal/list", JSONObject().put("sessionId", sessionId), wrapRequest = false)
			DshDirectWireParser.parseTerminalList(arr)
		} catch (_: Exception) {
			emptyList()
		}
	}

	override suspend fun listTerminalShells(sessionId: String): List<NativeTerminalShell> = withContext(Dispatchers.IO) {
		try {
			val arr = callRpcArray("terminal/shells", JSONObject().put("agentId", sessionId), wrapRequest = false)
			DshDirectWireParser.parseTerminalShells(arr)
		} catch (_: Exception) {
			emptyList()
		}
	}

	override suspend fun createTerminal(
		sessionId: String,
		id: String,
		cols: Int,
		rows: Int,
		shellPath: String?,
	): NativeTerminalInfo = withContext(Dispatchers.IO) {
		val req = JSONObject()
			.put("id", id)
			.put("cols", cols)
			.put("rows", rows)
			.apply { if (!shellPath.isNullOrBlank()) put("shellPath", shellPath) }
		val args = JSONObject().put("agentId", sessionId).put("request", req)
		val value = callRpc("terminal/create", args, wrapRequest = false)
		DshDirectWireParser.parseTerminalInfo(value)
			?: throw NativeApiException("invalid-response", null, "Invalid terminal info")
	}

	override suspend fun closeTerminal(sessionId: String, id: String): Boolean = withContext(Dispatchers.IO) {
		try {
			callRpcUnit("terminal/close", JSONObject().put("agentId", sessionId).put("id", id), wrapRequest = false)
			true
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun handBackTerminal(sessionId: String, id: String, confirmed: Boolean): String = withContext(Dispatchers.IO) {
		try {
			val res = callRpcAny(
				"terminal/handBack",
				JSONObject().put("agentId", sessionId).put("id", id).put("confirmed", confirmed),
				wrapRequest = false,
			)
			res as? String ?: "unavailable"
		} catch (_: Exception) {
			"unavailable"
		}
	}

	override fun watchTerminals(sessionId: String): Flow<List<NativeTerminalInfo>> = callbackFlow {
		val streamId = "termw-" + UUID.randomUUID().toString().take(8)
		val ws = wsClient.newWebSocket(buildMuxRequest(), object : WebSocketListener() {
			override fun onOpen(webSocket: WebSocket, response: Response) {
				val open = JSONObject()
					.put("type", "open")
					.put("streamId", streamId)
					.put("endpoint", "terminal/watch")
					.put("payload", JSONObject().put("args", JSONObject().put("sessionId", sessionId)))
				webSocket.send(open.toString())
			}

			override fun onMessage(webSocket: WebSocket, text: String) {
				val roster = DshDirectWireParser.parseTerminalWatchFrame(text, streamId) ?: return
				trySend(roster)
			}

			override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
				close()
			}

			override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
				close()
			}
		})
		awaitClose {
			runCatching { ws.send(JSONObject().put("type", "cancel").put("streamId", streamId).toString()) }
			ws.close(1000, "client-closed")
			ws.cancel()
		}
	}

	override fun attachTerminal(sessionId: String, terminalId: String): NativeTerminalConnection {
		val streamId = "term-" + UUID.randomUUID().toString().take(8)
		val wsRef = AtomicReference<WebSocket?>(null)
		val socketReady = java.util.concurrent.atomic.AtomicBoolean(false)
		val seqCounter = java.util.concurrent.atomic.AtomicInteger(0)
		val pendingQueue = java.util.ArrayDeque<JSONObject>()
		val queueLock = Any()

		fun enqueueOrSend(valueObj: JSONObject): Boolean {
			val seq = seqCounter.incrementAndGet()
			val frame = JSONObject()
				.put("type", "item")
				.put("streamId", streamId)
				.put("value", valueObj.put("sequence", seq))
			synchronized(queueLock) {
				val ws = wsRef.get()
				return if (socketReady.get() && ws != null) {
					ws.send(frame.toString())
				} else if (pendingQueue.size < 64) {
					pendingQueue.addLast(frame)
					true
				} else {
					false
				}
			}
		}

		val flow = callbackFlow {
			val ws = wsClient.newWebSocket(buildMuxRequest(), object : WebSocketListener() {
				override fun onOpen(webSocket: WebSocket, response: Response) {
					val open = JSONObject()
						.put("type", "open")
						.put("streamId", streamId)
						.put("endpoint", "terminal/attach")
						.put("payload", JSONObject().put("args", JSONObject().put("agentId", sessionId).put("id", terminalId)))
					webSocket.send(open.toString())
					synchronized(queueLock) {
						socketReady.set(true)
						while (pendingQueue.isNotEmpty()) {
							webSocket.send(pendingQueue.removeFirst().toString())
						}
					}
				}

				override fun onMessage(webSocket: WebSocket, text: String) {
					val frame = DshDirectWireParser.parseTerminalMuxFrame(text, streamId) ?: return
					trySend(frame)
				}

				override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
					synchronized(queueLock) { socketReady.set(false) }
					trySend(NativeTerminalFrame.Error("network-error", t.message ?: "终端连接中断"))
					close()
				}

				override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
					synchronized(queueLock) { socketReady.set(false) }
					trySend(NativeTerminalFrame.Error("stream-closed", "终端连接已关闭"))
					close()
				}
			})
			wsRef.set(ws)
			awaitClose {
				synchronized(queueLock) {
					socketReady.set(false)
					pendingQueue.clear()
				}
				wsRef.compareAndSet(ws, null)
				runCatching { ws.send(JSONObject().put("type", "cancel").put("streamId", streamId).toString()) }
				ws.close(1000, "client-closed")
				ws.cancel()
			}
		}
		return object : NativeTerminalConnection {
			override val frames: Flow<NativeTerminalFrame> = flow

			override fun write(data: String, typed: Boolean): Boolean = enqueueOrSend(
				JSONObject()
					.put("type", "write")
					.put("data", data)
					.put("typed", typed),
			)

			override fun resize(cols: Int, rows: Int): Boolean = enqueueOrSend(
				JSONObject()
					.put("type", "resize")
					.put("cols", cols.coerceIn(2, 500))
					.put("rows", rows.coerceIn(1, 200)),
			)

			override fun disconnect() {
				synchronized(queueLock) {
					socketReady.set(false)
					pendingQueue.clear()
				}
				val ws = wsRef.getAndSet(null) ?: return
				runCatching { ws.send(JSONObject().put("type", "cancel").put("streamId", streamId).toString()) }
				ws.close(1000, "client-closed")
				ws.cancel()
			}
		}
	}

	override suspend fun loadQuotaMeterReading(provider: String, model: String?): NativeQuotaReading? = withContext(Dispatchers.IO) {
		try {
			val base = config.baseUrl.resolve("/plugins/dsh-meter/quota") ?: return@withContext null
			val url = base.newBuilder()
				.addQueryParameter("provider", provider)
				.apply { if (!model.isNullOrBlank()) addQueryParameter("model", model) }
				.build()
			val text = getUrl(url)
			DshDirectWireParser.parseQuotaReading(text)
		} catch (error: NativeApiException) {
			if (error.httpStatus == 404 || error.code == "upstream-rpc-unavailable") null
			else NativeQuotaReading(status = "error", provider = provider, message = error.message)
		} catch (_: Exception) {
			NativeQuotaReading(status = "error", provider = provider, message = "额度查询暂时不可用，请稍后刷新")
		}
	}

	override suspend fun loadQuotaMeterProviders(probe: Boolean): List<NativeQuotaProviderEntry>? = withContext(Dispatchers.IO) {
		try {
			val base = config.baseUrl.resolve("/plugins/dsh-meter/providers") ?: return@withContext null
			val url = base.newBuilder()
				.apply { if (probe) addQueryParameter("probe", "1") }
				.build()
			DshDirectWireParser.parseQuotaProviders(getUrl(url))
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun mutateQuotaMeterGateway(
		provider: String?,
		family: String?,
		resetSuppressed: Boolean,
	): List<NativeQuotaProviderEntry>? = withContext(Dispatchers.IO) {
		try {
			val url = config.baseUrl.resolve("/plugins/dsh-meter/gateways") ?: return@withContext null
			val payload = JSONObject().apply {
				if (resetSuppressed) {
					put("action", "reset-suppressed")
				} else {
					if (provider != null) put("provider", provider)
					if (family == null) put("family", JSONObject.NULL) else put("family", family)
				}
			}
			val req = Request.Builder()
				.url(url)
				.post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
				.header("Accept", "application/json")
				.header("Origin", config.originHeader())
				.header("Cache-Control", "no-store")
				.header("User-Agent", "DSHRemoteAndroid/native-direct")
				.header("Cookie", config.cookieHeader())
				.build()
			client.newCall(req).execute().use { response ->
				if (!response.isSuccessful) return@withContext null
				val body = response.body ?: return@withContext null
				val text = readBoundedBytes(body.contentLength(), body.source(), MAX_BODY_BYTES).toString(Charsets.UTF_8)
				DshDirectWireParser.parseQuotaProviders(text)
			}
		} catch (_: Exception) {
			null
		}
	}

	override suspend fun setCredential(ref: String, value: String): Boolean = withContext(Dispatchers.IO) {
		try {
			callRpcUnit("credentials/set", JSONObject().put("ref", ref).put("value", value), wrapRequest = false)
			true
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun unsetCredential(ref: String): Boolean = withContext(Dispatchers.IO) {
		try {
			callRpcUnit("credentials/unset", JSONObject().put("ref", ref), wrapRequest = false)
			true
		} catch (_: Exception) {
			false
		}
	}

	override suspend fun loadPluginUiCatalog(
		cachedFragments: Map<String, NativePluginUiCatalog>,
	): Pair<NativePluginUiCatalog, Map<String, NativePluginUiCatalog>> = withContext(Dispatchers.IO) {
		val indexUrl = config.baseUrl.resolve("/") ?: return@withContext NativePluginUiCatalog() to cachedFragments
		val html = try {
			val req = Request.Builder()
				.url(indexUrl)
				.get()
				.header("Accept", "text/html,application/xhtml+xml")
				.header("Cache-Control", "no-store")
				.header("User-Agent", "DSHRemoteAndroid/native-direct")
				.header("Cookie", config.cookieHeader())
				.build()
			client.newCall(req).execute().use { resp ->
				if (!resp.isSuccessful) return@withContext NativePluginUiCatalog() to cachedFragments
				val body = resp.body ?: return@withContext NativePluginUiCatalog() to cachedFragments
				readBoundedBytes(body.contentLength(), body.source(), MAX_INDEX_HTML_BYTES).toString(Charsets.UTF_8)
			}
		} catch (_: Exception) {
			return@withContext NativePluginUiCatalog() to cachedFragments
		}
		val boot = DshDirectWireParser.parseBootManifestFromIndexHtml(html)
			?: return@withContext NativePluginUiCatalog() to cachedFragments
		if (boot.thirdPartyEntries.isEmpty()) {
			return@withContext NativePluginUiCatalog(bootRev = boot.rev) to emptyMap()
		}

		val activeIds = boot.thirdPartyEntries.map { it.id }.toSet()
		var serverCatalog: NativePluginUiCatalog? = null
		try {
			val extUrl = config.baseUrl.resolve("/dsh-remote/ui-extensions")
			if (extUrl != null) {
				val parsed = DshDirectWireParser.parseUiExtensionsCatalogJson(getUrl(extUrl))
				if (parsed != null && parsed.bootRev == boot.rev && !parsed.isEmpty()) {
					serverCatalog = parsed
				}
			}
		} catch (_: Exception) {
			// Existing/un-restarted gateways may return 404; fall back seamlessly to bundle scanning.
		}

		val nextFragments = LinkedHashMap<String, NativePluginUiCatalog>()
		var merged = NativePluginUiCatalog(bootRev = boot.rev)
		var bundleDisplayNames: Map<String, String>? = null
		for (entry in boot.thirdPartyEntries) {
			val fragKey = "${entry.id}@${entry.rev}"
			val fragment = cachedFragments[fragKey] ?: run {
				val bundleUrl = config.baseUrl.resolve(entry.url) ?: return@run null
				val jsSource = try {
					val req = Request.Builder()
						.url(bundleUrl)
						.get()
						.header("Accept", "application/javascript,text/javascript,*/*")
						.header("Cache-Control", "max-age=31536000")
						.header("User-Agent", "DSHRemoteAndroid/native-direct")
						.header("Cookie", config.cookieHeader())
						.build()
					pluginBundleClient.newCall(req).execute().use { resp ->
						if (!resp.isSuccessful) return@use null
						val body = resp.body ?: return@use null
						readBoundedBytes(body.contentLength(), body.source(), MAX_PLUGIN_BUNDLE_BYTES).toString(Charsets.UTF_8)
					}
				} catch (_: Exception) {
					null
				} ?: return@run null
				if (bundleDisplayNames == null) {
					bundleDisplayNames = runCatching {
						listPluginBundles().associate { it.name to it.displayName }
					}.getOrDefault(emptyMap())
				}
				DshDirectWireParser.scanClientBundleUiExtensions(
					packageName = entry.id,
					fallbackDisplayName = bundleDisplayNames?.get(entry.id),
					jsSource = jsSource,
				)
			}
			if (fragment != null) {
				nextFragments[fragKey] = fragment
				merged = NativePluginUiExtensionCache.mergeCatalogs(merged, fragment)
			}
		}

		if (serverCatalog != null) {
			val filteredServer = serverCatalog.copy(
				sidebarPanels = serverCatalog.sidebarPanels.filter { it.packageName in activeIds || it.packageName == it.panelId },
				rightTabs = serverCatalog.rightTabs.filter { it.packageName in activeIds || it.packageName == it.tabKindId },
				detailActions = serverCatalog.detailActions.filter {
					it.packageName in activeIds || it.packageName == it.actionId || "dsh-${it.actionId}" in activeIds
				},
			)
			merged = NativePluginUiExtensionCache.mergeCatalogs(merged, filteredServer)
		}
		merged.copy(bootRev = boot.rev) to nextFragments
	}

	private fun parseIdList(arr: JSONArray?): List<String> {
		if (arr == null) return emptyList()
		val out = ArrayList<String>(arr.length())
		for (i in 0 until arr.length()) {
			val id = arr.optString(i)
			if (id.isNotBlank()) out += id
		}
		return out
	}

	private fun parseIdSet(arr: JSONArray?): Set<String> = parseIdList(arr).toSet()

	private fun buildMuxRequest(): Request {
		val httpUrl = config.baseUrl.resolve("/api/remote.mux")
			?: throw NativeApiException("invalid-endpoint", null, "Invalid mux endpoint")
		return Request.Builder()
			.url(httpUrl)
			.header("Origin", config.originHeader())
			.header("Cookie", config.cookieHeader())
			.header("User-Agent", "DSHRemoteAndroid/native-direct")
			.build()
	}

	private fun executeRpcRaw(
		method: String,
		requestObj: JSONObject?,
		wrapRequest: Boolean,
		maxBytes: Long = MAX_BODY_BYTES,
		useUploadTimeout: Boolean = false,
	): Pair<String, String> {
		val rpcId = UUID.randomUUID().toString()
		val args = when {
			requestObj == null -> JSONObject()
			wrapRequest -> JSONObject().put("request", requestObj)
			else -> requestObj
		}
		val body = JSONObject()
			.put("type", "client-request")
			.put("rpcId", rpcId)
			.put("method", method)
			.put("payload", JSONObject().put("args", args))
			.toString()
		val url = config.baseUrl.resolve("/api/$method")
			?: throw NativeApiException("invalid-endpoint", null, "Invalid RPC endpoint")
		val request = Request.Builder()
			.url(url)
			.post(body.toRequestBody(JSON_MEDIA_TYPE))
			.header("Accept", "application/json")
			.header("Origin", config.originHeader())
			.header("Cache-Control", "no-store")
			.header("User-Agent", "DSHRemoteAndroid/native-direct")
			.header("Cookie", config.cookieHeader())
			.build()
		val httpClient = if (useUploadTimeout || maxBytes > MAX_BODY_BYTES) uploadClient else client
		httpClient.newCall(request).execute().use { response ->
			val responseBody = response.body
				?: throw NativeApiException("invalid-response", response.code, "Empty RPC response")
			val text = readBoundedBytes(responseBody.contentLength(), responseBody.source(), maxBytes).toString(Charsets.UTF_8)
			if (!response.isSuccessful) throw classifyHttpFailure(response.code, text)
			return rpcId to text
		}
	}

	private fun callRpcAny(
		method: String,
		requestObj: JSONObject?,
		wrapRequest: Boolean,
		maxBytes: Long = MAX_BODY_BYTES,
		useUploadTimeout: Boolean = false,
	): Any? {
		val (rpcId, text) = executeRpcRaw(method, requestObj, wrapRequest, maxBytes, useUploadTimeout)
		return DshDirectWireParser.unwrapRpcValueAny(text, rpcId)
	}

	private fun callRpcArray(
		method: String,
		requestObj: JSONObject?,
		wrapRequest: Boolean,
		maxBytes: Long = MAX_BODY_BYTES,
	): JSONArray {
		val (rpcId, text) = executeRpcRaw(method, requestObj, wrapRequest, maxBytes, false)
		return DshDirectWireParser.unwrapRpcArray(text, rpcId)
	}

	private fun callRpcUnit(
		method: String,
		requestObj: JSONObject?,
		wrapRequest: Boolean,
	) {
		val (rpcId, text) = executeRpcRaw(method, requestObj, wrapRequest, MAX_BODY_BYTES, false)
		DshDirectWireParser.unwrapRpcUnit(text, rpcId)
	}

	private fun callRpc(
		method: String,
		requestObj: JSONObject?,
		wrapRequest: Boolean,
		maxBytes: Long = MAX_BODY_BYTES,
		useUploadTimeout: Boolean = false,
	): JSONObject {
		val (rpcId, text) = executeRpcRaw(method, requestObj, wrapRequest, maxBytes, useUploadTimeout)
		return DshDirectWireParser.unwrapRpcResult(text, rpcId)
	}

	private fun callEventResult(clientId: String, eventId: String, value: Any) {
		val rpcId = UUID.randomUUID().toString()
		val args = JSONObject()
			.put("clientId", clientId)
			.put("eventId", eventId)
			.put("outcome", JSONObject().put("kind", "result").put("value", value))
		val body = JSONObject()
			.put("type", "client-request")
			.put("rpcId", rpcId)
			.put("method", "\$events/result")
			.put("payload", JSONObject().put("args", args))
			.toString()
		val url = config.baseUrl.resolve("/api/\$events/result")
			?: throw NativeApiException("invalid-endpoint", null, "Invalid event result endpoint")
		val request = Request.Builder()
			.url(url)
			.post(body.toRequestBody(JSON_MEDIA_TYPE))
			.header("Accept", "application/json")
			.header("Origin", config.originHeader())
			.header("Cache-Control", "no-store")
			.header("Cookie", config.cookieHeader())
			.build()
		client.newCall(request).execute().use { response ->
			val responseBody = response.body
				?: throw NativeApiException("invalid-response", response.code, "Empty event result response")
			val text = readBoundedBytes(responseBody.contentLength(), responseBody.source(), MAX_BODY_BYTES).toString(Charsets.UTF_8)
			if (!response.isSuccessful) throw classifyHttpFailure(response.code, text)
			val parsed = JSONObject(text)
			val result = parsed.optJSONObject("result")
			if (parsed.optString("type") != "server-response" || parsed.optString("rpcId") != rpcId ||
				result == null || result.optBoolean("ok", false) != true
			) {
				throw NativeApiException("upstream-rpc-error", response.code, "Event result rejected by Host")
			}
		}
	}

	private fun getUrl(url: HttpUrl): String {
		val request = Request.Builder()
			.url(url)
			.get()
			.header("Accept", "application/json")
			.header("Cache-Control", "no-cache")
			.header("User-Agent", "DSHRemoteAndroid/native-direct")
			.header("Cookie", config.cookieHeader())
			.build()
		client.newCall(request).execute().use { response ->
			val responseBody = response.body
				?: throw NativeApiException("invalid-response", response.code, "Empty GET response")
			val text = readBoundedBytes(responseBody.contentLength(), responseBody.source(), MAX_BODY_BYTES).toString(Charsets.UTF_8)
			if (!response.isSuccessful) throw classifyHttpFailure(response.code, text)
			return text
		}
	}

	private fun classifyHttpFailure(status: Int, body: String): NativeApiException = when (status) {
		401 -> {
			val isGatewayUnpaired = body.contains("\"unpaired-device\"")
			if (isGatewayUnpaired) {
				NativeApiException("unauthenticated", 401, "Device authorization is no longer valid")
			} else {
				NativeApiException("upstream-unauthorized", 401, "Host sign-in required")
			}
		}
		403 -> NativeApiException("forbidden", 403, "Request rejected by gateway (403)")
		404 -> NativeApiException("upstream-rpc-unavailable", 404, "Endpoint unavailable (404)")
		else -> NativeApiException("upstream-http-error", status, "Gateway request failed (http-$status)")
	}

	private fun mapWorkspaceFileError(error: NativeApiException): NativeApiException = when (error.code) {
		"workspace-file/too-large" -> NativeApiException("workspace-file-too-large", 413, "File exceeds 32 MiB limit")
		"workspace-file/outside-workspace", "workspace-file/host-not-authorized" ->
			NativeApiException("forbidden", 403, "Workspace file access denied")
		"workspace-file/not-found" -> NativeApiException("not-found", 404, "Workspace file not found")
		else -> error
	}

	private fun isUnknownCode(code: String): Boolean = code in setOf(
		"timeout", "network-unavailable", "submission-unknown", "upstream-timeout",
		"upstream-unavailable", "upstream-http-error", "upstream-invalid-response",
	)

	private fun readBoundedBytes(contentLength: Long, source: okio.BufferedSource, maxBytes: Long): ByteArray {
		if (contentLength > maxBytes) throw NativeApiException("response-too-large", null, "Response too large")
		val out = Buffer()
		var total = 0L
		while (true) {
			val read = source.read(out, READ_CHUNK_BYTES)
			if (read == -1L) break
			total += read
			if (total > maxBytes) throw NativeApiException("response-too-large", null, "Response too large")
		}
		return out.readByteArray()
	}

	override fun evictIdleConnections() {
		if (!clientLazy.isInitialized()) return
		client.dispatcher.executorService.execute {
			client.connectionPool.evictAll()
			if (uploadClientLazy.isInitialized()) uploadClient.connectionPool.evictAll()
			if (pluginBundleClientLazy.isInitialized()) pluginBundleClient.connectionPool.evictAll()
		}
	}

	override fun close() {
		if (clientLazy.isInitialized()) client.dispatcher.cancelAll()
		if (wsClientLazy.isInitialized()) wsClient.dispatcher.cancelAll()
		if (uploadClientLazy.isInitialized()) uploadClient.dispatcher.cancelAll()
		if (pluginBundleClientLazy.isInitialized()) pluginBundleClient.dispatcher.cancelAll()
		if (clientLazy.isInitialized()) {
			client.dispatcher.executorService.execute {
				client.connectionPool.evictAll()
				if (wsClientLazy.isInitialized()) wsClient.connectionPool.evictAll()
				if (uploadClientLazy.isInitialized()) uploadClient.connectionPool.evictAll()
			}
		}
	}

	companion object {
		private val SESSION_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9._~-]{0,255}")
		private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
		private val OCTET_STREAM_MEDIA_TYPE = "application/octet-stream".toMediaType()
		private const val MAX_CWD_LENGTH = 4_096
		private const val MAX_PROMPT_TEXT_LENGTH = 65_536
		private const val MAX_BODY_BYTES = 1024L * 1024L
		private const val MAX_INDEX_HTML_BYTES = 2L * 1024L * 1024L
		private const val MAX_PLUGIN_BUNDLE_BYTES = 24L * 1024L * 1024L
		private const val MAX_SETTINGS_BYTES = 4L * 1024L * 1024L
		private const val MAX_IMAGE_RPC_BYTES = 24L * 1024L * 1024L
		private const val MAX_LOCAL_MEDIA_BYTES = 10L * 1024L * 1024L
		private const val MAX_FILE_RPC_BYTES = 512L * 1024L
		private const val READ_CHUNK_BYTES = 16L * 1024L
	}
}
