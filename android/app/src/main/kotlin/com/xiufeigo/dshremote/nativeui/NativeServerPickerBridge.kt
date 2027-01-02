package com.xiufeigo.dshremote.nativeui

import android.content.Context
import androidx.compose.runtime.Immutable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.xiufeigo.dshremote.MainActivity
import com.xiufeigo.dshremote.ProfileStore

/**
 * Display-only server metadata for SV-06 server picker inside Native UI.
 * Never carries auth tokens, visitor keys, or cookies.
 */
@Immutable
data class NativeServerEntry(
	val kind: String,
	val id: String,
	val name: String,
	val detail: String,
	val enabled: Boolean,
	val isCurrent: Boolean,
)

@Immutable
data class NativeServerSnapshot(
	val currentName: String,
	val entries: List<NativeServerEntry>,
)

fun loadNativeServerSnapshot(context: Context, activeBaseUrl: String): NativeServerSnapshot {
	val prefs = context.applicationContext.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
	return buildNativeServerSnapshot(prefs, activeBaseUrl)
}

internal fun buildNativeServerSnapshot(
	prefs: android.content.SharedPreferences,
	activeBaseUrl: String,
	activeTargetName: String? = null,
): NativeServerSnapshot {
	val lastKind = prefs.getString(NativeExistingSessionResolver.KEY_LAST_KIND, "").orEmpty()
	val lastId = prefs.getString(NativeExistingSessionResolver.KEY_LAST_ID, "").orEmpty()
	val activeHost = activeBaseUrl.trim().toHttpUrlOrNull()?.let { url ->
		val defaultPort = url.port == 443
		if (defaultPort) url.host else "${url.host}:${url.port}"
	} ?: activeBaseUrl.trim()

	val entries = mutableListOf<NativeServerEntry>()
	var currentName: String? = null

	for (profile in ProfileStore.list(prefs)) {
		val name = profile.name.ifBlank { profile.serverAddr }
		val enabled = profile.isValid && !ProfileStore.tunnelUnavailable(profile)
		val isCurrent = lastKind == NativeExistingSessionResolver.KIND_TUNNEL && lastId == profile.id
		if (isCurrent) currentName = name
		entries += NativeServerEntry(
			kind = NativeExistingSessionResolver.KIND_TUNNEL,
			id = profile.id,
			name = name,
			detail = "隧道 · ${profile.serverAddr}",
			enabled = enabled,
			isCurrent = isCurrent,
		)
	}

	for (node in ProfileStore.listDirect(prefs)) {
		val host = node.url.trim().toHttpUrlOrNull()?.host ?: node.url
		val name = node.name.ifBlank { host }
		val isCurrent = lastKind == NativeExistingSessionResolver.KIND_DIRECT && lastId == node.id
		if (isCurrent) currentName = name
		entries += NativeServerEntry(
			kind = NativeExistingSessionResolver.KIND_DIRECT,
			id = node.id,
			name = name,
			detail = "直连 · $host",
			enabled = node.isValid,
			isCurrent = isCurrent,
		)
	}

	val nonLoopbackHost = activeHost.takeIf {
		it.isNotBlank() &&
			!it.startsWith("127.0.0.1") &&
			!it.startsWith("localhost") &&
			!it.startsWith("[::1]")
	}
	val fallbackName = activeTargetName?.takeIf { it.isNotBlank() } ?: nonLoopbackHost ?: "当前服务器"
	return NativeServerSnapshot(
		currentName = currentName ?: fallbackName,
		entries = entries,
	)
}
