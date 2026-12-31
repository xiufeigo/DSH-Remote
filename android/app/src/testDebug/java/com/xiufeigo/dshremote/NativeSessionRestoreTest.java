package com.xiufeigo.dshremote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class NativeSessionRestoreTest {
	@Test
	public void emitsOfficialSelectionJsonOnlyForStrictSessionIds() {
		assertEquals("{\"sessionId\":\"session-one.~_A1\"}", NativeSessionRestore.selectionJson("session-one.~_A1"));
		assertEquals("(function(){try{localStorage.setItem('dsh.sessions.current','{\"sessionId\":\"session-one\"}');return true;}catch(_error){return false;}})();",
			NativeSessionRestore.restoreJs("session-one"));
		assertEquals("", NativeSessionRestore.restoreJs("../escape"));
		assertEquals("", NativeSessionRestore.restoreJs("session-one');localStorage.clear();//"));
		assertEquals("", NativeSessionRestore.restoreJs(""));
		assertEquals("", NativeSessionRestore.restoreJs(null));
	}

	@Test
	public void acceptsOnlyRootHttpsGatewayWithoutUserInfoQueryOrFragment() {
		assertEquals("https://127.0.0.1:18443/", NativeSessionRestore.normalizeGatewayUrl("https://127.0.0.1:18443/"));
		assertEquals("https://example.com", NativeSessionRestore.normalizeGatewayUrl("https://example.com"));
		assertEquals("", NativeSessionRestore.normalizeGatewayUrl("http://example.com/"));
		assertEquals("", NativeSessionRestore.normalizeGatewayUrl("https://user:pass@example.com/"));
		assertEquals("", NativeSessionRestore.normalizeGatewayUrl("https://example.com/session"));
		assertEquals("", NativeSessionRestore.normalizeGatewayUrl("https://example.com/?x=1"));
		assertEquals("", NativeSessionRestore.normalizeGatewayUrl("https://example.com/#fragment"));
		assertTrue(NativeSessionRestore.normalizeGatewayUrl("https://example.com:0/").isEmpty());
	}
}
