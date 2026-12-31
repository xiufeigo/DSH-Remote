package top.d1studio.dshremote.nativeui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

internal enum class NativeRemoteBrowserPhase {
	CONNECTING,
	READY,
	GATEWAY_UPGRADE_NEEDED,
	BROWSER_UNAVAILABLE,
	ERROR,
}

internal data class NativeRemoteBrowserUiState(
	val phase: NativeRemoteBrowserPhase = NativeRemoteBrowserPhase.CONNECTING,
	val browserName: String? = null,
	val frameBitmap: ImageBitmap? = null,
	val frameWidth: Int = 640,
	val frameHeight: Int = 720,
	val currentUrl: String = "",
	val pageTitle: String = "",
	val isLoading: Boolean = false,
	val canGoBack: Boolean = false,
	val canGoForward: Boolean = false,
	val errorMessage: String? = null,
)

/**
 * Pure Kotlin client for DSH-Remote gateway's headless Chromium CDP remote browser
 * (`/__dshr_browser__/ws`). Never embeds an Android local WebView so every page runs
 * directly on the host computer's network (including `localhost` and intranet sites).
 */
internal class NativeRemoteBrowserClient(
	private val config: NativeConnectionConfig,
) {
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
	private val mutableState = MutableStateFlow(NativeRemoteBrowserUiState())
	val state: StateFlow<NativeRemoteBrowserUiState> = mutableState.asStateFlow()

	private val wsClient: OkHttpClient = OkHttpClient.Builder()
		.connectTimeout(8, TimeUnit.SECONDS)
		.readTimeout(0, TimeUnit.SECONDS)
		.writeTimeout(15, TimeUnit.SECONDS)
		.pingInterval(20, TimeUnit.SECONDS)
		.followRedirects(false)
		.followSslRedirects(false)
		.apply {
			NativePinnedTls.configure(
				this,
				config.certificateSha256(),
				config.systemTrustAllowed(),
			)
		}
		.build()

	private val probeClient: OkHttpClient = wsClient.newBuilder()
		.pingInterval(0, TimeUnit.MILLISECONDS)
		.readTimeout(8, TimeUnit.SECONDS)
		.callTimeout(10, TimeUnit.SECONDS)
		.build()

	private val connectGen = java.util.concurrent.atomic.AtomicInteger(0)
	private val wsRef = AtomicReference<WebSocket?>(null)
	private var lastViewportW = 0
	private var lastViewportH = 0
	private var lastViewportDpr = 1f

	fun connect() {
		val gen = connectGen.incrementAndGet()
		disconnectSocketOnly()
		mutableState.value = NativeRemoteBrowserUiState(phase = NativeRemoteBrowserPhase.CONNECTING)
		val statusUrl = config.baseUrl.resolve("/__dshr_browser__/status")
		val wsUrl = config.baseUrl.resolve("/__dshr_browser__/ws")
		if (statusUrl == null || wsUrl == null) {
			mutableState.value = NativeRemoteBrowserUiState(
				phase = NativeRemoteBrowserPhase.ERROR,
				errorMessage = "网关地址无效",
			)
			return
		}
		scope.launch(Dispatchers.IO) {
			val probeRequest = Request.Builder()
				.url(statusUrl)
				.get()
				.header("Accept", "application/json")
				.header("Cache-Control", "no-store")
				.header("Cookie", config.cookieHeader())
				.header("User-Agent", "DSHRemoteAndroid/native-direct")
				.build()
			try {
				probeClient.newCall(probeRequest).execute().use { response ->
					if (connectGen.get() != gen) return@launch
					val code = response.code
					if (code == 401 || code == 403) {
						mutableState.value = NativeRemoteBrowserUiState(
							phase = NativeRemoteBrowserPhase.ERROR,
							errorMessage = "远程浏览器认证已失效，请重新连接服务器",
						)
						return@launch
					}
					if (code == 404 || !response.isSuccessful) {
						mutableState.value = NativeRemoteBrowserUiState(
							phase = NativeRemoteBrowserPhase.GATEWAY_UPGRADE_NEEDED,
							errorMessage = null,
						)
						return@launch
					}
					val contentType = response.header("Content-Type").orEmpty()
					val bodyText = response.body?.string().orEmpty()
					val statusJson = if (contentType.contains("application/json", ignoreCase = true)) {
						runCatching { JSONObject(bodyText) }.getOrNull()
					} else {
						null
					}
					if (statusJson == null || !statusJson.optBoolean("ok", false)) {
						mutableState.value = NativeRemoteBrowserUiState(
							phase = NativeRemoteBrowserPhase.GATEWAY_UPGRADE_NEEDED,
							errorMessage = null,
						)
						return@launch
					}
					if (!statusJson.optBoolean("available", true)) {
						mutableState.value = NativeRemoteBrowserUiState(
							phase = NativeRemoteBrowserPhase.BROWSER_UNAVAILABLE,
							errorMessage = "服务端未检测到可用的 Microsoft Edge 或 Google Chrome",
						)
						return@launch
					}
				}
			} catch (_: java.io.IOException) {
				if (connectGen.get() != gen) return@launch
				mutableState.value = NativeRemoteBrowserUiState(
					phase = NativeRemoteBrowserPhase.ERROR,
					errorMessage = "无法连接服务端远程浏览器，请检查网络后重试",
				)
				return@launch
			}

			if (connectGen.get() != gen) return@launch
			val request = Request.Builder()
				.url(wsUrl)
				.header("Origin", config.originHeader())
				.header("Cookie", config.cookieHeader())
				.header("User-Agent", "DSHRemoteAndroid/native-direct")
				.build()
			val ws = wsClient.newWebSocket(request, object : WebSocketListener() {
				override fun onOpen(webSocket: WebSocket, response: Response) {
					if (connectGen.get() != gen) return
					if (lastViewportW > 0 && lastViewportH > 0) {
						sendJson(
							JSONObject()
								.put("type", "viewport")
								.put("width", lastViewportW)
								.put("height", lastViewportH)
								.put("dpr", lastViewportDpr.toDouble()),
						)
					}
				}

				override fun onMessage(webSocket: WebSocket, text: String) {
					if (connectGen.get() != gen) return
					handleFrame(text)
				}

				override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
					if (connectGen.get() != gen) return
					val code = response?.code
					val isEofOnConnect = t is java.io.EOFException ||
						t.message?.contains("unexpected end of stream", ignoreCase = true) == true
					mutableState.update { current ->
						when {
							code == 404 || (current.phase == NativeRemoteBrowserPhase.CONNECTING && isEofOnConnect) -> current.copy(
								phase = NativeRemoteBrowserPhase.GATEWAY_UPGRADE_NEEDED,
								isLoading = false,
								errorMessage = null,
							)
							current.phase == NativeRemoteBrowserPhase.GATEWAY_UPGRADE_NEEDED ||
								current.phase == NativeRemoteBrowserPhase.BROWSER_UNAVAILABLE -> current
							else -> current.copy(
								phase = NativeRemoteBrowserPhase.ERROR,
								isLoading = false,
								errorMessage = "远程浏览器连接已中断，请点击重新连接",
							)
						}
					}
				}

				override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
					if (connectGen.get() != gen) return
					mutableState.update { current ->
						if (current.phase == NativeRemoteBrowserPhase.READY) {
							current.copy(
								phase = NativeRemoteBrowserPhase.ERROR,
								isLoading = false,
								errorMessage = "远程浏览器连接已关闭",
							)
						} else {
							current
						}
					}
				}
			})
			wsRef.set(ws)
		}
	}

	private fun handleFrame(raw: String) {
		val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
		when (obj.optString("type")) {
			"ready" -> {
				val w = obj.optInt("width", 640).coerceAtLeast(320)
				val h = obj.optInt("height", 720).coerceAtLeast(240)
				mutableState.update {
					it.copy(
						phase = NativeRemoteBrowserPhase.READY,
						browserName = obj.optString("browser").takeIf { n -> n.isNotBlank() },
						frameWidth = w,
						frameHeight = h,
						errorMessage = null,
					)
				}
			}
			"nav" -> {
				mutableState.update {
					it.copy(
						currentUrl = obj.optString("url"),
						pageTitle = obj.optString("title"),
						isLoading = obj.optBoolean("loading", false),
						canGoBack = obj.optBoolean("canGoBack", false),
						canGoForward = obj.optBoolean("canGoForward", false),
					)
				}
			}
			"frame" -> {
				val sid = obj.optInt("sessionId", 0)
				val data = obj.optString("data")
				val w = obj.optInt("width", 640).coerceAtLeast(1)
				val h = obj.optInt("height", 720).coerceAtLeast(1)
				scope.launch {
					try {
						val bytes = Base64.decode(data, Base64.DEFAULT)
						val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
						if (bmp != null) {
							mutableState.update {
								it.copy(frameBitmap = bmp, frameWidth = w, frameHeight = h)
							}
						}
					} finally {
						sendJson(JSONObject().put("type", "ack").put("sessionId", sid))
					}
				}
			}
			"error" -> {
				val errCode = obj.optString("code")
				val msg = obj.optString("message").ifBlank { "远程浏览器操作失败" }
				if (errCode == "browser-unavailable") {
					mutableState.update {
						it.copy(phase = NativeRemoteBrowserPhase.BROWSER_UNAVAILABLE, isLoading = false, errorMessage = msg)
					}
				} else if (errCode == "invalid-url" || errCode == "navigate-failed") {
					mutableState.update { it.copy(isLoading = false, errorMessage = msg) }
				} else {
					mutableState.update { it.copy(phase = NativeRemoteBrowserPhase.ERROR, isLoading = false, errorMessage = msg) }
				}
			}
		}
	}

	fun navigate(url: String) {
		mutableState.update { it.copy(errorMessage = null, isLoading = true) }
		sendJson(JSONObject().put("type", "navigate").put("url", url))
	}

	fun goBack() {
		sendJson(JSONObject().put("type", "back"))
	}

	fun goForward() {
		sendJson(JSONObject().put("type", "forward"))
	}

	fun reload() {
		mutableState.update { it.copy(errorMessage = null, isLoading = true) }
		sendJson(JSONObject().put("type", "reload"))
	}

	fun setViewport(widthDp: Int, heightDp: Int, dpr: Float) {
		val w = widthDp.coerceIn(320, 2560)
		val h = heightDp.coerceIn(240, 2560)
		val clampedDpr = dpr.coerceIn(1f, 2f)
		if (w == lastViewportW && h == lastViewportH && kotlin.math.abs(clampedDpr - lastViewportDpr) < 0.05f) return
		lastViewportW = w
		lastViewportH = h
		lastViewportDpr = clampedDpr
		sendJson(
			JSONObject()
				.put("type", "viewport")
				.put("width", w)
				.put("height", h)
				.put("dpr", clampedDpr.toDouble()),
		)
	}

	fun clickAt(x: Float, y: Float) {
		sendJson(
			JSONObject()
				.put("type", "mouse")
				.put("action", "click")
				.put("x", x.toDouble())
				.put("y", y.toDouble()),
		)
	}

	fun scrollWheel(x: Float, y: Float, deltaX: Float, deltaY: Float) {
		sendJson(
			JSONObject()
				.put("type", "mouse")
				.put("action", "wheel")
				.put("x", x.toDouble())
				.put("y", y.toDouble())
				.put("deltaX", deltaX.toDouble())
				.put("deltaY", deltaY.toDouble()),
		)
	}

	fun sendText(text: String) {
		sendJson(JSONObject().put("type", "key").put("action", "text").put("text", text))
	}

	fun sendKey(key: String, code: String, keyCode: Int) {
		sendJson(
			JSONObject()
				.put("type", "key")
				.put("action", "key")
				.put("key", key)
				.put("code", code)
				.put("keyCode", keyCode),
		)
	}

	private fun sendJson(payload: JSONObject) {
		wsRef.get()?.send(payload.toString())
	}

	private fun disconnectSocketOnly() {
		val ws = wsRef.getAndSet(null) ?: return
		ws.close(1000, "client-closed")
		ws.cancel()
	}

	fun close() {
		connectGen.incrementAndGet()
		disconnectSocketOnly()
		scope.cancel()
		probeClient.dispatcher.cancelAll()
		wsClient.dispatcher.cancelAll()
		wsClient.dispatcher.executorService.execute {
			wsClient.connectionPool.evictAll()
		}
	}
}
