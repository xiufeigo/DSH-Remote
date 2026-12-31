package com.xiufeigo.dshremote.nativeui

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.xiufeigo.dshremote.glassspike.GlassMode

/** User-selectable theme preference synced across all open Native activities. */
enum class DshThemeMode(val wireValue: String) {
	SYSTEM("system"),
	LIGHT("light"),
	DARK("dark");

	companion object {
		fun parse(raw: String?): DshThemeMode = entries.firstOrNull {
			it.name.equals(raw, ignoreCase = true) || it.wireValue.equals(raw, ignoreCase = true)
		} ?: SYSTEM
	}
}

/**
 * User-owned Native appearance preferences stored in `native_ui_preferences`.
 * Glass defaults strictly to [GlassMode.G0] (OFF) until the user opts in.
 */
@Immutable
data class NativeAppearanceSettings(
	val themeMode: DshThemeMode = DshThemeMode.SYSTEM,
	val glassMode: GlassMode = GlassMode.G0,
	val glassShimmer: Boolean = true,
	val leftSidebarWidthDp: Float? = null,
	val rightPanelWidthDp: Float? = null,
	val chatFontSizeSp: Int = 14,
	val codeFontSizeSp: Int = 11,
	val showCodeWorkView: Boolean = true,
	val terminalFontSizeSp: Int = 12,
	val defaultAgentPreset: String = "standard",
	val defaultAgentPresetExplicit: Boolean = false,
	val defaultPermissionPreset: String = "workspace-write",
	val busySendBehavior: String = "queue",
	val unpinnedSidebarPanels: Set<String> = emptySet(),
	val composerPresetNoticeDismissed: Boolean = false,
)

fun resolveDefaultAgentPreset(
	appearance: NativeAppearanceSettings,
	roster: NativeAgentPresetRoster?,
): String {
	val healthy = roster?.presets?.filter { it.broken == null }.orEmpty()
	if (healthy.isEmpty()) return appearance.defaultAgentPreset
	val explicitValid = appearance.defaultAgentPresetExplicit && healthy.any { it.id == appearance.defaultAgentPreset }
	if (explicitValid) return appearance.defaultAgentPreset
	return healthy.firstOrNull { it.isDefault }?.id ?: healthy.first().id
}

class NativeAppearancePreferences(context: Context) {
	private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

	init {
		// Seed the process-wide flow on first construction so all activities stay in sync.
		if (!initialized) {
			initialized = true
			_settingsFlow.value = readSnapshot()
		}
	}

	private fun readSnapshot(): NativeAppearanceSettings {
		val themeMode = DshThemeMode.parse(prefs.getString(KEY_THEME_MODE, null))
		val mode = GlassMode.parse(prefs.getString(KEY_GLASS_MODE, null)) ?: GlassMode.G0
		val shimmer = prefs.getBoolean(KEY_GLASS_SHIMMER, true)
		val leftW = prefs.getFloat(KEY_LEFT_WIDTH_DP, -1f).takeIf { it > 0f }
		val rightW = prefs.getFloat(KEY_RIGHT_WIDTH_DP, -1f).takeIf { it > 0f }
		val chatFont = prefs.getInt(KEY_CHAT_FONT_SP, 14).coerceIn(10, 22)
		val codeFont = prefs.getInt(KEY_CODE_FONT_SP, 11).coerceIn(10, 16)
		val showCodeWorkView = prefs.getBoolean(KEY_SHOW_CODE_WORK_VIEW, true)
		val terminalFont = prefs.getInt(KEY_TERMINAL_FONT_SP, 12).coerceIn(10, 18)
		val defaultPresetExplicit = prefs.contains(KEY_DEFAULT_AGENT_PRESET)
		val defaultPreset = prefs.getString(KEY_DEFAULT_AGENT_PRESET, "standard") ?: "standard"
		val defaultPerm = prefs.getString(KEY_DEFAULT_PERMISSION_PRESET, "workspace-write") ?: "workspace-write"
		val busyBehavior = prefs.getString(KEY_BUSY_SEND_BEHAVIOR, "queue") ?: "queue"
		val unpinnedPanels = prefs.getStringSet(KEY_UNPINNED_SIDEBAR_PANELS, emptySet())?.toSet().orEmpty()
		val composerPresetNoticeDismissed = prefs.getBoolean(KEY_COMPOSER_PRESET_NOTICE_DISMISSED, false)
		return NativeAppearanceSettings(
			themeMode = themeMode,
			glassMode = mode,
			glassShimmer = shimmer,
			leftSidebarWidthDp = leftW,
			rightPanelWidthDp = rightW,
			chatFontSizeSp = chatFont,
			codeFontSizeSp = codeFont,
			showCodeWorkView = showCodeWorkView,
			terminalFontSizeSp = terminalFont,
			defaultAgentPreset = defaultPreset,
			defaultAgentPresetExplicit = defaultPresetExplicit,
			defaultPermissionPreset = defaultPerm,
			busySendBehavior = busyBehavior,
			unpinnedSidebarPanels = unpinnedPanels,
			composerPresetNoticeDismissed = composerPresetNoticeDismissed,
		)
	}

	fun snapshot(): NativeAppearanceSettings {
		val current = readSnapshot()
		_settingsFlow.value = current
		return current
	}

	fun setThemeMode(mode: DshThemeMode) {
		prefs.edit().putString(KEY_THEME_MODE, mode.wireValue).apply()
		_settingsFlow.value = readSnapshot()
	}

	fun setGlassMode(mode: GlassMode) {
		prefs.edit().putString(KEY_GLASS_MODE, mode.name).apply()
		_settingsFlow.value = readSnapshot()
	}

	fun setGlassShimmer(enabled: Boolean) {
		prefs.edit().putBoolean(KEY_GLASS_SHIMMER, enabled).apply()
		_settingsFlow.value = readSnapshot()
	}

	fun setChatFontSizeSp(sizeSp: Int) {
		prefs.edit().putInt(KEY_CHAT_FONT_SP, sizeSp.coerceIn(10, 22)).apply()
		_settingsFlow.value = readSnapshot()
	}

	fun setCodeFontSizeSp(sizeSp: Int) {
		prefs.edit().putInt(KEY_CODE_FONT_SP, sizeSp.coerceIn(10, 16)).apply()
		_settingsFlow.value = readSnapshot()
	}

	fun setShowCodeWorkView(enabled: Boolean) {
		prefs.edit().putBoolean(KEY_SHOW_CODE_WORK_VIEW, enabled).apply()
		_settingsFlow.value = readSnapshot()
	}

	fun setTerminalFontSizeSp(sizeSp: Int) {
		prefs.edit().putInt(KEY_TERMINAL_FONT_SP, sizeSp.coerceIn(10, 18)).apply()
		_settingsFlow.value = readSnapshot()
	}

	fun setDefaultAgentPreset(preset: String) {
		prefs.edit().putString(KEY_DEFAULT_AGENT_PRESET, preset).apply()
		_settingsFlow.value = readSnapshot()
	}

	fun setDefaultPermissionPreset(preset: String) {
		prefs.edit().putString(KEY_DEFAULT_PERMISSION_PRESET, preset).apply()
		_settingsFlow.value = readSnapshot()
	}

	fun setBusySendBehavior(behavior: String) {
		prefs.edit().putString(KEY_BUSY_SEND_BEHAVIOR, if (behavior == "steer") "steer" else "queue").apply()
		_settingsFlow.value = readSnapshot()
	}

	fun setSidebarPanelPinned(panelId: String, pinned: Boolean) {
		val current = prefs.getStringSet(KEY_UNPINNED_SIDEBAR_PANELS, emptySet())?.toMutableSet() ?: mutableSetOf()
		if (pinned) current.remove(panelId) else current.add(panelId)
		prefs.edit().putStringSet(KEY_UNPINNED_SIDEBAR_PANELS, current).apply()
		_settingsFlow.value = readSnapshot()
	}

	fun dismissComposerPresetNotice() {
		prefs.edit().putBoolean(KEY_COMPOSER_PRESET_NOTICE_DISMISSED, true).apply()
		_settingsFlow.value = readSnapshot()
	}

	fun setLeftSidebarWidthDp(widthDp: Float?) {
		val editor = prefs.edit()
		if (widthDp == null || !widthDp.isFinite() || widthDp <= 0f) editor.remove(KEY_LEFT_WIDTH_DP)
		else editor.putFloat(KEY_LEFT_WIDTH_DP, widthDp)
		editor.apply()
		_settingsFlow.value = readSnapshot()
	}

	fun setRightPanelWidthDp(widthDp: Float?) {
		val editor = prefs.edit()
		if (widthDp == null || !widthDp.isFinite() || widthDp <= 0f) editor.remove(KEY_RIGHT_WIDTH_DP)
		else editor.putFloat(KEY_RIGHT_WIDTH_DP, widthDp)
		editor.apply()
		_settingsFlow.value = readSnapshot()
	}

	companion object {
		private const val PREFS_NAME = "native_ui_preferences"
		private const val KEY_THEME_MODE = "appearance_theme_mode"
		private const val KEY_GLASS_MODE = "appearance_glass_mode"
		private const val KEY_GLASS_SHIMMER = "appearance_glass_shimmer"
		private const val KEY_LEFT_WIDTH_DP = "tablet_left_sidebar_width_dp"
		private const val KEY_RIGHT_WIDTH_DP = "tablet_right_panel_width_dp"
		private const val KEY_CHAT_FONT_SP = "appearance_chat_font_sp"
		private const val KEY_CODE_FONT_SP = "appearance_code_font_sp"
		private const val KEY_SHOW_CODE_WORK_VIEW = "appearance_show_code_work_view"
		private const val KEY_TERMINAL_FONT_SP = "appearance_terminal_font_sp"
		private const val KEY_DEFAULT_AGENT_PRESET = "appearance_default_agent_preset"
		private const val KEY_DEFAULT_PERMISSION_PRESET = "appearance_default_permission_preset"
		private const val KEY_BUSY_SEND_BEHAVIOR = "appearance_busy_send_behavior"
		private const val KEY_UNPINNED_SIDEBAR_PANELS = "appearance_unpinned_sidebar_panels"
		private const val KEY_COMPOSER_PRESET_NOTICE_DISMISSED = "appearance_composer_preset_notice_dismissed"

		@Volatile
		private var initialized = false
		private val _settingsFlow = MutableStateFlow(NativeAppearanceSettings())
		val settingsFlow: StateFlow<NativeAppearanceSettings> = _settingsFlow.asStateFlow()
	}
}
