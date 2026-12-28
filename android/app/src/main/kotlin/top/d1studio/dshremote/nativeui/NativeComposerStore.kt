package top.d1studio.dshremote.nativeui

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

data class NativeDraftAttachment(
	val id: String,
	val name: String,
	val bytes: Long,
	val imageMediaType: String? = null,
	val status: String = "uploading",
	val receiptId: String? = null,
	val attachmentId: String? = null,
	val errorCode: String? = null,
)

data class NativePendingPrompt(
	val requestId: String,
	val state: String,
)

data class NativePersistedComposer(
	val draft: String = "",
	val attachments: List<NativeDraftAttachment> = emptyList(),
	val pendingPrompt: NativePendingPrompt? = null,
)

data class NativeLocalSessionIndex(
	val sessionIds: List<String>,
	val unreadableDirectoryHashes: Set<String>,
	val truncated: Boolean,
)

/** Private per-profile/session composer state. No Cookie, content URI, or Host path is persisted. */
class NativeComposerStore(
	private val profileDirectory: File,
) {
	@Synchronized
	fun load(sessionId: String): NativePersistedComposer {
		val file = stateFile(sessionId)
		if (!file.isFile) return NativePersistedComposer()
		val text = file.readText(Charsets.UTF_8)
		if (text.length > MAX_STATE_CHARS) throw IOException("Persisted composer state is too large")
		val root = JSONObject(text)
		if (root.optInt("version", -1) != 1) throw IOException("Unsupported persisted composer version")
		val persistedSessionId = optionalString(root, "sessionId", 256)
		if (persistedSessionId != null && persistedSessionId != sessionId) throw IOException("Persisted composer session mismatch")
		val draft = root.opt("draft") as? String ?: throw IOException("Missing persisted draft")
		if (draft.length > MAX_DRAFT_CHARS) throw IOException("Persisted draft is too large")
		val rawAttachments = root.optJSONArray("attachments") ?: throw IOException("Missing persisted attachments")
		if (rawAttachments.length() > MAX_ATTACHMENTS) throw IOException("Too many persisted attachments")
		val ids = HashSet<String>()
		var recovered = false
		val attachments = ArrayList<NativeDraftAttachment>(rawAttachments.length())
		for (index in 0 until rawAttachments.length()) {
			val item = rawAttachments.optJSONObject(index) ?: throw IOException("Invalid persisted attachment")
			val id = requiredId(item, "id")
			if (!ids.add(id)) throw IOException("Duplicate persisted attachment")
			val name = requiredString(item, "name", MAX_ATTACHMENT_NAME)
			val bytes = requiredLong(item, "bytes")
			if (bytes > MAX_ATTACHMENT_BYTES) throw IOException("Persisted attachment is too large")
			val imageMediaType = optionalString(item, "imageMediaType", 32)
			if (imageMediaType != null && imageMediaType !in IMAGE_MEDIA_TYPES) throw IOException("Invalid persisted image type")
			var status = requiredString(item, "status", 16)
			if (status !in ATTACHMENT_STATUSES) throw IOException("Invalid persisted attachment status")
			if (status == "uploading") {
				status = "unknown"
				recovered = true
			}
			val receiptId = optionalString(item, "receiptId", 36)
			if (receiptId != null && !REQUEST_ID_PATTERN.matches(receiptId)) throw IOException("Invalid persisted receipt")
			attachments += NativeDraftAttachment(
				id = id,
				name = name,
				bytes = bytes,
				imageMediaType = imageMediaType,
				status = status,
				receiptId = receiptId,
				attachmentId = optionalString(item, "attachmentId", MAX_ID),
				errorCode = optionalString(item, "errorCode", MAX_STATUS),
			)
		}
		val pendingObject = root.optJSONObject("pendingPrompt")
		val pending = if (pendingObject == null) null else {
			val requestId = requiredId(pendingObject, "requestId")
			var state = requiredString(pendingObject, "state", 16)
			if (state !in PROMPT_STATES) throw IOException("Invalid persisted prompt state")
			if (state == "sending") {
				state = "unknown"
				recovered = true
			}
			NativePendingPrompt(requestId, state)
		}
		val restored = NativePersistedComposer(draft, attachments, pending)
		if (recovered) save(sessionId, restored)
		return restored
	}

	@Synchronized
	fun save(sessionId: String, state: NativePersistedComposer) {
		require(sessionIdPattern.matches(sessionId)) { "Invalid session id" }
		require(state.draft.length <= MAX_DRAFT_CHARS) { "Draft is too large" }
		require(state.attachments.size <= MAX_ATTACHMENTS) { "Too many attachments" }
		val attachmentArray = JSONArray()
		val ids = HashSet<String>()
		for (attachment in state.attachments) {
			require(REQUEST_ID_PATTERN.matches(attachment.id) && ids.add(attachment.id)) { "Invalid attachment id" }
			require(attachment.name.isNotBlank() && attachment.name.length <= MAX_ATTACHMENT_NAME) { "Invalid attachment name" }
			require(attachment.bytes in 0..MAX_ATTACHMENT_BYTES) { "Invalid attachment size" }
			require(attachment.status in ATTACHMENT_STATUSES) { "Invalid attachment status" }
			require(attachment.receiptId == null || REQUEST_ID_PATTERN.matches(attachment.receiptId)) { "Invalid attachment receipt" }
			attachmentArray.put(JSONObject()
				.put("id", attachment.id)
				.put("name", attachment.name)
				.put("bytes", attachment.bytes)
				.put("imageMediaType", attachment.imageMediaType)
				.put("status", attachment.status)
				.put("receiptId", attachment.receiptId)
				.put("attachmentId", attachment.attachmentId)
				.put("errorCode", attachment.errorCode))
		}
		val pending = state.pendingPrompt
		if (pending != null) {
			require(REQUEST_ID_PATTERN.matches(pending.requestId) && pending.state in PROMPT_STATES) { "Invalid pending prompt" }
		}
		val root = JSONObject()
			.put("version", 1)
			.put("sessionId", sessionId)
			.put("draft", state.draft)
			.put("attachments", attachmentArray)
			.put("pendingPrompt", pending?.let { JSONObject().put("requestId", it.requestId).put("state", it.state) })
		writeBytesAtomically(stateFile(sessionId), root.toString().toByteArray(Charsets.UTF_8))
	}

	fun importAttachment(sessionId: String, attachmentId: String, input: InputStream): Long {
		require(sessionIdPattern.matches(sessionId) && REQUEST_ID_PATTERN.matches(attachmentId)) { "Invalid attachment identity" }
		val target = attachmentFile(sessionId, attachmentId)
		val parent = target.parentFile ?: throw IOException("Attachment directory is unavailable")
		if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Unable to create attachment directory")
		val temporary = File(parent, ".${target.name}.${UUID.randomUUID()}.tmp")
		var total = 0L
		try {
			input.use { source ->
				FileOutputStream(temporary).use { output ->
					val buffer = ByteArray(COPY_BUFFER_BYTES)
					while (true) {
						val read = source.read(buffer)
						if (read < 0) break
						if (read == 0) continue
						total += read
						if (total > MAX_ATTACHMENT_BYTES) throw NativeApiException("attachment-too-large", 413, "Attachment exceeds 64 MiB")
						output.write(buffer, 0, read)
					}
					output.fd.sync()
				}
			}
			replaceFile(temporary, target)
			return total
		} catch (error: Exception) {
			temporary.delete()
			throw error
		}
	}

	fun attachmentFile(sessionId: String, attachmentId: String): File {
		require(sessionIdPattern.matches(sessionId) && REQUEST_ID_PATTERN.matches(attachmentId)) { "Invalid attachment identity" }
		return File(File(sessionDirectory(sessionId), "attachments"), "$attachmentId.bin")
	}

	fun removeAttachmentBytes(sessionId: String, attachmentId: String) {
		val file = attachmentFile(sessionId, attachmentId)
		if (file.exists()) file.delete()
	}

	@Synchronized
	fun listLocalSessions(): NativeLocalSessionIndex {
		val directories = profileDirectory.listFiles { file ->
			file.isDirectory && HASH_DIRECTORY_PATTERN.matches(file.name)
		}?.sortedBy { it.name }.orEmpty()
		val ids = LinkedHashSet<String>()
		val unreadable = LinkedHashSet<String>()
		for (directory in directories.take(MAX_LOCAL_SESSIONS)) {
			val file = File(directory, "composer-v1.json")
			if (!file.isFile) continue
			try {
				if (file.length() <= 0L || file.length() > MAX_LOCAL_INDEX_FILE_BYTES) throw IOException("Invalid local composer size")
				val root = JSONObject(file.readText(Charsets.UTF_8))
				val sessionId = requiredString(root, "sessionId", 256)
				if (!sessionIdPattern.matches(sessionId)) throw IOException("Invalid local composer session")
				ids += sessionId
			} catch (_: Exception) {
				unreadable += directory.name
			}
		}
		return NativeLocalSessionIndex(ids.toList(), unreadable, directories.size > MAX_LOCAL_SESSIONS)
	}

	fun directoryHash(sessionId: String): String {
		require(sessionIdPattern.matches(sessionId)) { "Invalid session id" }
		return sha256(sessionId)
	}

	private fun stateFile(sessionId: String): File {
		require(sessionIdPattern.matches(sessionId)) { "Invalid session id" }
		return File(sessionDirectory(sessionId), "composer-v1.json")
	}

	private fun sessionDirectory(sessionId: String): File = File(profileDirectory, sha256(sessionId))

	private fun writeBytesAtomically(target: File, bytes: ByteArray) {
		val parent = target.parentFile ?: throw IOException("Composer directory is unavailable")
		if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Unable to create composer directory")
		val temporary = File(parent, ".${target.name}.${UUID.randomUUID()}.tmp")
		try {
			FileOutputStream(temporary).use { output ->
				output.write(bytes)
				output.fd.sync()
			}
			replaceFile(temporary, target)
		} catch (error: Exception) {
			temporary.delete()
			throw error
		}
	}

	private fun replaceFile(temporary: File, target: File) {
		if (temporary.renameTo(target)) return
		// Android/Linux replaces atomically above. This backup path keeps desktop JVM tests
		// safe on Windows filesystems that refuse rename-over-existing.
		val backup = File(target.parentFile, ".${target.name}.${UUID.randomUUID()}.bak")
		if (target.exists() && !target.renameTo(backup)) throw IOException("Unable to replace composer state")
		if (!temporary.renameTo(target)) {
			if (backup.exists()) backup.renameTo(target)
			throw IOException("Unable to commit composer state")
		}
		if (backup.exists()) backup.delete()
	}

	companion object {
		const val MAX_ATTACHMENT_BYTES = 64L * 1024L * 1024L
		private const val MAX_ATTACHMENTS = 16
		private const val MAX_DRAFT_CHARS = 65_536
		private const val MAX_STATE_CHARS = 256 * 1024
		private const val MAX_ATTACHMENT_NAME = 256
		private const val MAX_ID = 256
		private const val MAX_STATUS = 64
		private const val COPY_BUFFER_BYTES = 64 * 1024
		private const val MAX_LOCAL_SESSIONS = 5_000
		private const val MAX_LOCAL_INDEX_FILE_BYTES = 1024 * 1024L
		private val HASH_DIRECTORY_PATTERN = Regex("[0-9a-f]{64}")
		private val IMAGE_MEDIA_TYPES = setOf("image/png", "image/jpeg", "image/webp", "image/gif")
		private val ATTACHMENT_STATUSES = setOf("uploading", "ready", "unknown", "error")
		private val PROMPT_STATES = setOf("sending", "unknown")
		private val sessionIdPattern = Regex("[A-Za-z0-9][A-Za-z0-9._~-]{0,255}")
		private val REQUEST_ID_PATTERN = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}")

		private fun requiredId(root: JSONObject, name: String): String {
			val value = requiredString(root, name, 36)
			if (!REQUEST_ID_PATTERN.matches(value)) throw IOException("Invalid persisted UUID")
			return value
		}

		private fun requiredString(root: JSONObject, name: String, maxLength: Int): String {
			val value = root.opt(name) as? String ?: throw IOException("Missing persisted $name")
			if (value.isEmpty() || value.length > maxLength) throw IOException("Invalid persisted $name")
			return value
		}

		private fun optionalString(root: JSONObject, name: String, maxLength: Int): String? {
			if (!root.has(name) || root.isNull(name)) return null
			return requiredString(root, name, maxLength)
		}

		private fun requiredLong(root: JSONObject, name: String): Long {
			val value = root.opt(name) as? Number ?: throw IOException("Missing persisted $name")
			val long = value.toLong()
			if (long < 0L || value.toDouble() != long.toDouble()) throw IOException("Invalid persisted $name")
			return long
		}

		private fun sha256(value: String): String {
			val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
			val out = StringBuilder(64)
			for (byte in bytes) out.append(String.format("%02x", byte.toInt() and 0xff))
			return out.toString()
		}
	}
}
