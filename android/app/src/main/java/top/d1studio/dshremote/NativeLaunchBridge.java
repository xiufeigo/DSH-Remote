package top.d1studio.dshremote;

import android.app.Activity;
import android.content.Intent;
import android.util.Log;

/** Variant-safe bridge: same-package WebView builds do not contain Native UI classes. */
final class NativeLaunchBridge {
	private static final String NATIVE_SESSIONS = "top.d1studio.dshremote.nativeui.NativeSessionsActivity";

	private NativeLaunchBridge() {}

	static boolean launch(Activity activity) {
		if (!BuildConfig.NATIVE_UI_ENABLED || activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
		try {
			Intent intent = new Intent();
			intent.setClassName(activity, NATIVE_SESSIONS);
			intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
			activity.startActivity(intent);
			return true;
		} catch (RuntimeException error) {
			// Keep the already authenticated WebView visible. Do not retry activity admission blindly.
			Log.w("dshr-native", "Native launcher unavailable; retaining WebView ("
				+ error.getClass().getSimpleName() + ")");
			return false;
		}
	}
}
