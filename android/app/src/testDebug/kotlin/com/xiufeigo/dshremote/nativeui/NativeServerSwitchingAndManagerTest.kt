package com.xiufeigo.dshremote.nativeui

import android.content.SharedPreferences
import com.xiufeigo.dshremote.CertPin
import com.xiufeigo.dshremote.ProfileStore
import com.xiufeigo.dshremote.TunnelPath
import com.xiufeigo.dshremote.VisitorConfig
import com.xiufeigo.dshremote.VisitorFleet
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket

class NativeServerSwitchingAndManagerTest {
	@get:Rule
	val tempFolder = TemporaryFolder()

	private val mainExecutor = Executors.newSingleThreadExecutor()
	private val ioExecutor = Executors.newCachedThreadPool()
	private val mainDispatcher = mainExecutor.asCoroutineDispatcher()
	private val ioDispatcher = ioExecutor.asCoroutineDispatcher()

	private lateinit var gatewayA: MockGateway
	private lateinit var gatewayB: MockGateway
	private lateinit var pairOnlyDirect: MockGateway
	private lateinit var prefs: FakeSharedPreferences
	private lateinit var cookies: HostScopedAsyncCookieBridge
	private lateinit var tunnelBridge: FakeTunnelBridge
	private lateinit var controller: NativeConnectionController

	@Before
	fun setUp() {
		TunnelPath.resetStickyForTest()
		prefs = FakeSharedPreferences()
		cookies = HostScopedAsyncCookieBridge()
		tunnelBridge = FakeTunnelBridge()
		controller = NativeConnectionController(
			appContext = null,
			prefs = prefs,
			mainDispatcher = mainDispatcher,
			ioDispatcher = ioDispatcher,
			cookieBridge = cookies,
			tunnelBridge = tunnelBridge,
		)
	}

	@After
	fun tearDown() {
		controller.dispose()
		if (::gatewayA.isInitialized) gatewayA.stop()
		if (::gatewayB.isInitialized) gatewayB.stop()
		if (::pairOnlyDirect.isInitialized) pairOnlyDirect.stop()
		cookies.shutdown()
		mainExecutor.shutdownNow()
		ioExecutor.shutdownNow()
		TunnelPath.resetStickyForTest()
	}

	@Test
	fun `switching between two same-frps tunnel servers with distinct instance cookies loads both sessions`() = runBlocking {
		gatewayA = startMockGateway(
			port = findFreeFleetPort(16290),
			cookieName = "dr_device_instanceA1111",
			visitorSecret = "secret-a",
			sessionId = "session-from-A",
			pairOnly = false,
		)
		gatewayB = startMockGateway(
			port = findFreeFleetPort(gatewayA.port + 1),
			cookieName = "dr_device_instanceB2222",
			visitorSecret = "secret-b",
			sessionId = "session-from-B",
			pairOnly = false,
		)

		val profileA = makeTunnelProfile("prof-a", "主机A", "frps.shared.example", gatewayA.port, "secret-a", gatewayA.fingerprintSha256)
		val profileB = makeTunnelProfile("prof-b", "铭凡", "frps.shared.example", gatewayB.port, "secret-b", gatewayB.fingerprintSha256)
		ProfileStore.saveAll(prefs, listOf(profileA, profileB))

		// Connect A
		controller.connectProfile(profileA)
		val readyA = awaitReady()
		val snapA = DshDirectSessionApi(readyA.config).loadSnapshot()
		assertEquals(listOf("session-from-A"), snapA.sessions.map { it.id })
		assertEquals(1, gatewayA.loginHits.get())

		// Allow Chromium's async cookie write from A to settle so B sees A's cookie on 127.0.0.1!
		cookies.awaitPendingWrites()

		// Switch to B on the same frps (127.0.0.1:<portB>)
		controller.connectProfile(profileB)
		val readyB = awaitReady()
		assertEquals("铭凡", readyB.target?.name)
		val snapB = DshDirectSessionApi(readyB.config).loadSnapshot()
		assertEquals(listOf("session-from-B"), snapB.sessions.map { it.id })
		assertEquals(1, gatewayB.loginHits.get())

		// Switch back to A: A's cookie must still be valid without wiping sibling cookies.
		cookies.awaitPendingWrites()
		controller.connectProfile(profileA)
		val readyAAgain = awaitReady()
		val snapAAgain = DshDirectSessionApi(readyAAgain.config).loadSnapshot()
		assertEquals(listOf("session-from-A"), snapAAgain.sessions.map { it.id })
		assertEquals("Sibling login cookie must be preserved across switch-back", 1, gatewayA.loginHits.get())
	}

	@Test
	fun `switching between legacy gateways sharing dr_device cookie name re-exchanges secret cleanly`() = runBlocking {
		gatewayA = startMockGateway(
			port = findFreeFleetPort(16295),
			cookieName = "dr_device",
			visitorSecret = "legacy-secret-a",
			sessionId = "legacy-session-A",
			pairOnly = false,
		)
		gatewayB = startMockGateway(
			port = findFreeFleetPort(gatewayA.port + 1),
			cookieName = "dr_device",
			visitorSecret = "legacy-secret-b",
			sessionId = "legacy-session-B",
			pairOnly = false,
		)

		val profileA = makeTunnelProfile("leg-a", "旧网关A", "frps.shared.example", gatewayA.port, "legacy-secret-a", gatewayA.fingerprintSha256)
		val profileB = makeTunnelProfile("leg-b", "旧网关B", "frps.shared.example", gatewayB.port, "legacy-secret-b", gatewayB.fingerprintSha256)
		ProfileStore.saveAll(prefs, listOf(profileA, profileB))

		controller.connectProfile(profileA)
		assertEquals(listOf("legacy-session-A"), DshDirectSessionApi(awaitReady().config).loadSnapshot().sessions.map { it.id })
		cookies.awaitPendingWrites()

		controller.connectProfile(profileB)
		assertEquals(listOf("legacy-session-B"), DshDirectSessionApi(awaitReady().config).loadSnapshot().sessions.map { it.id })
		cookies.awaitPendingWrites()

		controller.connectProfile(profileA)
		assertEquals(listOf("legacy-session-A"), DshDirectSessionApi(awaitReady().config).loadSnapshot().sessions.map { it.id })
	}

	@Test
	fun `same-frps sticky relay context and fleet toml remain stable when switching sibling servers`() {
		val profileA = makeTunnelProfile("sf-a", "主机A", "frps.shared.example", 18443, "sk-a", "")
		val profileB = makeTunnelProfile("sf-b", "铭凡", "frps.shared.example", 16225, "sk-b", "")
		val profiles = listOf(profileA, profileB)

		val ctxA = "wlan0=10.0.0.2/24;|" + VisitorFleet.stickyScopeKey(profiles, profileA.id, true)
		TunnelPath.reset(VisitorConfig.STRATEGY_P2P)
		TunnelPath.noteStickyContext(ctxA)
		TunnelPath.observe("[a-visitor] open tunnel error: context deadline exceeded")
		TunnelPath.observe("[a-visitor] open tunnel error: context deadline exceeded")
		assertTrue(TunnelPath.stickyRelay())
		val tomlBefore = VisitorFleet.buildSameFrps(profiles, profileA.id, TunnelPath.stickyRelay()).single().toml

		val ctxB = "wlan0=10.0.0.2/24;|" + VisitorFleet.stickyScopeKey(profiles, profileB.id, true)
		assertEquals(ctxA, ctxB)
		assertFalse("Switching sibling on same frps must not clear stickyRelay", TunnelPath.noteStickyContext(ctxB))
		assertTrue(TunnelPath.stickyRelay())
		val tomlAfter = VisitorFleet.buildSameFrps(profiles, profileB.id, TunnelPath.stickyRelay()).single().toml
		assertEquals(tomlBefore, tomlAfter)
	}

	@Test
	fun `pair-only gateway redirecting login page to pair page is detected as pair mode`() = runBlocking {
		pairOnlyDirect = startMockGateway(
			port = findFreeFleetPort(16305),
			cookieName = "dr_device_paironly1",
			visitorSecret = "",
			sessionId = "pair-session",
			pairOnly = true,
		)
		val url = "https://127.0.0.1:${pairOnlyDirect.port}/".toHttpUrl()
		val mode = NativeGatewayAuthClient.probeAuthMode(url, pairOnlyDirect.fingerprintSha256)
		assertEquals("pair", mode)
	}

	@Test
	fun `serversState updates reactively on add edit delete and returns exact saved id`() = runBlocking {
		assertTrue(controller.serversState.value.tunnels.isEmpty())
		assertTrue(controller.serversState.value.directNodes.isEmpty())
		assertEquals(NativeConnectionUiState.NeedsServerSetup, controller.state.value)

		val saveA = controller.saveTunnelProfileResult(
			existingId = null,
			name = "主机A",
			serverAddr = "frps.shared.example",
			serverPort = 7000,
			tunnelName = "pc-a",
			authToken = "tok-shared",
			secretKey = "sk-a",
		) as NativeServerSaveResult.Saved
		val saveB = controller.saveTunnelProfileResult(
			existingId = null,
			name = "铭凡",
			serverAddr = "frps.shared.example",
			serverPort = 7000,
			tunnelName = "pc-b",
			authToken = "tok-shared",
			secretKey = "sk-b",
		) as NativeServerSaveResult.Saved
		val saveDirect = controller.saveDirectNodeResult(
			existingId = null,
			name = "直连机",
			rawUrl = "https://direct.example.com:8443",
		) as NativeServerSaveResult.Saved

		assertEquals(listOf("主机A", "铭凡"), controller.serversState.value.tunnels.map { it.name })
		assertEquals(listOf("直连机"), controller.serversState.value.directNodes.map { it.name })
		assertEquals(3, controller.serversState.value.snapshot.entries.size)

		// Editing the first server sharing serverAddr with the second returns the first server's exact id.
		val editedA = controller.saveTunnelProfileResult(
			existingId = saveA.id,
			name = "主机A-已改名",
			serverAddr = "frps.shared.example",
			serverPort = 7000,
			tunnelName = "pc-a",
			authToken = "tok-shared",
			secretKey = "sk-a",
		) as NativeServerSaveResult.Saved
		assertEquals(saveA.id, editedA.id)
		assertEquals("主机A-已改名", controller.serversState.value.tunnels.first { it.id == saveA.id }.name)

		// Deleting all servers updates reactive state immediately and leaves NeedsServerSetup.
		controller.deleteTunnelProfile(saveA.id)
		controller.deleteTunnelProfile(saveB.id)
		controller.deleteDirectNode(saveDirect.id)
		assertTrue(controller.serversState.value.tunnels.isEmpty())
		assertTrue(controller.serversState.value.directNodes.isEmpty())
		assertTrue(controller.serversState.value.snapshot.entries.isEmpty())
		assertEquals(NativeConnectionUiState.NeedsServerSetup, controller.state.value)
	}

	@Test
	fun `blank tunnel port and tunnel name fall back to defaults while non-blank invalid port fails`() {
		assertEquals(DEFAULT_TUNNEL_SERVER_PORT, parseTunnelServerPortInput(""))
		assertEquals(DEFAULT_TUNNEL_SERVER_PORT, parseTunnelServerPortInput("   "))
		assertEquals(7180, parseTunnelServerPortInput("7180"))
		assertEquals(0, parseTunnelServerPortInput("0"))
		assertEquals(-1, parseTunnelServerPortInput("abc"))

		val saved = controller.saveTunnelProfileResult(
			existingId = null,
			name = "默认参数机",
			serverAddr = "frps.example.com",
			serverPort = parseTunnelServerPortInput(""),
			tunnelName = "",
			authToken = "tok-default",
			secretKey = "sk-default",
		) as NativeServerSaveResult.Saved
		val stored = controller.serversState.value.tunnels.first { it.id == saved.id }
		assertEquals(7000, stored.serverPort)
		assertEquals("dsh-remote", stored.tunnelName)

		assertTrue(
			controller.saveTunnelProfileResult(
				existingId = null,
				name = "坏端口1",
				serverAddr = "frps.example.com",
				serverPort = parseTunnelServerPortInput("abc"),
				tunnelName = "",
				authToken = "tok",
				secretKey = "sk",
			) is NativeServerSaveResult.Invalid,
		)
		assertTrue(
			controller.saveTunnelProfileResult(
				existingId = null,
				name = "坏端口2",
				serverAddr = "frps.example.com",
				serverPort = parseTunnelServerPortInput("70000"),
				tunnelName = "",
				authToken = "tok",
				secretKey = "sk",
			) is NativeServerSaveResult.Invalid,
		)
	}

	@Test
	fun `cold start fast path skips cookie bridge and login probe and recovers on cert rotation`() = runBlocking {
		gatewayA = startMockGateway(
			port = findFreeFleetPort(16310),
			cookieName = "dr_device_fastpath1",
			visitorSecret = "secret-fast",
			sessionId = "session-fast-A",
			pairOnly = false,
		)
		val profileA = makeTunnelProfile("fast-a", "快启动机", "frps.shared.example", gatewayA.port, "secret-fast", gatewayA.fingerprintSha256)
		ProfileStore.saveAll(prefs, listOf(profileA))

		// First launch: slow path authenticates and mirrors cookie + pin into prefs.
		controller.connectProfile(profileA)
		val firstReady = awaitReady()
		assertEquals(listOf("session-fast-A"), DshDirectSessionApi(firstReady.config).loadSnapshot().sessions.map { it.id })
		assertEquals(1, gatewayA.loginHits.get())
		val loginProbeHitsBefore = gatewayA.loginProbeHits.get()

		// Second controller over same prefs simulates cold process restart with zero Chromium CookieManager reads.
		val readCount = AtomicInteger(0)
		val countingCookies = object : NativeCookieBridge {
			override fun readCookieHeader(baseUrl: HttpUrl): String {
				readCount.incrementAndGet()
				return ""
			}
			override fun writeSetCookies(baseUrl: HttpUrl, setCookies: List<String>) {}
			override fun clearDeviceCookies(baseUrl: HttpUrl) {}
			override fun flush() {}
		}
		val coldController = NativeConnectionController(
			appContext = null,
			prefs = prefs,
			mainDispatcher = mainDispatcher,
			ioDispatcher = ioDispatcher,
			cookieBridge = countingCookies,
			tunnelBridge = tunnelBridge,
		)
		try {
			coldController.connectProfile(profileA)
			val initialState = coldController.state.value
			assertTrue(
				"Cold start must immediately expose previewConfig on Connecting or jump straight to Ready, got $initialState",
				(initialState is NativeConnectionUiState.Connecting && initialState.previewConfig != null) ||
					initialState is NativeConnectionUiState.Ready,
			)
			val coldReady = withTimeout(10_000L) {
				val term = coldController.state.first {
					it is NativeConnectionUiState.Ready ||
						it is NativeConnectionUiState.Failed ||
						it is NativeConnectionUiState.NeedsAuth ||
						it is NativeConnectionUiState.NeedsCertTrust
				}
				assertTrue("Expected Ready on fast path, got $term", term is NativeConnectionUiState.Ready)
				term as NativeConnectionUiState.Ready
			}
			assertEquals("Fast path must not read Android CookieManager / boot Chromium", 0, readCount.get())
			assertEquals("Fast path must skip GET /__dsh_remote__/login probe", loginProbeHitsBefore, gatewayA.loginProbeHits.get())
			assertEquals(listOf("session-fast-A"), DshDirectSessionApi(coldReady.config).loadSnapshot().sessions.map { it.id })

			// Simulate certificate rotation: recoverFromCertificateUntrusted must drop back to NeedsCertTrust (CHANGED).
			prefs.edit().putString(CertPin.profileKey(profileA.id), "0".repeat(64)).commit()
			coldController.recoverFromCertificateUntrusted(coldReady.config)
			val certState = withTimeout(10_000L) {
				coldController.state.first {
					it is NativeConnectionUiState.NeedsCertTrust || it is NativeConnectionUiState.Failed
				}
			}
			assertTrue("Expected NeedsCertTrust on pin mismatch, got $certState", certState is NativeConnectionUiState.NeedsCertTrust)
			assertEquals(CertPin.Action.CHANGED, (certState as NativeConnectionUiState.NeedsCertTrust).decision.action)
		} finally {
			coldController.dispose()
		}
	}

	private suspend fun awaitReady(): NativeConnectionUiState.Ready = withTimeout(10_000L) {
		val terminal = controller.state.first {
			it is NativeConnectionUiState.Ready ||
				it is NativeConnectionUiState.Failed ||
				it is NativeConnectionUiState.NeedsAuth ||
				it is NativeConnectionUiState.NeedsCertTrust
		}
		assertTrue("Expected Ready, got $terminal", terminal is NativeConnectionUiState.Ready)
		terminal as NativeConnectionUiState.Ready
	}

	private fun makeTunnelProfile(
		id: String,
		name: String,
		addr: String,
		bindPort: Int,
		secretKey: String,
		fingerprint: String,
	): ProfileStore.Profile = ProfileStore.Profile().apply {
		this.id = id
		this.name = name
		this.serverAddr = addr
		this.serverPort = 7000
		this.authToken = "shared-auth-token"
		this.secretKey = secretKey
		this.tunnelName = "tunnel-$id"
		this.bindPort = bindPort
		this.fingerprint = fingerprint
	}

	private fun findFreeFleetPort(start: Int): Int {
		for (port in start..VisitorFleet.PORT_MAX) {
			if (ProfileStore.isBindable(port)) return port
		}
		error("No free port in $start..${VisitorFleet.PORT_MAX}")
	}

	private fun startMockGateway(
		port: Int,
		cookieName: String,
		visitorSecret: String,
		sessionId: String,
		pairOnly: Boolean,
	): MockGateway {
		val ksFile = tempFolder.newFile("gw-$port-${System.nanoTime()}.p12")
		ksFile.delete()
		val pass = "changeit"
		val keytool = File(System.getProperty("java.home"), if (File.separatorChar == '\\') "bin/keytool.exe" else "bin/keytool")
		val proc = ProcessBuilder(
			keytool.absolutePath, "-genkeypair",
			"-alias", "gw",
			"-keyalg", "RSA",
			"-keysize", "2048",
			"-validity", "2",
			"-keystore", ksFile.absolutePath,
			"-storetype", "PKCS12",
			"-storepass", pass,
			"-keypass", pass,
			"-dname", "CN=127.0.0.1",
			"-ext", "SAN=IP:127.0.0.1",
		).redirectErrorStream(true).start()
		val out = proc.inputStream.bufferedReader().readText()
		check(proc.waitFor() == 0) { "keytool failed: $out" }

		val ks = KeyStore.getInstance("PKCS12").apply {
			ksFile.inputStream().use { load(it, pass.toCharArray()) }
		}
		val cert = ks.getCertificate("gw")
		val fp = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
			.joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }
		val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
			init(ks, pass.toCharArray())
		}
		val sslCtx = SSLContext.getInstance("TLS").apply {
			init(kmf.keyManagers, null, null)
		}

		val serverSocket = sslCtx.serverSocketFactory.createServerSocket() as SSLServerSocket
		serverSocket.reuseAddress = true
		serverSocket.bind(InetSocketAddress("127.0.0.1", port))
		val validTokens = ConcurrentHashMap.newKeySet<String>()
		val loginHits = AtomicInteger(0)
		val loginProbeHits = AtomicInteger(0)
		val stopped = AtomicBoolean(false)
		val executor = Executors.newCachedThreadPool()

		fun writeHttpResponse(
			out: java.io.OutputStream,
			status: Int,
			reason: String,
			headers: List<Pair<String, String>>,
			body: ByteArray = ByteArray(0),
		) {
			val sb = StringBuilder()
			sb.append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
			for ((k, v) in headers) sb.append(k).append(": ").append(v).append("\r\n")
			sb.append("Content-Length: ").append(body.size).append("\r\n")
			sb.append("Connection: close\r\n\r\n")
			out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
			if (body.isNotEmpty()) out.write(body)
			out.flush()
		}

		fun readRequest(socket: Socket): Triple<String, String, Pair<Map<String, String>, ByteArray>>? {
			socket.soTimeout = 5_000
			val input = BufferedInputStream(socket.getInputStream())
			val headerBuf = ByteArrayOutputStream()
			var matched = 0
			while (true) {
				val b = input.read()
				if (b == -1) return null
				headerBuf.write(b)
				matched = when {
					(matched == 0 || matched == 2) && b == '\r'.code -> matched + 1
					matched == 1 && b == '\n'.code -> 2
					matched == 3 && b == '\n'.code -> 4
					b == '\r'.code -> 1
					else -> 0
				}
				if (matched == 4) break
			}
			val lines = headerBuf.toString(Charsets.ISO_8859_1.name()).split("\r\n").filter { it.isNotEmpty() }
			if (lines.isEmpty()) return null
			val reqParts = lines[0].split(' ')
			if (reqParts.size < 2) return null
			val method = reqParts[0].uppercase(Locale.US)
			val path = reqParts[1].substringBefore('?')
			val headers = LinkedHashMap<String, String>()
			for (i in 1 until lines.size) {
				val colon = lines[i].indexOf(':')
				if (colon <= 0) continue
				headers[lines[i].substring(0, colon).trim().lowercase(Locale.US)] = lines[i].substring(colon + 1).trim()
			}
			val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
			val body = ByteArray(contentLength)
			var offset = 0
			while (offset < contentLength) {
				val n = input.read(body, offset, contentLength - offset)
				if (n <= 0) break
				offset += n
			}
			return Triple(method, path, headers to body)
		}

		executor.execute {
			while (!stopped.get()) {
				val client = try {
					serverSocket.accept()
				} catch (_: Exception) {
					break
				}
				executor.execute {
					client.use { socket ->
						try {
							val req = readRequest(socket) ?: return@use
							val (method, path, pair) = req
							val (headers, bodyBytes) = pair
							val out = socket.getOutputStream()
							val cookieHeader = headers["cookie"]
							when (path) {
								"/__dsh_remote__/login" -> {
									if (method == "GET") {
										loginProbeHits.incrementAndGet()
										val token = parseCookie(cookieHeader, cookieName)
										if (token != null && token in validTokens) {
											writeHttpResponse(out, 302, "Found", listOf("Location" to "/"))
										} else if (pairOnly) {
											writeHttpResponse(out, 302, "Found", listOf("Location" to "/__dsh_remote__/pair"))
										} else {
											writeHttpResponse(
												out, 200, "OK",
												listOf("Content-Type" to "text/html; charset=utf-8"),
												"<html>login</html>".toByteArray(Charsets.UTF_8),
											)
										}
									} else {
										val body = JSONObject(bodyBytes.toString(Charsets.UTF_8))
										if (!pairOnly && body.optString("token") == visitorSecret) {
											val hit = loginHits.incrementAndGet()
											val issued = "tok-$sessionId-$hit"
											validTokens.add(issued)
											writeHttpResponse(
												out, 200, "OK",
												listOf(
													"Content-Type" to "application/json",
													"Set-Cookie" to "$cookieName=$issued; Path=/; HttpOnly; Secure; SameSite=Lax",
												),
												"""{"ok":true}""".toByteArray(Charsets.UTF_8),
											)
										} else {
											writeHttpResponse(
												out, 403, "Forbidden",
												listOf("Content-Type" to "application/json"),
												"""{"message":"访客密钥无效"}""".toByteArray(Charsets.UTF_8),
											)
										}
									}
								}
								"/api/session/list" -> {
									val token = parseCookie(cookieHeader, cookieName)
									if (token == null || token !in validTokens) {
										writeHttpResponse(
											out, 401, "Unauthorized",
											listOf("Content-Type" to "application/json"),
											"""{"error":"unpaired-device","reason":"no-device-token"}""".toByteArray(Charsets.UTF_8),
										)
										return@use
									}
									val reqJson = JSONObject(bodyBytes.toString(Charsets.UTF_8))
									val rpcId = reqJson.getString("rpcId")
									val resp = JSONObject()
										.put("type", "server-response")
										.put("rpcId", rpcId)
										.put(
											"result",
											JSONObject()
												.put("ok", true)
												.put(
													"value",
													JSONObject().put(
														"items",
														JSONArray().put(
															JSONObject()
																.put("sessionId", sessionId)
																.put("title", "Title $sessionId")
																.put("cwd", "/work/$sessionId"),
														),
													),
												),
										)
										.toString()
										.toByteArray(Charsets.UTF_8)
									writeHttpResponse(out, 200, "OK", listOf("Content-Type" to "application/json"), resp)
								}
								else -> writeHttpResponse(out, 404, "Not Found", emptyList())
							}
						} catch (_: Exception) {
							// TLS probe sockets disconnect right after handshake; ignore cleanly.
						}
					}
				}
			}
		}
		return MockGateway(port, fp, loginHits, loginProbeHits) {
			stopped.set(true)
			try { serverSocket.close() } catch (_: Exception) {}
			executor.shutdownNow()
		}
	}

	private fun parseCookie(header: String?, name: String): String? {
		if (header.isNullOrBlank()) return null
		for (part in header.split(';')) {
			val eq = part.indexOf('=')
			if (eq <= 0) continue
			if (part.substring(0, eq).trim() == name) return part.substring(eq + 1).trim()
		}
		return null
	}

	private class MockGateway(
		val port: Int,
		val fingerprintSha256: String,
		val loginHits: AtomicInteger,
		val loginProbeHits: AtomicInteger,
		private val onStop: () -> Unit,
	) {
		fun stop() = onStop()
	}

	/**
	 * Models RFC 6265 host-scoped Android CookieManager (shared across ALL ports on 127.0.0.1)
	 * plus Chromium's asynchronous `setCookie` commit latency.
	 */
	private class HostScopedAsyncCookieBridge : NativeCookieBridge {
		private val jarByHost = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()
		private val writer = Executors.newSingleThreadScheduledExecutor()

		override fun readCookieHeader(baseUrl: HttpUrl): String {
			val jar = jarByHost[baseUrl.host.lowercase(Locale.US)] ?: return ""
			return jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
		}

		override fun writeSetCookies(baseUrl: HttpUrl, setCookies: List<String>) {
			val host = baseUrl.host.lowercase(Locale.US)
			writer.schedule({
				val jar = jarByHost.computeIfAbsent(host) { ConcurrentHashMap() }
				for (raw in setCookies) {
					val pair = raw.substringBefore(';').trim()
					val eq = pair.indexOf('=')
					if (eq <= 0) continue
					val name = pair.substring(0, eq).trim()
					val value = pair.substring(eq + 1).trim()
					if (raw.contains("Max-Age=0", ignoreCase = true) || value.isEmpty()) jar.remove(name)
					else jar[name] = value
				}
			}, 40L, TimeUnit.MILLISECONDS)
		}

		override fun clearDeviceCookies(baseUrl: HttpUrl) {
			val jar = jarByHost[baseUrl.host.lowercase(Locale.US)] ?: return
			jar.keys.removeIf { it == "dr_device" || it.startsWith("dr_device_") }
		}

		override fun flush() {}

		fun awaitPendingWrites() {
			writer.schedule({}, 60L, TimeUnit.MILLISECONDS).get(2, TimeUnit.SECONDS)
		}

		fun shutdown() {
			writer.shutdownNow()
		}
	}

	private class FakeTunnelBridge : NativeTunnelBridge {
		@Volatile var running = false
		@Volatile var stopGen = 0
		@Volatile var syncCalls = 0

		override fun startAndRequestSync(): Int {
			running = true
			return ++syncCalls
		}

		override fun awaitSync(token: Int, timeoutMs: Long): Boolean = true

		override fun stop() {
			running = false
		}

		override fun isRunning(): Boolean = running
		override fun setNativeSessionAttached(attached: Boolean) {}
		override fun userStopGeneration(): Int = stopGen
		override fun isLoopbackOpen(port: Int): Boolean = try {
			Socket().use { socket ->
				socket.connect(InetSocketAddress("127.0.0.1", port), 200)
				true
			}
		} catch (_: Exception) {
			false
		}
	}

	private class FakeSharedPreferences : SharedPreferences {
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
				for (l in listeners) {
					for (k in changed) l.onSharedPreferenceChanged(this@FakeSharedPreferences, k)
				}
				return true
			}

			override fun apply() {
				commit()
			}
		}
	}
}
