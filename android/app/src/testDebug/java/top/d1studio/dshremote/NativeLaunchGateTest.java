package top.d1studio.dshremote;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class NativeLaunchGateTest {
	@Test
	public void requiresDeviceCookieAndReadyTunnel() {
		String cookie = "other=1; dr_device_example=secret-value";
		assertTrue(NativeLaunchGate.shouldLaunch(true, false, true, cookie));
		assertFalse(NativeLaunchGate.shouldLaunch(false, false, true, cookie));
		assertFalse(NativeLaunchGate.shouldLaunch(true, true, true, cookie));
		assertFalse(NativeLaunchGate.shouldLaunch(true, false, false, cookie));
		assertFalse(NativeLaunchGate.shouldLaunch(true, false, true, "session=not-a-device-credential"));
		assertFalse(NativeLaunchGate.shouldLaunch(true, false, true, "dr_device_example="));
	}

	@Test
	public void cookieParserRejectsControlsAndNeverNeedsCookieValueForDecision() {
		assertFalse(NativeLaunchGate.hasDeviceCookie("dr_device_example=abc\r\nX-Test: value"));
		assertFalse(NativeLaunchGate.hasDeviceCookie(null));
		assertTrue(NativeLaunchGate.hasDeviceCookie("dr_device_example=abc; Path=/; HttpOnly"));
		assertFalse(NativeLaunchGate.hasDeviceCookie("dr_device_=abc"));
	}
}
