package top.d1studio.dshremote.nativeui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.withResumed
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

/** Shared by the workspace and the standalone conversation. No storage permission required. */
internal class NativeWorkspaceDocumentSaver(
	private val activity: ComponentActivity,
	private val current: () -> NativeTimelineViewModel?,
) : DefaultLifecycleObserver {
	private var pending: CompletableDeferred<Uri?>? = null
	private val launcher = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
		pending?.complete(result.data?.data?.takeIf { result.resultCode == Activity.RESULT_OK && it.scheme == "content" })
		pending = null
	}

	init {
		activity.lifecycle.addObserver(this)
	}

	override fun onDestroy(owner: LifecycleOwner) {
		pending?.complete(null)
		pending = null
	}

	fun save(file: NativeWorkspaceFileEntry) {
		val vm = current() ?: return
		val name = nativeAttachmentName(file.name)
		val resolver = activity.applicationContext.contentResolver
		vm.saveWorkspaceFile(file, activity.cacheDir) publish@{ staged ->
			val uri = withContext(Dispatchers.Main.immediate) {
				val result = CompletableDeferred<Uri?>()
				activity.lifecycle.withResumed {
					if (current() !== vm || pending != null) return@withResumed
					val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
					val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
						addCategory(Intent.CATEGORY_OPENABLE)
						type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
						putExtra(Intent.EXTRA_TITLE, name)
					}
					pending = result
					try {
						launcher.launch(intent)
					} catch (error: Exception) {
						pending = null
						throw error
					}
				}
				if (pending !== result && !result.isCompleted) return@withContext null
				result.await()?.takeIf { current() === vm }
			} ?: return@publish false
			val output = resolver.openOutputStream(uri, "wt") ?: throw IOException("No document output stream")
			output.use { target -> staged.inputStream().use { it.copyTo(target) } }
			true
		}
	}
}
