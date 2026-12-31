package top.d1studio.dshremote.nativeui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeTimelineRecoveryTest {
	private val snapshot = NativeTimelineSnapshot("s", 4, false, emptyList(), 0, 0, 0)
	private val live = NativeTimelineUiState(
		snapshot = snapshot, liveConnected = true, draft = "unsent",
		capabilities = DshDirectWireParser.directHello(),
	)

	@Test fun `silent opening is bounded even with unrelated mux traffic and releases the transport`() = runBlocking {
		var closed = false
		val failure = runCatching {
			withTimeout(2_000) {
				flow<NativeTimelineEvent> {
					try {
						while (true) {
							emit(NativeControlsInvalidate("s", false, null))
							delay(5)
						}
					} finally {
						closed = true
					}
				}.collectTimeline(40) {}
			}
		}.exceptionOrNull()
		assertEquals("timeout", (failure as? NativeApiException)?.code)
		assertTrue(closed)
	}

	@Test fun `direct and BFF snapshots both disarm the deadline during idle time`() = runBlocking {
		for (opening in listOf(NativeTimelineBootstrapEvent("s", snapshot), NativeTimelineSnapshotEvent(snapshot))) {
			val seen = mutableListOf<NativeTimelineEvent>()
			flow {
				emit(opening)
				delay(60)
				emit(NativeControlsInvalidate("s", false, null))
			}.collectTimeline(20) { seen += it }
			assertEquals(2, seen.size)
		}
	}

	@Test fun `cancelling an old subscription releases the socket without a spurious timeout`() = runBlocking {
		val started = CompletableDeferred<Unit>()
		var closed = false
		val job = launch {
			flow<NativeTimelineEvent> {
				try {
					started.complete(Unit)
					awaitCancellation()
				} finally {
					closed = true
				}
			}.collectTimeline {}
		}
		started.await()
		job.cancelAndJoin()
		assertTrue(closed)
	}

	@Test fun `first failure ends the spinner and exposes retry instead of an empty chat`() {
		val state = NativeTimelineUiState(isLoading = true).afterStreamFailure("network-unavailable")
		assertFalse(state.isLoading)
		assertFalse(state.liveConnected)
		assertNotNull(state.errorMessage)
		assertTrue(state.shouldResumeTimeline(false, 1))
	}

	@Test fun `transient disconnect retains existing messages and composer`() {
		val state = live.copy(isRefreshing = true).afterStreamFailure("timeout")
		assertFalse(state.isRefreshing)
		assertSame(snapshot, state.snapshot)
		assertEquals("unsent", state.draft)
		assertNull(state.errorMessage)
		assertTrue(state.shouldResumeTimeline(false, 1))
	}

	@Test fun `foreground recovery respects intentional security stops`() {
		for (code in listOf("certificate-untrusted", "unauthenticated")) {
			val failed = NativeTimelineUiState(isLoading = true).afterStreamFailure(code)
			assertFalse(failed.isLoading)
			assertEquals(code, failed.errorCode)
			assertFalse(failed.shouldResumeTimeline(true, 60_000))
		}
	}

	@Test fun `short healthy resumes are cheap but a lost tunnel or stale idle session reconnects`() {
		assertFalse(live.shouldResumeTimeline(false, 100))
		assertTrue(live.shouldResumeTimeline(true, 100))
		assertTrue(live.shouldResumeTimeline(false, 30_000))
		assertFalse(live.copy(sessionActivity = "running").shouldResumeTimeline(false, 30_000))
		assertTrue(live.copy(showingCachedReadModel = true).shouldResumeTimeline(false, 100))
	}
}
