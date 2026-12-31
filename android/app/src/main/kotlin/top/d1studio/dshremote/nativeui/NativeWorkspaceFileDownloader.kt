package top.d1studio.dshremote.nativeui

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.OutputStream

internal const val NATIVE_WORKSPACE_FILE_MAX_BYTES = 32L * 1024L * 1024L
internal const val NATIVE_WORKSPACE_FILE_CHUNK_BYTES = 256 * 1024

/** Cancel a blocked network read as soon as the user cancels or leaves this session. */
internal suspend fun Call.readWorkspaceChunk(decode: (Response) -> NativeWorkspaceFileChunk): NativeWorkspaceFileChunk =
	suspendCancellableCoroutine { continuation ->
		continuation.invokeOnCancellation { cancel() }
		enqueue(object : Callback {
			override fun onFailure(call: Call, e: IOException) {
				continuation.resumeWith(Result.failure(e))
			}

			override fun onResponse(call: Call, response: Response) {
				continuation.resumeWith(runCatching { response.use(decode) })
			}
		})
	}

/** Streams one immutable Host file generation to caller-owned output; never retries or closes it. */
internal suspend fun writeNativeWorkspaceFile(
	file: NativeWorkspaceFileEntry,
	reader: suspend (path: String, offset: Long, length: Int) -> NativeWorkspaceFileChunk,
	output: OutputStream,
	onProgress: (Int) -> Unit = {},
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
		currentCoroutineContext().ensureActive()
		if (++chunks > NATIVE_WORKSPACE_FILE_MAX_BYTES / NATIVE_WORKSPACE_FILE_CHUNK_BYTES + 2) {
			throw NativeApiException("invalid-response", null, "Workspace file has too many chunks")
		}
		val remaining = (expectedSize ?: NATIVE_WORKSPACE_FILE_MAX_BYTES) - offset
		val length = minOf(NATIVE_WORKSPACE_FILE_CHUNK_BYTES.toLong(), remaining.coerceAtLeast(1L)).toInt()
		val chunk = reader(file.path, offset, length)
		currentCoroutineContext().ensureActive()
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
		val next = offset + chunk.data.size
		if (chunk.eof) {
			if (next != expectedSize) throw NativeApiException("invalid-response", null, "Workspace file ended before its declared size")
		} else if (chunk.data.size < length || next >= expectedSize) {
			throw NativeApiException("invalid-response", null, "Workspace file made invalid download progress")
		}
		output.write(chunk.data)
		offset = next
		onProgress(if (chunk.eof) 100 else (offset * 100 / expectedSize).toInt())
		if (chunk.eof) return
	}
}

/** Validate all remote chunks before asking Android to create a destination.
 * Only the unique, app-private staging file is ever removed. */
internal suspend fun downloadNativeWorkspaceFile(
	cacheDir: File,
	file: NativeWorkspaceFileEntry,
	reader: suspend (String, Long, Int) -> NativeWorkspaceFileChunk,
	onProgress: (Int) -> Unit,
	save: suspend (File) -> Boolean,
): Boolean {
	val staged = File.createTempFile("workspace-", ".part", cacheDir)
	try {
		staged.outputStream().use { writeNativeWorkspaceFile(file, reader, it, onProgress) }
		currentCoroutineContext().ensureActive()
		return save(staged)
	} finally {
		staged.delete()
	}
}

internal fun workspaceDownloadError(error: Exception): String = when ((error as? NativeApiException)?.code) {
	"workspace-file-too-large" -> "文件超过 32 MiB，暂不支持下载"
	"workspace-file-changed", "invalid-response" -> "文件已变化或数据不完整，请刷新后重试"
	"forbidden" -> "没有权限下载此文件"
	"not-found" -> "文件不存在，请刷新文件列表"
	"network-unavailable", "timeout", "upstream-timeout" -> "连接中断，请重新下载"
	"unauthenticated", "upstream-unauthorized" -> "登录已失效，请重新连接"
	else -> "下载失败，请检查连接、保存位置和可用空间"
}
