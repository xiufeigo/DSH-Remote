package com.xiufeigo.dshremote;

import java.net.URI;

/** Pure validation and official DSH 0.4 selection-store encoding for Native → WebView restoration. */
final class NativeSessionRestore {
	private NativeSessionRestore() {}

	static String normalizeSessionId(String raw) {
		if (raw == null || raw.length() == 0 || raw.length() > 256) return "";
		char first = raw.charAt(0);
		if (!isAsciiLetterOrDigit(first)) return "";
		for (int index = 1; index < raw.length(); index++) {
			char value = raw.charAt(index);
			if (!isAsciiLetterOrDigit(value) && value != '.' && value != '_' && value != '~' && value != '-') return "";
		}
		return raw;
	}

	static String normalizeGatewayUrl(String raw) {
		try {
			if (raw == null || raw.length() == 0 || raw.length() > 4096) return "";
			URI uri = new URI(raw);
			if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
					|| uri.getQuery() != null || uri.getFragment() != null
					|| !(uri.getPath() == null || uri.getPath().isEmpty() || "/".equals(uri.getPath()))) return "";
			int port = uri.getPort();
			if (port < -1 || port == 0 || port > 65535) return "";
			return raw;
		} catch (Exception error) {
			return "";
		}
	}

	static String selectionJson(String rawSessionId) {
		String sessionId = normalizeSessionId(rawSessionId);
		return sessionId.isEmpty() ? "" : "{\"sessionId\":\"" + sessionId + "\"}";
	}

	static String restoreJs(String rawSessionId) {
		String selection = selectionJson(rawSessionId);
		if (selection.isEmpty()) return "";
		return "(function(){try{localStorage.setItem('dsh.sessions.current','" + selection
			+ "');return true;}catch(_error){return false;}})();";
	}

	private static boolean isAsciiLetterOrDigit(char value) {
		return value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z' || value >= '0' && value <= '9';
	}
}
