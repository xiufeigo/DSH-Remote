import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { runInNewContext } from "node:vm";

const [, , java, classPath] = process.argv;
const script = (top) => execFileSync(java, [
	"-Dstdout.encoding=UTF-8", "-cp", classPath, "top.d1studio.dshremote.SessionPageTest", String(top),
], { encoding: "utf8" });
const active = script(-1);
const staging = script(24);

function probe(source, { text = "", slot, hidden, login, inset = 24, editor, loader, loading } = {}) {
	const frame = { paddingTop: `${inset}px` };
	const element = {
		innerText: text,
		parentElement: frame,
		querySelector: () => null,
		getBoundingClientRect: () => ({ width: hidden ? 0 : 240, height: 460 }),
	};
	const document = {
		readyState: loading ? "loading" : "complete",
		body: { innerText: text },
		documentElement: { getPropertyValue: () => String(inset) },
		querySelector(selector) {
			if (login && selector.split(",").includes(login)) return {};
			if (editor && selector.includes("main textarea")) return element;
			return null;
		},
		querySelectorAll: (selector) => slot && selector.split(",").includes(slot) ? [element] : [],
	};
	return runInNewContext(source, { document, window: { __ModuleLoader__: loader }, getComputedStyle: el => el });
}

const home = { slot: '[data-slot="main"]', text: "新会话" };
for (const source of [active, staging]) {
	assert.equal(probe(source), 0, "blank");
	assert.equal(probe(source, { loading: true }), 4, "large assets loading");
	assert.equal(probe(source, { text: "a lengthy generic proxy error, enough to fool the old probe" }), 0);
	assert.equal(probe(source, { slot: '[data-slot="sidebar"]' }), 0, "unmounted shell");
	assert.equal(probe(source, { ...home, hidden: true }), 0);
	for (const login of ["dsh-device-pairing", "#auth-card", "form#token-form", "form input[type=password]"]) {
		assert.equal(probe(source, { ...home, login }), 3, `login takes precedence: ${login}`);
	}
	assert.equal(probe(source, { text: "DSH Web authentication required; no session" }), 3);
	assert.equal(probe(source, { text: "连接到此 Host\n输入登录令牌" }), 3);
	assert.equal(probe(source, home), 1);
	assert.equal(probe(source, { ...home, slot: '[data-slot="sidebar"]' }), 1);
	assert.equal(probe(source, { loader: {}, editor: true }), source === staging ? 2 : 1,
		"old UI with a live editor has no known inset container");
}
assert.equal(probe(staging, { ...home, inset: 0 }), 2, "rendered but waiting for insets");
assert.equal(probe(active, { ...home, inset: 0 }), 1, "initial entry can update insets afterward");
console.log("OK production WebView probes with offline DOM fixtures");
