package com.xiufeigo.dshremote.nativeui

import android.app.Activity
import android.os.Build

/**
 * Requests the highest refresh-rate Display.Mode matching the current physical resolution
 * (e.g. 144Hz modeId=2 on Xiaomi HyperOS tablets that otherwise cap apps at 120Hz modeId=1).
 */
internal fun requestPeakDisplayRefreshRate(activity: Activity) {
	if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
	val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
		activity.display
	} else {
		@Suppress("DEPRECATION")
		activity.windowManager.defaultDisplay
	} ?: return
	val activeMode = display.mode ?: return
	val peakMode = display.supportedModes
		?.filter {
			it.physicalWidth == activeMode.physicalWidth &&
				it.physicalHeight == activeMode.physicalHeight
		}
		?.maxByOrNull { it.refreshRate }
		?: return
	val window = activity.window ?: return
	val attrs = window.attributes
	if (attrs.preferredDisplayModeId != peakMode.modeId || attrs.preferredRefreshRate != peakMode.refreshRate) {
		attrs.preferredDisplayModeId = peakMode.modeId
		attrs.preferredRefreshRate = peakMode.refreshRate
		window.attributes = attrs
	}
	if (Build.VERSION.SDK_INT >= 35) {
		window.decorView.requestedFrameRate = peakMode.refreshRate
	}
}
