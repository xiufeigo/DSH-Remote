package com.xiufeigo.dshremote.nativeui

/** Fixed, non-secret recovery copy for connection failures. Never includes server response bodies. */
internal data class NativeConnectionIssue(
	val title: String,
	val guidance: String,
	val actionLabel: String,
	val stopsAutomaticReconnect: Boolean,
)

internal fun nativeConnectionIssue(code: String?): NativeConnectionIssue? = when (code) {
	"certificate-untrusted" -> NativeConnectionIssue(
		title = if (NativeStrings.isZh) "服务器证书不受信任" else "Gateway certificate is not trusted",
		guidance = if (NativeStrings.isZh) {
			"证书可能已变更，已阻止自动重连。请在连接管理中核对新指纹后再决定是否信任。"
		} else {
			"The certificate may have changed. Native requests were not allowed through and will not reconnect automatically. Verify the gateway and its new fingerprint in connection settings before trusting it."
		},
		actionLabel = if (NativeStrings.isZh) "核对证书" else "Review certificate",
		stopsAutomaticReconnect = true,
	)
	"unauthenticated" -> NativeConnectionIssue(
		title = if (NativeStrings.isZh) "设备授权已失效" else "Device authorization is no longer valid",
		guidance = if (NativeStrings.isZh) {
			"网关拒绝了当前设备凭据，可能已过期或被吊销。请重新登录或配对，本地草稿与待对账记录会保留。"
		} else {
			"The gateway rejected this device credential; it may have expired or been revoked. Native requests will not reconnect automatically. Re-pair or sign in again from connection settings. Local drafts and UNKNOWN outbox records remain preserved."
		},
		actionLabel = if (NativeStrings.isZh) "重新登录" else "Re-pair device",
		stopsAutomaticReconnect = true,
	)
	"upstream-unauthorized" -> NativeConnectionIssue(
		title = if (NativeStrings.isZh) "宿主登录态需要恢复" else "Host sign-in needs attention",
		guidance = if (NativeStrings.isZh) {
			"网关尚未完成与本机 DSH 宿主的认证，这不是设备被吊销。稍后刷新或检查电脑端插件状态。"
		} else {
			"The gateway could not authenticate its Host session. This is not a device revocation. Refresh after the Host session renews."
		},
		actionLabel = if (NativeStrings.isZh) "连接设置" else "Connection settings",
		stopsAutomaticReconnect = false,
	)
	"upstream-rpc-unavailable", "http-404" -> NativeConnectionIssue(
		title = if (NativeStrings.isZh) "服务器接口不可用 (404)" else "Server API unavailable (404)",
		guidance = if (NativeStrings.isZh) {
			"当前网关或上游 DSH 未提供所需 Native/RPC 接口。请检查远端版本或临时切换至网页兼容视图。"
		} else {
			"The gateway or upstream DSH does not expose the required API. Check the remote version or open the compatibility WebView."
		},
		actionLabel = NativeStrings.openWebView,
		stopsAutomaticReconnect = false,
	)
	else -> null
}
