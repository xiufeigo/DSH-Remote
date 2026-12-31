package top.d1studio.dshremote.nativeui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.BufferedSource
import top.d1studio.dshremote.designsystem.DshTheme
import top.d1studio.dshremote.designsystem.DshUserIcon
import java.net.InetAddress
import java.util.concurrent.TimeUnit

private const val MAX_AVATAR_BYTES = 2L * 1024 * 1024

// A profile picture is a public resource, never an authenticated gateway request.
internal fun accountAvatarRequest(raw: String?): Request? {
	val url = raw?.trim()?.toHttpUrlOrNull() ?: return null
	if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
	return Request.Builder().url(url).header("Accept", "image/*").build()
}

internal fun publicAvatarAddress(address: InetAddress): Boolean {
	if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
		address.isSiteLocalAddress || address.isMulticastAddress) return false
	val bytes = address.address
	if (bytes.size == 16) return (bytes[0].toInt() and 0xfe) != 0xfc
	val first = bytes[0].toInt() and 0xff
	return first != 0 && first < 224 && !(first == 100 && (bytes[1].toInt() and 0xff) in 64..127)
}

internal fun readAvatarBytes(length: Long, source: BufferedSource): ByteArray? {
	if (length == 0L || length > MAX_AVATAR_BYTES || source.request(MAX_AVATAR_BYTES + 1)) return null
	return source.readByteArray().takeIf { it.isNotEmpty() }
}

private val avatarClient by lazy {
	OkHttpClient.Builder()
		.dns(object : Dns {
			override fun lookup(hostname: String): List<InetAddress> =
				Dns.SYSTEM.lookup(hostname).filter(::publicAvatarAddress)
		})
		.followSslRedirects(false)
		.callTimeout(12, TimeUnit.SECONDS)
		.build()
}

private fun fetchAvatar(request: Request): ImageBitmap? =
	avatarClient.newCall(request).execute().use { response ->
		if (!response.isSuccessful) return null
		val body = response.body ?: return null
		val bytes = readAvatarBytes(body.contentLength(), body.source()) ?: return null
		decodeDownsampledBitmap(bytes, maxEdgePx = 256)?.asImageBitmap()
	}

/** Keep only the current account picture in memory. Reopening settings retries failed loads. */
internal class AccountAvatarCache<T : Any> {
	private val mutex = Mutex()
	private class Entry<T>(val owner: String?, val url: String, val value: T)
	// If settings retries a failed download, an already mounted sidebar updates too.
	private var entry by mutableStateOf<Entry<T>?>(null)
	private var generation = 0L

	fun peek(profile: NativeAccountProfile): T? =
		entry?.takeIf { it.owner == profile.id && it.url == profile.avatarUrl }?.value

	@Synchronized fun clear() {
		generation++
		entry = null
	}

	suspend fun load(profile: NativeAccountProfile, fetch: suspend (Request) -> T?): T? {
		val url = profile.avatarUrl ?: return null
		val request = accountAvatarRequest(url) ?: return null
		val ticket = synchronized(this) { generation }
		return mutex.withLock {
			if (synchronized(this) { generation != ticket }) return@withLock null
			peek(profile)?.let { return@withLock it }
			val image = fetch(request) ?: return@withLock null
			synchronized(this) {
				if (generation != ticket) return@synchronized null
				entry = Entry(profile.id, url, image)
				image
			}
		}
	}
}

internal val accountAvatarCache = AccountAvatarCache<ImageBitmap>()

@Composable
internal fun NativeAccountAvatar(profile: NativeAccountProfile?, size: Dp, iconSize: Dp) {
	val colors = DshTheme.colors
	val bitmap = profile?.let(accountAvatarCache::peek)
	LaunchedEffect(profile?.id, profile?.avatarUrl) {
		if (profile == null || profile.avatarUrl.isNullOrBlank() || bitmap != null) return@LaunchedEffect
		try {
			withContext(Dispatchers.IO) { accountAvatarCache.load(profile) { fetchAvatar(it) } }
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) {
			// An unavailable or expired CDN URL must not interrupt account navigation.
		}
	}
	Box(
		modifier = Modifier.size(size).clip(CircleShape).background(colors.selectorBg),
		contentAlignment = Alignment.Center,
	) {
		if (bitmap == null) DshUserIcon(colors.labelSecondary, iconSize)
		else Image(bitmap, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
	}
}
