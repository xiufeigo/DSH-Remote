package com.xiufeigo.dshremote.nativeui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import com.xiufeigo.dshremote.R
import com.xiufeigo.dshremote.designsystem.DshButton
import com.xiufeigo.dshremote.designsystem.DshButtonSize
import com.xiufeigo.dshremote.designsystem.DshButtonVariant
import com.xiufeigo.dshremote.designsystem.DshCollapsedSidebarLeadingControls
import com.xiufeigo.dshremote.designsystem.DshHairlineDivider
import com.xiufeigo.dshremote.designsystem.DshSpinningArc
import com.xiufeigo.dshremote.designsystem.DshSurfaceCard
import com.xiufeigo.dshremote.designsystem.DshSurfaceCardVariant
import com.xiufeigo.dshremote.designsystem.DshTheme
import com.xiufeigo.dshremote.designsystem.LocalDshLeftSidebarEffectiveCollapsed
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

internal sealed interface NativePluginIslandTarget {
	val title: String

	data class MainPanel(
		val panelId: String,
		val packageName: String,
		val label: String,
		val sessionId: String? = null,
	) : NativePluginIslandTarget {
		override val title: String get() = label
	}

	data class RightSidebarTab(
		val tabKindId: String,
		override val title: String,
		val sessionId: String,
	) : NativePluginIslandTarget

	data class PluginDetailConfig(
		val packageName: String,
		val displayName: String,
		val actionId: String?,
		val slotKind: String,
	) : NativePluginIslandTarget {
		override val title: String get() = displayName
	}
}

private const val ISLAND_MOBILE_SCRIPT_PATH = "/__dsh_remote__/mobile.js"
private const val ISLAND_SW_SCRIPT_PATH = "/__dsh_remote__/sw.js"
private val UNREGISTER_SW_SCRIPT =
	"self.addEventListener('install',function(){self.skipWaiting();});" +
		"self.addEventListener('activate',function(e){e.waitUntil(self.registration.unregister());});"

private class IslandWebTag(
	val reloadEpoch: Int,
	val target: NativePluginIslandTarget,
	val themeContext: NativePluginIslandThemeContext,
	val dark: Boolean,
	val fontSizeSp: Int,
)

/** A right tab's title is native chrome; only kind and session reach the page. */
internal fun NativePluginIslandTarget.sameDestination(other: NativePluginIslandTarget): Boolean =
	if (this is NativePluginIslandTarget.RightSidebarTab && other is NativePluginIslandTarget.RightSidebarTab) {
		tabKindId == other.tabKindId && sessionId == other.sessionId
	} else this == other

private fun buildIslandTargetJson(
	target: NativePluginIslandTarget,
	dark: Boolean,
	fontSizeSp: Int,
): JSONObject = JSONObject().apply {
	put("dark", dark)
	put("fontSize", fontSizeSp)
	when (target) {
		is NativePluginIslandTarget.MainPanel -> {
			put("mode", "main")
			put("panelId", target.panelId)
			put("packageName", target.packageName)
			put("label", target.label)
			if (!target.sessionId.isNullOrBlank()) put("sessionId", target.sessionId)
		}
		is NativePluginIslandTarget.RightSidebarTab -> {
			put("mode", "right-tab")
			put("tabKindId", target.tabKindId)
			put("sessionId", target.sessionId)
		}
		is NativePluginIslandTarget.PluginDetailConfig -> {
			put("mode", "plugin-config")
			put("packageName", target.packageName)
			put("displayName", target.displayName)
			if (!target.actionId.isNullOrBlank()) put("actionId", target.actionId)
			put("slotKind", target.slotKind)
		}
	}
}

private fun buildIslandSyncScript(
	target: NativePluginIslandTarget,
	dark: Boolean,
	fontSizeSp: Int,
	configure: Boolean,
): String {
	val raw = buildIslandTargetJson(target, dark, fontSizeSp)
	val fn = if (configure) "__dshrConfigureIsland" else "__dshrApplyIslandAppearance"
	return "(function(){var c=$raw;window.__DSHR_ISLAND_TARGET__=c;" +
		"if(typeof window.$fn==='function'){window.$fn(c);}})();"
}

private fun isSameGatewayEndpoint(uri: Uri?, config: NativeConnectionConfig): Boolean {
	if (uri == null) return false
	val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
	val baseSecure = config.baseUrl.isHttps
	val uriSecure = scheme == "https" || scheme == "wss"
	val uriPlain = scheme == "http" || scheme == "ws"
	if (!uriSecure && !uriPlain) return false
	if (baseSecure != uriSecure) return false
	val host = uri.host ?: return false
	if (!host.equals(config.baseUrl.host, ignoreCase = true)) return false
	val defaultPort = if (uriSecure) 443 else 80
	val reqPort = if (uri.port == -1) defaultPort else uri.port
	return reqPort == config.baseUrl.port
}

private fun sha256HexLower(bytes: ByteArray): String {
	val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
	return buildString(64) {
		for (b in digest) append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
	}
}

private fun syncIslandCookies(config: NativeConnectionConfig) {
	runCatching {
		val cm = CookieManager.getInstance()
		cm.setAcceptCookie(true)
		val origin = config.originHeader()
		config.cookieHeader().split(';').forEach { part ->
			val clean = part.trim()
			if (clean.contains('=')) {
				cm.setCookie(origin, "$clean; Path=/; Secure")
			}
		}
		cm.flush()
	}
}

private fun buildIslandPinnedClient(config: NativeConnectionConfig): OkHttpClient =
	OkHttpClient.Builder()
		.connectTimeout(8, TimeUnit.SECONDS)
		.readTimeout(20, TimeUnit.SECONDS)
		.followRedirects(false)
		.followSslRedirects(false)
		.apply {
			NativePinnedTls.configure(this, config.certificateSha256(), config.systemTrustAllowed())
		}
		.build()

/**
 * On-demand chrome-less embedded WebView hosting a single third-party DSH Web plugin UI
 * (`main` panel, `right-tab` extension, or `plugin-config` dialog). Instantiated strictly on
 * demand and destroyed on unmount so standard native screens hold zero WebViews.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun NativePluginWebIsland(
	config: NativeConnectionConfig,
	target: NativePluginIslandTarget,
	chatFontSizeSp: Int,
	onNavigateToSession: (String) -> Unit,
	onLiveCatalogHarvested: (String) -> Unit,
	onExit: () -> Unit,
	onToggleLeftSidebar: (() -> Unit)? = null,
	onNewSession: (() -> Unit)? = null,
	mobileDrawerOpen: Boolean = false,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val typography = DshTheme.typography
	val context = LocalContext.current
	val isCompact = LocalConfiguration.current.screenWidthDp < dims.drawerBreakpoint.value.toInt()
	val leftCollapsed = LocalDshLeftSidebarEffectiveCollapsed.current
	val showTopBar = target is NativePluginIslandTarget.MainPanel && (leftCollapsed || isCompact)

	val mainHandler = remember { Handler(Looper.getMainLooper()) }
	val currentOnNavigateToSession by rememberUpdatedState(onNavigateToSession)
	val currentOnLiveCatalog by rememberUpdatedState(onLiveCatalogHarvested)
	val currentTarget by rememberUpdatedState(target)
	val currentDark by rememberUpdatedState(colors.isDark)
	val currentFontSize by rememberUpdatedState(chatFontSizeSp)
	val currentBgArgb = colors.bgBase.toArgb()

	// The WebView and its bridge survive target changes. Reset these in update
	// so the original bridge callback always publishes to the current state.
	var isReady by remember { mutableStateOf(false) }
	var errorMessage by remember { mutableStateOf<String?>(null) }
	var reloadEpoch by remember { mutableIntStateOf(0) }
	var webViewRef by remember { mutableStateOf<WebView?>(null) }
	var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

	val fileChooserLauncher = rememberLauncherForActivityResult(
		ActivityResultContracts.StartActivityForResult(),
	) { result ->
		val callback = pendingFileCallback
		pendingFileCallback = null
		if (callback == null) return@rememberLauncherForActivityResult
		if (result.resultCode != Activity.RESULT_OK || result.data == null) {
			callback.onReceiveValue(null)
			return@rememberLauncherForActivityResult
		}
		val data = result.data!!
		val uris = ArrayList<Uri>()
		data.clipData?.let { clip ->
			for (i in 0 until clip.itemCount) {
				clip.getItemAt(i)?.uri?.let { uris += it }
			}
		} ?: data.data?.let { uris += it }
		callback.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
	}

	val islandScriptBytes = remember(context) {
		runCatching {
			context.resources.openRawResource(R.raw.dshr_plugin_island).use { it.readBytes() }
		}.getOrDefault(ByteArray(0))
	}

	val pinnedClient = remember(config) { buildIslandPinnedClient(config) }

	BackHandler(enabled = target is NativePluginIslandTarget.MainPanel && !mobileDrawerOpen) {
		val wv = webViewRef
		if (wv != null && wv.canGoBack()) {
			wv.goBack()
		} else {
			onExit()
		}
	}

	DisposableEffect(config, pinnedClient) {
		syncIslandCookies(config)
		val prevSwInstalled = runCatching {
			ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
				override fun shouldInterceptRequest(request: WebResourceRequest?): WebResourceResponse? {
					val uri = request?.url ?: return null
					if (!isSameGatewayEndpoint(uri, config)) return null
					val path = uri.path ?: return null
					if (path == ISLAND_SW_SCRIPT_PATH) {
						val headers = mapOf(
							"Content-Type" to "text/javascript; charset=utf-8",
							"Service-Worker-Allowed" to "/",
							"Cache-Control" to "no-store",
						)
						return WebResourceResponse(
							"text/javascript",
							"utf-8",
							200,
							"OK",
							headers,
							ByteArrayInputStream(UNREGISTER_SW_SCRIPT.toByteArray(Charsets.UTF_8)),
						)
					}
					if (!"GET".equals(request.method, ignoreCase = true) || request.isForMainFrame) return null
					val accept = request.requestHeaders["Accept"].orEmpty()
					if (accept.contains("text/event-stream", ignoreCase = true)) return null
					return try {
						val req = Request.Builder()
							.url(uri.toString())
							.get()
							.header("Cookie", config.cookieHeader())
							.header("User-Agent", "DSHRemoteAndroid/plugin-island")
							.build()
						pinnedClient.newCall(req).execute().use { resp ->
							val bytes = resp.body?.bytes() ?: return null
							val ct = resp.header("Content-Type") ?: "application/octet-stream"
							val mime = ct.substringBefore(';').trim().ifBlank { "application/octet-stream" }
							val headers = mapOf("Cache-Control" to "no-store")
							WebResourceResponse(mime, "utf-8", resp.code, resp.message.ifBlank { "OK" }, headers, ByteArrayInputStream(bytes))
						}
					} catch (_: Exception) {
						null
					}
				}
			})
			true
		}.getOrDefault(false)
		onDispose {
			pendingFileCallback?.onReceiveValue(null)
			pendingFileCallback = null
			if (prevSwInstalled) {
				runCatching { ServiceWorkerController.getInstance().setServiceWorkerClient(null) }
			}
			webViewRef?.let { wv ->
				runCatching { wv.evaluateJavascript("window.__dshrDisposeIsland&&window.__dshrDisposeIsland()", null) }
				runCatching { wv.removeJavascriptInterface("DshrPluginBridge") }
				runCatching { wv.stopLoading() }
				runCatching { (wv.parent as? ViewGroup)?.removeView(wv) }
				runCatching { wv.tag = null }
				runCatching { wv.destroy() }
			}
			webViewRef = null
			mainHandler.removeCallbacksAndMessages(null)
			pinnedClient.dispatcher.cancelAll()
			pinnedClient.dispatcher.executorService.execute {
				runCatching { pinnedClient.connectionPool.evictAll() }
			}
		}
	}

	Column(modifier = modifier.fillMaxSize().background(colors.bgBase)) {
		if (showTopBar) {
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.height(dims.rightTabBarHeight)
					.background(colors.bgBase)
					.padding(horizontal = spacing.sm),
				verticalAlignment = Alignment.CenterVertically,
			) {
				if (onToggleLeftSidebar != null) {
					DshCollapsedSidebarLeadingControls(
						openSidebarDesc = NativeStrings.openSidebar,
						onOpenSidebar = onToggleLeftSidebar,
						newSessionDesc = NativeStrings.newSession,
						onNewSession = onNewSession,
					)
					Spacer(Modifier.width(spacing.sm))
				}
				BasicText(
					text = target.title,
					style = typography.secondaryStrong13(colors.labelPrimary),
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
					modifier = Modifier.weight(1f),
				)
			}
			DshHairlineDivider(color = colors.borderL3)
		}

		Box(modifier = Modifier.weight(1f).fillMaxWidth().background(colors.bgBase)) {
			AndroidView(
				modifier = Modifier.fillMaxSize(),
				factory = { ctx ->
					val themeContext = NativePluginIslandThemeContext(ctx, currentDark)
					WebView(themeContext).apply {
						setBackgroundColor(currentBgArgb)
						settings.javaScriptEnabled = true
						settings.domStorageEnabled = true
						settings.databaseEnabled = true
						settings.useWideViewPort = true
						settings.loadWithOverviewMode = true
						settings.mediaPlaybackRequiresUserGesture = false
						settings.allowFileAccess = false
						settings.allowContentAccess = true
						settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
						settings.cacheMode = WebSettings.LOAD_DEFAULT
						settings.userAgentString = (settings.userAgentString ?: "") + " DSHRemoteAndroid/1"
						CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

						addJavascriptInterface(
							object {
								@JavascriptInterface
								fun onIslandReady() {
									mainHandler.post {
										val active = webViewRef ?: return@post
										if (!isSameGatewayEndpoint(active.url?.let(Uri::parse), config)) return@post
										isReady = true
										active.evaluateJavascript(
											buildIslandSyncScript(currentTarget, currentDark, currentFontSize, configure = false),
											null,
										)
									}
								}

								@JavascriptInterface
								fun onNavigateToSession(sessionId: String?) {
									mainHandler.post { currentOnNavigateToSession(sessionId.orEmpty()) }
								}

								@JavascriptInterface
								fun onCatalogSnapshot(json: String?) {
									if (!json.isNullOrBlank()) {
										mainHandler.post { currentOnLiveCatalog(json) }
									}
								}
							},
							"DshrPluginBridge",
						)

						webViewClient = object : WebViewClient() {
							override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
								val uri = request?.url ?: return null
								if (!isSameGatewayEndpoint(uri, config)) return null
								val path = uri.path ?: return null
								if (path == ISLAND_MOBILE_SCRIPT_PATH) {
									val cfgJson = buildIslandTargetJson(currentTarget, currentDark, currentFontSize).toString()
									val prelude = "window.__DSHR_ISLAND_TARGET__ = $cfgJson;\n".toByteArray(Charsets.UTF_8)
									val combined = ByteArray(prelude.size + islandScriptBytes.size)
									System.arraycopy(prelude, 0, combined, 0, prelude.size)
									System.arraycopy(islandScriptBytes, 0, combined, prelude.size, islandScriptBytes.size)
									val headers = mapOf(
										"Content-Type" to "text/javascript; charset=utf-8",
										"Cache-Control" to "no-store",
									)
									return WebResourceResponse("text/javascript", "utf-8", 200, "OK", headers, ByteArrayInputStream(combined))
								}
								if (path == ISLAND_SW_SCRIPT_PATH) {
									val headers = mapOf(
										"Content-Type" to "text/javascript; charset=utf-8",
										"Service-Worker-Allowed" to "/",
										"Cache-Control" to "no-store",
									)
									return WebResourceResponse(
										"text/javascript",
										"utf-8",
										200,
										"OK",
										headers,
										ByteArrayInputStream(UNREGISTER_SW_SCRIPT.toByteArray(Charsets.UTF_8)),
									)
								}
								if (!request.isForMainFrame && "GET".equals(request.method, ignoreCase = true)) {
									val fullUrl = uri.toString()
									if (fullUrl.contains("dsh-client-modules/client.js") && !fullUrl.contains(".map")) {
										return try {
											val req = Request.Builder()
												.url(fullUrl)
												.get()
												.header("Cookie", config.cookieHeader())
												.header("Accept", "application/javascript,text/javascript,*/*")
												.header("User-Agent", "DSHRemoteAndroid/plugin-island")
												.build()
											pinnedClient.newCall(req).execute().use { resp ->
												if (resp.code != 200) return@use null
												val upstreamBytes = resp.body?.bytes() ?: return@use null
												val cfgJson = buildIslandTargetJson(currentTarget, currentDark, currentFontSize).toString()
												val prelude = "window.__DSHR_ISLAND_TARGET__ = $cfgJson;\n".toByteArray(Charsets.UTF_8)
												val sep = "\n;\n".toByteArray(Charsets.UTF_8)
												val combined = ByteArray(prelude.size + islandScriptBytes.size + sep.size + upstreamBytes.size)
												var offset = 0
												System.arraycopy(prelude, 0, combined, offset, prelude.size)
												offset += prelude.size
												System.arraycopy(islandScriptBytes, 0, combined, offset, islandScriptBytes.size)
												offset += islandScriptBytes.size
												System.arraycopy(sep, 0, combined, offset, sep.size)
												offset += sep.size
												System.arraycopy(upstreamBytes, 0, combined, offset, upstreamBytes.size)
												val headers = mapOf(
													"Content-Type" to "text/javascript; charset=utf-8",
													"Cache-Control" to "no-store",
												)
												WebResourceResponse(
													"text/javascript",
													"utf-8",
													200,
													"OK",
													headers,
													ByteArrayInputStream(combined),
												)
											}
										} catch (_: Exception) {
											null
										}
									}
								}
								return null
							}

							override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
								val uri = request?.url ?: return false
								if (request.isForMainFrame && !isSameGatewayEndpoint(uri, config)) {
									val scheme = uri.scheme?.lowercase(Locale.ROOT)
									if (scheme == "http" || scheme == "https") {
										runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
									}
									return true
								}
								return false
							}

							override fun onPageFinished(view: WebView?, url: String?) {
								val wv = view ?: return
								val uri = url?.let { runCatching { Uri.parse(it) }.getOrNull() }
								if (!isSameGatewayEndpoint(uri, config)) return
								val raw = buildIslandTargetJson(currentTarget, currentDark, currentFontSize)
								val scriptText = islandScriptBytes.toString(Charsets.UTF_8)
								wv.evaluateJavascript(
									"(function(){var c=$raw;window.__DSHR_ISLAND_TARGET__=c;" +
										"if(!window.__dshrPluginIslandBooted){$scriptText}" +
										"else if(typeof window.__dshrConfigureIsland==='function'){window.__dshrConfigureIsland(c);}})();",
									null,
								)
							}

							override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
								if (handler == null || error == null) return
								val errorUrl = runCatching { Uri.parse(error.url) }.getOrNull()
								val pinned = config.certificateSha256()?.lowercase(Locale.ROOT)
								if (pinned.isNullOrBlank() || !isSameGatewayEndpoint(errorUrl, config)) {
									handler.cancel()
									mainHandler.post { errorMessage = "网关证书校验未通过，已拒绝加载插件界面" }
									return
								}
								val cert = runCatching { error.certificate?.x509Certificate }.getOrNull()
								val actual = cert?.encoded?.let { runCatching { sha256HexLower(it) }.getOrNull() }
								if (actual != null && actual == pinned) {
									handler.proceed()
								} else {
									handler.cancel()
									mainHandler.post { errorMessage = "网关证书指纹已变更，已拒绝加载插件界面" }
								}
							}
						}

						webChromeClient = object : WebChromeClient() {
							override fun onShowFileChooser(
								webView: WebView?,
								filePathCallback: ValueCallback<Array<Uri>>?,
								fileChooserParams: FileChooserParams?,
							): Boolean {
								pendingFileCallback?.onReceiveValue(null)
								pendingFileCallback = filePathCallback
								val intent = runCatching { fileChooserParams?.createIntent() }.getOrNull()
									?: Intent(Intent.ACTION_GET_CONTENT).apply {
										addCategory(Intent.CATEGORY_OPENABLE)
										type = "*/*"
									}
								intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
								if (fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
									intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
								}
								return try {
									fileChooserLauncher.launch(intent)
									true
								} catch (_: Exception) {
									pendingFileCallback?.onReceiveValue(null)
									pendingFileCallback = null
									false
								}
							}
						}

						tag = IslandWebTag(reloadEpoch, target, themeContext, currentDark, currentFontSize)
						loadUrl(config.baseUrl.toString())
						webViewRef = this
					}
				},
				update = update@{ webView ->
					val prevTag = webView.tag as? IslandWebTag ?: return@update
					val reload = prevTag.reloadEpoch != reloadEpoch
					val configure = !prevTag.target.sameDestination(target)
					val darkChanged = prevTag.dark != currentDark
					if (darkChanged) {
						prevTag.themeContext.setDark(currentDark)
						webView.dispatchConfigurationChanged(prevTag.themeContext.resources.configuration)
					}
					webView.setBackgroundColor(currentBgArgb)
					if (!reload && !configure && !darkChanged && prevTag.fontSizeSp == currentFontSize) return@update
					webView.tag = IslandWebTag(reloadEpoch, target, prevTag.themeContext, currentDark, currentFontSize)
					if (reload || configure) {
						isReady = false
						errorMessage = null
					}
					if (reload) {
						syncIslandCookies(config)
						webView.loadUrl(config.baseUrl.toString())
					} else if (isSameGatewayEndpoint(webView.url?.let(Uri::parse), config)) {
						webView.evaluateJavascript(
							buildIslandSyncScript(target, currentDark, currentFontSize, configure),
							null,
						)
					}
				},
			)

			if (!isReady && errorMessage == null) {
				Box(
					modifier = Modifier.fillMaxSize().background(colors.bgBase),
					contentAlignment = Alignment.Center,
				) {
					Column(
						horizontalAlignment = Alignment.CenterHorizontally,
						verticalArrangement = Arrangement.spacedBy(spacing.sm),
					) {
						DshSpinningArc(size = dims.iconLg, color = colors.labelTertiary)
						BasicText(
							text = "正在加载「${target.title}」…",
							style = typography.secondary13(colors.labelSecondary),
						)
					}
				}
			}

			errorMessage?.let { msg ->
				Box(
					modifier = Modifier.fillMaxSize().background(colors.bgBase).padding(spacing.xxl),
					contentAlignment = Alignment.Center,
				) {
					DshSurfaceCard(
						modifier = Modifier.fillMaxWidth(),
						variant = DshSurfaceCardVariant.Error,
						contentPadding = spacing.xl,
					) {
						BasicText("无法加载插件界面", style = typography.heading16(colors.stateErrorPrimary))
						Spacer(Modifier.height(spacing.xs))
						BasicText(msg, style = typography.secondary13(colors.labelSecondary))
						Spacer(Modifier.height(spacing.lg))
						Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
							DshButton(
								label = "重试",
								variant = DshButtonVariant.Primary,
								size = DshButtonSize.Sm,
								onClick = { reloadEpoch += 1 },
							)
							DshButton(
								label = "返回",
								variant = DshButtonVariant.Outline,
								size = DshButtonSize.Sm,
								onClick = onExit,
							)
						}
					}
				}
			}
		}
	}
}
