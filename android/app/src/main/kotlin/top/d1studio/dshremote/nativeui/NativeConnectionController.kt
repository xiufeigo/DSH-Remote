package top.d1studio.dshremote.nativeui

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.webkit.CookieManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import top.d1studio.dshremote.CertPin
import top.d1studio.dshremote.FrpcManager
import top.d1studio.dshremote.MainActivity
import top.d1studio.dshremote.ProfileStore
import top.d1studio.dshremote.TunnelReady
import top.d1studio.dshremote.TunnelService
import top.d1studio.dshremote.VisitorConfig
import top.d1studio.dshremote.VisitorFleet
import java.net.InetSocketAddress
import java.net.Socket

data class NativeActiveTarget(
	val kind: String,
	val id: String,
	val name: String,
	val baseUrl: HttpUrl,
	val profileId: String,
	val rawPort: Int,
	val secretKey: String = "",
	val storedFingerprint: String? = null,
)

sealed interface NativeConnectionUiState {
	data object NeedsServerSetup : NativeConnectionUiState
	data class Connecting(val serverName: String, val stage: String) : NativeConnectionUiState
	data class NeedsCertTrust(
		val target: NativeActiveTarget,
		val actualSha256: String,
		val decision: CertPin.Decision,
	) : NativeConnectionUiState
	data class NeedsAuth(
		val target: NativeActiveTarget,
		val mode: String,
		val errorMessage: String? = null,
		val isSubmitting: Boolean = false,
	) : NativeConnectionUiState
	data class Ready(
		val config: NativeConnectionConfig,
		val target: NativeActiveTarget?,
		val isFixture: Boolean,
	) : NativeConnectionUiState
	data class Failed(
		val serverName: String,
		val message: String,
		val target: NativeActiveTarget?,
	) : NativeConnectionUiState
}

/**
 * Kotlin-first connection manager owning tunnel startup, port assignment, CertPin TOFU/CHANGED
 * verification, native gateway login/pair, and server switching without booting WebView.
 */
class NativeConnectionController(context: Context) {
	private val appContext = context.applicationContext
	private val prefs: SharedPreferences = appContext.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
	private var activeJob: Job? = null
	private var recoveryJob: Job? = null
	private var tunnelStopGeneration: Int? = null
	private var pendingImport: VisitorConfig? = null

	private val _state = MutableStateFlow<NativeConnectionUiState>(NativeConnectionUiState.NeedsServerSetup)
	val state: StateFlow<NativeConnectionUiState> = _state.asStateFlow()

	private val _pendingImportState = MutableStateFlow<VisitorConfig?>(null)
	val pendingImportState: StateFlow<VisitorConfig?> = _pendingImportState.asStateFlow()

	init {
		ProfileStore.migrateLegacy(prefs)
		ProfileStore.migrateDirect(prefs)
	}

	fun bootstrapFromIntent(intent: Intent) {
		val hasFixture = intent.hasExtra(NativeSessionsActivity.EXTRA_FIXTURE_FILE) ||
			intent.hasExtra(NativeSessionsActivity.EXTRA_BASE_URL) ||
			intent.hasExtra(NativeSessionsActivity.EXTRA_DEVICE_COOKIE) ||
			intent.hasExtra(NativeSessionsActivity.EXTRA_CERT_SHA256)
		if (hasFixture) {
			try {
				val config = NativeConnectionIntentResolver.resolve(appContext, intent)
				_state.value = NativeConnectionUiState.Ready(config = config, target = null, isFixture = true)
			} catch (error: NativeApiException) {
				_state.value = NativeConnectionUiState.Failed("Fixture", error.message ?: error.code, null)
			}
			return
		}
		if (handleIncomingIntent(intent)) return
		if (!connectLastServer()) {
			_state.value = NativeConnectionUiState.NeedsServerSetup
		}
	}

	fun handleIncomingIntent(intent: Intent?): Boolean {
		if (intent == null) return false
		val data = intent.data
		if (data != null && data.scheme == "dsh-remote" && data.host == "visitor") {
			val cfg = VisitorConfig.parse(data.toString())
			intent.data = null
			if (cfg != null) {
				pendingImport = cfg
				_pendingImportState.value = cfg
			}
			return true
		}
		if (intent.action == MainActivity.ACTION_SWITCH_SERVER) {
			val kind = intent.getStringExtra(MainActivity.EXTRA_SERVER_KIND).orEmpty()
			val id = intent.getStringExtra(MainActivity.EXTRA_SERVER_ID).orEmpty()
			intent.action = null
			intent.removeExtra(MainActivity.EXTRA_SERVER_KIND)
			intent.removeExtra(MainActivity.EXTRA_SERVER_ID)
			if (kind.isNotEmpty() && id.isNotEmpty()) {
				connectById(kind, id)
				return true
			}
		}
		return false
	}

	fun connectLastServer(): Boolean {
		val kind = prefs.getString(NativeExistingSessionResolver.KEY_LAST_KIND, "").orEmpty()
		val id = prefs.getString(NativeExistingSessionResolver.KEY_LAST_ID, "").orEmpty()
		if (kind.isNotEmpty() && id.isNotEmpty() && connectById(kind, id)) return true
		val activeProfile = ProfileStore.getActive(prefs)
		if (activeProfile != null && activeProfile.isValid && !ProfileStore.tunnelUnavailable(activeProfile)) {
			connectProfile(activeProfile)
			return true
		}
		val directId = prefs.getString(ProfileStore.KEY_DIRECT_ACTIVE, "").orEmpty()
		val direct = ProfileStore.listDirect(prefs).firstOrNull { it.id == directId && it.isValid }
			?: ProfileStore.listDirect(prefs).firstOrNull { it.isValid }
		if (direct != null) {
			connectDirect(direct)
			return true
		}
		return false
	}

	fun connectById(kind: String, id: String): Boolean {
		return when (kind) {
			NativeExistingSessionResolver.KIND_TUNNEL -> {
				val profile = ProfileStore.get(prefs, id) ?: return false
				if (!profile.isValid || ProfileStore.tunnelUnavailable(profile)) return false
				connectProfile(profile)
				true
			}
			NativeExistingSessionResolver.KIND_DIRECT -> {
				val node = ProfileStore.listDirect(prefs).firstOrNull { it.id == id } ?: return false
				if (!node.isValid) return false
				connectDirect(node)
				true
			}
			else -> false
		}
	}

	fun connectDirect(node: ProfileStore.DirectNode) {
		val parsed = node.url.trim().toHttpUrlOrNull()
		if (parsed == null || parsed.scheme != "https") {
			_state.value = NativeConnectionUiState.Failed(node.name.ifBlank { node.url }, "网关地址必须是合法的 HTTPS URL", null)
			return
		}
		val rawPort = if (node.url.contains(Regex(":\\d+"))) parsed.port else -1
		val root = parsed.newBuilder().encodedPath("/").query(null).fragment(null).build()
		rememberLast(NativeExistingSessionResolver.KIND_DIRECT, node.id)
		prefs.edit().putString(ProfileStore.KEY_DIRECT_ACTIVE, node.id).apply()
		releaseTunnelAttachment()
		val target = NativeActiveTarget(
			kind = NativeExistingSessionResolver.KIND_DIRECT,
			id = node.id,
			name = node.name.ifBlank { root.host },
			baseUrl = root,
			profileId = "",
			rawPort = rawPort,
			storedFingerprint = prefs.getString(CertPin.HOST_PREFIX + CertPin.hostLabel(root.host, root.port), null),
		)
		verifyAndFinishConnect(target)
	}

	fun connectProfile(profile: ProfileStore.Profile) {
		activeJob?.cancel()
		recoveryJob?.cancel()
		tunnelStopGeneration = TunnelService.userStopGeneration()
		val name = profile.name.ifBlank { profile.serverAddr }
		_state.value = NativeConnectionUiState.Connecting(name, "正在准备加密隧道…")
		ProfileStore.setActiveId(prefs, profile.id)
		rememberLast(NativeExistingSessionResolver.KIND_TUNNEL, profile.id)
		activeJob = scope.launch {
			val assignedPort = withContext(Dispatchers.IO) {
				val all = ProfileStore.list(prefs)
				val preferred = if (prefs.getString(ProfileStore.KEY_TUNNEL_PROFILE, "") == profile.id) {
					prefs.getInt(ProfileStore.KEY_BOUND_PORT, 0)
				} else {
					0
				}
				if (VisitorFleet.assignPorts(all, profile.id, preferred)) {
					ProfileStore.saveAll(prefs, all)
				}
				val updated = all.firstOrNull { it.id == profile.id } ?: profile
				if (updated.bindPort > 0) updated.bindPort else ProfileStore.BIND_PORT
			}
			val seedFp = CertPin.normalizeFingerprint(profile.fingerprint)
			if (seedFp.length == 64) {
				val editor = prefs.edit()
				for (key in CertPin.seedKeys(profile.id, "127.0.0.1", assignedPort)) {
					editor.putString(key, seedFp)
				}
				editor.commit()
			}
			startTunnelService()
			val ready = waitForLoopbackPort(name, assignedPort)
			if (!ready) {
				_state.value = NativeConnectionUiState.Failed(
					serverName = name,
					message = "安全隧道在 20 秒内未就绪，请检查中转地址、密钥与网络后重试。",
					target = null,
				)
				return@launch
			}
			if (tunnelStopGeneration != TunnelService.userStopGeneration()) return@launch
			TunnelService.setNativeSessionAttached(true)
			val baseUrl = "https://127.0.0.1:$assignedPort/".toHttpUrlOrNull()!!
			val storedPin = prefs.getString(CertPin.profileKey(profile.id), null)
				?: seedFp.takeIf { it.length == 64 }
			val target = NativeActiveTarget(
				kind = NativeExistingSessionResolver.KIND_TUNNEL,
				id = profile.id,
				name = name,
				baseUrl = baseUrl,
				profileId = profile.id,
				rawPort = assignedPort,
				secretKey = profile.secretKey,
				storedFingerprint = storedPin,
			)
			verifyAndFinishConnect(target)
		}
	}

	private fun verifyAndFinishConnect(target: NativeActiveTarget) {
		activeJob?.cancel()
		_state.value = NativeConnectionUiState.Connecting(target.name, "正在校验服务器证书…")
		activeJob = scope.launch {
			val inspection = withContext(Dispatchers.IO) {
				NativeTlsInspector.inspect(prefs, target.baseUrl, target.profileId, target.rawPort)
			}
			when (inspection) {
				is NativeTlsInspection.Failed -> {
					_state.value = NativeConnectionUiState.Failed(target.name, "无法建立 TLS 连接：${inspection.message}", target)
				}
				is NativeTlsInspection.SystemTrusted -> {
					proceedAfterTls(target.copy(storedFingerprint = null))
				}
				is NativeTlsInspection.NeedsPinCheck -> {
					when (inspection.decision.action) {
						CertPin.Action.TRUSTED -> proceedAfterTls(target.copy(storedFingerprint = inspection.fingerprintSha256))
						CertPin.Action.TOFU, CertPin.Action.CHANGED -> {
							_state.value = NativeConnectionUiState.NeedsCertTrust(
								target = target,
								actualSha256 = inspection.fingerprintSha256,
								decision = inspection.decision,
							)
						}
					}
				}
			}
		}
	}

	fun trustCurrentCertificate() {
		val pending = _state.value as? NativeConnectionUiState.NeedsCertTrust ?: return
		prefs.edit().putString(pending.decision.key, pending.actualSha256).commit()
		proceedAfterTls(pending.target.copy(storedFingerprint = pending.actualSha256))
	}

	fun rejectCurrentCertificate() {
		_state.value = NativeConnectionUiState.NeedsServerSetup
	}

	private fun proceedAfterTls(target: NativeActiveTarget) {
		activeJob?.cancel()
		activeJob = scope.launch {
			val cookie = readDeviceCookie(target.baseUrl)
			if (cookie != null) {
				val config = NativeConnectionConfig.fromStoredCredential(
					rawBaseUrl = target.baseUrl.toString(),
					rawCookie = cookie,
					storedCertificateSha256 = target.storedFingerprint,
				)
				_state.value = NativeConnectionUiState.Ready(config, target, isFixture = false)
				return@launch
			}
			// Tunnel profiles carry the shared visitor secret; exchange automatically before prompting.
			if (target.secretKey.isNotBlank()) {
				_state.value = NativeConnectionUiState.Connecting(target.name, "正在自动登录设备…")
				val auth = withContext(Dispatchers.IO) {
					NativeGatewayAuthClient.loginWithSecret(target.baseUrl, target.storedFingerprint, target.secretKey)
				}
				if (auth is NativeAuthResult.Success) {
					val config = NativeConnectionConfig.fromStoredCredential(
						rawBaseUrl = target.baseUrl.toString(),
						rawCookie = auth.cookieHeader,
						storedCertificateSha256 = target.storedFingerprint,
					)
					_state.value = NativeConnectionUiState.Ready(config, target, isFixture = false)
					return@launch
				}
			}
			val mode = withContext(Dispatchers.IO) {
				NativeGatewayAuthClient.probeAuthMode(target.baseUrl, target.storedFingerprint)
			}
			_state.value = NativeConnectionUiState.NeedsAuth(target = target, mode = mode)
		}
	}

	fun submitAuth(secretOrCode: String, mode: String) {
		val current = _state.value as? NativeConnectionUiState.NeedsAuth ?: return
		if (secretOrCode.isBlank()) {
			_state.value = current.copy(errorMessage = "请输入内容后再继续")
			return
		}
		_state.value = current.copy(isSubmitting = true, errorMessage = null, mode = mode)
		activeJob?.cancel()
		activeJob = scope.launch {
			val result = withContext(Dispatchers.IO) {
				if (mode == "pair") {
					NativeGatewayAuthClient.pairWithCode(current.target.baseUrl, current.target.storedFingerprint, secretOrCode)
				} else {
					NativeGatewayAuthClient.loginWithSecret(current.target.baseUrl, current.target.storedFingerprint, secretOrCode)
				}
			}
			when (result) {
				is NativeAuthResult.Success -> {
					val config = NativeConnectionConfig.fromStoredCredential(
						rawBaseUrl = current.target.baseUrl.toString(),
						rawCookie = result.cookieHeader,
						storedCertificateSha256 = current.target.storedFingerprint,
					)
					_state.value = NativeConnectionUiState.Ready(config, current.target, isFixture = false)
				}
				is NativeAuthResult.Failure -> {
					_state.value = current.copy(isSubmitting = false, errorMessage = result.message, mode = mode)
				}
			}
		}
	}

	fun requestReAuthCurrent() {
		val current = _state.value
		val target = when (current) {
			is NativeConnectionUiState.Ready -> current.target
			is NativeConnectionUiState.Failed -> current.target
			else -> null
		} ?: return
		NativeGatewayAuthClient.clearDeviceCookie(target.baseUrl)
		proceedAfterTls(target)
	}

	fun confirmImportLink(cfg: VisitorConfig) {
		pendingImport = null
		_pendingImportState.value = null
		val profile = ProfileStore.newProfile().apply {
			name = cfg.serverAddr
			serverAddr = cfg.serverAddr
			serverPort = cfg.serverPort
			authToken = cfg.authToken
			secretKey = cfg.secretKey
			pcMode = VisitorConfig.normalizePcMode(cfg.pcMode)
			mode = ProfileStore.modeForPcMode(pcMode)
			strategy = VisitorConfig.STRATEGY_P2P
			tunnelName = ProfileStore.normalizeTunnelName(cfg.serverName)
			fingerprint = CertPin.normalizeFingerprint(cfg.fingerprint)
			tlsCaFile = cfg.tlsCaFile.orEmpty()
			tlsServerName = cfg.tlsServerName.orEmpty()
		}
		ProfileStore.upsert(prefs, profile)
		connectProfile(profile)
	}

	fun dismissImportLink() {
		pendingImport = null
		_pendingImportState.value = null
	}

	fun importUriText(raw: String): Boolean {
		val cfg = VisitorConfig.parse(raw.trim()) ?: return false
		pendingImport = cfg
		_pendingImportState.value = cfg
		return true
	}

	fun saveDirectNode(existingId: String?, name: String, rawUrl: String): String? {
		val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return "请输入合法的 HTTPS 地址"
		if (parsed.scheme != "https") return "网关地址必须使用 https://"
		val node = ProfileStore.DirectNode().apply {
			id = existingId.orEmpty()
			this.name = name.trim().ifBlank { parsed.host }
			url = parsed.newBuilder().encodedPath("/").query(null).fragment(null).build().toString()
		}
		if (!node.isValid) return "无效的网关地址"
		ProfileStore.upsertDirect(prefs, node)
		return null
	}

	fun deleteDirectNode(id: String) {
		ProfileStore.deleteDirect(prefs, id)
	}

	fun saveTunnelProfile(
		existingId: String?,
		name: String,
		serverAddr: String,
		serverPort: Int,
		tunnelName: String,
		authToken: String,
		secretKey: String,
		strategy: String? = null,
	): String? {
		if (serverAddr.isBlank() || serverPort !in 1..65535 || authToken.isBlank() || secretKey.isBlank()) {
			return "请填写完整的 VPS 地址、控制端口、登录密钥与访客密钥"
		}
		val existing = existingId?.let { ProfileStore.get(prefs, it) }
		val profile = (existing ?: ProfileStore.newProfile()).apply {
			this.name = name.trim().ifBlank { serverAddr.trim() }
			this.serverAddr = serverAddr.trim()
			this.serverPort = serverPort
			this.tunnelName = ProfileStore.normalizeTunnelName(tunnelName.trim())
			this.authToken = authToken.trim()
			this.secretKey = secretKey.trim()
			if (strategy != null) this.strategy = strategy
		}
		ProfileStore.upsert(prefs, profile)
		return null
	}

	fun deleteTunnelProfile(id: String) {
		ProfileStore.delete(prefs, id)
	}

	fun stopActiveTunnel() {
		releaseTunnelAttachment()
		try {
			appContext.stopService(Intent(appContext, TunnelService::class.java))
		} catch (_: Exception) {
		}
	}

	fun isTunnelRunning(): Boolean = TunnelService.isRunning()

	private fun releaseTunnelAttachment() {
		recoveryJob?.cancel()
		tunnelStopGeneration = null
		TunnelService.setNativeSessionAttached(false)
	}

	/**
	 * A surviving Activity can still be Ready after Android has reclaimed its visitor.
	 * Repair the same listener in place, retaining the pinned client, session and draft.
	 * No login, profile switch or trust change is allowed on this path.
	 */
	internal fun recoverForeground(onReady: (tunnelRestarted: Boolean) -> Unit) {
		val ready = _state.value as? NativeConnectionUiState.Ready ?: return
		val target = ready.target
		recoveryJob?.cancel()
		if (ready.isFixture || target == null || target.kind != NativeExistingSessionResolver.KIND_TUNNEL) {
			onReady(false)
			return
		}
		fun stillCurrent(): Boolean = _state.value === ready &&
			tunnelStopGeneration == TunnelService.userStopGeneration() &&
			ProfileStore.getActiveId(prefs) == target.profileId
		if (!stillCurrent()) return
		recoveryJob = scope.launch {
			val listening = TunnelService.isRunning() && withContext(Dispatchers.IO) {
				isLoopbackOpen(target.rawPort)
			}
			if (!stillCurrent()) return@launch
			if (!listening) {
				val profile = ProfileStore.get(prefs, target.profileId) ?: return@launch
				if (!profile.isValid || profile.bindPort != target.rawPort || ProfileStore.tunnelUnavailable(profile)) return@launch
				startTunnelService()
				// Unlike cold start, never replace the visible workspace with Connecting.
				withTimeoutOrNull(TunnelReady.TUNNEL_READY_TIMEOUT_MS.toLong()) {
					var attempts = 0
					while (stillCurrent()) {
						if (TunnelService.isRunning() && withContext(Dispatchers.IO) { isLoopbackOpen(target.rawPort) }) break
						delay(TunnelReady.nextDelayMs(++attempts).toLong())
					}
				}
			}
			if (!stillCurrent()) return@launch
			if (TunnelService.isRunning()) TunnelService.setNativeSessionAttached(true)
			onReady(!listening)
		}
	}

	internal fun cancelForegroundRecovery() {
		recoveryJob?.cancel()
	}

	fun clearServerPin(kind: String, id: String, rawUrl: String?) {
		val key = if (kind == NativeExistingSessionResolver.KIND_TUNNEL) {
			CertPin.profileKey(id)
		} else {
			val parsed = rawUrl?.toHttpUrlOrNull() ?: return
			CertPin.HOST_PREFIX + CertPin.hostLabel(parsed.host, parsed.port)
		}
		prefs.edit().remove(key).apply()
	}

	fun listSavedServers(): NativeServerSnapshot {
		val current = (_state.value as? NativeConnectionUiState.Ready)?.target?.baseUrl?.toString().orEmpty()
		return loadNativeServerSnapshot(appContext, current)
	}

	fun listTunnelProfiles(): List<ProfileStore.Profile> = ProfileStore.list(prefs)
	fun listDirectNodes(): List<ProfileStore.DirectNode> = ProfileStore.listDirect(prefs)

	fun retryCurrent() {
		val current = _state.value
		val target = when (current) {
			is NativeConnectionUiState.Failed -> current.target
			else -> null
		}
		if (target != null) {
			connectById(target.kind, target.id)
		} else if (!connectLastServer()) {
			_state.value = NativeConnectionUiState.NeedsServerSetup
		}
	}

	private fun startTunnelService() {
		val svc = Intent(appContext, TunnelService::class.java).apply {
			action = TunnelService.ACTION_SYNC
			putExtra(
				TunnelService.EXTRA_FLEET_SCOPE,
				if (ProfileStore.preconnectSameFrps(prefs)) TunnelService.SCOPE_SAME_FRPS else TunnelService.SCOPE_ACTIVE,
			)
		}
		try {
			if (Build.VERSION.SDK_INT >= 26) appContext.startForegroundService(svc)
			else appContext.startService(svc)
		} catch (_: Exception) {
		}
	}

	private suspend fun waitForLoopbackPort(name: String, port: Int): Boolean = withContext(Dispatchers.IO) {
		val start = System.currentTimeMillis()
		val deadline = start + TunnelReady.TUNNEL_READY_TIMEOUT_MS
		val signal = Object()
		var signaled = false
		FrpcManager.setReadyListener {
			synchronized(signal) {
				signaled = true
				signal.notifyAll()
			}
		}
		var attempts = 0
		try {
			while (System.currentTimeMillis() < deadline) {
				if (isLoopbackOpen(port)) return@withContext true
				attempts++
				val elapsed = System.currentTimeMillis() - start
				_state.value = NativeConnectionUiState.Connecting(name, TunnelReady.waitingLabel(elapsed))
				synchronized(signal) {
					if (!signaled) {
						try {
							signal.wait(TunnelReady.nextDelayMs(attempts))
						} catch (_: InterruptedException) {
							return@withContext false
						}
					}
					signaled = false
				}
			}
			false
		} finally {
			FrpcManager.setReadyListener(null)
		}
	}

	private fun isLoopbackOpen(port: Int): Boolean = try {
		Socket().use { socket ->
			socket.connect(InetSocketAddress("127.0.0.1", port), TunnelReady.PROBE_TIMEOUT_MS.toInt())
			true
		}
	} catch (_: Exception) {
		false
	}

	private fun readDeviceCookie(url: HttpUrl): String? {
		val raw = try {
			CookieManager.getInstance().getCookie(url.toString()).orEmpty()
		} catch (_: Throwable) {
			""
		}
		val filtered = raw.split(';')
			.map { it.trim() }
			.filter { part ->
				val eq = part.indexOf('=')
				if (eq <= 0 || eq == part.length - 1) return@filter false
				val name = part.substring(0, eq).trim()
				name == "dr_device" || name.startsWith("dr_device_")
			}
			.joinToString("; ")
		return filtered.takeIf { it.isNotEmpty() }
	}

	private fun rememberLast(kind: String, id: String) {
		prefs.edit()
			.putString(NativeExistingSessionResolver.KEY_LAST_KIND, kind)
			.putString(NativeExistingSessionResolver.KEY_LAST_ID, id)
			.apply()
	}

	fun dispose() {
		activeJob?.cancel()
		scope.cancel()
		releaseTunnelAttachment()
	}
}
