package top.d1studio.dshremote.nativeui

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.view.ContextThemeWrapper
import top.d1studio.dshremote.R

internal fun pluginIslandUiModeNight(dark: Boolean): Int =
	if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO

internal fun pluginIslandThemeRes(dark: Boolean): Int =
	if (dark) R.style.PluginIslandWebDark else R.style.PluginIslandWebLight

/**
 * WebView derives `prefers-color-scheme` and `isLightTheme` from its Context, not from the
 * Compose palette. Wrap the Activity context with an explicit light/dark theme and matching
 * UI mode so the embedded plugin follows the app-selected DshTheme palette regardless of the
 * system night mode, while still delegating to the Activity for intents and file chooser flows.
 */
internal class NativePluginIslandThemeContext(
	base: Context,
	initialDark: Boolean,
) : ContextWrapper(base) {
	private var dark: Boolean = initialDark
	private var lightDelegate: ContextThemeWrapper? = null
	private var darkDelegate: ContextThemeWrapper? = null

	fun setDark(isDark: Boolean) {
		dark = isDark
	}

	private fun delegateFor(isDark: Boolean): ContextThemeWrapper {
		val existing = if (isDark) darkDelegate else lightDelegate
		if (existing != null) return existing
		val delegate = ContextThemeWrapper(baseContext, pluginIslandThemeRes(isDark))
		// Override only night mode. Copying the Activity's entire configuration would
		// freeze width, rotation, density and locale in these cached contexts.
		delegate.applyOverrideConfiguration(Configuration().apply { uiMode = pluginIslandUiModeNight(isDark) })
		if (isDark) darkDelegate = delegate else lightDelegate = delegate
		return delegate
	}

	override fun getResources(): Resources = delegateFor(dark).resources

	override fun getTheme(): Resources.Theme = delegateFor(dark).theme

	override fun getAssets(): AssetManager = delegateFor(dark).assets
}
