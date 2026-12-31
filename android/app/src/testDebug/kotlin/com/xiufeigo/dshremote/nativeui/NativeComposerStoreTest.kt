package com.xiufeigo.dshremote.nativeui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.UUID

class NativeComposerStoreTest {
	@get:Rule
	val temporary = TemporaryFolder()

	@Test
	fun `round trips draft attachments pending request and binary private copy`() {
		val store = NativeComposerStore(temporary.root)
		val attachmentId = UUID.randomUUID().toString()
		val receiptId = UUID.randomUUID().toString()
		val requestId = UUID.randomUUID().toString()
		val bytes = byteArrayOf(0, 1, 2, -1, -2, 10, 13)
		assertEquals(bytes.size.toLong(), store.importAttachment(SESSION_ID, attachmentId, ByteArrayInputStream(bytes)))
		assertArrayEquals(bytes, store.attachmentFile(SESSION_ID, attachmentId).readBytes())
		val state = NativePersistedComposer(
			draft = "Persistent draft\nwith unicode 你好",
			attachments = listOf(NativeDraftAttachment(
				id = attachmentId, name = "notes.bin", bytes = bytes.size.toLong(), status = "ready",
				receiptId = receiptId, attachmentId = "host-attachment",
			)),
			pendingPrompt = NativePendingPrompt(requestId, "unknown"),
		)
		store.save(SESSION_ID, state)
		// A second save exercises rename-over-existing and must not lose the previous state.
		store.save(SESSION_ID, state)
		assertEquals(state, store.load(SESSION_ID))
		val files = temporary.root.walkTopDown().filter { it.isFile }.toList()
		assertTrue(files.none { SESSION_ID in it.path })
		val json = files.first { it.name == "composer-v1.json" }.readText()
		assertFalse(json.contains("dr_device_"))
		assertFalse(json.contains("content://"))
		store.removeAttachmentBytes(SESSION_ID, attachmentId)
		assertFalse(store.attachmentFile(SESSION_ID, attachmentId).exists())
	}

	@Test
	fun `restart recovers sending and uploading as unknown without resending`() {
		val store = NativeComposerStore(temporary.root)
		val attachmentId = UUID.randomUUID().toString()
		val requestId = UUID.randomUUID().toString()
		store.importAttachment(SESSION_ID, attachmentId, ByteArrayInputStream(byteArrayOf(1, 2, 3)))
		store.save(SESSION_ID, NativePersistedComposer(
			draft = "in flight",
			attachments = listOf(NativeDraftAttachment(attachmentId, "in-flight.txt", 3, status = "uploading")),
			pendingPrompt = NativePendingPrompt(requestId, "sending"),
		))
		val recovered = NativeComposerStore(temporary.root).load(SESSION_ID)
		assertEquals("unknown", recovered.pendingPrompt?.state)
		assertEquals(requestId, recovered.pendingPrompt?.requestId)
		assertEquals("unknown", recovered.attachments.single().status)
		assertEquals("in flight", recovered.draft)
		// Recovery persists the safe state; another process start does not resurrect sending.
		assertEquals("unknown", NativeComposerStore(temporary.root).load(SESSION_ID).pendingPrompt?.state)
	}

	@Test
	fun `accepted clear has no draft attachment or pending outbox record`() {
		val store = NativeComposerStore(temporary.root)
		val attachmentId = UUID.randomUUID().toString()
		store.save(SESSION_ID, NativePersistedComposer(
			draft = "accepted",
			attachments = listOf(NativeDraftAttachment(attachmentId, "done.txt", 0, status = "ready", receiptId = UUID.randomUUID().toString())),
			pendingPrompt = NativePendingPrompt(UUID.randomUUID().toString(), "sending"),
		))
		store.save(SESSION_ID, NativePersistedComposer())
		val cleared = store.load(SESSION_ID)
		assertEquals("", cleared.draft)
		assertTrue(cleared.attachments.isEmpty())
		assertNull(cleared.pendingPrompt)
	}

	@Test
	fun `corrupt state is reported and never silently overwritten`() {
		val store = NativeComposerStore(temporary.root)
		store.save(SESSION_ID, NativePersistedComposer(draft = "preserve me"))
		val stateFile = temporary.root.walkTopDown().first { it.isFile && it.name == "composer-v1.json" }
		stateFile.writeText("{corrupt")
		var failure: Throwable? = null
		try {
			NativeComposerStore(temporary.root).load(SESSION_ID)
		} catch (error: Throwable) {
			failure = error
		}
		assertTrue(failure is Exception)
		assertEquals("{corrupt", stateFile.readText())
	}

	private companion object {
		const val SESSION_ID = "session-one"
	}
}
