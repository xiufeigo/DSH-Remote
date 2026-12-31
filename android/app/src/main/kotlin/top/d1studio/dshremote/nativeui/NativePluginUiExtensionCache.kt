package top.d1studio.dshremote.nativeui

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * File-backed JSON cache of third-party plugin UI extension metadata (`sidebar.panellist`,
 * `sidebarRightTabs`, `plugins.detail.actions`, `tool.call.toolview`) keyed by SHA-256 of the
 * server namespace so cold start renders plugin entries instantaneously with zero WebView.
 */
class NativePluginUiExtensionCache(
	private val rootDir: File,
) {
	private fun hashKey(namespace: String): String {
		val digest = MessageDigest.getInstance("SHA-256").digest(namespace.toByteArray(Charsets.UTF_8))
		return buildString(32) {
			for (i in 0 until 16) append(String.format(Locale.US, "%02x", digest[i].toInt() and 0xFF))
		}
	}

	private fun serverFile(namespace: String): File = File(rootDir, "catalog_${hashKey(namespace)}.json")
	private fun fragmentsFile(namespace: String): File = File(rootDir, "fragments_${hashKey(namespace)}.json")

	private fun writeAtomic(target: File, content: String) {
		try {
			if (!rootDir.exists()) rootDir.mkdirs()
			val tmp = File(rootDir, "${target.name}.tmp")
			tmp.writeText(content, Charsets.UTF_8)
			if (!tmp.renameTo(target)) {
				target.writeText(content, Charsets.UTF_8)
				tmp.delete()
			}
		} catch (_: Exception) {
			// Cache failures must never disrupt live workspace flows.
		}
	}

	fun loadServerCatalog(namespace: String): NativePluginUiCatalog? = try {
		val file = serverFile(namespace)
		if (!file.isFile || file.length() > MAX_CACHE_BYTES) null
		else DshDirectWireParser.parseUiExtensionsCatalogJson(file.readText(Charsets.UTF_8))
	} catch (_: Exception) {
		null
	}

	fun saveServerCatalog(namespace: String, catalog: NativePluginUiCatalog) {
		writeAtomic(serverFile(namespace), encodeCatalog(catalog).toString())
	}

	fun loadBundleFragments(namespace: String): Map<String, NativePluginUiCatalog> = try {
		val file = fragmentsFile(namespace)
		if (!file.isFile || file.length() > MAX_CACHE_BYTES) emptyMap()
		else {
			val root = JSONObject(file.readText(Charsets.UTF_8))
			val out = LinkedHashMap<String, NativePluginUiCatalog>()
			val keys = root.keys()
			while (keys.hasNext()) {
				val key = keys.next()
				val obj = root.optJSONObject(key) ?: continue
				DshDirectWireParser.parseUiExtensionsCatalogJson(obj.toString())?.let { out[key] = it }
			}
			out
		}
	} catch (_: Exception) {
		emptyMap()
	}

	fun saveBundleFragments(namespace: String, fragments: Map<String, NativePluginUiCatalog>) {
		val root = JSONObject()
		fragments.entries.take(MAX_FRAGMENTS).forEach { (k, v) ->
			root.put(k, encodeCatalog(v))
		}
		writeAtomic(fragmentsFile(namespace), root.toString())
	}

	companion object {
		private const val MAX_CACHE_BYTES = 512 * 1024L
		private const val MAX_FRAGMENTS = 64

		internal fun encodeCatalog(catalog: NativePluginUiCatalog): JSONObject {
			val obj = JSONObject().put("bootRev", catalog.bootRev)
			val panels = JSONArray()
			catalog.sidebarPanels.forEach { p ->
				panels.put(
					JSONObject()
						.put("panelId", p.panelId)
						.put("packageName", p.packageName)
						.put("label", p.label)
						.put("order", p.order)
						.apply { if (!p.svgMarkup.isNullOrBlank()) put("svgMarkup", p.svgMarkup) },
				)
			}
			val tabs = JSONArray()
			catalog.rightTabs.forEach { t ->
				tabs.put(
					JSONObject()
						.put("tabKindId", t.tabKindId)
						.put("packageName", t.packageName)
						.put("title", t.title),
				)
			}
			val actions = JSONArray()
			catalog.detailActions.forEach { a ->
				actions.put(
					JSONObject()
						.put("actionId", a.actionId)
						.put("packageName", a.packageName)
						.put("label", a.label)
						.put("slotKind", a.slotKind),
				)
			}
			val tools = JSONArray()
			catalog.toolViews.forEach { tv ->
				tools.put(
					JSONObject()
						.put("toolName", tv.toolName)
						.put("packageName", tv.packageName)
						.apply {
							if (!tv.targetPanelId.isNullOrBlank()) put("targetPanelId", tv.targetPanelId)
							if (!tv.targetRightTabId.isNullOrBlank()) put("targetRightTabId", tv.targetRightTabId)
						},
				)
			}
			return obj
				.put("sidebarPanels", panels)
				.put("rightTabs", tabs)
				.put("detailActions", actions)
				.put("toolViews", tools)
		}

		internal fun mergeCatalogs(
			primary: NativePluginUiCatalog,
			overlay: NativePluginUiCatalog,
		): NativePluginUiCatalog {
			val panels = LinkedHashMap<String, NativePluginSidebarPanel>()
			primary.sidebarPanels.forEach { panels[it.panelId] = it }
			overlay.sidebarPanels.forEach { o ->
				val prev = panels[o.panelId]
				if (prev == null) {
					panels[o.panelId] = o
				} else {
					panels[o.panelId] = prev.copy(
						packageName = if (prev.packageName == prev.panelId && o.packageName != o.panelId) o.packageName else prev.packageName,
						label = o.label.ifBlank { prev.label },
						order = o.order,
						svgMarkup = o.svgMarkup?.takeIf { it.isNotBlank() } ?: prev.svgMarkup,
					)
				}
			}
			val tabs = LinkedHashMap<String, NativePluginRightTabSpec>()
			primary.rightTabs.forEach { tabs[it.tabKindId] = it }
			overlay.rightTabs.forEach { o ->
				val prev = tabs[o.tabKindId]
				tabs[o.tabKindId] = if (prev == null) o else prev.copy(title = o.title.ifBlank { prev.title })
			}
			val actions = LinkedHashMap<String, NativePluginDetailActionSpec>()
			primary.detailActions.forEach { actions["${it.slotKind}:${it.packageName}:${it.actionId}"] = it }
			overlay.detailActions.forEach { o ->
				val key = "${o.slotKind}:${o.packageName}:${o.actionId}"
				actions.putIfAbsent(key, o)
			}
			val tools = LinkedHashMap<String, NativePluginToolViewSpec>()
			primary.toolViews.forEach { tools[it.toolName] = it }
			overlay.toolViews.forEach { o ->
				val prev = tools[o.toolName]
				if (prev == null) tools[o.toolName] = o
			}
			return NativePluginUiCatalog(
				bootRev = overlay.bootRev.ifBlank { primary.bootRev },
				sidebarPanels = panels.values.sortedBy { it.order },
				rightTabs = tabs.values.toList(),
				detailActions = actions.values.toList(),
				toolViews = tools.values.toList(),
			)
		}
	}
}
