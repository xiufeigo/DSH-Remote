#!/usr/bin/env node
/**
 * V1.5 特化层（SV-01–SV-06）整体开关回归测试（无需 Chrome / 网络）。
 * 覆盖：
 *   1. mobile-web.js 与 res/raw/mobile.js 逐字节一致
 *   2. 默认 { device: 'tablet', chrome: false, ui: 'kimi' } 开启特化层
 *   3. 初始 { specialization: false } 时不挂 dshr-kimi，标记 data-dshr-specialization="off" 并禁用 #dshr-android-session
 *   4. 运行期 setSpecializationEnabled(false) 清除 dshr-kimi、Kimi DOM/属性、禁用样式表并联动隐藏 server_picker
 *   5. 运行期 setSpecializationEnabled(true) 完整恢复特化层状态与 server_picker
 */
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import test from "node:test";
import vm from "node:vm";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const mobileSrc = readFileSync(join(root, "packages/gateway/assets/mobile-web.js"), "utf8");
const rawMobileBuf = readFileSync(join(root, "android/app/src/main/res/raw/mobile.js"));
const pickerSrc = readFileSync(join(root, "android/app/src/main/res/raw/server_picker.js"), "utf8");

function makeClassList(initial = []) {
	const set = new Set(initial);
	return {
		add(...names) { for (const n of names) if (n) set.add(n); },
		remove(...names) { for (const n of names) set.delete(n); },
		contains(n) { return set.has(n); },
		toggle(n, force) {
			if (force === undefined) {
				if (set.has(n)) { set.delete(n); return false; }
				set.add(n); return true;
			}
			if (force) set.add(n);
			else set.delete(n);
			return !!force;
		},
		toArray() { return Array.from(set); },
	};
}

function makeStyleObj() {
	const map = new Map();
	return {
		cssText: "",
		setProperty(k, v) { map.set(k, String(v)); },
		removeProperty(k) { map.delete(k); },
		getPropertyValue(k) { return map.get(k) || ""; },
	};
}

function createFakeDom(initialCfg) {
	const allElements = new Set();
	const byId = new Map();
	const listeners = new Map();

	function makeElement(tagName, id = "") {
		const attrs = new Map();
		if (id) attrs.set("id", id);
		const el = {
			nodeType: 1,
			tagName: tagName.toUpperCase(),
			id,
			hidden: false,
			disabled: false,
			textContent: "",
			_innerHTML: "",
			get innerHTML() { return this._innerHTML; },
			set innerHTML(val) {
				this._innerHTML = String(val || "");
				this.children = [];
				const tagRe = /<([a-zA-Z0-9-]+)([^>]*)>/g;
				let m;
				while ((m = tagRe.exec(this._innerHTML))) {
					const tag = m[1];
					const attrStr = m[2];
					const child = makeElement(tag);
					const idM = /\bid="([^"]+)"/.exec(attrStr);
					if (idM) child.setAttribute("id", idM[1]);
					const clsM = /\bclass="([^"]+)"/.exec(attrStr);
					if (clsM) child.setAttribute("class", clsM[1]);
					this.appendChild(child);
				}
			},
			parentNode: null,
			parentElement: null,
			children: [],
			classList: makeClassList(),
			style: makeStyleObj(),
			get attributes() {
				return Array.from(attrs.entries()).map(([name, value]) => ({ name, value }));
			},
			setAttribute(name, value) {
				const v = String(value);
				attrs.set(name, v);
				if (name === "id") {
					if (this.id && byId.get(this.id) === this) byId.delete(this.id);
					this.id = v;
					byId.set(v, this);
				}
				if (name === "class") {
					this.classList = makeClassList(v.split(/\s+/).filter(Boolean));
				}
			},
			getAttribute(name) { return attrs.has(name) ? attrs.get(name) : null; },
			hasAttribute(name) { return attrs.has(name); },
			removeAttribute(name) { attrs.delete(name); },
			appendChild(child) {
				if (child.parentNode && child.parentNode !== this) child.parentNode.removeChild(child);
				child.parentNode = this;
				child.parentElement = this;
				if (!this.children.includes(child)) this.children.push(child);
				allElements.add(child);
				if (child.id) byId.set(child.id, child);
				return child;
			},
			prepend(child) { return this.appendChild(child); },
			append(...nodes) {
				for (const n of nodes) if (n && typeof n === "object") this.appendChild(n);
			},
			replaceChildren(...nodes) {
				for (const c of this.children.slice()) this.removeChild(c);
				for (const n of nodes) if (n && typeof n === "object") this.appendChild(n);
			},
			before(child) {
				if (this.parentNode) {
					const idx = this.parentNode.children.indexOf(this);
					if (idx >= 0) {
						child.parentNode = this.parentNode;
						child.parentElement = this.parentNode;
						this.parentNode.children.splice(idx, 0, child);
						allElements.add(child);
						if (child.id) byId.set(child.id, child);
					}
				}
			},
			removeChild(child) {
				const idx = this.children.indexOf(child);
				if (idx >= 0) this.children.splice(idx, 1);
				child.parentNode = null;
				child.parentElement = null;
				allElements.delete(child);
				if (child.id && byId.get(child.id) === child) byId.delete(child.id);
				return child;
			},
			remove() {
				if (this.parentNode) this.parentNode.removeChild(this);
			},
			contains(other) {
				if (other === this) return true;
				return this.children.some((c) => c.contains && c.contains(other));
			},
			closest() { return null; },
			matches(sel) { return matchesSimple(this, sel); },
			querySelector(sel) { return findAllIn(this, sel)[0] || null; },
			querySelectorAll(sel) { return findAllIn(this, sel); },
			addEventListener() {},
			removeEventListener() {},
			focus() {},
			click() {},
			getBoundingClientRect() { return { left: 0, top: 0, right: 240, bottom: 40, width: 240, height: 40 }; },
			get isConnected() { return this === doc.documentElement || allElements.has(this); },
			get nextElementSibling() {
				if (!this.parentNode) return null;
				const idx = this.parentNode.children.indexOf(this);
				return idx >= 0 ? (this.parentNode.children[idx + 1] || null) : null;
			},
			get firstElementChild() { return this.children[0] || null; },
			get lastElementChild() { return this.children[this.children.length - 1] || null; },
		};
		if (id) byId.set(id, el);
		return el;
	}

	function matchesSingle(el, part) {
		const p = part.trim();
		if (!p) return false;
		if (p === "#dshr-android-session") return el.id === "dshr-android-session";
		if (p === "style[data-dshr-kimi-css]") return el.tagName === "STYLE" && el.hasAttribute("data-dshr-kimi-css");
		const attrOnly = /^\[([a-zA-Z0-9_-]+)(?:="([^"]*)")?\]$/.exec(p);
		if (attrOnly) {
			if (!el.hasAttribute(attrOnly[1])) return false;
			return attrOnly[2] === undefined ? true : el.getAttribute(attrOnly[1]) === attrOnly[2];
		}
		if (p.startsWith("#")) return el.id === p.slice(1);
		if (p.startsWith(".")) return el.classList.contains(p.slice(1));
		return el.tagName === p.toUpperCase();
	}

	function matchesSimple(el, sel) {
		if (!sel || typeof sel !== "string") return false;
		return sel.split(",").some((group) => matchesSingle(el, group));
	}

	function findAllIn(rootEl, sel) {
		const out = [];
		function walk(node) {
			for (const ch of node.children || []) {
				if (matchesSimple(ch, sel)) out.push(ch);
				walk(ch);
			}
		}
		walk(rootEl);
		return out;
	}

	const html = makeElement("html");
	const head = makeElement("head");
	const body = makeElement("body");
	html.appendChild(head);
	html.appendChild(body);
	allElements.add(html);
	allElements.add(head);
	allElements.add(body);

	const androidSessionStyle = makeElement("style", "dshr-android-session");
	head.appendChild(androidSessionStyle);

	const doc = {
		readyState: "complete",
		documentElement: html,
		head,
		body,
		activeElement: null,
		createElement: (tag) => makeElement(tag),
		createElementNS: (_ns, tag) => makeElement(tag),
		getElementById: (id) => byId.get(id) || null,
		querySelector: (sel) => findAllIn(html, sel)[0] || null,
		querySelectorAll: (sel) => findAllIn(html, sel),
		addEventListener(type, fn) {
			if (!listeners.has(type)) listeners.set(type, []);
			listeners.get(type).push(fn);
		},
		removeEventListener() {},
		dispatchEvent() { return true; },
	};

	const win = {
		__DSHR_MOBILE__: { ...initialCfg },
		DshRemoteApp: {},
		innerWidth: 1280,
		innerHeight: 800,
		location: { href: "https://127.0.0.1:8443/", origin: "https://127.0.0.1:8443", pathname: "/", search: "", hash: "" },
		navigator: { userAgent: "Mozilla/5.0 DSHRemoteAndroid/0.3.0-rc.2.3" },
		document: doc,
		addEventListener() {},
		removeEventListener() {},
		setTimeout() { return 1; },
		clearTimeout() {},
		requestAnimationFrame(fn) { fn(); return 1; },
		cancelAnimationFrame() {},
		getComputedStyle() { return { display: "block", marginLeft: "0px", marginRight: "0px", overflowX: "visible", borderRadius: "8px" }; },
		matchMedia(q) {
			return { matches: false, media: q, addEventListener() {}, removeEventListener() {}, addListener() {}, removeListener() {} };
		},
		visualViewport: { width: 1280, height: 800, offsetTop: 0, addEventListener() {}, removeEventListener() {} },
		MutationObserver: class { observe() {} disconnect() {} },
		ResizeObserver: class { observe() {} disconnect() {} },
		KeyboardEvent: class { constructor(type, init) { this.type = type; Object.assign(this, init); } },
		Event: class { constructor(type) { this.type = type; } },
	};
	win.window = win;
	win.self = win;
	win.top = win;
	win.globalThis = win;

	return { win, doc, html, head, body, androidSessionStyle, makeElement };
}

function loadHook(env, withPicker = false) {
	const ctx = vm.createContext({
		...env.win,
		console,
		Object,
		Array,
		Map,
		Set,
		Math,
		Date,
		JSON,
		Number,
		String,
		Boolean,
		RegExp,
		Error,
		encodeURIComponent,
		decodeURIComponent,
		parseInt,
		parseFloat,
		isFinite,
		isNaN,
	});
	ctx.window = ctx;
	ctx.self = ctx;
	ctx.top = ctx;
	ctx.globalThis = ctx;
	vm.runInContext(mobileSrc, ctx, { filename: "mobile-web.js" });
	if (withPicker) {
		const initPicker = vm.runInContext(`(${pickerSrc})`, ctx, { filename: "server_picker.js" });
		initPicker({
			activeId: "srv-1",
			entries: [{ id: "srv-1", label: "Local", status: "up", detail: "https://127.0.0.1:8443", selectable: true }],
		}, () => {}, () => {});
	}
	return ctx;
}

test("mobile-web.js 与 android res/raw/mobile.js 逐字节一致", () => {
	assert.equal(rawMobileBuf.equals(Buffer.from(mobileSrc)), true);
});

test("默认 { device: 'tablet', chrome: false, ui: 'kimi' } 开启特化层", () => {
	const env = createFakeDom({ device: "tablet", chrome: false, ui: "kimi" });
	const ctx = loadHook(env);
	const api = ctx.__dshRemoteAndroidMobile;
	assert.equal(api.isSpecializationEnabled(), true);
	assert.equal(env.html.classList.contains("dshr-kimi"), true);
	assert.equal(env.html.getAttribute("data-dshr-kimi-mode"), "tablet");
	assert.equal(env.html.getAttribute("data-dshr-specialization"), null);
	const kimiStyle = env.doc.querySelector("style[data-dshr-kimi-css]");
	assert.ok(kimiStyle, "应注入 style[data-dshr-kimi-css]");
	assert.equal(kimiStyle.disabled, false);
	assert.equal(env.androidSessionStyle.disabled, false);
});

test("初始 { specialization: false } 关闭特化层并禁用 #dshr-android-session", () => {
	const env = createFakeDom({ device: "tablet", chrome: false, ui: "kimi", specialization: false });
	const ctx = loadHook(env);
	const api = ctx.__dshRemoteAndroidMobile;
	assert.equal(api.isSpecializationEnabled(), false);
	assert.equal(env.html.classList.contains("dshr-kimi"), false);
	assert.equal(env.html.getAttribute("data-dshr-kimi-mode"), null);
	assert.equal(env.html.getAttribute("data-dshr-specialization"), "off");
	assert.equal(env.doc.querySelector("style[data-dshr-kimi-css]"), null);
	assert.equal(env.androidSessionStyle.disabled, true);
});

test("运行期切换关闭/恢复特化层并联动 server_picker", () => {
	const env = createFakeDom({ device: "tablet", chrome: false, ui: "kimi" });
	// 放置一个 Kimi 伪节点和属性，验证关闭时会被清理
	const bar = env.makeElement("div", "dshr-kimi-settings-bar");
	const extra = env.makeElement("div", "dshr-kimi-settings-extra");
	const opener = env.makeElement("button", "dshr-kimi-header-sidebar-btn");
	const mainPanel = env.makeElement("div");
	mainPanel.setAttribute("data-dshr-kimi-main-panel", "1");
	mainPanel.setAttribute("data-dshr-header-opener", "1");
	env.body.appendChild(bar);
	env.body.appendChild(extra);
	env.body.appendChild(opener);
	env.body.appendChild(mainPanel);

	const ctx = loadHook(env, true);
	const api = ctx.__dshRemoteAndroidMobile;
	const pickerStyle = env.doc.getElementById("dshr-server-picker-style");
	assert.ok(pickerStyle, "应注入 #dshr-server-picker-style");
	assert.equal(pickerStyle.disabled, false);

	// 切换到纯官方 0.4 层
	assert.equal(api.setSpecializationEnabled(false), false);
	assert.equal(api.isSpecializationEnabled(), false);
	assert.equal(env.html.getAttribute("data-dshr-specialization"), "off");
	assert.equal(env.html.classList.contains("dshr-kimi"), false);
	assert.equal(env.html.getAttribute("data-dshr-kimi-mode"), null);
	assert.equal(env.doc.getElementById("dshr-kimi-settings-bar"), null);
	assert.equal(env.doc.getElementById("dshr-kimi-settings-extra"), null);
	assert.equal(env.doc.getElementById("dshr-kimi-header-sidebar-btn"), null);
	assert.equal(mainPanel.getAttribute("data-dshr-kimi-main-panel"), null);
	assert.equal(mainPanel.getAttribute("data-dshr-header-opener"), null);
	assert.equal(env.doc.querySelector("style[data-dshr-kimi-css]").disabled, true);
	assert.equal(env.androidSessionStyle.disabled, true);
	assert.equal(pickerStyle.disabled, true);

	// 恢复特化层
	assert.equal(api.setSpecializationEnabled(true), true);
	assert.equal(api.isSpecializationEnabled(), true);
	assert.equal(env.html.getAttribute("data-dshr-specialization"), null);
	assert.equal(env.html.classList.contains("dshr-kimi"), true);
	assert.equal(env.html.getAttribute("data-dshr-kimi-mode"), "tablet");
	assert.equal(env.doc.querySelector("style[data-dshr-kimi-css]").disabled, false);
	assert.equal(env.androidSessionStyle.disabled, false);
	assert.equal(pickerStyle.disabled, false);
});
