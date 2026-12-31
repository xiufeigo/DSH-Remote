package top.d1studio.dshremote.nativeui

import java.io.OutputStream

internal const val NATIVE_WORKSPACE_FILE_MAX_BYTES = 32L * 1024L * 1024L
internal const val NATIVE_WORKSPACE_FILE_CHUNK_BYTES = 256 * 1024

/** Streams one immutable Host file generation to caller-owned output; never retries or closes it. */
internal suspend fun writeNativeWorkspaceFile(
	file: NativeWorkspaceFileEntry,
	reader: suspend (path: String, offset: Long, length: Int) -> NativeWorkspaceFileChunk,
	output: OutputStream,
) {
	if (file.type != "file") throw NativeApiException("invalid-request", 400, "Workspace entry is not a regular file")
	var expectedSize = file.size
	if (expectedSize != null && expectedSize !in 0..NATIVE_WORKSPACE_FILE_MAX_BYTES) {
		throw NativeApiException("workspace-file-too-large", 413, "Workspace file exceeds the Native 32 MiB limit")
	}
	var offset = 0L
	var version: String? = null
	var chunks = 0
	while (true) {
		if (++chunks > NATIVE_WORKSPACE_FILE_MAX_BYTES / NATIVE_WORKSPACE_FILE_CHUNK_BYTES + 2) {
			throw NativeApiException("invalid-response", null, "Workspace file has too many chunks")
		}
		val remaining = (expectedSize ?: NATIVE_WORKSPACE_FILE_MAX_BYTES) - offset
		val length = minOf(NATIVE_WORKSPACE_FILE_CHUNK_BYTES.toLong(), remaining.coerceAtLeast(1L)).toInt()
		val chunk = reader(file.path, offset, length)
		if (expectedSize == null) {
			if (chunk.size !in 0..NATIVE_WORKSPACE_FILE_MAX_BYTES) {
				throw NativeApiException("workspace-file-too-large", 413, "Workspace file exceeds the Native 32 MiB limit")
			}
			expectedSize = chunk.size
		}
		if (chunk.offset != offset || chunk.size != expectedSize || chunk.data.size > length || offset + chunk.data.size > expectedSize) {
			throw NativeApiException("invalid-response", null, "Workspace file chunk does not match the listing")
		}
		if (version == null) version = chunk.version else if (version != chunk.version) {
			throw NativeApiException("workspace-file-changed", null, "Workspace file changed during download; not retried")
		}
		output.write(chunk.data)
		offset += chunk.data.size
		if (chunk.eof) {
			if (offset != expectedSize) throw NativeApiException("invalid-response", null, "Workspace file ended before its declared size")
			return
		}
		if (chunk.data.isEmpty() || chunk.data.size < length || offset >= expectedSize) {
			throw NativeApiException("invalid-response", null, "Workspace file made invalid download progress")
		}
	}
}
