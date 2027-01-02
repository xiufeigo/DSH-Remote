package com.xiufeigo.dshremote.nativeui

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.webkit.CookieManager
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineDispatcher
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
import com.xiufeigo.dshremote.CertPin
import com.xiufeigo.dshremote.FrpcManager
import com.xiufeigo.dshremote.MainActivity
import com.xiufeigo.dshremote.ProfileStore
import com.xiufeigo.dshremote.TunnelPath
import com.xiufeigo.dshremote.TunnelReady
import com.xiufeigo.dshremote.TunnelService
import com.xiufeigo.dshremote.VisitorConfig
import com.xiufeigo.dshremote.VisitorFleet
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
	data class Connecting(
		val serverName: String,
		val stage: String,
		val previewConfig: NativeConnectionConfig? = null,
		val previewTarget: NativeActiveTarget? = null,
	) : NativeConnectionUiState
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

@Immutable
data class NativeSavedServersState(
	val tunnels: List<ProfileStore.Profile>,
	val directNodes: List<ProfileStore.DirectNode>,
	val snapshot: NativeServerSnapshot,
)

sealed interface NativeServerSaveResult {
	data class Saved(val kind: String, val id: String) : NativeServerSaveResult
	data class Invalid(val message: String) : NativeServerSaveResult
}

internal interface NativeTunnelBridge {
	fun startAndRequestSync(): Int
	fun startAndRequestSync(repairUnhealthy: Boolean): Int = startAndRequestSync()
	fun awaitSync(token: Int, timeoutMs: Long): Boolean
	fun stop()
	fun isRunning(): Boolean
	fun isVisitorReady(): Boolean = false
	fun isTunnelHealthy(port: Int): Boolean = isRunning() && (isVisitorReady() || isLoopbackOpen(port))
	fun setNativeSessionAttached(attached: Boolean)
	fun userStopGeneration(): Int
	fun isLoopbackOpen(port: Int): Boolean
}

private class AndroidTunnelBridge(private val appContext: Context) : NativeTunnelBridge {
	override fun startAndRequestSync(): Int = startAndRequestSync(false)
	override fun startAndRequestSync(repairUnhealthy: Boolean): Int {
		val prefs = appContext.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
		val token = TunnelService.issueSyncToken()
		val svc = Intent(appContext, TunnelService::class.java).apply {
			action = TunnelService.ACTION_SYNC
			putExtra(
				TunnelService.EXTRA_FLEET_SCOPE,
				if (ProfileStore.preconnectSameFrps(prefs)) TunnelService.SCOPE_SAME_FRPS else TunnelService.SCOPE_ACTIVE,
			)
			putExtra(TunnelService.EXTRA_SYNC_TOKEN, token)
			if (repairUnhealthy) putExtra(TunnelService.EXTRA_REPAIR_UNHEALTHY, true)
		}
		return try {
			if (Build.VERSION.SDK_INT >= 26) appContext.startForegroundService(svc)
			else appContext.startService(svc)
			token
		} catch (_: Exception) {
			0
		}
	}

	override fun awaitSync(token: Int, timeoutMs: Long): Boolean = TunnelService.awaitSync(token, timeoutMs)

	override fun stop() {
		try {
			appContext.stopService(Intent(appContext, TunnelService::class.java))
		} catch (_: Exception) {
		}
	}

	override fun isRunning(): Boolean = TunnelService.isRunning()
	override fun isVisitorReady(): Boolean = TunnelService.isAnyFleetVisitorListening()
	override fun isTunnelHealthy(port: Int): Boolean = TunnelService.isRunning() && TunnelService.isAnyFleetVisitorListening()
	override fun setNativeSessionAttached(attached: Boolean) = TunnelService.setNativeSessionAttached(attached)
	override fun userStopGeneration(): Int = TunnelService.userStopGeneration()
	override fun isLoopbackOpen(port: Int): Boolean = try {
		Socket().use { socket ->
			socket.connect(InetSocketAddress("127.0.0.1", port), TunnelReady.PROBE_TIMEOUT_MS.toInt())
			true
		}
	} catch (_: Exception) {
		false
	}
}

/**
 * Kotlin-first connection manager owning tunnel startup, port assignment, CertPin TOFU/CHANGED
 * verification, native gateway login/pair, and server switching without booting WebView.
 */
class NativeConnectionController internal constructor(
	private val appContext: Context?,
	private val prefs: SharedPreferences,
	mainDispatcher: CoroutineDispatcher,
	private val ioDispatcher: CoroutineDispatcher,
	private val cookieBridge: NativeCookieBridge,
	private val tunnelBridge: NativeTunnelBridge,
) {
	constructor(context: Context) : this(
		appContext = context.applicationContext,
		prefs = context.applicationContext.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE),
		mainDispatcher = Dispatchers.Main.immediate,
		ioDispatcher = Dispatchers.IO,
		cookieBridge = AndroidWebKitCookieBridge,
		tunnelBridge = AndroidTunnelBridge(context.applicationContext),
	)

	private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
	private var activeJob: Job? = null
	private var recoveryJob: Job? = null
	private val repairMutex = kotlinx.coroutines.sync.Mutex()
	private var lastTunnelRepairKickMs = 0L
	private var tunnelStopGeneration: Int? = null
	private var pendingImport: VisitorConfig? = null
	private var lastAutoReauthNamespace: String? = null
	private var lastAutoCertInspectNamespace: String? = null

	private val _state = MutableStateFlow<NativeConnectionUiState>(NativeConnectionUiState.NeedsServerSetup)
	val state: StateFlow<NativeConnectionUiState> = _state.asStateFlow()

	private val _pendingImportState = MutableStateFlow<VisitorConfig?>(null)
	val pendingImportState: StateFlow<VisitorConfig?> = _pendingImportState.asStateFlow()

	private val _serversState = MutableStateFlow(readServersSnapshot())
	val serversState: StateFlow<NativeSavedServersState> = _serversState.asStateFlow()

	private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
		if (key == null || key in SERVER_PREF_KEYS) {
			refreshServersState()
		}
	}

	init {
		ProfileStore.migrateLegacy(prefs)
		ProfileStore.migrateDirect(prefs)
		prefs.registerOnSharedPreferenceChangeListener(prefsListener)
		refreshServersState()
	}

	private fun refreshServersState() {
		_serversState.value = readServersSnapshot()
	}

	private fun readServersSnapshot(): NativeSavedServersState {
		val currentReady = _state.value as? NativeConnectionUiState.Ready
		val baseUrl = currentReady?.target?.baseUrl?.toString().orEmpty()
		return NativeSavedServersState(
			tunnels = ProfileStore.list(prefs),
			directNodes = ProfileStore.listDirect(prefs),
			snapshot = buildNativeServerSnapshot(prefs, baseUrl, currentReady?.target?.name),
		)
	}

	fun bootstrapFromIntent(intent: Intent) {
		val hasFixture = intent.hasExtra(NativeSessionsActivity.EXTRA_FIXTURE_FILE) ||
			intent.hasExtra(NativeSessionsActivity.EXTRA_BASE_URL) ||
			intent.hasExtra(NativeSessionsActivity.EXTRA_DEVICE_COOKIE) ||
			intent.hasExtra(NativeSessionsActivity.EXTRA_CERT_SHA256)
		if (hasFixture) {
			try {
				val config = NativeConnectionIntentResolver.resolve(requireNotNull(appContext), intent)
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
		lastAutoReauthNamespace = null
		lastAutoCertInspectNamespace = null
		refreshServersState()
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
		val fastCfg = buildFastPathConfig(target)
		if (fastCfg != null) {
			_state.value = NativeConnectionUiState.Ready(fastCfg, target, isFixture = false)
			refreshServersState()
			return
		}
		verifyAndFinishConnect(target)
	}

	fun connectProfile(profile: ProfileStore.Profile) {
		activeJob?.cancel()
		recoveryJob?.cancel()
		tunnelStopGeneration = tunnelBridge.userStopGeneration()
		lastAutoReauthNamespace = null
		lastAutoCertInspectNamespace = null
		val name = profile.name.ifBlank { profile.serverAddr }
		val seedFp = CertPin.normalizeFingerprint(profile.fingerprint)
		val knownPort = profile.bindPort.takeIf { VisitorFleet.legalPort(it) }
		val previewTarget = knownPort?.let { port ->
			val previewUrl = "https://127.0.0.1:$port/".toHttpUrlOrNull()!!
			val storedPin = prefs.getString(CertPin.profileKey(profile.id), null)
				?: seedFp.takeIf { it.length == 64 }
			NativeActiveTarget(
				kind = NativeExistingSessionResolver.KIND_TUNNEL,
				id = profile.id,
				name = name,
				baseUrl = previewUrl,
				profileId = profile.id,
				rawPort = port,
				secretKey = profile.secretKey,
				storedFingerprint = storedPin,
			)
		}
		val previewCfg = previewTarget?.let(::buildFastPathConfig)
		_state.value = NativeConnectionUiState.Connecting(
			serverName = name,
			stage = "正在准备加密隧道…",
			previewConfig = previewCfg,
			previewTarget = previewTarget,
		)
		ProfileStore.setActiveId(prefs, profile.id)
		rememberLast(NativeExistingSessionResolver.KIND_TUNNEL, profile.id)
		refreshServersState()
		activeJob = scope.launch {
			val assignedPort = withContext(ioDispatcher) {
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
			if (seedFp.length == 64) {
				val editor = prefs.edit()
				for (key in CertPin.seedKeys(profile.id, "127.0.0.1", assignedPort)) {
					editor.putString(key, seedFp)
				}
				editor.commit()
			}
			val syncToken = startTunnelService()
			if (syncToken > 0) {
				withContext(ioDispatcher) {
					tunnelBridge.awaitSync(syncToken, 5_000L)
				}
			}
			if (tunnelStopGeneration != tunnelBridge.userStopGeneration()) return@launch
			val ready = waitForLoopbackPort(name, assignedPort, previewCfg, previewTarget)
			if (!ready) {
				_state.value = NativeConnectionUiState.Failed(
					serverName = name,
					message = "安全隧道在 20 秒内未就绪，请检查中转地址、密钥与网络后重试。",
					target = null,
				)
				return@launch
			}
			if (tunnelStopGeneration != tunnelBridge.userStopGeneration()) return@launch
			tunnelBridge.setNativeSessionAttached(true)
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
			val fastCfg = buildFastPathConfig(target)
			if (fastCfg != null &&
				lastAutoCertInspectNamespace != fastCfg.storageNamespace() &&
				lastAutoReauthNamespace != fastCfg.storageNamespace()
			) {
				_state.value = NativeConnectionUiState.Ready(fastCfg, target, isFixture = false)
				refreshServersState()
				return@launch
			}
			verifyAndFinishConnect(target)
		}
	}

	private fun verifyAndFinishConnect(target: NativeActiveTarget) {
		activeJob?.cancel()
		_state.value = NativeConnectionUiState.Connecting(target.name, "正在校验服务器证书…")
		activeJob = scope.launch {
			val inspection = withContext(ioDispatcher) {
				NativeTlsInspector.inspect(prefs, target.baseUrl, target.profileId, target.rawPort)
			}
			when (inspection) {
				is NativeTlsInspection.Failed -> {
					_state.value = NativeConnectionUiState.Failed(target.name, "无法建立 TLS 连接：${inspection.message}", target)
				}
				is NativeTlsInspection.SystemTrusted -> {
					if (target.kind == NativeExistingSessionResolver.KIND_DIRECT) {
						prefs.edit().putBoolean(directSystemTlsKey(target.id), true).apply()
					}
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
		lastAutoReauthNamespace = null
		lastAutoCertInspectNamespace = null
		proceedAfterTls(pending.target.copy(storedFingerprint = pending.actualSha256))
	}

	fun rejectCurrentCertificate() {
		_state.value = NativeConnectionUiState.NeedsServerSetup
		refreshServersState()
	}

	private fun proceedAfterTls(target: NativeActiveTarget, forceReAuth: Boolean = false) {
		activeJob?.cancel()
		activeJob = scope.launch {
			val existingCookie = if (forceReAuth) null else readDeviceCookie(target.baseUrl)
			val probe = withContext(ioDispatcher) {
				NativeGatewayAuthClient.probeGatewaySession(target.baseUrl, target.storedFingerprint, existingCookie)
			}
			when (probe) {
				is NativeGatewaySessionProbe.Authenticated -> {
					if (existingCookie != null) {
						saveMirroredCookie(target.kind, target.id, existingCookie)
						val config = NativeConnectionConfig.fromStoredCredential(
							rawBaseUrl = target.baseUrl.toString(),
							rawCookie = existingCookie,
							storedCertificateSha256 = target.storedFingerprint,
						)
						_state.value = NativeConnectionUiState.Ready(config, target, isFixture = false)
						refreshServersState()
						return@launch
					}
				}
				is NativeGatewaySessionProbe.NoGatewayAuthEndpoint -> {
					if (existingCookie != null) {
						saveMirroredCookie(target.kind, target.id, existingCookie)
						val config = NativeConnectionConfig.fromStoredCredential(
							rawBaseUrl = target.baseUrl.toString(),
							rawCookie = existingCookie,
							storedCertificateSha256 = target.storedFingerprint,
						)
						_state.value = NativeConnectionUiState.Ready(config, target, isFixture = false)
						refreshServersState()
						return@launch
					}
				}
				is NativeGatewaySessionProbe.TlsRejected -> {
					_state.value = NativeConnectionUiState.Failed(target.name, "无法校验服务器证书：${probe.message}", target)
					return@launch
				}
				is NativeGatewaySessionProbe.Unreachable -> {
					_state.value = NativeConnectionUiState.Failed(target.name, "无法连接到服务器：${probe.message}", target)
					return@launch
				}
				is NativeGatewaySessionProbe.NeedsAuth -> Unit
			}
			val probedMode = (probe as? NativeGatewaySessionProbe.NeedsAuth)?.mode ?: "login"
			// Tunnel profiles carry the shared visitor secret; exchange automatically before prompting.
			if (target.secretKey.isNotBlank()) {
				_state.value = NativeConnectionUiState.Connecting(target.name, "正在自动登录设备…")
				val auth = withContext(ioDispatcher) {
					NativeGatewayAuthClient.loginWithSecret(
						baseUrl = target.baseUrl,
						storedPin = target.storedFingerprint,
						secret = target.secretKey,
						deviceLabel = NativeGatewayAuthClient.resolveDeviceLoginName(prefs),
						cookieBridge = cookieBridge,
					)
				}
				when (auth) {
					is NativeAuthResult.Success -> {
						saveMirroredCookie(target.kind, target.id, auth.issuedCookieHeader)
						val config = NativeConnectionConfig.fromStoredCredential(
							rawBaseUrl = target.baseUrl.toString(),
							rawCookie = auth.issuedCookieHeader,
							storedCertificateSha256 = target.storedFingerprint,
						)
						_state.value = NativeConnectionUiState.Ready(config, target, isFixture = false)
						refreshServersState()
						return@launch
					}
					is NativeAuthResult.Failure -> {
						if (auth.code == "auth-rejected" || auth.code == "rate-limited") {
							_state.value = NativeConnectionUiState.NeedsAuth(
								target = target,
								mode = "login",
								errorMessage = auth.message,
							)
							return@launch
						}
						if (auth.code == "certificate-untrusted" || auth.code == "network-unavailable") {
							_state.value = NativeConnectionUiState.Failed(target.name, auth.message, target)
							return@launch
						}
					}
				}
			}
			_state.value = NativeConnectionUiState.NeedsAuth(target = target, mode = probedMode)
		}
	}

	fun submitAuth(secretOrCode: String, mode: String) {
		val current = _state.value as? NativeConnectionUiState.NeedsAuth ?: return
		if (secretOrCode.isBlank()) {
			_state.value = current.copy(errorMessage = "请输入内容后再继续")
			return
		}
		lastAutoReauthNamespace = null
		_state.value = current.copy(isSubmitting = true, errorMessage = null, mode = mode)
		activeJob?.cancel()
		activeJob = scope.launch {
			val deviceLabel = NativeGatewayAuthClient.resolveDeviceLoginName(prefs)
			val result = withContext(ioDispatcher) {
				if (mode == "pair") {
					NativeGatewayAuthClient.pairWithCode(
						baseUrl = current.target.baseUrl,
						storedPin = current.target.storedFingerprint,
						code = secretOrCode,
						deviceLabel = deviceLabel,
						cookieBridge = cookieBridge,
					)
				} else {
					NativeGatewayAuthClient.loginWithSecret(
						baseUrl = current.target.baseUrl,
						storedPin = current.target.storedFingerprint,
						secret = secretOrCode,
						deviceLabel = deviceLabel,
						cookieBridge = cookieBridge,
					)
				}
			}
			when (result) {
				is NativeAuthResult.Success -> {
					saveMirroredCookie(current.target.kind, current.target.id, result.issuedCookieHeader)
					val config = NativeConnectionConfig.fromStoredCredential(
						rawBaseUrl = current.target.baseUrl.toString(),
						rawCookie = result.issuedCookieHeader,
						storedCertificateSha256 = current.target.storedFingerprint,
					)
					_state.value = NativeConnectionUiState.Ready(config, current.target, isFixture = false)
					refreshServersState()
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
		clearMirroredCookie(target.kind, target.id)
		if (!isLoopbackHost(target.baseUrl.host)) {
			cookieBridge.clearDeviceCookies(target.baseUrl)
		}
		lastAutoReauthNamespace = null
		proceedAfterTls(target, forceReAuth = true)
	}

	fun recoverFromUnauthenticated(failedConfig: NativeConnectionConfig) {
		val ready = _state.value as? NativeConnectionUiState.Ready ?: return
		if (ready.isFixture) return
		val target = ready.target ?: return
		val ns = failedConfig.storageNamespace()
		if (ready.config.storageNamespace() != ns || lastAutoReauthNamespace == ns) return
		lastAutoReauthNamespace = ns
		clearMirroredCookie(target.kind, target.id)
		proceedAfterTls(target, forceReAuth = true)
	}

	fun recoverFromCertificateUntrusted(failedConfig: NativeConnectionConfig) {
		val ready = _state.value as? NativeConnectionUiState.Ready ?: return
		if (ready.isFixture) return
		val target = ready.target ?: return
		val ns = failedConfig.storageNamespace()
		if (ready.config.storageNamespace() != ns || lastAutoCertInspectNamespace == ns) return
		lastAutoCertInspectNamespace = ns
		if (target.kind == NativeExistingSessionResolver.KIND_DIRECT) {
			prefs.edit().remove(directSystemTlsKey(target.id)).apply()
		}
		verifyAndFinishConnect(target)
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
		refreshServersState()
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

	fun saveDirectNode(existingId: String?, name: String, rawUrl: String): String? =
		(saveDirectNodeResult(existingId, name, rawUrl) as? NativeServerSaveResult.Invalid)?.message

	fun saveDirectNodeResult(existingId: String?, name: String, rawUrl: String): NativeServerSaveResult {
		val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return NativeServerSaveResult.Invalid("请输入合法的 HTTPS 地址")
		if (parsed.scheme != "https") return NativeServerSaveResult.Invalid("网关地址必须使用 https://")
		val node = ProfileStore.DirectNode().apply {
			id = existingId.orEmpty()
			this.name = name.trim().ifBlank { parsed.host }
			url = parsed.newBuilder().encodedPath("/").query(null).fragment(null).build().toString()
		}
		if (!node.isValid) return NativeServerSaveResult.Invalid("无效的网关地址")
		ProfileStore.upsertDirect(prefs, node)
		refreshServersState()
		return NativeServerSaveResult.Saved(NativeExistingSessionResolver.KIND_DIRECT, node.id)
	}

	fun deleteDirectNode(id: String) {
		val removed = ProfileStore.listDirect(prefs).firstOrNull { it.id == id }
		val wasActive = currentTargetId(NativeExistingSessionResolver.KIND_DIRECT) == id
		ProfileStore.deleteDirect(prefs, id)
		clearMirroredCookie(NativeExistingSessionResolver.KIND_DIRECT, id)
		prefs.edit().remove(directSystemTlsKey(id)).apply()
		removed?.url?.toHttpUrlOrNull()?.let { parsed ->
			prefs.edit().remove(CertPin.HOST_PREFIX + CertPin.hostLabel(parsed.host, parsed.port)).apply()
		}
		clearLastIfMatches(NativeExistingSessionResolver.KIND_DIRECT, id)
		refreshServersState()
		if (wasActive) {
			lastAutoReauthNamespace = null
			if (!connectLastServer()) {
				stopActiveTunnel()
				_state.value = NativeConnectionUiState.NeedsServerSetup
				refreshServersState()
			}
		}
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
	): String? = (saveTunnelProfileResult(
		existingId, name, serverAddr, serverPort, tunnelName, authToken, secretKey, strategy,
	) as? NativeServerSaveResult.Invalid)?.message

	fun saveTunnelProfileResult(
		existingId: String?,
		name: String,
		serverAddr: String,
		serverPort: Int,
		tunnelName: String,
		authToken: String,
		secretKey: String,
		strategy: String? = null,
	): NativeServerSaveResult {
		if (serverAddr.isBlank() || serverPort !in 1..65535 || authToken.isBlank() || secretKey.isBlank()) {
			return NativeServerSaveResult.Invalid("请填写完整的 VPS 地址、控制端口、登录密钥与访客密钥")
		}
		if (!ProfileStore.isValidTunnelNameInput(tunnelName)) {
			return NativeServerSaveResult.Invalid("隧道名只能以字母开头，仅含字母、数字、- 和 _，最长 32 位")
		}
		val existing = existingId?.let { ProfileStore.get(prefs, it) }
		val prevStrategy = existing?.let { ProfileStore.effectiveStrategy(it) }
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
		if (strategy != null && prevStrategy != null && prevStrategy != ProfileStore.effectiveStrategy(profile)) {
			val rawSticky = prefs.getString(TunnelService.KEY_STICKY_RELAY_CACHE, "").orEmpty()
			if (rawSticky.isNotEmpty()) {
				val frpsKey = profile.serverAddr.trim().lowercase(java.util.Locale.ROOT) +
					"\n" + profile.serverPort + "\n" + profile.authToken
				val cleared = TunnelPath.clearPersistedForFrps(rawSticky, frpsKey)
				prefs.edit().putString(TunnelService.KEY_STICKY_RELAY_CACHE, cleared).apply()
			}
		}
		refreshServersState()
		return NativeServerSaveResult.Saved(NativeExistingSessionResolver.KIND_TUNNEL, profile.id)
	}

	fun handleSavedWithoutExplicitConnect(
		result: NativeServerSaveResult.Saved,
		previousTunnel: ProfileStore.Profile? = null,
		previousDirect: ProfileStore.DirectNode? = null,
	) {
		val current = _state.value
		when (result.kind) {
			NativeExistingSessionResolver.KIND_TUNNEL -> {
				val updated = ProfileStore.get(prefs, result.id) ?: return
				val matchesActive = when (current) {
					is NativeConnectionUiState.Ready -> current.target?.kind == result.kind && current.target.id == result.id
					is NativeConnectionUiState.Failed -> current.target?.kind == result.kind && current.target.id == result.id
					is NativeConnectionUiState.NeedsAuth -> current.target.kind == result.kind && current.target.id == result.id
					else -> false
				}
				if (matchesActive) {
					val paramsChanged = previousTunnel == null ||
						previousTunnel.serverAddr != updated.serverAddr ||
						previousTunnel.serverPort != updated.serverPort ||
						previousTunnel.tunnelName != updated.tunnelName ||
						previousTunnel.authToken != updated.authToken ||
						previousTunnel.secretKey != updated.secretKey ||
						ProfileStore.effectiveStrategy(previousTunnel) != ProfileStore.effectiveStrategy(updated)
					if (current is NativeConnectionUiState.Ready && !paramsChanged) {
						val newName = updated.name.ifBlank { updated.serverAddr }
						_state.value = current.copy(target = current.target?.copy(name = newName))
						refreshServersState()
					} else {
						connectProfile(updated)
					}
				} else if (tunnelBridge.isRunning()) {
					startTunnelService()
				}
			}
			NativeExistingSessionResolver.KIND_DIRECT -> {
				val updated = ProfileStore.listDirect(prefs).firstOrNull { it.id == result.id } ?: return
				val matchesActive = when (current) {
					is NativeConnectionUiState.Ready -> current.target?.kind == result.kind && current.target.id == result.id
					is NativeConnectionUiState.Failed -> current.target?.kind == result.kind && current.target.id == result.id
					is NativeConnectionUiState.NeedsAuth -> current.target.kind == result.kind && current.target.id == result.id
					else -> false
				}
				if (matchesActive) {
					val urlChanged = previousDirect == null || previousDirect.url != updated.url
					if (current is NativeConnectionUiState.Ready && !urlChanged) {
						val newName = updated.name.ifBlank { updated.url }
						_state.value = current.copy(target = current.target?.copy(name = newName))
						refreshServersState()
					} else {
						connectDirect(updated)
					}
				}
			}
		}
	}

	fun deleteTunnelProfile(id: String) {
		val wasActive = currentTargetId(NativeExistingSessionResolver.KIND_TUNNEL) == id
		ProfileStore.delete(prefs, id)
		clearMirroredCookie(NativeExistingSessionResolver.KIND_TUNNEL, id)
		prefs.edit().remove(CertPin.profileKey(id)).apply()
		clearLastIfMatches(NativeExistingSessionResolver.KIND_TUNNEL, id)
		refreshServersState()
		if (wasActive) {
			lastAutoReauthNamespace = null
			if (!connectLastServer()) {
				stopActiveTunnel()
				_state.value = NativeConnectionUiState.NeedsServerSetup
				refreshServersState()
			}
		} else if (tunnelBridge.isRunning()) {
			startTunnelService()
		}
	}

	fun stopActiveTunnel() {
		releaseTunnelAttachment()
		tunnelBridge.stop()
	}

	fun isTunnelRunning(): Boolean = tunnelBridge.isRunning()

	private fun releaseTunnelAttachment() {
		recoveryJob?.cancel()
		tunnelStopGeneration = null
		tunnelBridge.setNativeSessionAttached(false)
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
			tunnelStopGeneration == tunnelBridge.userStopGeneration() &&
			ProfileStore.getActiveId(prefs) == target.profileId
		if (!stillCurrent()) return
		recoveryJob = scope.launch {
			val profile = ProfileStore.get(prefs, target.profileId) ?: return@launch
			if (!profile.isValid || ProfileStore.tunnelUnavailable(profile)) return@launch
			if (profile.bindPort != target.rawPort) {
				connectProfile(profile)
				return@launch
			}
			val healthy = withContext(ioDispatcher) {
				tunnelBridge.isTunnelHealthy(target.rawPort)
			}
			if (!stillCurrent()) return@launch
			if (!healthy) {
				val token = tunnelBridge.startAndRequestSync(repairUnhealthy = true)
				if (token > 0) {
					withContext(ioDispatcher) { tunnelBridge.awaitSync(token, 5_000L) }
				}
				// Unlike cold start, never replace the visible workspace with Connecting.
				withTimeoutOrNull(TunnelReady.TUNNEL_READY_TIMEOUT_MS.toLong()) {
					var attempts = 0
					while (stillCurrent()) {
						val ok = withContext(ioDispatcher) {
							tunnelBridge.isTunnelHealthy(target.rawPort) || tunnelBridge.isLoopbackOpen(target.rawPort)
						}
						if (ok) break
						delay(TunnelReady.nextDelayMs(++attempts).toLong())
					}
				}
			}
			if (!stillCurrent()) return@launch
			if (tunnelBridge.isRunning()) tunnelBridge.setNativeSessionAttached(true)
			onReady(!healthy)
		}
	}

	internal fun cancelForegroundRecovery() {
		recoveryJob?.cancel()
	}

	internal suspend fun repairTunnelIfNeeded(failedConfig: NativeConnectionConfig): Boolean {
		repairMutex.lock()
		try {
			val ready = _state.value as? NativeConnectionUiState.Ready ?: return false
			if (ready.isFixture) return false
			if (ready.config.storageNamespace() != failedConfig.storageNamespace()) return false
			val target = ready.target ?: return false
			if (target.kind != NativeExistingSessionResolver.KIND_TUNNEL) return false
			if (tunnelStopGeneration != tunnelBridge.userStopGeneration()) return false
			val profile = ProfileStore.get(prefs, target.profileId) ?: return false
			if (!profile.isValid || ProfileStore.tunnelUnavailable(profile)) return false
			if (profile.bindPort != target.rawPort) {
				withContext(scope.coroutineContext) { connectProfile(profile) }
				return true
			}
			val healthy = withContext(ioDispatcher) {
				tunnelBridge.isTunnelHealthy(target.rawPort)
			}
			val now = System.currentTimeMillis()
			if (healthy && now - lastTunnelRepairKickMs < 15_000L) return true
			lastTunnelRepairKickMs = now
			val token = tunnelBridge.startAndRequestSync(repairUnhealthy = true)
			if (token > 0) {
				withContext(ioDispatcher) { tunnelBridge.awaitSync(token, 5_000L) }
			}
			val deadline = System.currentTimeMillis() + 8_000L
			var attempts = 0
			while (System.currentTimeMillis() < deadline) {
				if (tunnelStopGeneration != tunnelBridge.userStopGeneration()) return false
				val ok = withContext(ioDispatcher) {
					tunnelBridge.isTunnelHealthy(target.rawPort) || tunnelBridge.isLoopbackOpen(target.rawPort)
				}
				if (ok) {
					if (tunnelBridge.isRunning()) tunnelBridge.setNativeSessionAttached(true)
					return true
				}
				delay(TunnelReady.nextDelayMs(++attempts).toLong())
			}
			if (tunnelBridge.isRunning()) tunnelBridge.setNativeSessionAttached(true)
			return withContext(ioDispatcher) {
				tunnelBridge.isTunnelHealthy(target.rawPort) || tunnelBridge.isLoopbackOpen(target.rawPort)
			}
		} finally {
			repairMutex.unlock()
		}
	}

	fun clearServerPin(kind: String, id: String, rawUrl: String?) {
		val key = if (kind == NativeExistingSessionResolver.KIND_TUNNEL) {
			CertPin.profileKey(id)
		} else {
			prefs.edit().remove(directSystemTlsKey(id)).apply()
			val parsed = rawUrl?.toHttpUrlOrNull() ?: return
			CertPin.HOST_PREFIX + CertPin.hostLabel(parsed.host, parsed.port)
		}
		prefs.edit().remove(key).apply()
	}

	fun listSavedServers(): NativeServerSnapshot = readServersSnapshot().snapshot

	fun listTunnelProfiles(): List<ProfileStore.Profile> = ProfileStore.list(prefs)
	fun listDirectNodes(): List<ProfileStore.DirectNode> = ProfileStore.listDirect(prefs)

	fun retryCurrent() {
		lastAutoReauthNamespace = null
		val current = _state.value
		val target = when (current) {
			is NativeConnectionUiState.Failed -> current.target
			else -> null
		}
		if (target != null) {
			connectById(target.kind, target.id)
		} else if (!connectLastServer()) {
			_state.value = NativeConnectionUiState.NeedsServerSetup
			refreshServersState()
		}
	}

	private fun currentTargetId(kind: String): String? {
		val target = when (val current = _state.value) {
			is NativeConnectionUiState.Ready -> current.target
			is NativeConnectionUiState.Failed -> current.target
			is NativeConnectionUiState.NeedsAuth -> current.target
			is NativeConnectionUiState.NeedsCertTrust -> current.target
			else -> null
		} ?: return null
		return target.id.takeIf { target.kind == kind }
	}

	private fun clearLastIfMatches(kind: String, id: String) {
		val lastKind = prefs.getString(NativeExistingSessionResolver.KEY_LAST_KIND, "").orEmpty()
		val lastId = prefs.getString(NativeExistingSessionResolver.KEY_LAST_ID, "").orEmpty()
		if (lastKind == kind && lastId == id) {
			prefs.edit()
				.remove(NativeExistingSessionResolver.KEY_LAST_KIND)
				.remove(NativeExistingSessionResolver.KEY_LAST_ID)
				.apply()
		}
	}

	private fun isLoopbackHost(host: String): Boolean =
		host == "127.0.0.1" || host.equals("localhost", ignoreCase = true) || host == "::1" || host == "[::1]"

	private fun targetCookieKey(kind: String, id: String): String = "native_device_cookie_${kind}_$id"
	private fun directSystemTlsKey(id: String): String = "native_direct_sys_tls_$id"

	private fun readMirroredCookie(kind: String, id: String): String? =
		prefs.getString(targetCookieKey(kind, id), null)?.takeIf { it.isNotBlank() }

	private fun saveMirroredCookie(kind: String, id: String, cookie: String) {
		val trimmed = cookie.trim()
		if (trimmed.isEmpty()) return
		prefs.edit().putString(targetCookieKey(kind, id), trimmed).apply()
	}

	private fun clearMirroredCookie(kind: String, id: String) {
		prefs.edit().remove(targetCookieKey(kind, id)).apply()
	}

	private fun buildFastPathConfig(target: NativeActiveTarget): NativeConnectionConfig? {
		val mirrored = readMirroredCookie(target.kind, target.id) ?: return null
		val hasTrustedTls = (target.storedFingerprint?.length == 64) ||
			(target.kind == NativeExistingSessionResolver.KIND_DIRECT && prefs.getBoolean(directSystemTlsKey(target.id), false))
		if (!hasTrustedTls) return null
		return try {
			NativeConnectionConfig.fromStoredCredential(
				rawBaseUrl = target.baseUrl.toString(),
				rawCookie = mirrored,
				storedCertificateSha256 = target.storedFingerprint,
			)
		} catch (_: Exception) {
			null
		}
	}

	private fun startTunnelService(): Int = tunnelBridge.startAndRequestSync()

	private suspend fun waitForLoopbackPort(
		name: String,
		port: Int,
		previewConfig: NativeConnectionConfig? = null,
		previewTarget: NativeActiveTarget? = null,
	): Boolean = withContext(ioDispatcher) {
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
				if (tunnelBridge.isVisitorReady()) return@withContext true
				val elapsed = System.currentTimeMillis() - start
				// Avoid triggering a phantom xtcp dial via naked Socket.connect on real Android while frpc starts.
				if (tunnelBridge !is AndroidTunnelBridge || elapsed >= 250L) {
					if (tunnelBridge.isLoopbackOpen(port)) return@withContext true
				}
				attempts++
				_state.value = NativeConnectionUiState.Connecting(
					serverName = name,
					stage = TunnelReady.waitingLabel(elapsed),
					previewConfig = previewConfig,
					previewTarget = previewTarget,
				)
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

	private fun readDeviceCookie(url: HttpUrl): String? {
		val raw = cookieBridge.readCookieHeader(url)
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
		prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
		activeJob?.cancel()
		scope.cancel()
		releaseTunnelAttachment()
	}

	companion object {
		private val SERVER_PREF_KEYS = setOf(
			"vp_profiles",
			"vp_active_id",
			ProfileStore.KEY_DIRECT_NODES,
			ProfileStore.KEY_DIRECT_ACTIVE,
			NativeExistingSessionResolver.KEY_LAST_KIND,
			NativeExistingSessionResolver.KEY_LAST_ID,
		)
	}
}

internal const val DEFAULT_TUNNEL_SERVER_PORT = 7000

internal fun parseTunnelServerPortInput(raw: String): Int {
	val trimmed = raw.trim()
	if (trimmed.isEmpty()) return DEFAULT_TUNNEL_SERVER_PORT
	return trimmed.toIntOrNull() ?: -1
}
