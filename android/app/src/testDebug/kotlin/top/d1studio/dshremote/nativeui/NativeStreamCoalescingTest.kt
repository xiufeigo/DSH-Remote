package top.d1studio.dshremote.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeStreamCoalescingTest {
	private fun entryEvent(
		id: String,
		seq: Long,
		text: String,
		op: String = "replace",
		startSeq: Long? = seq,
		endSeq: Long? = seq,
	) = NativeTimelineEntryEvent(
		sessionId = "s1",
		operation = op,
		replaceStartSeq = if (op == "replace") startSeq else null,
		replaceEndSeq = if (op == "replace") endSeq else null,
		entry = NativeTimelineMessage(
			id = id,
			seq = seq,
			role = "assistant",
			timestamp = 1_800_000_000_000L + seq,
			status = "running",
			text = text,
			textTruncated = false,
		),
	)

	@Test
	fun `coalesces rapid replace ticks and always preserves final tick on flush`() {
		val coalescer = NativeReplaceCoalescer(windowMs = 64L, minDelayMs = 16L)

		val d1 = coalescer.onEntry(entryEvent("tail", 10, "tick-1"), nowMs = 1_000L)
		assertEquals("tick-1", d1.toApplyNow?.entry?.text)
		assertNull(d1.scheduleDelayMs)

		val d2 = coalescer.onEntry(entryEvent("tail", 10, "tick-2"), nowMs = 1_020L)
		assertNull(d2.toApplyNow)
		assertNotNull(d2.scheduleDelayMs)

		val d3 = coalescer.onEntry(entryEvent("tail", 10, "tick-3"), nowMs = 1_040L)
		assertNull(d3.toApplyNow)
		assertTrue((d3.scheduleDelayMs ?: 0L) >= 16L)

		val flushed = coalescer.flushDue(nowMs = 1_064L)
		assertEquals("tick-3", flushed?.entry?.text)
		assertNull(coalescer.flushDue(nowMs = 1_080L))
	}

	@Test
	fun `flushes pending replace immediately before append or slot switch`() {
		val coalescer = NativeReplaceCoalescer(windowMs = 64L)
		coalescer.onEntry(entryEvent("a", 1, "a-1"), nowMs = 100L)
		coalescer.onEntry(entryEvent("a", 1, "a-2"), nowMs = 120L)

		// Switching to a different replace slot flushes a-2 before applying b-1.
		val switchDecision = coalescer.onEntry(entryEvent("b", 2, "b-1"), nowMs = 130L)
		assertEquals("a-2", switchDecision.toFlushNow?.entry?.text)
		assertEquals("b-1", switchDecision.toApplyNow?.entry?.text)

		// Non-replace append flushes pending replace cleanly.
		coalescer.onEntry(entryEvent("b", 2, "b-2"), nowMs = 140L)
		val appendDecision = coalescer.onEntry(entryEvent("c", 3, "c-1", op = "append"), nowMs = 150L)
		assertEquals("b-2", appendDecision.toFlushNow?.entry?.text)
		assertEquals("c-1", appendDecision.toApplyNow?.entry?.text)
	}

	@Test
	fun `clear drops buffered state cleanly`() {
		val coalescer = NativeReplaceCoalescer(windowMs = 64L)
		coalescer.onEntry(entryEvent("a", 1, "a-1"), nowMs = 100L)
		coalescer.onEntry(entryEvent("a", 1, "a-2"), nowMs = 110L)
		coalescer.clear()
		assertNull(coalescer.flushDue(nowMs = 120L))
		val after = coalescer.onEntry(entryEvent("a", 1, "a-3"), nowMs = 125L)
		assertEquals("a-3", after.toApplyNow?.entry?.text)
	}
}
