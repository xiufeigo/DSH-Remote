package com.xiufeigo.dshremote.nativeui

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.File
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** Immutable in-memory connection config. Deliberately not a data class: toString must not leak Cookie. */
@Immutable
class NativeConnectionConfig internal constructor(
	internal val baseUrl: HttpUrl,
	private val deviceCookie: String,
	private val certificateSha256: String?,
	private val systemTrustAllowed: Boolean,
) {
	internal fun cookieHeader(): String = deviceCookie
	internal fun originHeader(): String {
		val port = baseUrl.port
		return if (port == HttpUrl.defaultPort(baseUrl.scheme)) {
			"${baseUrl.scheme}://${baseUrl.host}"
		} else {
			"${baseUrl.scheme}://${baseUrl.host}:$port"
		}
	}
	internal fun certificateSha256(): String? = certificateSha256
	internal fun systemTrustAllowed(): Boolean = systemTrustAllowed
	internal fun storageNamespace(): String {
		val digest = MessageDigest.getInstance("SHA-256")
			.digest((baseUrl.toString() + "\n" + deviceCookie).toByteArray(Charsets.UTF_8))
		val out = StringBuilder(64)
		for (byte in digest) out.append(String.format(Locale.US, "%02x", byte.toInt() and 0xff))
		return out.toString()
	}

	companion object {
		/** Explicit isolated fixture mode: a known pin is mandatory and system CA cannot bypass it. */
		fun create(rawBaseUrl: String, rawCookie: String, rawCertificateSha256: String): NativeConnectionConfig =
			createInternal(rawBaseUrl, rawCookie, rawCertificateSha256, allowSystemTrust = false)

		/** Existing App session mode: same system-CA-first semantics as PinnedFetch, with stored-pin fallback. */
		fun fromStoredCredential(
			rawBaseUrl: String,
			rawCookie: String,
			storedCertificateSha256: String?,
		): NativeConnectionConfig = createInternal(
			rawBaseUrl,
			rawCookie,
			storedCertificateSha256.orEmpty(),
			allowSystemTrust = true,
		)

		private fun createInternal(
			rawBaseUrl: String,
			rawCookie: String,
			rawCertificateSha256: String,
			allowSystemTrust: Boolean,
		): NativeConnectionConfig {
			val base = rawBaseUrl.trim().toHttpUrlOrNull()
				?: throw NativeApiException("invalid-endpoint", null, "Invalid gateway URL")
			if (base.scheme != "https" || base.encodedPath != "/" || base.query != null ||
				base.fragment != null || base.username.isNotEmpty() || base.password.isNotEmpty()
			) {
				throw NativeApiException("invalid-endpoint", null, "Native API requires a root HTTPS gateway URL")
			}
			if (rawCookie.length > 8_192 || rawCookie.contains('\r') || rawCookie.contains('\n')) {
				throw NativeApiException("invalid-credential", null, "Invalid device credential")
			}
			val deviceCookies = rawCookie.split(';')
				.map { it.trim() }
				.filter { part ->
					val eq = part.indexOf('=')
					if (eq <= 0 || eq == part.length - 1) return@filter false
					val name = part.substring(0, eq).trim()
					name == "dr_device" || (name.startsWith("dr_device_") && name.length > "dr_device_".length)
				}
			val cookie = deviceCookies.joinToString("; ")
			if (cookie.isEmpty() || cookie.length > 4_096) {
				throw NativeApiException("invalid-credential", null, "Missing device credential")
			}
			val fingerprint = rawCertificateSha256.trim().replace(":", "").lowercase(Locale.US)
			if (fingerprint.isEmpty() && !allowSystemTrust) {
				throw NativeApiException("invalid-certificate-pin", null, "Missing SHA-256 certificate pin")
			}
			if (fingerprint.isNotEmpty() && !Regex("[0-9a-f]{64}").matches(fingerprint)) {
				throw NativeApiException("invalid-certificate-pin", null, "Invalid SHA-256 certificate pin")
			}
			return NativeConnectionConfig(
				base,
				cookie,
				fingerprint.ifEmpty { null },
				allowSystemTrust,
			)
		}
	}
}

interface NativeSessionApi {
	suspend fun loadSnapshot(): NativeSessionSnapshot
	suspend fun listDirectories(path: String?): NativeDirectoryListing
	suspend fun createDirectory(path: String, name: String): String =
		throw NativeApiException("capability-unavailable", 503, "Remote mkdir unavailable")
	suspend fun createSession(cwd: String): NativeMutationReceipt
	suspend fun createSessionInWorkspace(
		workspaceId: String? = null,
		cwd: String? = null,
		agentPreset: String? = null,
	): NativeMutationReceipt = createSession(cwd.orEmpty())
	suspend fun loadHostSettingsDirectory(): NativeHostSettingsDirectory
	suspend fun loadHostSettingsDetail(ns: String): NativeHostSettingsDetail
	suspend fun mutateHostSetting(ns: String, path: List<String>, valueJson: String, expectedRevision: Long): NativeHostSettingsDetail
	suspend fun unsetHostSetting(ns: String, path: List<String>, expectedRevision: Long): NativeHostSettingsDetail =
		throw NativeApiException("capability-unavailable", 503, "Host setting unset unavailable")
	fun streamWorkspaces(): Flow<NativeWorkspaceFollowEvent> = kotlinx.coroutines.flow.emptyFlow()
	fun streamSessionListEvents(): Flow<NativeSessionListEvent> = kotlinx.coroutines.flow.emptyFlow()
	suspend fun createWorkspace(path: String, acceptInstallationDirectory: Boolean = false): NativeWorkspaceView? = null
	suspend fun loadAgentPresets(): NativeAgentPresetRoster? = null
	suspend fun readAgentPresetSource(id: String): String? = null
	suspend fun loadAccountNotifications(locale: String = "zh-CN"): List<NativeAccountNotification> = emptyList()
	suspend fun dismissAccountNotification(id: String): Boolean = false
	suspend fun loadAutoReviewSafeCalls(): Pair<Boolean, Boolean>? = null
	suspend fun setAutoReviewSafeCalls(enabled: Boolean): Boolean = false
	suspend fun renameWorkspace(workspaceId: String, title: String): NativeWorkspaceView? = null
	suspend fun deleteWorkspace(workspaceId: String): Boolean = false
	suspend fun archiveAllWorkspaceSessions(workspaceId: String): Set<String>? = null
	suspend fun pinSession(sessionId: String): List<String>? = null
	suspend fun unpinSession(sessionId: String): List<String>? = null
	suspend fun archiveSession(sessionId: String, stopActivity: Boolean = true): Set<String>? = null
	suspend fun unarchiveSession(sessionId: String): Set<String>? = null
	suspend fun renameSession(sessionId: String, title: String): String? = null
	suspend fun forkSession(sessionId: String, atSeq: Long? = null): String? = null
	suspend fun loadAccountState(): NativeAccountState? = null
	suspend fun loadAccountProfile(locale: String = "zh-CN"): NativeAccountProfile? = null
	suspend fun loadAccountBalance(locale: String = "zh-CN"): NativeAccountBalance? = null
	suspend fun signOutAccount(): Boolean = false
	suspend fun listPluginBundles(): List<NativePluginBundleInfo> = emptyList()
	suspend fun listRuntimePlugins(): List<NativeRuntimePluginInfo> = emptyList()
	suspend fun readPluginBundleDetail(name: String, language: String = "zh-CN"): NativePluginBundleDetail =
		NativePluginBundleDetail(found = false)
	suspend fun setPluginBundleEnabled(name: String, enabled: Boolean): Boolean = false
	suspend fun setPluginRowEnabled(entryId: String, enabled: Boolean): Boolean = false
	suspend fun installPluginBundle(spec: String, registry: String? = null): NativePluginChangeResult =
		NativePluginChangeResult(changed = false, application = "failed", errorCode = "capability-unavailable")
	suspend fun removePluginBundle(name: String): NativePluginChangeResult =
		NativePluginChangeResult(changed = false, application = "failed", errorCode = "capability-unavailable")
	suspend fun listPluginMarketIndexes(): List<NativeMarketIndexSummary> = emptyList()
	suspend fun searchPluginMarket(url: String, queryText: String = "", offset: Int = 0, limit: Int = 30): List<NativeMarketEntry> = emptyList()
	suspend fun readPluginMarketDetail(url: String, name: String, version: String, language: String = "zh-CN"): NativePluginBundleDetail =
		NativePluginBundleDetail(found = false)
	suspend fun listSchedules(): List<NativeScheduleEntry> = emptyList()
	suspend fun createSchedule(title: String, prompt: String, timingJson: String, targetJson: String? = null): NativeScheduleEntry? = null
	suspend fun editSchedule(id: String, action: String, patchJson: String? = null, expectedUpdatedAt: String? = null): Boolean = false
	suspend fun runSchedule(id: String): Boolean = false
	suspend fun loadScheduleHistory(id: String, limit: Int = 20): List<NativeScheduleDeliveryRecord> = emptyList()
	suspend fun deleteInactiveSchedules(): Int = 0
	suspend fun setPluginMarketIndexes(urls: List<String>): Boolean = false
	suspend fun loadProviderStatuses(): List<NativeProviderStatusInfo> = emptyList()
	suspend fun loadModelsSettingsSnapshot(): NativeModelsSettingsSnapshot = NativeModelsSettingsSnapshot(providers = loadProviderStatuses())
	suspend fun mutateSettingsOps(ns: String, opsJsonArray: String, expectedRevision: Long?): Pair<Boolean, String?> =
		false to "Settings mutation unavailable"
	suspend fun discoverProviderModels(
		settingsNs: String,
		provider: String? = null,
		baseUrl: String? = null,
		apiProtocol: String? = null,
		apiKey: String? = null,
	): Result<List<NativeDiscoveredModel>> = Result.failure(NativeApiException("capability-unavailable", 503, "Model discovery unavailable"))
	suspend fun saveCustomProvider(providerId: String, apiProtocol: String, baseUrl: String, apiKeyRef: String?, modelId: String): Boolean = false
	suspend fun removeCustomProvider(providerId: String): Boolean = false
	suspend fun loadStallCaptures(): List<NativeStallCaptureSummary> = throw UnsupportedOperationException()
	suspend fun loadGlobalControls(): NativeSessionControls? = null
	suspend fun setCredential(ref: String, value: String): Boolean = false
	suspend fun unsetCredential(ref: String): Boolean = false
	suspend fun loadQuotaMeterProviders(probe: Boolean = true): List<NativeQuotaProviderEntry>? = null
	suspend fun mutateQuotaMeterGateway(provider: String? = null, family: String? = null, resetSuppressed: Boolean = false): List<NativeQuotaProviderEntry>? = null
	suspend fun loadPluginUiCatalog(
		cachedFragments: Map<String, NativePluginUiCatalog> = emptyMap(),
	): Pair<NativePluginUiCatalog, Map<String, NativePluginUiCatalog>> = NativePluginUiCatalog() to cachedFragments
	fun evictIdleConnections() {}
	fun close() {}
}

interface NativeTimelineApi {
	suspend fun loadCapabilities(): NativeHello
	suspend fun loadTimeline(sessionId: String): NativeTimelineSnapshot
	suspend fun loadHistory(sessionId: String, beforeSeq: Long, throughSeq: Long): NativeTimelineSnapshot
	suspend fun loadControls(sessionId: String): NativeSessionControls
	suspend fun selectModel(sessionId: String, selection: NativeModelSelection): NativeModelMutationReceipt
	suspend fun selectPermission(sessionId: String, preset: String, dangerConfirmed: Boolean): NativePermissionMutationReceipt
	suspend fun selectAgentPreset(sessionId: String, agentPreset: String): String? = null
	suspend fun loadSessionProjections(sessionId: String): NativeSessionProjections? = null
	suspend fun updateQueueItem(sessionId: String, itemId: String, actionKind: String, editedText: String? = null): Boolean = false
	suspend fun resumeQueue(sessionId: String): Boolean = false
	suspend fun renderOfficeDocumentPdf(sessionId: String, path: String): ByteArray? = null
	suspend fun sendPrompt(sessionId: String, text: String, clientRequestId: String, attachmentReceiptIds: List<String>): NativeMutationReceipt
	suspend fun sendPromptWithMode(
		sessionId: String,
		text: String,
		clientRequestId: String,
		attachmentReceiptIds: List<String>,
		mode: String,
	): NativeMutationReceipt = sendPrompt(sessionId, text, clientRequestId, attachmentReceiptIds)
	suspend fun uploadAttachment(sessionId: String, file: File, name: String, imageMediaType: String?): NativeAttachmentUploadReceipt
	suspend fun loadImage(sessionId: String, attachment: NativeTimelineAttachment): ByteArray
	suspend fun loadLocalMedia(path: String): ByteArray? = null
	suspend fun listWorkspaceFiles(sessionId: String, path: String?): NativeWorkspaceFileListing
	suspend fun readWorkspaceFile(sessionId: String, path: String, offset: Long, length: Int): NativeWorkspaceFileChunk
	suspend fun readWorkspaceFileText(sessionId: String, path: String, offset: Int = 1, limit: Int = 400): NativeWorkspaceFileText? = null
	suspend fun searchWorkspaceFiles(sessionId: String, rootPath: String, query: String, includeHidden: Boolean = false): NativeWorkspaceSearchResult? = null
	suspend fun listMessageFeedback(sessionId: String): Map<String, NativeFeedbackItem> = emptyMap()
	suspend fun putMessageFeedback(sessionId: String, messageId: String, rating: String, ifVersion: String?): NativeFeedbackItem? = null
	suspend fun deleteMessageFeedback(sessionId: String, messageId: String, ifVersion: String): Boolean = false
	suspend fun forkTimelineSession(sessionId: String, atSeq: Long? = null): String? = null
	suspend fun renameTimelineSession(sessionId: String, title: String): String? = null
	suspend fun listTerminals(sessionId: String): List<NativeTerminalInfo> = emptyList()
	suspend fun listTerminalShells(sessionId: String): List<NativeTerminalShell> = emptyList()
	suspend fun createTerminal(sessionId: String, id: String, cols: Int = 80, rows: Int = 24, shellPath: String? = null): NativeTerminalInfo =
		throw NativeApiException("capability-unavailable", 503, "Remote terminal unavailable")
	suspend fun closeTerminal(sessionId: String, id: String): Boolean = false
	suspend fun handBackTerminal(sessionId: String, id: String, confirmed: Boolean = true): String = "unavailable"
	fun watchTerminals(sessionId: String): Flow<List<NativeTerminalInfo>> = kotlinx.coroutines.flow.emptyFlow()
	fun attachTerminal(sessionId: String, terminalId: String): NativeTerminalConnection? = null
	suspend fun loadQuotaMeterReading(provider: String, model: String? = null): NativeQuotaReading? = null
	suspend fun loadStallCaptures(): List<NativeStallCaptureSummary> = throw UnsupportedOperationException()
	suspend fun cancel(sessionId: String): NativeMutationReceipt
	suspend fun answerApproval(request: NativeApprovalRequest, decision: String): NativeInteractionReceipt
	suspend fun answerQuestions(request: NativeQuestionRequest, answers: List<NativeQuestionAnswer>): NativeInteractionReceipt
	fun streamEvents(sessionId: String): Flow<NativeTimelineEvent>
	fun evictIdleConnections() {}
	fun close() {}
}

private fun isUnknownSubmissionCode(code: String): Boolean = code in setOf(
	"timeout", "network-unavailable", "submission-unknown", "upstream-timeout",
	"upstream-unavailable", "upstream-http-error", "upstream-invalid-response",
)

/** Sequential hello -> sessions read-only load. No automatic retries and no redirect credential forwarding. */
class OkHttpNativeSessionApi(
	private val config: NativeConnectionConfig,
) : NativeSessionApi, NativeTimelineApi {
	private val client: OkHttpClient = OkHttpClient.Builder()
		.connectTimeout(8, TimeUnit.SECONDS)
		.readTimeout(12, TimeUnit.SECONDS)
		.writeTimeout(12, TimeUnit.SECONDS)
		.callTimeout(15, TimeUnit.SECONDS)
		.followRedirects(false)
		.followSslRedirects(false)
		.retryOnConnectionFailure(false)
		.apply {
			NativePinnedTls.configure(
				this,
				config.certificateSha256(),
				config.systemTrustAllowed(),
			)
		}
		.build()

	private val eventClient: OkHttpClient = client.newBuilder()
		.readTimeout(0, TimeUnit.SECONDS)
		.callTimeout(0, TimeUnit.SECONDS)
		.build()

	private val uploadClient: OkHttpClient = client.newBuilder()
		.readTimeout(35, TimeUnit.SECONDS)
		.writeTimeout(35, TimeUnit.SECONDS)
		.callTimeout(35, TimeUnit.SECONDS)
		.build()

	override suspend fun loadStallCaptures(): List<NativeStallCaptureSummary> = throw UnsupportedOperationException()

	override suspend fun loadSnapshot(): NativeSessionSnapshot = withContext(Dispatchers.IO) {
		try {
			val hello = NativeContractParser.parseHello(get("hello"))
			if (!hello.sessionList) {
				throw NativeApiException("capability-unavailable", null, "Gateway does not expose session list")
			}
			val page = NativeContractParser.parseSessions(get("sessions"))
			NativeSessionSnapshot(hello = hello, sessions = page.sessions)
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid Native API response")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Native API request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun listDirectories(path: String?): NativeDirectoryListing = withContext(Dispatchers.IO) {
		try {
			if (path != null && (path.isEmpty() || path.length > MAX_CREATE_CWD_LENGTH || path.contains('\u0000'))) {
				throw NativeApiException("invalid-request", 400, "Invalid remote directory")
			}
			val endpoint = config.baseUrl.resolve("/__dsh_remote__/native/v1/directories")
				?: throw NativeApiException("invalid-endpoint", null, "Invalid Native directory endpoint")
			val url = endpoint.newBuilder().apply { if (path != null) addQueryParameter("path", path) }.build()
			NativeContractParser.parseDirectoryListing(getUrl(url))
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid directory response")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Directory request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun createSession(cwd: String): NativeMutationReceipt = withContext(Dispatchers.IO) {
		try {
			if (cwd.isBlank() || cwd.length > MAX_CREATE_CWD_LENGTH) {
				throw NativeApiException("invalid-request", 400, "Invalid workspace path")
			}
			val body = post("sessions", JSONObject().put("cwd", cwd).toString())
			NativeContractParser.parseCreatedSession(body)
		} catch (error: NativeApiException) {
			if (isUnknownSubmissionCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Create outcome is unknown and was not retried")
			}
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid create receipt")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Create outcome is unknown and was not retried")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Create outcome is unknown and was not retried")
		}
	}

	override suspend fun loadHostSettingsDirectory(): NativeHostSettingsDirectory = withContext(Dispatchers.IO) {
		try {
			NativeContractParser.parseHostSettingsDirectory(get("settings"))
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid Host settings directory")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Host settings request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun loadHostSettingsDetail(ns: String): NativeHostSettingsDetail = withContext(Dispatchers.IO) {
		try {
			if (!SESSION_ID_PATTERN.matches(ns)) throw NativeApiException("invalid-request", 400, "Invalid Host settings namespace")
			NativeContractParser.parseHostSettingsDetail(get("settings/$ns"), ns)
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid Host settings detail")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Host settings request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun mutateHostSetting(
		ns: String,
		path: List<String>,
		valueJson: String,
		expectedRevision: Long,
	): NativeHostSettingsDetail = withContext(Dispatchers.IO) {
		if (!SESSION_ID_PATTERN.matches(ns) || path.isEmpty() || path.size > 16 || expectedRevision < 0L ||
			path.any { it.isEmpty() || it.length > 256 || it.contains('\u0000') }) {
			throw NativeApiException("invalid-request", 400, "Invalid Host setting mutation")
		}
		val value = try {
			decodeNativeHostSettingJson(valueJson)
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-request", null, error.message ?: "Invalid Host setting value")
		}
		val payload = JSONObject()
			.put("path", JSONArray(path))
			.put("value", value)
			.put("expectedRevision", expectedRevision)
			.toString()
		try {
			NativeContractParser.parseHostSettingsDetail(post("settings/$ns", payload), ns)
		} catch (error: NativeApiException) {
			if (isUnknownSubmissionCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Setting save outcome is unknown; refresh before trying again")
			}
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("submission-unknown", null, "Setting save response was invalid; outcome unknown, refresh before trying again")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Setting save outcome is unknown; refresh before trying again")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Setting save outcome is unknown; refresh before trying again")
		}
	}

	override suspend fun loadCapabilities(): NativeHello = withContext(Dispatchers.IO) {
		try {
			NativeContractParser.parseHello(get("hello"))
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid Native hello response")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Native API request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun loadTimeline(sessionId: String): NativeTimelineSnapshot = withContext(Dispatchers.IO) {
		try {
			if (!SESSION_ID_PATTERN.matches(sessionId)) {
				throw NativeApiException("invalid-session-id", 400, "Invalid session id")
			}
			NativeContractParser.parseSessionSnapshot(get("sessions/$sessionId/snapshot"), sessionId)
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid Native timeline response")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Native timeline request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun loadHistory(sessionId: String, beforeSeq: Long, throughSeq: Long): NativeTimelineSnapshot = withContext(Dispatchers.IO) {
		try {
			if (!SESSION_ID_PATTERN.matches(sessionId) || beforeSeq < 0L || throughSeq < beforeSeq) {
				throw NativeApiException("invalid-request", 400, "Invalid history cursor")
			}
			NativeContractParser.parseSessionSnapshot(
				get("sessions/$sessionId/history?beforeSeq=$beforeSeq&throughSeq=$throughSeq"),
				sessionId,
			)
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid Native history response")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Native history request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun loadControls(sessionId: String): NativeSessionControls = withContext(Dispatchers.IO) {
		try {
			NativeContractParser.parseSessionControls(get("sessions/$sessionId/controls"), sessionId)
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid controls response")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Controls request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun selectModel(sessionId: String, selection: NativeModelSelection): NativeModelMutationReceipt = withContext(Dispatchers.IO) {
		try {
			val payload = JSONObject()
				.put("provider", selection.provider)
				.put("model", selection.model)
				.apply { if (selection.reasoningEffort != null) put("reasoningEffort", selection.reasoningEffort) }
				.toString()
			NativeContractParser.parseModelMutation(post("sessions/$sessionId/model", payload), sessionId)
		} catch (error: NativeApiException) {
			if (isUnknownSubmissionCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Model selection outcome is unknown and was not retried")
			}
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid model mutation")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Model selection outcome is unknown and was not retried")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Model selection outcome is unknown and was not retried")
		}
	}

	override suspend fun selectPermission(
		sessionId: String,
		preset: String,
		dangerConfirmed: Boolean,
	): NativePermissionMutationReceipt = withContext(Dispatchers.IO) {
		try {
			val payload = JSONObject().put("preset", preset).put("dangerConfirmed", dangerConfirmed).toString()
			NativeContractParser.parsePermissionMutation(post("sessions/$sessionId/permission", payload), sessionId)
		} catch (error: NativeApiException) {
			if (isUnknownSubmissionCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Permission outcome is unknown and was not retried")
			}
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid permission mutation")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Permission outcome is unknown and was not retried")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Permission outcome is unknown and was not retried")
		}
	}

	override fun streamEvents(sessionId: String): Flow<NativeTimelineEvent> = callbackFlow {
		if (!SESSION_ID_PATTERN.matches(sessionId)) {
			close(NativeApiException("invalid-session-id", 400, "Invalid session id"))
			return@callbackFlow
		}
		val url = config.baseUrl.resolve("/__dsh_remote__/native/v1/sessions/$sessionId/events")
		if (url == null) {
			close(NativeApiException("invalid-endpoint", null, "Invalid Native events endpoint"))
			return@callbackFlow
		}
		val request = Request.Builder()
			.url(url)
			.get()
			.header("Accept", "text/event-stream")
			.header("Cache-Control", "no-cache")
			.header("User-Agent", "DSHRemoteAndroid/native-v1")
			.header("Cookie", config.cookieHeader())
			.build()
		val call = eventClient.newCall(request)
		val readJob = launch(Dispatchers.IO) {
			try {
				call.execute().use { response ->
					val responseBody = response.body
						?: throw NativeApiException("invalid-response", response.code, "Native events response has no body")
					if (!response.isSuccessful) {
						val body = readBounded(responseBody.contentLength(), responseBody.source())
						val code = NativeContractParser.errorCode(body, response.code)
						throw NativeApiException(code, response.code, "Native events request failed ($code)")
					}
					val source = responseBody.source()
					var eventName = ""
					val data = StringBuilder()
					while (true) {
						val line = source.readUtf8LineStrict(MAX_BODY_BYTES) ?: break
						if (line.isEmpty()) {
							if (eventName.isNotEmpty() && data.isNotEmpty()) {
								val event = NativeContractParser.parseTimelineEvent(eventName, data.toString(), sessionId)
								val result = trySend(event)
								if (!result.isSuccess) throw NativeApiException("backpressure-resync", null, "Native event consumer is too slow")
								data.clear()
								if (event is NativeTimelineStreamError) break
							} else {
								data.clear()
							}
							eventName = ""
							continue
						}
						if (line.startsWith(":")) continue
						when {
							line.startsWith("event:") -> {
								eventName = line.substring(6).trim()
								if (eventName.length > MAX_EVENT_NAME_LENGTH) throw NativeApiException("invalid-response", null, "SSE event name is too long")
							}
							line.startsWith("data:") -> {
								var value = line.substring(5)
								if (value.startsWith(" ")) value = value.substring(1)
								if (data.isNotEmpty()) data.append('\n')
								if (data.length.toLong() + value.length.toLong() > MAX_BODY_BYTES) throw NativeApiException("response-too-large", null, "SSE event is too large")
								data.append(value)
							}
						}
					}
					close()
				}
			} catch (error: Throwable) {
				close(error)
			}
		}
		awaitClose {
			call.cancel()
			readJob.cancel()
		}
	}

	override suspend fun sendPrompt(
		sessionId: String,
		text: String,
		clientRequestId: String,
		attachmentReceiptIds: List<String>,
	): NativeMutationReceipt = withContext(Dispatchers.IO) {
		try {
			if (!SESSION_ID_PATTERN.matches(sessionId) || text.length > MAX_PROMPT_TEXT_LENGTH ||
				attachmentReceiptIds.size > 16 || (text.isBlank() && attachmentReceiptIds.isEmpty())) {
				throw NativeApiException("invalid-request", 400, "Invalid prompt input")
			}
			val payload = encodeNativePromptPayload(clientRequestId, text, attachmentReceiptIds)
			val body = post("sessions/$sessionId/prompts", payload)
			NativeContractParser.parseMutation(body, sessionId, clientRequestId)
		} catch (error: NativeApiException) {
			if (isUnknownSubmissionCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Prompt outcome is unknown; draft retained and not retried")
			}
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid prompt receipt")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Prompt outcome is unknown; draft retained and not retried")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Prompt outcome is unknown; draft retained and not retried")
		}
	}

	override suspend fun uploadAttachment(
		sessionId: String,
		file: File,
		name: String,
		imageMediaType: String?,
	): NativeAttachmentUploadReceipt = withContext(Dispatchers.IO) {
		try {
			if (!SESSION_ID_PATTERN.matches(sessionId) || !file.isFile || file.length() > MAX_ATTACHMENT_BYTES ||
				name.isBlank() || name.length > MAX_ATTACHMENT_NAME_LENGTH || name.any { it == '\r' || it == '\n' || it == '\u0000' } ||
				(imageMediaType != null && imageMediaType !in IMAGE_MEDIA_TYPES)) {
				throw NativeApiException("invalid-request", 400, "Invalid attachment input")
			}
			val endpoint = config.baseUrl.resolve("/__dsh_remote__/native/v1/sessions/$sessionId/attachments")
				?: throw NativeApiException("invalid-endpoint", null, "Invalid Native attachment endpoint")
			val url = endpoint.newBuilder()
				.addQueryParameter("name", name)
				.apply { if (imageMediaType != null) addQueryParameter("mediaType", imageMediaType) }
				.build()
			val request = Request.Builder()
				.url(url)
				.post(file.asRequestBody(OCTET_STREAM_MEDIA_TYPE))
				.header("Accept", "application/json")
				.header("Origin", config.originHeader())
				.header("Cache-Control", "no-store")
				.header("User-Agent", "DSHRemoteAndroid/native-v1")
				.header("Cookie", config.cookieHeader())
				.build()
			val body = uploadClient.newCall(request).execute().use { response ->
				val responseBody = response.body
					?: throw NativeApiException("invalid-response", response.code, "Native attachment response has no body")
				val value = readBounded(responseBody.contentLength(), responseBody.source())
				if (!response.isSuccessful) {
					val code = NativeContractParser.errorCode(value, response.code)
					throw NativeApiException(code, response.code, "Native attachment upload failed ($code)")
				}
				value
			}
			NativeContractParser.parseAttachmentUpload(body, sessionId)
		} catch (error: NativeApiException) {
			if (isUnknownSubmissionCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Attachment upload outcome is unknown and was not retried")
			}
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid attachment receipt")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Attachment upload outcome is unknown and was not retried")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Attachment upload outcome is unknown and was not retried")
		}
	}

	override suspend fun listWorkspaceFiles(sessionId: String, path: String?): NativeWorkspaceFileListing = withContext(Dispatchers.IO) {
		try {
			if (!SESSION_ID_PATTERN.matches(sessionId) || path != null && (path.isEmpty() || path.length > MAX_CREATE_CWD_LENGTH || path.contains('\u0000'))) {
				throw NativeApiException("invalid-request", 400, "Invalid workspace directory")
			}
			val endpoint = config.baseUrl.resolve("/__dsh_remote__/native/v1/sessions/$sessionId/files")
				?: throw NativeApiException("invalid-endpoint", null, "Invalid Native workspace endpoint")
			val url = endpoint.newBuilder().apply { if (path != null) addQueryParameter("path", path) }.build()
			NativeContractParser.parseWorkspaceFileListing(getUrl(url), sessionId)
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid workspace listing")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Workspace listing timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun readWorkspaceFile(sessionId: String, path: String, offset: Long, length: Int): NativeWorkspaceFileChunk = withContext(Dispatchers.IO) {
		try {
			if (!SESSION_ID_PATTERN.matches(sessionId) || path.isEmpty() || path.length > MAX_CREATE_CWD_LENGTH || path.contains('\u0000') ||
				offset !in 0..MAX_WORKSPACE_FILE_BYTES || length !in 1..MAX_WORKSPACE_FILE_CHUNK_BYTES) {
				throw NativeApiException("invalid-request", 400, "Invalid workspace file range")
			}
			val endpoint = config.baseUrl.resolve("/__dsh_remote__/native/v1/sessions/$sessionId/file")
				?: throw NativeApiException("invalid-endpoint", null, "Invalid Native workspace file endpoint")
			val url = endpoint.newBuilder()
				.addQueryParameter("path", path)
				.addQueryParameter("offset", offset.toString())
				.addQueryParameter("length", length.toString())
				.build()
			val request = Request.Builder()
				.url(url)
				.get()
				.header("Accept", "application/octet-stream")
				.header("Cache-Control", "no-store")
				.header("User-Agent", "DSHRemoteAndroid/native-v1")
				.header("Cookie", config.cookieHeader())
				.build()
			uploadClient.newCall(request).readWorkspaceChunk { response ->
				val responseBody = response.body
					?: throw NativeApiException("invalid-response", response.code, "Native file response has no body")
				if (!response.isSuccessful) {
					val body = readBounded(responseBody.contentLength(), responseBody.source())
					val code = NativeContractParser.errorCode(body, response.code)
					throw NativeApiException(code, response.code, "Native file request failed ($code)")
				}
				if (response.header("Content-Type")?.substringBefore(';') != "application/octet-stream") {
					throw NativeApiException("invalid-response", response.code, "Native file media type mismatch")
				}
				val data = readBoundedBytes(responseBody.contentLength(), responseBody.source(), MAX_WORKSPACE_FILE_CHUNK_BYTES.toLong())
				val actualOffset = requiredResponseLong(response, "X-Native-File-Offset", 0, MAX_WORKSPACE_FILE_BYTES)
				val size = requiredResponseLong(response, "X-Native-File-Size", 0, MAX_WORKSPACE_FILE_BYTES)
				val eof = when (response.header("X-Native-File-Eof")) {
					"true" -> true
					"false" -> false
					else -> throw NativeApiException("invalid-response", response.code, "Invalid Native file EOF")
				}
				val version = response.header("X-Native-File-Version") ?: throw NativeApiException("invalid-response", response.code, "Missing Native file version")
				if (actualOffset != offset || data.size > length || offset + data.size > size || !Regex("[0-9a-f]{64}").matches(version) ||
					eof && offset + data.size != size || data.size < length && !eof) {
					throw NativeApiException("invalid-response", response.code, "Native file range mismatch")
				}
				NativeWorkspaceFileChunk(data, actualOffset, size, eof, version)
			}
		} catch (error: NativeApiException) {
			throw error
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Native file request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun loadImage(sessionId: String, attachment: NativeTimelineAttachment): ByteArray = withContext(Dispatchers.IO) {
		try {
			if (!SESSION_ID_PATTERN.matches(sessionId) || attachment.kind != "image" || attachment.attachmentId.isBlank() ||
				attachment.attachmentId.length > 256 || attachment.mediaType !in IMAGE_MEDIA_TYPES ||
				attachment.bytes !in 1..MAX_IMAGE_BYTES || attachment.width == null || attachment.height == null ||
				attachment.width !in 1..MAX_IMAGE_DIMENSION || attachment.height !in 1..MAX_IMAGE_DIMENSION) {
				throw NativeApiException("invalid-request", 400, "Invalid image reference")
			}
			val endpoint = config.baseUrl.resolve("/__dsh_remote__/native/v1/sessions/$sessionId/image")
				?: throw NativeApiException("invalid-endpoint", null, "Invalid Native image endpoint")
			val url = endpoint.newBuilder()
				.addQueryParameter("attachmentId", attachment.attachmentId)
				.addQueryParameter("mediaType", attachment.mediaType)
				.addQueryParameter("bytes", attachment.bytes.toString())
				.addQueryParameter("width", attachment.width.toString())
				.addQueryParameter("height", attachment.height.toString())
				.apply { if (attachment.name != null) addQueryParameter("name", attachment.name) }
				.build()
			val request = Request.Builder()
				.url(url)
				.get()
				.header("Accept", attachment.mediaType!!)
				.header("Cache-Control", "no-store")
				.header("User-Agent", "DSHRemoteAndroid/native-v1")
				.header("Cookie", config.cookieHeader())
				.build()
			uploadClient.newCall(request).execute().use { response ->
				val responseBody = response.body
					?: throw NativeApiException("invalid-response", response.code, "Native image response has no body")
				if (!response.isSuccessful) {
					val body = readBounded(responseBody.contentLength(), responseBody.source())
					val code = NativeContractParser.errorCode(body, response.code)
					throw NativeApiException(code, response.code, "Native image request failed ($code)")
				}
				if (response.header("Content-Type")?.substringBefore(';') != attachment.mediaType) {
					throw NativeApiException("invalid-response", response.code, "Native image media type mismatch")
				}
				val bytes = readBoundedBytes(responseBody.contentLength(), responseBody.source(), MAX_IMAGE_BYTES)
				if (bytes.size.toLong() != attachment.bytes) throw NativeApiException("invalid-response", response.code, "Native image byte count mismatch")
				return@withContext bytes
			}
			throw NativeApiException("invalid-response", null, "Native image response is unavailable")
		} catch (error: NativeApiException) {
			throw error
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Native image request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun cancel(sessionId: String): NativeMutationReceipt = withContext(Dispatchers.IO) {
		try {
			if (!SESSION_ID_PATTERN.matches(sessionId)) throw NativeApiException("invalid-session-id", 400, "Invalid session id")
			val body = post("sessions/$sessionId/cancel", "{}")
			NativeContractParser.parseMutation(body, sessionId)
		} catch (error: NativeApiException) {
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid cancel receipt")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("timeout", null, "Cancel request timed out")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("network-unavailable", null, "Gateway is unavailable")
		}
	}

	override suspend fun answerApproval(request: NativeApprovalRequest, decision: String): NativeInteractionReceipt = withContext(Dispatchers.IO) {
		try {
			if (decision != "allowed-once" && decision != "rejected") {
				throw NativeApiException("invalid-request", 400, "Invalid approval decision")
			}
			val payload = JSONObject()
				.put("clientId", request.clientId)
				.put("eventId", request.eventId)
				.put("decision", decision)
				.toString()
			val body = post("sessions/${request.sessionId}/approvals", payload)
			NativeContractParser.parseInteractionReceipt(body, request.sessionId, request.eventId)
		} catch (error: NativeApiException) {
			if (isUnknownSubmissionCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Approval outcome is unknown and was not retried")
			}
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid approval receipt")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Approval outcome is unknown and was not retried")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Approval outcome is unknown and was not retried")
		}
	}

	override suspend fun answerQuestions(
		request: NativeQuestionRequest,
		answers: List<NativeQuestionAnswer>,
	): NativeInteractionReceipt = withContext(Dispatchers.IO) {
		try {
			if (answers.isEmpty() || answers.size > 16) throw NativeApiException("invalid-request", 400, "Invalid answers")
			val answerArray = JSONArray()
			for (answer in answers) {
				answerArray.put(JSONObject()
					.put("id", answer.id)
					.put("selected", JSONArray(answer.selected))
					.apply { if (answer.custom != null) put("custom", answer.custom) })
			}
			val payload = JSONObject()
				.put("clientId", request.clientId)
				.put("eventId", request.eventId)
				.put("answers", answerArray)
				.toString()
			val body = post("sessions/${request.sessionId}/questions", payload)
			NativeContractParser.parseInteractionReceipt(body, request.sessionId, request.eventId)
		} catch (error: NativeApiException) {
			if (isUnknownSubmissionCode(error.code)) {
				throw NativeApiException("submission-unknown", error.httpStatus, "Question outcome is unknown and was not retried")
			}
			throw error
		} catch (error: NativeContractException) {
			throw NativeApiException("invalid-response", null, error.message ?: "Invalid question receipt")
		} catch (_: SocketTimeoutException) {
			throw NativeApiException("submission-unknown", null, "Question outcome is unknown and was not retried")
		} catch (_: SSLException) {
			throw NativeApiException("certificate-untrusted", null, "Gateway certificate is not trusted")
		} catch (_: IOException) {
			throw NativeApiException("submission-unknown", null, "Question outcome is unknown and was not retried")
		}
	}

	private fun get(name: String): String {
		val url = config.baseUrl.resolve("/__dsh_remote__/native/v1/$name")
			?: throw NativeApiException("invalid-endpoint", null, "Invalid Native API endpoint")
		return getUrl(url)
	}

	private fun getUrl(url: HttpUrl): String {
		val request = Request.Builder()
			.url(url)
			.get()
			.header("Accept", "application/json")
			.header("Cache-Control", "no-cache")
			.header("User-Agent", "DSHRemoteAndroid/native-v1")
			.header("Cookie", config.cookieHeader())
			.build()
		client.newCall(request).execute().use { response ->
			val responseBody = response.body
				?: throw NativeApiException("invalid-response", response.code, "Native API response has no body")
			val body = readBounded(responseBody.contentLength(), responseBody.source())
			if (!response.isSuccessful) {
				val code = NativeContractParser.errorCode(body, response.code)
				throw NativeApiException(code, response.code, "Native API request failed ($code)")
			}
			return body
		}
	}

	private fun post(name: String, json: String): String {
		val url = config.baseUrl.resolve("/__dsh_remote__/native/v1/$name")
			?: throw NativeApiException("invalid-endpoint", null, "Invalid Native API endpoint")
		val request = Request.Builder()
			.url(url)
			.post(json.toRequestBody(JSON_MEDIA_TYPE))
			.header("Accept", "application/json")
			.header("Origin", config.originHeader())
			.header("Cache-Control", "no-store")
			.header("User-Agent", "DSHRemoteAndroid/native-v1")
			.header("Cookie", config.cookieHeader())
			.build()
		client.newCall(request).execute().use { response ->
			val responseBody = response.body
				?: throw NativeApiException("invalid-response", response.code, "Native API response has no body")
			val body = readBounded(responseBody.contentLength(), responseBody.source())
			if (!response.isSuccessful) {
				val code = NativeContractParser.errorCode(body, response.code)
				throw NativeApiException(code, response.code, "Native API request failed ($code)")
			}
			return body
		}
	}

	private fun requiredResponseLong(response: okhttp3.Response, name: String, minimum: Long, maximum: Long): Long {
		val value = response.header(name)?.toLongOrNull()
			?: throw NativeApiException("invalid-response", response.code, "Invalid Native file response header")
		if (value !in minimum..maximum) throw NativeApiException("invalid-response", response.code, "Invalid Native file response header")
		return value
	}

	private fun readBounded(contentLength: Long, source: okio.BufferedSource): String =
		readBoundedBytes(contentLength, source, MAX_BODY_BYTES).toString(Charsets.UTF_8)

	private fun readBoundedBytes(contentLength: Long, source: okio.BufferedSource, maximumBytes: Long): ByteArray {
		if (contentLength > maximumBytes) {
			throw NativeApiException("response-too-large", null, "Native API response is too large")
		}
		val out = Buffer()
		var total = 0L
		while (true) {
			val read = source.read(out, READ_CHUNK_BYTES)
			if (read == -1L) break
			total += read
			if (total > maximumBytes) {
				throw NativeApiException("response-too-large", null, "Native API response is too large")
			}
		}
		return out.readByteArray()
	}

	override fun evictIdleConnections() {
		client.dispatcher.executorService.execute {
			client.connectionPool.evictAll()
		}
	}

	override fun close() {
		client.dispatcher.cancelAll()
		client.dispatcher.executorService.execute {
			client.connectionPool.evictAll()
			client.cache?.close()
			client.dispatcher.executorService.shutdown()
		}
	}

	companion object {
		private val SESSION_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9._~-]{0,255}")
		private val IMAGE_MEDIA_TYPES = setOf("image/png", "image/jpeg", "image/webp", "image/gif")
		private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
		private val OCTET_STREAM_MEDIA_TYPE = "application/octet-stream".toMediaType()
		private const val MAX_ATTACHMENT_BYTES = 64L * 1024L * 1024L
		private const val MAX_IMAGE_BYTES = 16L * 1024L * 1024L
		private const val MAX_IMAGE_DIMENSION = 100_000L
		private const val MAX_WORKSPACE_FILE_BYTES = 32L * 1024L * 1024L
		private const val MAX_WORKSPACE_FILE_CHUNK_BYTES = 256 * 1024
		private const val MAX_ATTACHMENT_NAME_LENGTH = 256
		private const val MAX_PROMPT_TEXT_LENGTH = 65_536
		private const val MAX_CREATE_CWD_LENGTH = 4_096
		private const val MAX_EVENT_NAME_LENGTH = 64
		private const val MAX_BODY_BYTES = 1024L * 1024L
		private const val READ_CHUNK_BYTES = 16L * 1024L
	}
}

/** System CA first for existing App sessions; explicit fixtures require an exact leaf SHA-256 pin. */
internal object NativePinnedTls {
	fun configure(
		builder: OkHttpClient.Builder,
		fingerprintHex: String?,
		allowSystemTrust: Boolean,
	) {
		val expected = fingerprintHex?.let { decodeHex(it) }
		val systemTrust = lazy {
			val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
			factory.init(null as KeyStore?)
			factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
				?: throw CertificateException("System trust manager is unavailable")
		}
		val pinMatched = ThreadLocal.withInitial { false }
		val trustManager = object : X509TrustManager {
			override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {
				throw CertificateException("Client authentication is not supported")
			}

			override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {
				pinMatched.set(false)
				val certificates = chain ?: throw CertificateException("Missing server certificate chain")
				if (allowSystemTrust) {
					try {
						systemTrust.value.checkServerTrusted(certificates, authType)
						return
					} catch (_: Exception) {
						// Same fallback rule as PinnedFetch: only an already stored pin may rescue system failure.
					}
				}
				val expectedPin = expected
					?: throw CertificateException("Server certificate is not system-trusted and has no stored pin")
				val leaf = certificates.firstOrNull() ?: throw CertificateException("Empty server certificate chain")
				val actual = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
				if (!MessageDigest.isEqual(expectedPin, actual)) {
					throw CertificateException("Native API certificate pin mismatch")
				}
				pinMatched.set(true)
			}

			override fun getAcceptedIssuers(): Array<X509Certificate> = if (allowSystemTrust) {
				try { systemTrust.value.acceptedIssuers } catch (_: Exception) { emptyArray() }
			} else {
				emptyArray()
			}
		}
		val sslContext = SSLContext.getInstance("TLS")
		sslContext.init(null, arrayOf(trustManager), SecureRandom())
		val defaultVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
		val verifier = HostnameVerifier { hostname, session ->
			pinMatched.get() == true || defaultVerifier.verify(hostname, session)
		}
		builder.sslSocketFactory(sslContext.socketFactory, trustManager)
		builder.hostnameVerifier(verifier)
	}

	private fun decodeHex(value: String): ByteArray {
		require(value.length == 64) { "Invalid SHA-256 pin" }
		return ByteArray(32) { index ->
			((Character.digit(value[index * 2], 16) shl 4) or Character.digit(value[index * 2 + 1], 16)).toByte()
		}
	}
}
