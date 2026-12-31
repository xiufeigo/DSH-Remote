package com.xiufeigo.dshremote.nativeui

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Non-secret cached account display metadata so Settings never flashes signed-out on cold open. */
data class CachedAccountSnapshot(
	val state: NativeAccountState,
	val profile: NativeAccountProfile?,
	val balance: NativeAccountBalance?,
	val savedAt: Long,
)

class NativeAccountSnapshotCache(
	private val rootDir: File,
) {
	private fun fileFor(namespace: String): File {
		val safe = namespace.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(80).ifBlank { "default" }
		return File(rootDir, "$safe.json")
	}

	fun load(namespace: String): CachedAccountSnapshot? = try {
		val file = fileFor(namespace)
		if (!file.isFile || file.length() > MAX_FILE_BYTES) null
		else decode(file.readText(Charsets.UTF_8))
	} catch (_: Exception) {
		null
	}

	fun save(
		namespace: String,
		state: NativeAccountState,
		profile: NativeAccountProfile?,
		balance: NativeAccountBalance?,
		savedAt: Long = System.currentTimeMillis(),
	) {
		// Avatar URLs may contain expiring query parameters. Share the live profile with
		// the settings Activity, but never put the URL in JSON or an Intent.
		updateLiveProfile(namespace, profile.takeIf { state.status == "credential-stored" })
		try {
			if (!rootDir.exists()) rootDir.mkdirs()
			val target = fileFor(namespace)
			val tmp = File(rootDir, "${target.name}.tmp")
			tmp.writeText(encode(state, profile, balance, savedAt), Charsets.UTF_8)
			if (!tmp.renameTo(target)) {
				target.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
				tmp.delete()
			}
		} catch (_: Exception) {
			// A display cache write failure must never disrupt live account flows.
		}
	}

	fun clear(namespace: String) {
		updateLiveProfile(namespace, null)
		try {
			fileFor(namespace).delete()
		} catch (_: Exception) {
		}
	}

	companion object {
		private const val MAX_FILE_BYTES = 64 * 1024L
		private var liveProfile: Pair<String, NativeAccountProfile>? = null

		@Synchronized
		internal fun updateLiveProfile(namespace: String, profile: NativeAccountProfile?) {
			val previous = liveProfile
			if (profile == null && previous?.first != namespace) return
			if (previous?.first != namespace || previous.second.id != profile?.id ||
				previous.second.avatarUrl != profile?.avatarUrl || profile == null) {
				accountAvatarCache.clear()
			}
			liveProfile = profile?.let { namespace to it }
		}

		@Synchronized
		internal fun initialProfile(namespace: String?, name: String?, contact: String?): NativeAccountProfile? =
			liveProfile?.takeIf { (server, profile) ->
				server == namespace && profile.name == name && profile.contact == contact
			}?.second

		internal fun encode(
			state: NativeAccountState,
			profile: NativeAccountProfile?,
			balance: NativeAccountBalance?,
			savedAt: Long,
		): String {
			val root = JSONObject()
				.put("status", state.status)
				.put("savedAt", savedAt)
			state.usageUrl?.takeIf { it.isNotBlank() }?.let { root.put("usageUrl", it) }
			state.topUpUrl?.takeIf { it.isNotBlank() }?.let { root.put("topUpUrl", it) }
			if (profile != null) {
				val p = JSONObject()
				profile.id?.takeIf { it.isNotBlank() }?.let { p.put("id", it) }
				profile.name?.takeIf { it.isNotBlank() }?.let { p.put("name", it) }
				profile.contact?.takeIf { it.isNotBlank() }?.let { p.put("contact", it) }
				if (p.length() > 0) root.put("profile", p)
			}
			if (balance != null && balance.wallets.isNotEmpty()) {
				val arr = JSONArray()
				for (w in balance.wallets.take(12)) {
					arr.put(
						JSONObject()
							.put("currency", w.currency)
							.put("balance", w.balance)
							.put("bonus", w.bonus),
					)
				}
				root.put("wallets", arr)
			}
			return root.toString()
		}

		internal fun decode(raw: String): CachedAccountSnapshot? {
			if (raw.isBlank() || raw.length > MAX_FILE_BYTES) return null
			val root = JSONObject(raw)
			val status = root.optString("status").trim()
			if (status != "credential-stored" && status != "signed-out") return null
			val state = NativeAccountState(
				status = status,
				usageUrl = root.optString("usageUrl").takeIf { it.isNotBlank() },
				topUpUrl = root.optString("topUpUrl").takeIf { it.isNotBlank() },
			)
			val profile = root.optJSONObject("profile")?.let { p ->
				val name = p.optString("name").takeIf { it.isNotBlank() }
				val contact = p.optString("contact").takeIf { it.isNotBlank() }
				val id = p.optString("id").takeIf { it.isNotBlank() }
				if (name == null && contact == null && id == null) null
				else NativeAccountProfile(id = id, name = name, contact = contact)
			}
			val balance = root.optJSONArray("wallets")?.let { arr ->
				val wallets = ArrayList<NativeAccountWallet>(arr.length())
				for (i in 0 until arr.length().coerceAtMost(12)) {
					val w = arr.optJSONObject(i) ?: continue
					val currency = w.optString("currency").takeIf { it.isNotBlank() } ?: continue
					val bal = w.optString("balance").takeIf { it.isNotBlank() } ?: continue
					wallets += NativeAccountWallet(
						currency = currency,
						balance = bal,
						bonus = w.optBoolean("bonus", false),
					)
				}
				if (wallets.isEmpty()) null else NativeAccountBalance(wallets)
			}
			return CachedAccountSnapshot(
				state = state,
				profile = profile,
				balance = balance,
				savedAt = root.optLong("savedAt", 0L),
			)
		}
	}
}
