package top.d1studio.dshremote.nativeui

import android.content.SharedPreferences
import okhttp3.HttpUrl
import top.d1studio.dshremote.CertPin
import java.net.InetSocketAddress
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Locale
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

sealed interface NativeTlsInspection {
	data object SystemTrusted : NativeTlsInspection
	data class NeedsPinCheck(
		val fingerprintSha256: String,
		val decision: CertPin.Decision,
	) : NativeTlsInspection
	data class Failed(val message: String) : NativeTlsInspection
}

/**
 * Inspects a gateway's TLS certificate using the exact same system-CA-first + CertPin
 * TOFU/CHANGED semantics as `MainActivity` and `PinnedFetch`.
 */
object NativeTlsInspector {
	fun inspect(
		prefs: SharedPreferences,
		url: HttpUrl,
		profileId: String,
		rawPort: Int,
		timeoutMs: Int = 8_000,
	): NativeTlsInspection {
		var observedLeaf: X509Certificate? = null
		var systemTrusted = false
		val trustManager = object : X509TrustManager {
			override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {
				throw CertificateException("Client auth not supported")
			}

			override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {
				val leaf = chain?.firstOrNull() ?: throw CertificateException("Empty server certificate chain")
				observedLeaf = leaf
				try {
					val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
					factory.init(null as KeyStore?)
					val systemTm = factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
					if (systemTm != null) {
						systemTm.checkServerTrusted(chain, authType)
						systemTrusted = true
					}
				} catch (_: Exception) {
					systemTrusted = false
				}
			}

			override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
		}
		return try {
			val sslContext = SSLContext.getInstance("TLS")
			sslContext.init(null, arrayOf(trustManager), SecureRandom())
			val rawSocket = java.net.Socket()
			rawSocket.connect(InetSocketAddress(url.host, url.port), timeoutMs)
			rawSocket.soTimeout = timeoutMs
			val sslSocket = sslContext.socketFactory.createSocket(rawSocket, url.host, url.port, true) as SSLSocket
			sslSocket.use { socket ->
				if (!isIpLiteral(url.host)) {
					val params = socket.sslParameters
					params.serverNames = listOf(SNIHostName(url.host))
					socket.sslParameters = params
				}
				socket.startHandshake()
			}
			if (systemTrusted) return NativeTlsInspection.SystemTrusted
			val leaf = observedLeaf ?: return NativeTlsInspection.Failed("未收到服务器证书")
			val digest = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
			val hex = buildString(64) {
				for (b in digest) append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
			}
			val store = CertPin.Store { key -> prefs.getString(key, null) }
			val decision = CertPin.verify(store, profileId, url.host, url.port, rawPort, hex)
			NativeTlsInspection.NeedsPinCheck(hex, decision)
		} catch (error: Exception) {
			NativeTlsInspection.Failed(error.message?.take(120) ?: error.javaClass.simpleName)
		}
	}

	private fun isIpLiteral(host: String): Boolean {
		if (host.contains(':')) return true
		return Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(host)
	}
}
