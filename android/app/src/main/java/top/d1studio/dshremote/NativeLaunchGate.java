package top.d1studio.dshremote;

/** Pure launcher gate. Never logs or persists the Cookie passed to this class. */
final class NativeLaunchGate {
	private NativeLaunchGate() {}

	static boolean hasDeviceCookie(String cookieHeader) {
		if (cookieHeader == null || cookieHeader.length() == 0 || cookieHeader.length() > 8192) return false;
		for (int i = 0; i < cookieHeader.length(); i++) {
			char c = cookieHeader.charAt(i);
			if (c == '\r' || c == '\n' || c == 0) return false;
		}
		String[] parts = cookieHeader.split(";");
		for (String part : parts) {
			String item = part.trim();
			int equals = item.indexOf('=');
			if (equals <= 0 || equals == item.length() - 1) continue;
			String name = item.substring(0, equals).trim();
			if ("dr_device".equals(name) || (name.startsWith("dr_device_") && name.length() > "dr_device_".length())) return true;
		}
		return false;
	}

	static boolean shouldLaunch(boolean featureEnabled, boolean forceWebView, boolean tunnelCredentialsReady,
			String cookieHeader) {
		return featureEnabled && !forceWebView && tunnelCredentialsReady && hasDeviceCookie(cookieHeader);
	}
}
