package com.xiufeigo.dshremote.nativeui

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.xiufeigo.dshremote.CertPin
import com.xiufeigo.dshremote.MainActivity
import com.xiufeigo.dshremote.ProfileStore

/** Read-only bridge to the authenticated App connection; credentials stay in existing private stores. */
class NativeExistingSessionResolver(
	context: Context,
) {
	private val appContext = context.applicationContext

	fun resolve(): NativeConnectionConfig {
		val prefs = appContext.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
		val kind = prefs.getString(KEY_LAST_KIND, "").orEmpty()
		val id = prefs.getString(KEY_LAST_ID, "").orEmpty()
		val target = when (kind) {
			KIND_TUNNEL -> tunnelTarget(prefs, id)
			KIND_DIRECT -> directTarget(prefs, id)
			else -> fallbackTarget(prefs)
		}
		val cookie = try {
			CookieManager.getInstance().getCookie(target.url.toString()).orEmpty()
		} catch (_: Throwable) {
			throw NativeApiException(
				"credential-store-unavailable",
				null,
				"Open the existing WebView session before starting Native sessions",
			)
		}
		if (cookie.isBlank()) {
			throw NativeApiException(
				"invalid-credential",
				null,
				"No device Cookie for the active gateway; connect in the existing App first",
			)
		}
		val pinKey = if (target.profileId.isNotEmpty()) {
			CertPin.profileKey(target.profileId)
		} else {
			CertPin.HOST_PREFIX + CertPin.hostLabel(target.url.host, target.url.port)
		}
		val storedPin = prefs.getString(pinKey, null)
		return NativeConnectionConfig.fromStoredCredential(
			rawBaseUrl = target.url.toString(),
			rawCookie = cookie,
			storedCertificateSha256 = storedPin,
		)
	}

	private fun fallbackTarget(prefs: SharedPreferences): ResolvedTarget {
		val activeProfile = ProfileStore.getActive(prefs)
		if (activeProfile != null) return tunnelTarget(prefs, activeProfile.id)
		val directId = prefs.getString(ProfileStore.KEY_DIRECT_ACTIVE, "").orEmpty()
		if (directId.isNotEmpty()) return directTarget(prefs, directId)
		throw NativeApiException(
			"no-active-server",
			null,
			"No active gateway; connect in the existing App first",
		)
	}

	private fun tunnelTarget(prefs: SharedPreferences, profileId: String): ResolvedTarget {
		val profile = ProfileStore.get(prefs, profileId)
			?: throw NativeApiException("no-active-server", null, "The active tunnel profile is unavailable")
		val currentBoundPort = if (prefs.getString(ProfileStore.KEY_TUNNEL_PROFILE, "") == profile.id) {
			prefs.getInt(ProfileStore.KEY_BOUND_PORT, 0)
		} else {
			0
		}
		val port = listOf(currentBoundPort, profile.bindPort, ProfileStore.BIND_PORT)
			.firstOrNull { it in 1..65535 }
			?: ProfileStore.BIND_PORT
		return ResolvedTarget(rootHttpUrl("https://127.0.0.1:$port/"), profile.id)
	}

	private fun directTarget(prefs: SharedPreferences, nodeId: String): ResolvedTarget {
		val node = ProfileStore.listDirect(prefs).firstOrNull { it.id == nodeId }
			?: throw NativeApiException("no-active-server", null, "The active direct node is unavailable")
		return ResolvedTarget(rootHttpUrl(node.url), profileId = "")
	}

	private fun rootHttpUrl(raw: String): HttpUrl {
		val parsed = raw.trim().toHttpUrlOrNull()
			?: throw NativeApiException("invalid-endpoint", null, "Invalid active gateway URL")
		return parsed.newBuilder().encodedPath("/").query(null).fragment(null).build()
	}

	private data class ResolvedTarget(
		val url: HttpUrl,
		val profileId: String,
	)

	companion object {
		internal const val KEY_LAST_KIND = "last_server_kind"
		internal const val KEY_LAST_ID = "last_server_id"
		internal const val KIND_TUNNEL = "tunnel"
		internal const val KIND_DIRECT = "direct"
	}
}
