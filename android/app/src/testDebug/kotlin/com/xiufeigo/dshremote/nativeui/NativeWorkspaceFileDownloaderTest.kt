package com.xiufeigo.dshremote.nativeui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream

class NativeWorkspaceFileDownloaderTest {
	@get:Rule val temporary = TemporaryFolder()

	@Test fun `only complete validated bytes reach a chosen destination with progress`() = runBlocking {
		val data = ByteArray(2 * NATIVE_WORKSPACE_FILE_CHUNK_BYTES) { (it * 7).toByte() }
		val progress = mutableListOf<Int>()
		val saved = downloadNativeWorkspaceFile(temporary.root, file(0).copy(size = null), { _, offset, length ->
			val end = offset.toInt() + length
			NativeWorkspaceFileChunk(data.copyOfRange(offset.toInt(), end), offset, data.size.toLong(), end == data.size, VERSION)
		}, { progress += it }) { staged ->
			assertEquals(listOf(50, 100), progress)
			assertArrayEquals(data, staged.readBytes())
			true
		}
		assertTrue(saved)
		assertTrue(temporary.root.listFiles()!!.isEmpty())
	}

	@Test fun `changed file never opens the picker and releases the private staging file`() = runBlocking {
		val failure = runCatching {
			downloadNativeWorkspaceFile(temporary.root, file(300_000), { _, offset, length ->
				NativeWorkspaceFileChunk(ByteArray(length), offset, 300_000, offset > 0, if (offset == 0L) VERSION else OTHER_VERSION)
			}, {}) { error("opened picker too early") }
		}.exceptionOrNull()
		assertEquals("workspace-file-changed", (failure as? NativeApiException)?.code)
		assertTrue(temporary.root.listFiles()!!.isEmpty())
	}

	@Test fun `user cancellation cleans a partially transferred file`() = runBlocking {
		val waiting = CompletableDeferred<Unit>()
		val job = launch {
			downloadNativeWorkspaceFile(temporary.root, file(300_000), { _, offset, length ->
				if (offset == 0L) NativeWorkspaceFileChunk(ByteArray(length), 0, 300_000, false, VERSION)
				else {
					waiting.complete(Unit)
					awaitCancellation()
				}
			}, {}) { error("cancelled transfer was published") }
		}
		waiting.await()
		job.cancelAndJoin()
		assertTrue(temporary.root.listFiles()!!.isEmpty())
	}

	@Test fun `picker cancellation does not report success even for an empty file`() = runBlocking {
		val saved = downloadNativeWorkspaceFile(temporary.root, file(0), { _, _, _ ->
			NativeWorkspaceFileChunk(ByteArray(0), 0, 0, true, VERSION)
		}, { assertEquals(100, it) }) { false }
		assertFalse(saved)
		assertTrue(temporary.root.listFiles()!!.isEmpty())
	}

	@Test fun `cancelling a suspended chunk aborts the underlying call`() = runBlocking {
		val started = CompletableDeferred<Unit>()
		val delegate = OkHttpClient().newCall(Request.Builder().url("https://example.invalid/").build())
		val blocked = object : Call by delegate {
			override fun enqueue(responseCallback: Callback) { started.complete(Unit) }
		}
		val job = launch { blocked.readWorkspaceChunk { error("no response") } }
		started.await()
		job.cancelAndJoin()
		assertTrue(delegate.isCanceled())
	}

	@Test fun `preview downloads learn size on first chunk and reject oversize before writing`(): Unit = runBlocking {
		val output = ByteArrayOutputStream()
		val preview = file(1).copy(size = null)
		writeNativeWorkspaceFile(preview, { _, _, _ -> NativeWorkspaceFileChunk(byteArrayOf(1), 0, 1, true, VERSION) }, output)
		assertThrows(NativeApiException::class.java) {
			runBlocking {
				writeNativeWorkspaceFile(preview, { _, _, _ ->
					NativeWorkspaceFileChunk(byteArrayOf(2), 0, NATIVE_WORKSPACE_FILE_MAX_BYTES + 1, false, VERSION)
				}, output)
			}
		}
		assertArrayEquals(byteArrayOf(1), output.toByteArray())
	}
	@Test
	fun `writes exact binary across bounded chunks`(): Unit = runBlocking {
		val bytes = ByteArray(300_000) { index -> (index * 31 + 7).toByte() }
		val calls = mutableListOf<Long>()
		val output = ByteArrayOutputStream()
		writeNativeWorkspaceFile(file(bytes.size.toLong()), { _, offset, length ->
			calls += offset
			val end = minOf(bytes.size.toLong(), offset + length).toInt()
			NativeWorkspaceFileChunk(bytes.copyOfRange(offset.toInt(), end), offset, bytes.size.toLong(), end == bytes.size, VERSION)
		}, output)
		assertArrayEquals(bytes, output.toByteArray())
		assertEquals(listOf(0L, 262_144L), calls)
	}

	@Test
	fun `writes an empty file with one validated read`(): Unit = runBlocking {
		val output = ByteArrayOutputStream()
		writeNativeWorkspaceFile(file(0), { _, offset, length ->
			assertEquals(0L, offset)
			assertEquals(1, length)
			NativeWorkspaceFileChunk(ByteArray(0), 0, 0, true, VERSION)
		}, output)
		assertEquals(0, output.size())
	}

	@Test
	fun `rejects a version change without retrying`(): Unit = runBlocking {
		val bytes = ByteArray(300_000) { it.toByte() }
		var calls = 0
		val output = ByteArrayOutputStream()
		val error = assertThrows(NativeApiException::class.java) {
			runBlocking {
				writeNativeWorkspaceFile(file(bytes.size.toLong()), { _, offset, length ->
					calls += 1
					val end = minOf(bytes.size.toLong(), offset + length).toInt()
					NativeWorkspaceFileChunk(bytes.copyOfRange(offset.toInt(), end), offset, bytes.size.toLong(), end == bytes.size, if (calls == 1) VERSION else OTHER_VERSION)
				}, output)
			}
		}
		assertEquals("workspace-file-changed", error.code)
		assertEquals(2, calls)
		assertEquals(262_144, output.size())
	}

	@Test
	fun `rejects invalid progress and files over the bounded limit`(): Unit = runBlocking {
		val output = ByteArrayOutputStream()
		assertThrows(NativeApiException::class.java) {
			runBlocking {
				writeNativeWorkspaceFile(file(11), { _, offset, _ ->
					NativeWorkspaceFileChunk(ByteArray(1), offset, 11, false, VERSION)
				}, output)
			}
		}
		assertThrows(NativeApiException::class.java) {
			runBlocking {
				writeNativeWorkspaceFile(file(NATIVE_WORKSPACE_FILE_MAX_BYTES + 1), { _, _, _ ->
					throw AssertionError("Oversized file must not reach the network")
				}, ByteArrayOutputStream())
			}
		}
	}

	private fun file(size: Long) = NativeWorkspaceFileEntry("sample.bin", "/workspace/sample.bin", "file", size)

	private companion object {
		const val VERSION = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		const val OTHER_VERSION = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
	}
}
