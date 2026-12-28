package top.d1studio.dshremote.nativeui

/** Fixed, non-secret recovery copy for connection failures. Never includes server response bodies. */
internal data class NativeConnectionIssue(
	val title: String,
	val guidance: String,
	val actionLabel: String,
	val stopsAutomaticReconnect: Boolean,
)

internal fun nativeConnectionIssue(code: String?): NativeConnectionIssue? = when (code) {
	"certificate-untrusted" -> NativeConnectionIssue(
		title = "Gateway certificate is not trusted",
		guidance = "The certificate may have changed. Native requests were not allowed through and will not reconnect automatically. Verify the gateway and its new fingerprint in connection settings before trusting it.",
		actionLabel = "Review certificate",
		stopsAutomaticReconnect = true,
	)
	"unauthenticated" -> NativeConnectionIssue(
		title = "Device authorization is no longer valid",
		guidance = "The gateway rejected this device credential; it may have expired or been revoked. Native requests will not reconnect automatically. Re-pair or sign in again from connection settings. Local drafts and UNKNOWN outbox records remain preserved.",
		actionLabel = "Re-pair device",
		stopsAutomaticReconnect = true,
	)
	"upstream-unauthorized" -> NativeConnectionIssue(
		title = "Host sign-in needs attention",
		guidance = "The gateway could not authenticate its Host session. This is not a device revocation. Refresh after the gateway renews the Host login; use connection settings if the problem persists.",
		actionLabel = "Connection settings",
		stopsAutomaticReconnect = false,
	)
	else -> null
}
