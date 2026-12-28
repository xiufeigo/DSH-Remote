package top.d1studio.dshremote.nativeui

/** Privacy-preserving local composer/outbox summary. Draft and attachment names are never copied. */
data class NativeRecoveryEntry(
	val sessionId: String,
	val sessionTitle: String,
	val draftCharacters: Int = 0,
	val attachmentCount: Int = 0,
	val unknownAttachmentCount: Int = 0,
	val pendingPromptState: String? = null,
	val pendingRequestId: String? = null,
	val unreadable: Boolean = false,
)

data class NativeRecoveryReport(
	val entries: List<NativeRecoveryEntry>,
	val inspectedSessions: Int,
	val truncated: Boolean,
	val unmappedUnreadableCount: Int = 0,
) {
	val unknownPromptCount: Int
		get() = entries.count { it.pendingPromptState == "unknown" }
	val unreadableCount: Int
		get() = entries.count { it.unreadable } + unmappedUnreadableCount
}

object NativeLocalRecoveryInspector {
	fun inspect(store: NativeComposerStore, sessions: List<NativeSessionSummary>): NativeRecoveryReport {
		val local = store.listLocalSessions()
		val hostSessions = sessions.associateBy { it.id }
		val sessionIds = LinkedHashSet<String>().apply {
			addAll(local.sessionIds)
			addAll(sessions.map { it.id })
		}
		val knownHashes = sessionIds.mapTo(HashSet()) { store.directoryHash(it) }
		val entries = ArrayList<NativeRecoveryEntry>()
		for (sessionId in sessionIds) {
			val title = hostSessions[sessionId]?.displayTitle ?: sessionId
			try {
				val composer = store.load(sessionId)
				val hasRecoveryState = composer.draft.isNotEmpty() || composer.attachments.isNotEmpty() || composer.pendingPrompt != null
				if (!hasRecoveryState) continue
				entries += NativeRecoveryEntry(
					sessionId = sessionId,
					sessionTitle = title,
					draftCharacters = composer.draft.length,
					attachmentCount = composer.attachments.size,
					unknownAttachmentCount = composer.attachments.count { it.status == "unknown" || it.status == "error" },
					pendingPromptState = composer.pendingPrompt?.state,
					pendingRequestId = composer.pendingPrompt?.requestId,
				)
			} catch (_: Exception) {
				entries += NativeRecoveryEntry(sessionId, title, unreadable = true)
			}
		}
		return NativeRecoveryReport(
			entries = entries,
			inspectedSessions = sessionIds.size,
			truncated = local.truncated,
			unmappedUnreadableCount = local.unreadableDirectoryHashes.count { it !in knownHashes },
		)
	}
}
