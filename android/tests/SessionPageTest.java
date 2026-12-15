package top.d1studio.dshremote;

import java.util.Arrays;
import java.util.List;
import static top.d1studio.dshremote.SessionPage.State.*;

public final class SessionPageTest {
	private static void check(boolean ok, String reason) {
		if (!ok) throw new AssertionError(reason);
	}

	private static ProfileStore.Profile profile(String id, String server, int port) {
		ProfileStore.Profile p = new ProfileStore.Profile();
		p.id = p.tunnelName = id;
		p.serverAddr = server;
		p.serverPort = 7000;
		p.authToken = "token";
		p.secretKey = "secret";
		p.bindPort = port;
		return p;
	}

	private static void checkFleet(boolean sameFrps, String target) {
		List<ProfileStore.Profile> profiles = Arrays.asList(profile("a", "first.invalid", 16226),
			profile("b", "first.invalid", 16227), profile("c", "second.invalid", 16228));
		List<VisitorFleet.Group> before = VisitorFleet.forSession(profiles, "a", "", sameFrps, false);
		List<VisitorFleet.Group> staging = VisitorFleet.forSession(profiles, "a", target, sameFrps, false);
		List<VisitorFleet.Group> aborted = VisitorFleet.forSession(profiles, "a", "", sameFrps, false);
		List<VisitorFleet.Group> committed = VisitorFleet.forSession(profiles, target, "", sameFrps, false);
		check(staging.size() == (sameFrps && "b".equals(target) ? 1 : 2), "only necessary visitors");
		check(aborted.size() == 1 && committed.size() == 1, "temporary visitor released");
		VisitorFleet.Group original = before.get(0), pending = staging.get(staging.size() - 1);
		for (VisitorFleet.Group live : Arrays.asList(staging.get(0), aborted.get(0))) {
			check(original.fileName.equals(live.fileName) && original.toml.equals(live.toml), "original preserved");
		}
		if (staging.size() > 1) check(!original.fileName.equals(pending.fileName), "independent config");
		check(committed.get(0).key.equals(pending.key) && committed.get(0).toml.equals(pending.toml), "reuse target");
	}

	public static void main(String[] args) {
		if (args.length > 0) {
			System.out.println(SessionPage.probeJs(Integer.parseInt(args[0])));
			return;
		}
		for (boolean switching : new boolean[]{true, false}) {
			SessionPage page = new SessionPage(switching);
			check(page.response("/", 200) == WAITING, "HTTP success cannot commit");
			check(page.beginProbe() && !page.beginProbe(), "one probe per document");
			check(page.response("/", 401) == HOST_LOGIN && page.sample("1") == HOST_LOGIN, "late JS after 401");
			check(page.response("/", 200) == HOST_LOGIN, "page finished after 401");
			check(new SessionPage(switching).response("/__dsh_remote__/pair", 200) == GATEWAY_LOGIN, "gateway pairing");
			check(new SessionPage(switching).response("/__dsh_remote__/login", 401) == GATEWAY_LOGIN, "gateway login");
			check(new SessionPage(switching).response("/", 502) == FAILED, "upstream failure");
			check(new SessionPage(switching).response("/", 404) == FAILED, "other HTTP failure");
			check(new SessionPage(switching).sample("\"3\"") == HOST_LOGIN, "login with HTTP 200");
			check(new SessionPage(switching).sample("\"1\"") == READY, "new document after login");
		}
		SessionPage blank = new SessionPage(true), insets = new SessionPage(true), changed = new SessionPage(true);
		for (int i = 0; i < 80; i++) check(blank.sample("4") == WAITING, "assets still loading");
		for (int i = 0; i < 39; i++) {
			check(blank.sample("0") == WAITING, "blank while waiting");
			check(insets.sample("2") == INSETS_PENDING, "retry insets");
			changed.sample("2");
		}
		check(blank.sample(null) == TIMEOUT && blank.sample("1") == TIMEOUT, "no commit on timeout");
		check(changed.sample("0") == TIMEOUT, "stale readiness cannot commit");
		check(insets.sample("\"2\"") == READY, "inset-only fallback");
		checkFleet(false, "b");
		checkFleet(true, "b");
		checkFleet(true, "c");
		System.out.println("OK main frame, login, timeout, inset fallback and tunnel preservation");
	}
}
