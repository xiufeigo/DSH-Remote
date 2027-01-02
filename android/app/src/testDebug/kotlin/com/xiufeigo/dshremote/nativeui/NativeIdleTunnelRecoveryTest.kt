package com.xiufeigo.dshremote.nativeui

import android.content.SharedPreferences
import com.xiufeigo.dshremote.CertPin
import com.xiufeigo.dshremote.ProfileStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class NativeIdleTunnelRecoveryTest {
	@get:Rule
	val tempFolder = TemporaryFolder()

	private val mainExecutor = Executors.newSingleThreadExecutor()
	private val ioExecutor = Executors.newCachedThreadPool()
	private val mainDispatcher = mainExecutor.asCoroutineDispatcher()
	private val ioDispatcher = ioExecutor.asCoroutineDispatcher()

	private lateinit var prefs: InMemoryPrefs
	private lateinit var bridge: ControllableTunnelBridge
	private lateinit var controller: NativeConnectionController
	private lateinit var vmScope: CoroutineScope
	private lateinit var dummyServer: ServerSocket

	@Before
	fun setUp() {
		dummyServer = ServerSocket(0)
		prefs = InMemoryPrefs()
		bridge = ControllableTunnelBridge(openPort = dummyServer.localPort)
		controller = NativeConnectionController(
			appContext = null,
			prefs = prefs,
			mainDispatcher = mainDispatcher,
			ioDispatcher = ioDispatcher,
			cookieBridge = NoOpCookieBridge,
			tunnelBridge = bridge,
		)
		vmScope = CoroutineScope(SupervisorJob() + mainDispatcher)
	}

	@After
	fun tearDown() {
		vmScope.cancel()
		controller.dispose()
		try { dummyServer.close() } catch (_: Exception) {}
		mainExecutor.shutdownNow()
		ioExecutor.shutdownNow()
	}

	private fun seedTunnelProfile(bindPort: Int = dummyServer.localPort): ProfileStore.Profile {
		val profile = ProfileStore.newProfile().apply {
			name = "213"
			serverAddr = "127.0.0.1"
			serverPort = 7180
			tunnelName = "bigfatdog"
			authToken = "tok"
			secretKey = "sec"
			strategy = "p2p"
			this.bindPort = bindPort
		}
		ProfileStore.upsert(prefs, profile)
		ProfileStore.setActiveId(prefs, profile.id)
		val fp = "a".repeat(64)
		prefs.edit()
			.putString(CertPin.profileKey(profile.id), fp)
			.putString("native_device_cookie_tunnel_${profile.id}", "dr_device_test=abc")
			.commit()
		return profile
	}

	private fun summary(id: String) = NativeSessionSummary(
		id = id,
		title = "Title $id",
		updatedAt = "2027-01-02T17:00:00Z",
		cwd = "/work/$id",
		agentAvailable = true,
		running = false,
		blank = false,
		formatStatus = "ok",
	)

	private suspend fun waitUntil(timeoutMs: Long = 2_000L, predicate: () -> Boolean): Boolean {
		val deadline = System.currentTimeMillis() + timeoutMs
		while (System.currentTimeMillis() < deadline) {
			if (predicate()) return true
			delay(20L)
		}
		return predicate()
	}

	private fun connectControllerReady(profile: ProfileStore.Profile): NativeConnectionConfig {
		bridge.running = true
		bridge.visitorReady = true
		controller.connectProfile(profile)
		val becameReady = runBlocking {
			waitUntil(2_000L) { controller.state.value is NativeConnectionUiState.Ready }
		}
		assertTrue("Expected controller to enter Ready state", becameReady)
		return (controller.state.value as NativeConnectionUiState.Ready).config
	}

	@Test
	fun `idle tunnel drop triggers automatic tunnel restart and session recovery without user action or app kill`() = runBlocking {
		val profile = seedTunnelProfile()
		val readyCfg = connectControllerReady(profile)
		val api = FakeSessionApi {
			if (!bridge.running) throw NativeApiException("network-unavailable", null, "tunnel down")
			NativeSessionSnapshot(DshDirectWireParser.directHello(), listOf(summary("s-recovered")))
		}
		val vm = NativeSessionsViewModel(
			api = api,
			startPaused = true,
			onRequestTunnelRepair = { controller.repairTunnelIfNeeded(readyCfg) },
			autoReconnectBaseDelayMs = 40L,
			injectedScope = vmScope,
		)
		// Simulate OS reclaiming TunnelService while app stays open on screen.
		bridge.running = false
		bridge.visitorReady = false
		val syncsBefore = bridge.syncCalls.get()

		vm.refresh()
		val recovered = waitUntil(2_500L) {
			bridge.running &&
				bridge.syncCalls.get() > syncsBefore &&
				vm.state.value.errorCode == null &&
				vm.state.value.sessions.any { it.id == "s-recovered" }
		}
		assertTrue(
			"Expected idle tunnel drop to auto-restart tunnel and reload sessions (running=${bridge.running}, syncs=${bridge.syncCalls.get()}, err=${vm.state.value.errorCode}, sessions=${vm.state.value.sessions.map { it.id }})",
			recovered,
		)
	}

	@Test
	fun `long background resume refreshes sessions even when tunnel listener was still open at wakeup`() = runBlocking {
		val current = mutableListOf(summary("s1"))
		val api = FakeSessionApi {
			NativeSessionSnapshot(DshDirectWireParser.directHello(), current.toList())
		}
		val vm = NativeSessionsViewModel(
			api = api,
			startPaused = true,
			autoReconnectBaseDelayMs = 40L,
			injectedScope = vmScope,
		)
		vm.refresh()
		assertTrue(waitUntil { vm.state.value.sessions.map { it.id } == listOf("s1") })
		val callsAfterInitial = api.loadSnapshotCalls.get()

		current.add(summary("s2"))
		vm.resumeSessions(tunnelRestarted = false, backgroundMs = 60_000L)
		val refreshed = waitUntil(1_500L) {
			api.loadSnapshotCalls.get() > callsAfterInitial &&
				vm.state.value.sessions.map { it.id } == listOf("s1", "s2")
		}
		assertTrue(
			"Expected resumeSessions(false, 60_000L) to refresh stale sessions (calls=${api.loadSnapshotCalls.get()}, sessions=${vm.state.value.sessions.map { it.id }})",
			refreshed,
		)
	}

	@Test
	fun `recoverForeground restarts tunnel when visitor lost upstream heartbeat or stored bindPort was cleared`() = runBlocking {
		// Case 1: TunnelService process alive & local port open, but visitor lost heartbeat upstream.
		val profile = seedTunnelProfile()
		connectControllerReady(profile)
		val syncsBefore = bridge.syncCalls.get()
		bridge.running = true
		bridge.visitorReady = false
		bridge.reportUnhealthyWhenVisitorDown = true

		var callbackRestarted: Boolean? = null
		controller.recoverForeground { restarted -> callbackRestarted = restarted }
		val restartedOnUnhealthy = waitUntil(1_500L) {
			callbackRestarted == true && bridge.repairSyncCalls.get() > 0 && bridge.syncCalls.get() > syncsBefore
		}
		assertTrue(
			"Expected recoverForeground to repair unhealthy visitor (callback=$callbackRestarted, repairSyncs=${bridge.repairSyncCalls.get()}, syncs=${bridge.syncCalls.get()})",
			restartedOnUnhealthy,
		)

		// Case 2: Profile bindPort cleared to 0 while Activity stayed Ready.
		val cleared = profile.apply { bindPort = 0 }
		ProfileStore.upsert(prefs, cleared)
		val syncsBeforeCleared = bridge.syncCalls.get()
		bridge.running = false
		bridge.visitorReady = false
		controller.recoverForeground {}
		val reconnectedOnClearedPort = waitUntil(1_500L) {
			bridge.syncCalls.get() > syncsBeforeCleared && bridge.running
		}
		assertTrue(
			"Expected recoverForeground to reconnect instead of bailing out when profile.bindPort=0 (syncs=${bridge.syncCalls.get()}, running=${bridge.running})",
			reconnectedOnClearedPort,
		)
	}

	@Test
	fun `long background sleep reconnects running timeline and stream failure triggers tunnel repair`() = runBlocking {
		val snapshot = NativeTimelineSnapshot("s", 4, false, emptyList(), 0, 0, 0)
		val live = NativeTimelineUiState(
			snapshot = snapshot,
			liveConnected = true,
			sessionActivity = "running",
			capabilities = DshDirectWireParser.directHello(),
		)
		assertFalse(live.shouldResumeTimeline(false, 30_000L))
		assertTrue(
			"Expected running timeline to reconnect after >= 120s sleep",
			live.shouldResumeTimeline(false, 120_000L),
		)

		val repairCalls = AtomicInteger(0)
		val timelineApi = FakeTimelineApi(
			streamFactory = {
				flow {
					throw NativeApiException("network-unavailable", null, "stream dropped")
				}
			},
		)
		val vm = NativeTimelineViewModel(
			api = timelineApi,
			sessionId = "s-test",
			composerStore = NativeComposerStore(tempFolder.newFolder("composer")),
			onRequestTunnelRepair = {
				repairCalls.incrementAndGet()
				true
			},
			injectedScope = vmScope,
		)
		vm.refresh()
		val repaired = waitUntil(1_500L) { repairCalls.get() > 0 }
		assertTrue("Expected streamEvents network-unavailable failure to call onRequestTunnelRepair", repaired)
	}

	private class FakeSessionApi(
		private val onLoadSnapshot: suspend () -> NativeSessionSnapshot,
	) : NativeSessionApi {
		val loadSnapshotCalls = AtomicInteger(0)
		override suspend fun loadSnapshot(): NativeSessionSnapshot {
			loadSnapshotCalls.incrementAndGet()
			return onLoadSnapshot()
		}
		override suspend fun listDirectories(path: String?): NativeDirectoryListing =
			throw UnsupportedOperationException()
		override suspend fun createSession(cwd: String): NativeMutationReceipt =
			throw UnsupportedOperationException()
		override suspend fun loadHostSettingsDirectory(): NativeHostSettingsDirectory =
			throw UnsupportedOperationException()
		override suspend fun loadHostSettingsDetail(ns: String): NativeHostSettingsDetail =
			throw UnsupportedOperationException()
		override suspend fun mutateHostSetting(ns: String, path: List<String>, valueJson: String, expectedRevision: Long): NativeHostSettingsDetail =
			throw UnsupportedOperationException()
	}

	private class FakeTimelineApi(
		private val streamFactory: () -> Flow<NativeTimelineEvent>,
	) : NativeTimelineApi {
		override suspend fun loadCapabilities(): NativeHello = DshDirectWireParser.directHello()
		override suspend fun loadTimeline(sessionId: String): NativeTimelineSnapshot =
			NativeTimelineSnapshot(sessionId, 0, false, emptyList(), 0, 0, 0)
		override suspend fun loadHistory(sessionId: String, beforeSeq: Long, throughSeq: Long): NativeTimelineSnapshot =
			loadTimeline(sessionId)
		override suspend fun loadControls(sessionId: String): NativeSessionControls =
			throw UnsupportedOperationException()
		override suspend fun selectModel(sessionId: String, selection: NativeModelSelection): NativeModelMutationReceipt =
			throw UnsupportedOperationException()
		override suspend fun selectPermission(sessionId: String, preset: String, dangerConfirmed: Boolean): NativePermissionMutationReceipt =
			throw UnsupportedOperationException()
		override suspend fun sendPrompt(sessionId: String, text: String, clientRequestId: String, attachmentReceiptIds: List<String>): NativeMutationReceipt =
			throw UnsupportedOperationException()
		override suspend fun uploadAttachment(sessionId: String, file: File, name: String, imageMediaType: String?): NativeAttachmentUploadReceipt =
			throw UnsupportedOperationException()
		override suspend fun loadImage(sessionId: String, attachment: NativeTimelineAttachment): ByteArray =
			throw UnsupportedOperationException()
		override suspend fun listWorkspaceFiles(sessionId: String, path: String?): NativeWorkspaceFileListing =
			throw UnsupportedOperationException()
		override suspend fun readWorkspaceFile(sessionId: String, path: String, offset: Long, length: Int): NativeWorkspaceFileChunk =
			throw UnsupportedOperationException()
		override suspend fun cancel(sessionId: String): NativeMutationReceipt =
			throw UnsupportedOperationException()
		override suspend fun answerApproval(request: NativeApprovalRequest, decision: String): NativeInteractionReceipt =
			throw UnsupportedOperationException()
		override suspend fun answerQuestions(request: NativeQuestionRequest, answers: List<NativeQuestionAnswer>): NativeInteractionReceipt =
			throw UnsupportedOperationException()
		override fun streamEvents(sessionId: String): Flow<NativeTimelineEvent> = streamFactory()
	}

	private object NoOpCookieBridge : NativeCookieBridge {
		override fun readCookieHeader(baseUrl: HttpUrl): String = ""
		override fun writeSetCookies(baseUrl: HttpUrl, setCookies: List<String>) {}
		override fun clearDeviceCookies(baseUrl: HttpUrl) {}
		override fun flush() {}
	}

	private class ControllableTunnelBridge(private val openPort: Int) : NativeTunnelBridge {
		@Volatile var running = false
		@Volatile var visitorReady = false
		@Volatile var reportUnhealthyWhenVisitorDown = false
		val syncCalls = AtomicInteger(0)
		val repairSyncCalls = AtomicInteger(0)
		@Volatile var stopGen = 0

		override fun startAndRequestSync(): Int = startAndRequestSync(false)
		override fun startAndRequestSync(repairUnhealthy: Boolean): Int {
			if (repairUnhealthy) repairSyncCalls.incrementAndGet()
			running = true
			visitorReady = true
			return syncCalls.incrementAndGet()
		}
		override fun awaitSync(token: Int, timeoutMs: Long): Boolean = true
		override fun stop() {
			running = false
			visitorReady = false
		}
		override fun isRunning(): Boolean = running
		override fun isVisitorReady(): Boolean = visitorReady
		override fun isTunnelHealthy(port: Int): Boolean =
			if (reportUnhealthyWhenVisitorDown) running && visitorReady
			else running && (visitorReady || isLoopbackOpen(port))
		override fun setNativeSessionAttached(attached: Boolean) {}
		override fun userStopGeneration(): Int = stopGen
		override fun isLoopbackOpen(port: Int): Boolean = running && port == openPort
	}

	private class InMemoryPrefs : SharedPreferences {
		private val map = ConcurrentHashMap<String, Any?>()
		private val listeners = ConcurrentHashMap.newKeySet<SharedPreferences.OnSharedPreferenceChangeListener>()

		override fun getAll(): MutableMap<String, *> = HashMap(map)
		override fun getString(key: String, defValue: String?): String? = map[key] as? String ?: defValue
		@Suppress("UNCHECKED_CAST")
		override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
			(map[key] as? Set<String>)?.toMutableSet() ?: defValues
		override fun getInt(key: String, defValue: Int): Int = map[key] as? Int ?: defValue
		override fun getLong(key: String, defValue: Long): Long = map[key] as? Long ?: defValue
		override fun getFloat(key: String, defValue: Float): Float = map[key] as? Float ?: defValue
		override fun getBoolean(key: String, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
		override fun contains(key: String): Boolean = map.containsKey(key)
		override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
			listeners.add(listener)
		}
		override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
			listeners.remove(listener)
		}
		override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
			private val staged = LinkedHashMap<String, Any?>()
			private var clear = false
			override fun putString(key: String, value: String?) = apply { staged[key] = value }
			override fun putStringSet(key: String, values: MutableSet<String>?) = apply { staged[key] = values?.toSet() }
			override fun putInt(key: String, value: Int) = apply { staged[key] = value }
			override fun putLong(key: String, value: Long) = apply { staged[key] = value }
			override fun putFloat(key: String, value: Float) = apply { staged[key] = value }
			override fun putBoolean(key: String, value: Boolean) = apply { staged[key] = value }
			override fun remove(key: String) = apply { staged[key] = null }
			override fun clear() = apply { clear = true }
			override fun commit(): Boolean {
				val changed = ArrayList<String>()
				if (clear) {
					changed.addAll(map.keys)
					map.clear()
				}
				for ((k, v) in staged) {
					if (v == null) map.remove(k) else map[k] = v
					changed.add(k)
				}
				for (l in listeners) for (k in changed) l.onSharedPreferenceChanged(this@InMemoryPrefs, k)
				return true
			}
			override fun apply() {
				commit()
			}
		}
	}
}
