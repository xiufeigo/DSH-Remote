package com.xiufeigo.dshremote.nativeui

import android.content.res.Configuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import com.xiufeigo.dshremote.R

class NativePluginIslandThemeTest {

	@Test
	fun retitlingDoesNotReactivateTheSameTabButSessionOrKindChangesDo() {
		val original = NativePluginIslandTarget.RightSidebarTab("board", "before", "s1")
		assertEquals(true, original.sameDestination(original.copy(title = "after")))
		assertEquals(false, original.sameDestination(original.copy(sessionId = "s2")))
		assertEquals(false, original.sameDestination(original.copy(tabKindId = "report")))
	}

	@Test
	fun onlyNightModeBitsOverrideTheDeviceConfiguration() {
		assertEquals(Configuration.UI_MODE_NIGHT_NO, pluginIslandUiModeNight(false))
		assertEquals(Configuration.UI_MODE_NIGHT_YES, pluginIslandUiModeNight(true))
		for (dark in listOf(false, true)) {
			assertEquals(0, pluginIslandUiModeNight(dark) and Configuration.UI_MODE_NIGHT_MASK.inv())
		}
	}

	@Test
	fun themeResourcesSelectExplicitLightAndDarkStyles() {
		assertEquals(R.style.PluginIslandWebLight, pluginIslandThemeRes(dark = false))
		assertEquals(R.style.PluginIslandWebDark, pluginIslandThemeRes(dark = true))
		assertNotEquals(pluginIslandThemeRes(dark = false), pluginIslandThemeRes(dark = true))
	}
}
