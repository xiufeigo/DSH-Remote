package com.xiufeigo.dshremote;

import java.util.ArrayList;
import java.util.List;

/** 一个 frpc 挂多台访客：端口稳定、同 VPS 合并、不同 VPS 拆开、单台时 toml 与原来逐字相同。 */
public final class VisitorFleetTest {

	private static int passed = 0;
	private static final List<String> failures = new ArrayList<String>();

	public static void main(String[] args) {
		sameTomlAsSingle();
		twoMachinesOneProcess();
		differentFrpsSplits();
		activeOnlyKeepsOne();
		sameFrpsKeepsSiblings();
		portsStayPut();
		preferredPortGoesToActive();
		duplicateNameGetsSuffix();
		duplicatePortReassigned();
		stickyScopeSameFrpsStaysStable();
		perVisitorStickyIsolationAndPersistence();
		if (!failures.isEmpty()) {
			for (String failure : failures) System.out.println("FAIL " + failure);
			throw new AssertionError(failures.size() + " failed, " + passed + " passed");
		}
		System.out.println("VisitorFleetTest " + passed + " passed");
	}

	private static void sameTomlAsSingle() {
		ProfileStore.Profile profile = machine("a", "vps.example", "pc-a", 0);
		List<ProfileStore.Profile> profiles = list(profile);
		check(VisitorFleet.assignPorts(profiles, "a", 0, port -> true), "第一台会分到端口");
		check(profile.bindPort == ProfileStore.BIND_PORT, "第一台拿 18443");
		String fleet = VisitorFleet.build(profiles, "", false).get(0).toml;
		check(fleet.equals(profile.toVisitorConfig().toToml()), "只有一台时，合并 toml 与单访客 toml 逐字相同");
	}

	private static void twoMachinesOneProcess() {
		ProfileStore.Profile first = machine("a", "vps.example", "pc-a", 0);
		ProfileStore.Profile second = machine("b", "vps.example", "pc-b", 0);
		List<ProfileStore.Profile> profiles = list(first, second);
		VisitorFleet.assignPorts(profiles, "a", 0, port -> true);
		check(first.bindPort != second.bindPort, "两台端口不同");
		check(second.bindPort == ProfileStore.PORT_RANGE_MIN, "第二台从 16225 开始");
		List<VisitorFleet.Group> groups = VisitorFleet.build(profiles, "", false);
		check(groups.size() == 1, "同一台 frps 只有一个进程");
		String toml = groups.get(0).toml;
		int headers = count(toml, "serverAddr = ");
		check(headers == 1, "控制连接头只写一次，实际 " + headers);
		check(toml.contains("bindPort = " + first.bindPort + "\n"), "toml 含第一台端口");
		check(toml.contains("bindPort = " + second.bindPort + "\n"), "toml 含第二台端口");
		check(toml.contains("name = \"pc-a-visitor\"\n"), "第一台访客名不变");
		check(toml.contains("name = \"pc-b-visitor\"\n"), "第二台访客名用自己的隧道名");
	}

	private static void differentFrpsSplits() {
		ProfileStore.Profile first = machine("a", "vps-a.example", "pc-a", 18443);
		ProfileStore.Profile second = machine("b", "vps-b.example", "pc-b", 16225);
		List<VisitorFleet.Group> groups = VisitorFleet.build(list(first, second), "", false);
		check(groups.size() == 2, "不同 frps 拆成两个进程");
		check(!groups.get(0).key.equals(groups.get(1).key), "两组的键不同");
	}

	private static void activeOnlyKeepsOne() {
		ProfileStore.Profile first = machine("a", "vps.example", "pc-a", 18443);
		ProfileStore.Profile second = machine("b", "vps.example", "pc-b", 16225);
		List<VisitorFleet.Group> groups = VisitorFleet.build(list(first, second), "b", false);
		check(groups.size() == 1, "只留当前这台时仍是一个进程");
		String toml = groups.get(0).toml;
		check(toml.contains("bindPort = 16225\n"), "留下的是当前这台的端口");
		check(!toml.contains("bindPort = 18443\n"), "另一台的监听端口不在这份 toml 里");
	}

	private static void sameFrpsKeepsSiblings() {
		ProfileStore.Profile first = machine("a", "vps.example", "pc-a", 18443);
		ProfileStore.Profile second = machine("b", "vps.example", "pc-b", 16225);
		ProfileStore.Profile other = machine("c", "other.example", "pc-c", 16226);
		List<VisitorFleet.Group> groups = VisitorFleet.buildSameFrps(list(first, second, other), "a", false);
		check(groups.size() == 1, "同一台中转合成一个进程");
		check(groups.get(0).toml.contains("pc-a") && groups.get(0).toml.contains("pc-b"), "同中转的两台都挂上");
		check(!groups.get(0).toml.contains("pc-c"), "另一台中转不挂");
		List<VisitorFleet.Group> alone = VisitorFleet.buildSameFrps(list(first, second, other), "c", false);
		check(alone.size() == 1 && alone.get(0).toml.contains("pc-c") && !alone.get(0).toml.contains("pc-a"),
			"当前在另一台中转上时，只挂那一台");
		check(VisitorFleet.buildSameFrps(list(first, second), "", false).isEmpty(), "没有当前服务器时不挂");
	}

	private static void portsStayPut() {
		ProfileStore.Profile first = machine("a", "vps.example", "pc-a", 16230);
		ProfileStore.Profile second = machine("b", "vps.example", "pc-b", 16231);
		List<ProfileStore.Profile> profiles = list(first, second);
		check(!VisitorFleet.assignPorts(profiles, "a", 18443, port -> true), "已经记下的端口不再改");
		check(first.bindPort == 16230 && second.bindPort == 16231, "两次分配结果相同");
	}

	private static void preferredPortGoesToActive() {
		ProfileStore.Profile active = machine("a", "vps.example", "pc-a", 0);
		ProfileStore.Profile other = machine("b", "vps.example", "pc-b", 0);
		VisitorFleet.assignPorts(list(active, other), "a", 16228, port -> true);
		check(active.bindPort == 16228, "当前这台沿用上次绑上的端口");
		check(other.bindPort == ProfileStore.BIND_PORT, "另一台再拿首选端口");
	}

	private static void duplicateNameGetsSuffix() {
		ProfileStore.Profile first = machine("abc12345", "vps.example", "dsh-remote", 18443);
		ProfileStore.Profile second = machine("def67890", "vps.example", "dsh-remote", 16225);
		String toml = VisitorFleet.build(list(first, second), "", false).get(0).toml;
		check(toml.contains("name = \"dsh-remote-visitor\"\n"), "第一台保持原访客名");
		check(toml.contains("name = \"dsh-remote-visitor-def67890\"\n"), "撞名的第二台只改本地访客名");
		check(count(toml, "serverName = \"dsh-remote\"\n") == 2, "远端代理名两台都保持原样");
	}

	private static void duplicatePortReassigned() {
		ProfileStore.Profile first = machine("a", "vps.example", "pc-a", 18443);
		ProfileStore.Profile second = machine("b", "vps.example", "pc-b", 18443);
		check(VisitorFleet.assignPorts(list(first, second), "a", 0, port -> true), "撞端口要改掉一台");
		check(first.bindPort == 18443, "先出现的那台留在 18443");
		check(second.bindPort == ProfileStore.PORT_RANGE_MIN, "撞车的那台顺延");
	}

	private static void stickyScopeSameFrpsStaysStable() {
		ProfileStore.Profile first = machine("a", "vps.example", "pc-a", 18443);
		ProfileStore.Profile second = machine("b", "vps.example", "pc-b", 16225);
		second.strategy = VisitorConfig.STRATEGY_RELAY;
		ProfileStore.Profile other = machine("c", "other.example", "pc-c", 16226);
		List<ProfileStore.Profile> profiles = list(first, second, other);
		String keyA = VisitorFleet.stickyScopeKey(profiles, "a", true);
		String keyB = VisitorFleet.stickyScopeKey(profiles, "b", true);
		String keyC = VisitorFleet.stickyScopeKey(profiles, "c", true);
		check(keyA.equals(keyB), "sameFrps 下切换同中转兄弟机保持相同 stickyScopeKey");
		check(!keyA.equals(keyC), "sameFrps 下切换不同 frps 必须隔离 stickyScopeKey");
		String singleA = VisitorFleet.stickyScopeKey(profiles, "a", false);
		String singleB = VisitorFleet.stickyScopeKey(profiles, "b", false);
		check(!singleA.equals(singleB), "single 模式下按单机与策略隔离 stickyScopeKey");
	}

	private static void perVisitorStickyIsolationAndPersistence() {
		TunnelPath.resetStickyForTest();
		TunnelPath.reset(VisitorConfig.STRATEGY_P2P);
		TunnelPath.noteStickyContext("wlan0=[192.168.5.15/24];|fleet:vps|p2p");
		TunnelPath.observe("[pc-b-visitor] open tunnel error: context deadline exceeded");
		TunnelPath.observe("[pc-b-visitor] open tunnel error: context deadline exceeded");
		TunnelPath.observe("[pc-a-visitor] establishing nat hole connection successful, sid [s1], remoteAddr [1.2.3.4:5]");
		java.util.Set<String> stuck = TunnelPath.stickyVisitors();
		check(stuck.contains("pc-b-visitor"), "慢机 pc-b-visitor 仍保持粘住中转");
		check(!stuck.contains("pc-a-visitor"), "打洞成功的 pc-a-visitor 不进入粘住集合");

		ProfileStore.Profile a = machine("a", "vps.example", "pc-a", 16226);
		ProfileStore.Profile b = machine("b", "vps.example", "pc-b", 16227);
		String toml = VisitorFleet.buildSameFrps(list(a, b), "b", false, stuck).get(0).toml;
		int aIdx = toml.indexOf("name = \"pc-a-visitor\"");
		int bIdx = toml.indexOf("name = \"pc-b-stcp-visitor\"");
		check(aIdx >= 0 && toml.contains("type = \"xtcp\""), "兄弟机 pc-a 保留 xtcp 打洞能力");
		check(bIdx >= 0 && !toml.contains("name = \"pc-b-visitor\""), "粘住的 pc-b 直接渲染纯 stcp，0 打洞超时等待");

		long now = 1_800_000_000_000L;
		String net = "wlan0=[192.168.5.15/24];";
		String frps = VisitorFleet.frpsKey(b);
		String raw = TunnelPath.updatePersistedStickyVisitors("", net, frps, "pc-b-visitor", true, now);
		check(TunnelPath.loadPersistedStickyVisitors(raw, net, frps, now + 1_000L).contains("pc-b-visitor"),
			"持久化粘性记录在 TTL 内可读回");
		check(TunnelPath.loadPersistedStickyVisitors(raw, "rmnet0=[10.0.0.2/24];", frps, now + 1_000L).isEmpty(),
			"切换网络后不会误读旧网络的持久化粘性记录");
		check(TunnelPath.loadPersistedStickyVisitors(raw, net, frps, now + TunnelPath.STICKY_PERSIST_TTL_MS + 1L).isEmpty(),
			"超出 6h TTL 后自动过期以重试打洞");
		String cleared = TunnelPath.clearPersistedForFrps(raw, frps);
		check(TunnelPath.loadPersistedStickyVisitors(cleared, net, frps, now + 1_000L).isEmpty(),
			"手动切换策略清理对应 frps 的持久化记录");
		TunnelPath.resetStickyForTest();
	}

	private static ProfileStore.Profile machine(String id, String host, String tunnel, int port) {
		ProfileStore.Profile profile = new ProfileStore.Profile();
		profile.id = id;
		profile.serverAddr = host;
		profile.serverPort = 7000;
		profile.authToken = "token";
		profile.secretKey = "secret";
		profile.mode = "xtcp";
		profile.strategy = VisitorConfig.STRATEGY_P2P;
		profile.tunnelName = tunnel;
		profile.bindPort = port;
		return profile;
	}

	private static List<ProfileStore.Profile> list(ProfileStore.Profile... profiles) {
		List<ProfileStore.Profile> out = new ArrayList<ProfileStore.Profile>();
		for (ProfileStore.Profile profile : profiles) out.add(profile);
		return out;
	}

	private static int count(String text, String piece) {
		int n = 0;
		int at = 0;
		while (true) {
			int found = text.indexOf(piece, at);
			if (found < 0) return n;
			n += 1;
			at = found + piece.length();
		}
	}

	private static void check(boolean ok, String message) {
		if (ok) passed += 1;
		else failures.add(message);
	}
}
