package com.xiufeigo.dshremote.nativeui

import android.os.Build
import android.webkit.CookieManager
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

sealed interface NativeAuthResult {
	data class Success(val cookieHeader: String) : NativeAuthResult
	data class Failure(val code: String, val message: String) : NativeAuthResult
}

/**
 * Native client for DSH-Remote gateway login (`/__dsh_remote__/login`), pairing
 * (`/__dsh_remote__/pair`), and cookie persistence into `CookieManager` so both
 * Kotlin Native and compatibility WebView share the exact same device credential.
 */
object NativeGatewayAuthClient {
	private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

	fun deviceName(): String {
		val model = Build.MODEL?.trim().orEmpty().ifBlank { "Android" }
		return "Android ($model)".take(64)
	}

	fun loginWithSecret(
		baseUrl: HttpUrl,
		storedPin: String?,
		secret: String,
		deviceLabel: String = deviceName(),
	): NativeAuthResult = submitAuth(
		baseUrl = baseUrl,
		storedPin = storedPin,
		path = "/__dsh_remote__/login",
		payload = JSONObject().put("token", secret).put("name", deviceLabel).toString(),
	)

	fun pairWithCode(
		baseUrl: HttpUrl,
		storedPin: String?,
		code: String,
		deviceLabel: String = deviceName(),
	): NativeAuthResult = submitAuth(
		baseUrl = baseUrl,
		storedPin = storedPin,
		path = "/__dsh_remote__/pair",
		payload = JSONObject().put("code", code.trim().uppercase()).put("name", deviceLabel).toString(),
	)

	fun probeAuthMode(baseUrl: HttpUrl, storedPin: String?): String {
		val client = buildClient(storedPin)
		return try {
			val request = Request.Builder()
				.url(baseUrl.resolve("/__dsh_remote__/login") ?: return "login")
				.get()
				.build()
			client.newCall(request).execute().use { response ->
				if (response.isSuccessful || response.code == 302) "login" else "pair"
			}
		} catch (_: Exception) {
			"login"
		}
	}

	fun clearDeviceCookie(baseUrl: HttpUrl) {
		try {
			val cm = CookieManager.getInstance()
			val origin = baseUrl.toString()
			val existing = cm.getCookie(origin).orEmpty()
			for (part in existing.split(';')) {
				val name = part.substringBefore('=').trim()
				if (name == "dr_device" || name.startsWith("dr_device_")) {
					cm.setCookie(origin, "$name=; Path=/; Max-Age=0; Secure; HttpOnly")
				}
			}
			cm.flush()
		} catch (_: Throwable) {
		}
	}

	private fun submitAuth(
		baseUrl: HttpUrl,
		storedPin: String?,
		path: String,
		payload: String,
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
					val name = raw.substringBefore('=').trim()
					name == "dr_device" || name.startsWith("dr_device_")
				}
				if (deviceCookies.isEmpty()) {
					return NativeAuthResult.Failure("missing-cookie", "服务器未返回设备凭据 Cookie")
				}
				val cm = CookieManager.getInstance()
				val cookieUrl = baseUrl.toString()
				for (raw in deviceCookies) {
					cm.setCookie(cookieUrl, raw)
				}
				cm.flush()
				val stored = cm.getCookie(cookieUrl).orEmpty()
				val pairHeader = stored.split(';')
					.map { it.trim() }
					.filter { part ->
						val name = part.substringBefore('=').trim()
						name == "dr_device" || name.startsWith("dr_device_")
					}
					.joinToString("; ")
					.ifBlank {
						deviceCookies.joinToString("; ") { it.substringBefore(';').trim() }
					}
				NativeAuthResult.Success(pairHeader)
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
