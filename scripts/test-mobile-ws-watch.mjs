/**
 * node scripts/test-mobile-ws-watch.mjs
 * 在空的 Android 壳页面跑完整 hook。没有重连文案，连接态只能来自 WebSocket。
 */
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { Script } from "node:vm";

const source = readFileSync(new URL("../packages/gateway/assets/mobile-web.js", import.meta.url));
const android = readFileSync(new URL("../android/app/src/main/res/raw/mobile.js", import.meta.url));
assert.ok(source.equals(android), "Android mobile.js 必须与 mobile-web.js 逐字节相同");
const hook = new Script(source.toString("utf8"), { filename: "mobile-web.js" });

// 按截止时间逐个触发，回调中排的新任务也要在本次推进中执行，才能抓到短周期空转。
function fakeClock() {
	let now = 100_000;
	let id = 0;
	const jobs = new Map();
	function schedule(fn, delay, interval = 0) {
		jobs.set(++id, { fn, due: now + delay, interval });
		return id;
	}
	function tick(ms) {
		const end = now + ms;
		let calls = 0;
		for (;;) {
			const next = [...jobs].sort((a, b) => a[1].due - b[1].due)[0];
			if (!next || next[1].due > end) break;
			const [key, job] = next;
			assert.ok(++calls <= 2000, "定时器没有收敛");
			now = job.due;
			if (job.interval) job.due += job.interval;
			else jobs.delete(key);
			job.fn();
		}
		now = end;
		return calls;
	}
	return {
		tick,
		timers: {
			Date: { now: () => now },
			setTimeout: (fn, delay = 0) => schedule(fn, delay),
			setInterval: (fn, delay) => schedule(fn, delay, delay),
			clearTimeout: (key) => jobs.delete(key),
			clearInterval: (key) => jobs.delete(key),
		},
	};
}

class FakeSocket extends EventTarget {
	constructor(url) {
		super();
		this.url = url;
		this.readyState = 0;
	}
	open() {
		this.readyState = 1;
		this.dispatchEvent(new Event("open"));
	}
	close() {
		this.readyState = 3;
		this.dispatchEvent(new Event("close"));
	}
}

const noop = () => {};
function element() {
	return Object.assign(new EventTarget(), {
		nodeType: 1, attributes: [], appendChild: noop, className: "",
		style: { setProperty: noop, removeProperty: noop, getPropertyValue: () => "" },
		classList: { contains: () => false, add: noop, remove: noop },
		getAttribute: () => null, setAttribute: noop, removeAttribute: noop,
		querySelector: () => null, querySelectorAll: () => [], getClientRects: () => [],
	});
}

function page(device = "phone", official = true) {
	const { tick, timers } = fakeClock();
	const states = [];
	const document = Object.assign(element(), {
		documentElement: element(), head: element(), body: element(), createElement: element, getElementById: () => null,
		readyState: "complete", visibilityState: "visible",
	});
	const win = Object.assign(new EventTarget(), timers, {
		Event, URL, document, location: new URL("https://test.invalid/"), WebSocket: FakeSocket,
		navigator: { userAgent: "DSHRemoteAndroid/1" }, innerWidth: 390, innerHeight: 844,
		matchMedia: () => ({ matches: false, addEventListener: noop }),
		__DSHR_MOBILE__: { device, chrome: !official },
		DshRemoteApp: { setUiDiag: (json) => states.push(JSON.parse(json).wsState) },
	});
	win.window = win;
	hook.runInNewContext(win);
	const socket = (host = "test.invalid") => new win.WebSocket(`wss://${host}/events`);
	return { win, tick, states, socket, api: win.__dshRemoteAndroidMobile };
}

test("最后一条连接关闭后只在宽限到期时重检，持续断线不空转", (t) => {
	const { win, tick, states, socket } = page();
	const ws = socket();
	ws.open();
	ws.close();
	tick(1499);
	assert.equal(win.__dshrWsWatch.down(), false);
	tick(1);
	const calls = tick(10_000);
	t.diagnostic(`关闭宽限后 10 秒内 hook 全部定时器回调 ${calls} 次（含主动恢复）`);
	assert.ok(states.includes("reconnecting"));
	assert.equal(win.__dshrWsWatch.stats().recheckArmed, false);
	assert.ok(calls < 20, "断开期间只应剩下低频恢复任务");
	socket().open();
	tick(0);
	assert.equal(win.__dshrWsWatch.down(), false);
	assert.equal(tick(10_000), 0, "恢复后没有常驻轮询");
});

test("新旧连接交接只等新握手的宽限，同源挂起 7 秒关闭，8 秒判断", () => {
	const { win, tick, states, socket } = page();
	const old = socket();
	old.open();
	const pending = socket();
	old.close();
	assert.equal(tick(6999), 0, "旧连接的 1.5 秒截止点不应反复唤醒");
	assert.equal(pending.readyState, 0);
	tick(1);
	assert.equal(pending.readyState, 3);
	tick(999);
	assert.equal(win.__dshrWsWatch.down(), false);
	assert.ok(!states.includes("reconnecting"));
	tick(21);
	assert.equal(states.at(-1), "reconnecting");
	assert.equal(win.__dshrWsWatch.stats().recheckArmed, false);
});

test("交接成功撤销重检，跨域连接不触发握手超时或断线", () => {
	const { win, tick, states, socket } = page();
	const other = socket("other.invalid");
	const old = socket();
	old.open();
	old.close();
	tick(1000);
	const next = socket();
	tick(2000);
	next.open();
	assert.equal(tick(10_000), 0);
	assert.equal(other.readyState, 0);
	assert.equal(win.__dshrWsWatch.stats().openNow, 1);
	assert.ok(!states.includes("reconnecting"));
});

test("手机 → 平板 → 手机后，断开和恢复都能主动过桥并驱动恢复探针", () => {
	const { win, tick, states, socket, api } = page();
	const old = socket();
	old.open();
	win.__dshrSetDevice("tablet");
	assert.equal(win.__dshrWsWatch, undefined);
	const hung = socket();
	tick(7000);
	assert.equal(hung.readyState, 3, "官方壳平板只保留握手守卫");
	win.__dshrSetDevice("phone");
	const ws = socket();
	ws.open();
	states.length = 0;
	ws.close();
	tick(1520);
	assert.equal(win.__dshrWsWatch.down(), true);
	assert.deepEqual(states, ["reconnecting"]);
	tick(1200);
	assert.equal(api.resumeRecoveryState().lastProbe, "down-seen");
	socket().open();
	tick(0);
	assert.equal(states.at(-1), "ok-recovered");
	assert.equal(api.resumeRecoveryState().lastProbe, "healthy");
});

test("旧档位的迟到 close 不污染切回后的新连接", () => {
	const { win, tick, states, socket } = page();
	const old = socket();
	old.open();
	win.__dshrSetDevice("tablet");
	win.__dshrSetDevice("phone");
	socket().open();
	old.close();
	tick(2000);
	assert.equal(win.__dshrWsWatch.stats().openNow, 1);
	assert.ok(!states.includes("reconnecting"));
});

test("平板冷启动切回手机也会登记通知，普通平板保持严格 OFF", () => {
	const tablet = page("tablet", false);
	assert.equal(tablet.win.WebSocket, FakeSocket);
	assert.equal(tablet.win.__dshrWsWatch, undefined);
	const { win, socket, tick, states } = page("tablet");
	assert.equal(win.__dshrWsWatch, undefined);
	win.__dshrSetDevice("phone");
	const ws = socket();
	ws.open();
	ws.close();
	tick(1520);
	assert.equal(states.at(-1), "reconnecting");
});
