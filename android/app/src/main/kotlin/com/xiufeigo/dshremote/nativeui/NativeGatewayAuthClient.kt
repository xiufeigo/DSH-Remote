package com.xiufeigo.dshremote.nativeui

import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

sealed interface NativeAuthResult {
	data class Success(
		val cookieHeader: String,
		val issuedCookieHeader: String = cookieHeader,
	) : NativeAuthResult
	data class Failure(val code: String, val message: String) : NativeAuthResult
}

internal sealed interface NativeGatewaySessionProbe {
	data object Authenticated : NativeGatewaySessionProbe
	data class NeedsAuth(val mode: String) : NativeGatewaySessionProbe
	data object NoGatewayAuthEndpoint : NativeGatewaySessionProbe
	data class TlsRejected(val message: String) : NativeGatewaySessionProbe
	data class Unreachable(val message: String) : NativeGatewaySessionProbe
}

internal interface NativeCookieBridge {
	fun readCookieHeader(baseUrl: HttpUrl): String
	fun writeSetCookies(baseUrl: HttpUrl, setCookies: List<String>)
	fun writeSetCookiesAsync(baseUrl: HttpUrl, setCookies: List<String>) = writeSetCookies(baseUrl, setCookies)
	fun clearDeviceCookies(baseUrl: HttpUrl)
	fun flush()
}

internal object AndroidWebKitCookieBridge : NativeCookieBridge {
	private val cookieManagerInitialized = java.util.concurrent.atomic.AtomicBoolean(false)

	fun isInitialized(): Boolean = cookieManagerInitialized.get()

	override fun readCookieHeader(baseUrl: HttpUrl): String = try {
		cookieManagerInitialized.set(true)
		CookieManager.getInstance().getCookie(baseUrl.toString()).orEmpty()
	} catch (_: Throwable) {
		""
	}

	override fun writeSetCookies(baseUrl: HttpUrl, setCookies: List<String>) {
		val pendingCookies = setCookies.filter { it.isNotBlank() }
		if (pendingCookies.isEmpty()) return
		val cookieUrl = baseUrl.toString()
		if (Looper.myLooper() == Looper.getMainLooper()) {
			try {
				cookieManagerInitialized.set(true)
				val cm = CookieManager.getInstance()
				cm.setAcceptCookie(true)
				for (raw in pendingCookies) cm.setCookie(cookieUrl, raw)
				cm.flush()
			} catch (_: Throwable) {
			}
			return
		}
		val latch = CountDownLatch(pendingCookies.size)
		val write = Runnable {
			try {
				cookieManagerInitialized.set(true)
				val cm = CookieManager.getInstance()
				cm.setAcceptCookie(true)
				for (raw in pendingCookies) {
					cm.setCookie(cookieUrl, raw) { latch.countDown() }
				}
			} catch (_: Throwable) {
				repeat(pendingCookies.size) { latch.countDown() }
			}
		}
		try {
			Handler(Looper.getMainLooper()).post(write)
			latch.await(2, TimeUnit.SECONDS)
			CookieManager.getInstance().flush()
		} catch (_: Throwable) {
		}
	}

	override fun writeSetCookiesAsync(baseUrl: HttpUrl, setCookies: List<String>) {
		val pendingCookies = setCookies.filter { it.isNotBlank() }
		if (pendingCookies.isEmpty()) return
		val cookieUrl = baseUrl.toString()
		try {
			Handler(Looper.getMainLooper()).post {
				try {
					cookieManagerInitialized.set(true)
					val cm = CookieManager.getInstance()
					cm.setAcceptCookie(true)
					for (raw in pendingCookies) cm.setCookie(cookieUrl, raw, null)
					cm.flush()
				} catch (_: Throwable) {
				}
			}
		} catch (_: Throwable) {
		}
	}

	override fun clearDeviceCookies(baseUrl: HttpUrl) {
		try {
			cookieManagerInitialized.set(true)
			val cm = CookieManager.getInstance()
			val origin = baseUrl.toString()
			val existing = cm.getCookie(origin).orEmpty()
			val clears = existing.split(';')
				.map { it.substringBefore('=').trim() }
				.filter { NativeGatewayAuthClient.isDeviceCookieName(it) }
				.map { "$it=; Path=/; Max-Age=0; Secure; HttpOnly" }
			if (clears.isNotEmpty()) writeSetCookies(baseUrl, clears)
		} catch (_: Throwable) {
		}
	}

	override fun flush() {
		if (!cookieManagerInitialized.get()) return
		try {
			CookieManager.getInstance().flush()
		} catch (_: Throwable) {
		}
	}
}

/**
 * Native client for DSH-Remote gateway login (`/__dsh_remote__/login`), pairing
 * (`/__dsh_remote__/pair`), and cookie persistence into `CookieManager` so both
 * Kotlin Native and compatibility WebView share the exact same device credential.
 */
object NativeGatewayAuthClient {
	private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
	private const val KEY_DEVICE_LOGIN_NAME = "device_login_name"
	private const val DEVICE_SUFFIX_ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789"

	fun deviceName(): String {
		val model = Build.MODEL?.trim().orEmpty().ifBlank { "Android" }
		return "Android ($model)".take(64)
	}

	internal fun resolveDeviceLoginName(prefs: SharedPreferences?): String {
		if (prefs == null) return deviceName()
		val saved = prefs.getString(KEY_DEVICE_LOGIN_NAME, "").orEmpty()
		if (saved.isNotBlank()) return saved
		val manufacturer = Build.MANUFACTURER.orEmpty()
		val model = Build.MODEL.orEmpty()
		val raw = "$manufacturer $model"
			.replace(Regex("[\\p{Cntrl}]"), " ")
			.replace(Regex(" {2,}"), " ")
			.trim()
			.take(48)
			.trim()
			.ifBlank { "Android" }
		val bytes = ByteArray(5)
		SecureRandom().nextBytes(bytes)
		val suffix = buildString(5) {
			for (b in bytes) append(DEVICE_SUFFIX_ALPHABET[(b.toInt() and 0xff) % DEVICE_SUFFIX_ALPHABET.length])
		}
		val name = "$raw-$suffix"
		prefs.edit().putString(KEY_DEVICE_LOGIN_NAME, name).commit()
		return name
	}

	internal fun isDeviceCookieName(name: String): Boolean =
		name == "dr_device" || (name.startsWith("dr_device_") && name.length > "dr_device_".length)

	internal fun extractDeviceCookieMap(rawCookieHeader: String?): LinkedHashMap<String, String> {
		val map = LinkedHashMap<String, String>()
		if (rawCookieHeader.isNullOrBlank()) return map
		for (part in rawCookieHeader.split(';')) {
			val item = part.trim()
			val eq = item.indexOf('=')
			if (eq <= 0 || eq == item.length - 1) continue
			val name = item.substring(0, eq).trim()
			val value = item.substring(eq + 1).trim()
			if (isDeviceCookieName(name) && value.isNotEmpty()) {
				map[name] = value
			}
		}
		return map
	}

	internal fun mergeDeviceCookies(existingHeader: String?, setCookies: List<String>): String {
		val merged = extractDeviceCookieMap(existingHeader)
		for (raw in setCookies) {
			val pair = raw.substringBefore(';').trim()
			val eq = pair.indexOf('=')
			if (eq <= 0) continue
			val name = pair.substring(0, eq).trim()
			val value = pair.substring(eq + 1).trim()
			if (!isDeviceCookieName(name)) continue
			val cleared = raw.contains("Max-Age=0", ignoreCase = true) || value.isEmpty()
			if (cleared) merged.remove(name) else merged[name] = value
		}
		return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
	}

	internal fun loginWithSecret(
		baseUrl: HttpUrl,
		storedPin: String?,
		secret: String,
		deviceLabel: String = deviceName(),
		cookieBridge: NativeCookieBridge = AndroidWebKitCookieBridge,
	): NativeAuthResult = submitAuth(
		baseUrl = baseUrl,
		storedPin = storedPin,
		path = "/__dsh_remote__/login",
		payload = JSONObject().put("token", secret).put("name", deviceLabel).toString(),
		cookieBridge = cookieBridge,
	)

	internal fun pairWithCode(
		baseUrl: HttpUrl,
		storedPin: String?,
		code: String,
		deviceLabel: String = deviceName(),
		cookieBridge: NativeCookieBridge = AndroidWebKitCookieBridge,
	): NativeAuthResult = submitAuth(
		baseUrl = baseUrl,
		storedPin = storedPin,
		path = "/__dsh_remote__/pair",
		payload = JSONObject().put("code", code.trim().uppercase()).put("name", deviceLabel).toString(),
		cookieBridge = cookieBridge,
	)

	internal fun probeGatewaySession(
		baseUrl: HttpUrl,
		storedPin: String?,
		cookieHeader: String?,
	): NativeGatewaySessionProbe {
		val client = buildClient(storedPin)
		val endpoint = baseUrl.resolve("/__dsh_remote__/login")
			?: return NativeGatewaySessionProbe.Unreachable("无效的网关地址")
		return try {
			val request = Request.Builder()
				.url(endpoint)
				.get()
				.header("Accept", "text/html")
				.header("Cache-Control", "no-store")
				.apply {
					if (!cookieHeader.isNullOrBlank()) header("Cookie", cookieHeader)
				}
				.build()
			client.newCall(request).execute().use { response ->
				when (response.code) {
					302 -> {
						val location = response.header("Location").orEmpty()
						when {
							location.contains("/__dsh_remote__/pair") -> NativeGatewaySessionProbe.NeedsAuth("pair")
							location.contains("/__dsh_remote__/login") -> NativeGatewaySessionProbe.NeedsAuth("login")
							!cookieHeader.isNullOrBlank() -> NativeGatewaySessionProbe.Authenticated
							else -> NativeGatewaySessionProbe.NeedsAuth("login")
						}
					}
					200 -> NativeGatewaySessionProbe.NeedsAuth("login")
					401, 403 -> NativeGatewaySessionProbe.NeedsAuth("pair")
					404 -> NativeGatewaySessionProbe.NoGatewayAuthEndpoint
					else -> NativeGatewaySessionProbe.Unreachable("HTTP ${response.code}")
				}
			}
		} catch (error: SSLException) {
			NativeGatewaySessionProbe.TlsRejected(error.message?.take(120) ?: "服务器证书不受信任")
		} catch (error: IOException) {
			NativeGatewaySessionProbe.Unreachable(error.message?.take(120) ?: "无法连接到服务器")
		}
	}

	fun probeAuthMode(baseUrl: HttpUrl, storedPin: String?): String =
		when (val probe = probeGatewaySession(baseUrl, storedPin, cookieHeader = null)) {
			is NativeGatewaySessionProbe.NeedsAuth -> probe.mode
			else -> "login"
		}

	fun clearDeviceCookie(baseUrl: HttpUrl) {
		AndroidWebKitCookieBridge.clearDeviceCookies(baseUrl)
	}

	fun flushCookies() {
		AndroidWebKitCookieBridge.flush()
	}

	private fun submitAuth(
		baseUrl: HttpUrl,
		storedPin: String?,
		path: String,
		payload: String,
		cookieBridge: NativeCookieBridge,
	): NativeAuthResult {
		val client = buildClient(storedPin)
		val url = baseUrl.resolve(path)
			?: return NativeAuthResult.Failure("invalid-endpoint", "无效的网关地址")
		val origin = originHeader(baseUrl)
		val request = Request.Builder()
			.url(url)
			.post(payload.toRequestBody(JSON_MEDIA_TYPE))
			.header("Accept", "application/json")
			.header("Origin", origin)
			.header("Cache-Control", "no-store")
			.build()
		return try {
			client.newCall(request).execute().use { response ->
				val body = response.body?.string().orEmpty()
				if (!response.isSuccessful) {
					val serverMsg = try {
						JSONObject(body).optString("message").takeIf { it.isNotBlank() }?.take(120)
					} catch (_: Exception) {
						null
					}
					val code = when (response.code) {
						403 -> "auth-rejected"
						429 -> "rate-limited"
						else -> "http-${response.code}"
					}
					return NativeAuthResult.Failure(code, serverMsg ?: "认证失败（HTTP ${response.code}）")
				}
				val setCookies = response.headers("Set-Cookie")
				val deviceCookies = setCookies.filter { raw ->
					isDeviceCookieName(raw.substringBefore('=').trim())
				}
				if (deviceCookies.isEmpty()) {
					return NativeAuthResult.Failure("missing-cookie", "服务器未返回设备凭据 Cookie")
				}
				val issuedOnly = mergeDeviceCookies(null, deviceCookies)
				cookieBridge.writeSetCookiesAsync(baseUrl, deviceCookies)
				val existingForMerge = if (cookieBridge === AndroidWebKitCookieBridge && !AndroidWebKitCookieBridge.isInitialized()) {
					""
				} else {
					cookieBridge.readCookieHeader(baseUrl)
				}
				val mergedHeader = mergeDeviceCookies(existingForMerge, deviceCookies)
				if (mergedHeader.isEmpty() && issuedOnly.isEmpty()) {
					return NativeAuthResult.Failure("missing-cookie", "设备凭据 Cookie 写入失败")
				}
				NativeAuthResult.Success(
					cookieHeader = mergedHeader.ifEmpty { issuedOnly },
					issuedCookieHeader = issuedOnly.ifEmpty { mergedHeader },
				)
			}
		} catch (_: SSLException) {
			NativeAuthResult.Failure("certificate-untrusted", "服务器证书不受信任")
		} catch (_: IOException) {
			NativeAuthResult.Failure("network-unavailable", "无法连接到服务器")
		}
	}

	private fun buildClient(storedPin: String?): OkHttpClient = OkHttpClient.Builder()
		.connectTimeout(8, TimeUnit.SECONDS)
		.readTimeout(12, TimeUnit.SECONDS)
		.writeTimeout(12, TimeUnit.SECONDS)
		.callTimeout(15, TimeUnit.SECONDS)
		.followRedirects(false)
		.followSslRedirects(false)
		.retryOnConnectionFailure(false)
		.apply {
			val normalizedPin = storedPin?.trim()?.replace(":", "")?.lowercase()?.takeIf { it.length == 64 }
			NativePinnedTls.configure(this, normalizedPin, allowSystemTrust = true)
		}
		.build()

	private fun originHeader(baseUrl: HttpUrl): String {
		val port = baseUrl.port
		return if (port == HttpUrl.defaultPort(baseUrl.scheme)) {
			"${baseUrl.scheme}://${baseUrl.host}"
		} else {
			"${baseUrl.scheme}://${baseUrl.host}:$port"
		}
	}
}
