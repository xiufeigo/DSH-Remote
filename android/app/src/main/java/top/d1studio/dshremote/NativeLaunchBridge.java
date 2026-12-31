package top.d1studio.dshremote;

import android.app.Activity;
import android.content.Intent;
import android.util.Log;

/** Variant-safe bridge: same-package WebView builds do not contain Native UI classes. */
final class NativeLaunchBridge {
	private static final String NATIVE_SESSIONS = "top.d1studio.dshremote.nativeui.NativeSessionsActivity";

	private NativeLaunchBridge() {}

	static boolean launch(Activity activity) {
		return launchRoot(activity, null);
	}

	static boolean launchRoot(Activity activity, Intent source) {
		if (!BuildConfig.NATIVE_UI_ENABLED || activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
		try {
			Intent intent = new Intent();
			intent.setClassName(activity, NATIVE_SESSIONS);
			if (source != null) {
				if (source.getAction() != null && !Intent.ACTION_MAIN.equals(source.getAction())) {
					intent.setAction(source.getAction());
				}
				if (source.getData() != null) {
					intent.setData(source.getData());
				}
				if (source.getExtras() != null) {
					intent.putExtras(source.getExtras());
				}
			}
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
