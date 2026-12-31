package top.d1studio.dshremote.nativeui

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream

class NativeWorkspaceFileDownloaderTest {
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
