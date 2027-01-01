#!/usr/bin/env node
/**
 * 客户端 bundle 加载测试：在 Node 里模拟壳的 window.__ModuleLoader__ 与模块表，
 * 真实执行 lib/client.js 工厂体，验证：
 *   1. 包装器形状正确、工厂可执行（CJS 垫片生效）；
 *   2. 导出 apply/inject/name；inject 只依赖 slots 与 locale；
 *   3. 工厂无副作用；apply 后安装样式，并只向 0.4.1 仍存在的
 *      plugins.bundle.config 注册；
 *   4. 注册失败不得被吞掉。
 */

import assert from "node:assert/strict";
import { access, readFile } from "node:fs/promises";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";

const repoRoot = join(dirname(fileURLToPath(import.meta.url)), "..");
// pnpm 严格布局：react 系 devDeps 在 plugin 包内解析
const pluginRequire = createRequire(join(repoRoot, "packages/plugin/package.json"));

const pluginManifest = JSON.parse(await readFile(join(repoRoot, "packages/plugin/package.json"), "utf8"));
assert.equal(pluginManifest.name, "dsh-remote-plugin");
assert.equal(pluginManifest.exports["./client"], "./lib/client.js");
assert.equal(pluginManifest.dsh.client.platform, "web");
assert.equal(pluginManifest.dsh.bundle.patch, "./cordis.patch.yml");
assert.equal(pluginManifest.engines?.dsh, "^0.4.1-alpha.1", "必须按 0.4.1-alpha.1 起声明 engines.dsh");
assert.equal(pluginManifest.exports["./icon"], "./icon.svg", "图标必须通过 ./icon 导出");
assert.equal(pluginManifest.exports["./locale/*.json"], "./locale/*.json", "插件元数据 locale 必须导出");
for (const rel of ["icon.svg", "README.md", "locale/en.json", "locale/zh.json"]) {
	await access(join(repoRoot, "packages/plugin", rel));
}
assert.deepEqual(
	pluginManifest.dsh.client.inject,
	[
		"@deepseek-ai/dsh-client-ui-plugin-manager",
	],
	"dsh.client.inject 只能指向 0.4.1 仍存在的槽位声明包",
);
assert.equal(
	pluginManifest.dsh.client.inject.includes("@deepseek-ai/dsh-client-ui-settings-plugins"),
	false,
	"已删除的 settings-plugins 不得再出现在 inject 里",
);

const code = await readFile(join(repoRoot, "packages/plugin/lib/client.js"), "utf8");
assert.equal(code.includes("settings.plugin.item"), false, "产物不得再注册已删除的 settings.plugin.item");
assert.equal(code.includes("settings.plugins.tab"), false, "产物不得再注册已删除的 settings.plugins.tab");
assert.equal(code.includes("dsh-client-ui-settings-plugins"), false, "产物不得再引用已删除的 settings-plugins 包");
assert.equal(code.includes("const subscribe = ctx.slots.subscribe"), false, "不得把 slots.subscribe 拆成裸函数，否则 0.4.1 会丢 this._core");
for (const missingToken of ["--dsw-alias-bg-layer-3", "--dsw-alias-label-dimmed", "--dsw-alias-label-tertiary"]) {
	assert.equal(code.includes(missingToken), false, `不得使用 0.4.1 不存在的主题变量 ${missingToken}`);
}

// 模拟浏览器最小组面：卡片样式表安装只用到这些。
let loaded;
const styles = [];
function makeNode() {
	return {
		dataset: {},
		textContent: "",
		setAttribute(name, value) { this[name] = String(value); },
	};
}
globalThis.document = {
	querySelector() {
		return styles[0] ?? null;
	},
	createElement() {
		return makeNode();
	},
	getElementById() {
		return styles[0] ?? null;
	},
	head: {
		appendChild(node) {
			styles.push(node);
		},
	},
};
globalThis.window = {
	__ModuleLoader__: {
		load(definition) {
			loaded = definition;
		},
	},
};

/** 模块表：bundle 外部化的共享实例 */
function shellRequire(id) {
	if (id === "react" || id === "react/jsx-runtime" || id === "react-dom" || id === "react-dom/client") {
		return pluginRequire(id);
	}
	throw new Error(`模块表无法解析：${id}`);
}

// 执行工厂体
new Function("window", "require", code)(globalThis.window, shellRequire);

assert.match(code, /\[\\x21-\\x7E\]\{8,512\}/, "访客密钥客户端预检必须是 8 位及以上");
assert.match(code, /访客密钥至少 8 位/, "设置卡错误文案必须是至少 8 位");
assert.match(code, /至少 8 位可见 ASCII/, "设置卡提示必须是至少 8 位");
assert.ok(loaded !== undefined, "__ModuleLoader__.load 应被调用");
assert.equal(loaded.id, "dsh-remote-plugin");

const exports = loaded.factory(shellRequire);
assert.equal(typeof exports.apply, "function", "应导出 apply");
assert.deepEqual(exports.inject, ["slots", "locale"], "客户端插件应依赖 slots 与 locale 服务");
assert.equal(exports.name, "dsh-remote-plugin");
assert.equal(styles.length, 0, "工厂物化不得安装样式表");

// ── SSR 渲染冒烟：抓组件渲染期崩溃 ──
const React = pluginRequire("react");
const { renderToString } = pluginRequire("react-dom/server");
const html = renderToString(React.createElement(exports.DshRemoteSettingsCard));
for (const marker of ["DSH Remote", "手机远程访问本机 DSH", "xtcp + stcp", 'aria-expanded="false"']) {
	assert.ok(html.includes(marker), `渲染产物应包含「${marker}」`);
}
console.log("✓ SSR 渲染通过（折叠态头部完整，长度", html.length, "字符）");

const registrations = [];
const injected = [];
const locales = {};
const localeRegistrations = [];
const ctx = {
	slots: {
		inject(name, callback) {
			injected.push(name);
			callback();
		},
		register(options, component) {
			registrations.push({ options, component });
			return () => {};
		},
	},
	locale: {
		register(ns, locale, dict) {
			localeRegistrations.push({ ns, locale });
			(locales[ns] ??= {})[locale] = dict;
			return () => {};
		},
		bind(ns) {
			return key => locales[ns]?.en?.[key] ?? key;
		},
	},
	effect(setup) {
		return setup();
	},
};
exports.apply(ctx);

assert.equal(styles.length, 1, "apply 后应安装卡片样式表");
assert.equal(styles[0].dataset.plugin, "dsh-remote-plugin");
assert.deepEqual(
	injected,
	["plugins.bundle.config"],
	"只应向 0.4.1 的 plugins.bundle.config 注册",
);
assert.equal(registrations.length, 1);
const [bundleConfig] = registrations;
assert.equal(bundleConfig.options.name, "plugins.bundle.config");
assert.equal(bundleConfig.options.key, "dsh-remote-plugin");
assert.equal(typeof bundleConfig.component, "function", "bundle config 应为 React 组件函数");
const bundleHtml = renderToString(React.createElement(bundleConfig.component));
assert.ok(bundleHtml.includes('aria-expanded="true"'), "插件详情页应直接展开渲染");
assert.equal(injected.includes("settings.section"), false, "标准组合包不得再向全局设置 settings.section 注册");
assert.deepEqual(localeRegistrations.map(item => `${item.ns}:${item.locale}`).sort(), [
	"dsh-remote-plugin:en",
	"dsh-remote-plugin:zh",
], "必须向 locale 服务注册 en / zh 字典");
assert.ok(bundleHtml.includes("Access this computer"), "插件详情页文案必须来自 locale 字典");

assert.throws(
	() => {
		exports.apply({
			slots: {
				inject(_name, callback) {
					callback();
				},
				register() {
					throw new Error("slot register boom");
				},
			},
			locale: {
				register() { return () => {}; },
				bind() { return key => key; },
			},
		});
	},
	/slot register boom/,
	"注册失败必须向外抛出，不得吞掉",
);

const subscribed = [];
globalThis.fetch = async () => ({ ok: true });
exports.apply({
	slots: {
		_core: { ok: true },
		inject(_name, callback) {
			callback();
			return () => {};
		},
		register() {
			return () => {};
		},
		entriesOfSlot() {
			return [];
		},
		subscribe(slot) {
			if (!this?._core) throw new TypeError("Cannot read properties of undefined (reading '_core')");
			subscribed.push(slot);
			return () => {};
		},
	},
	locale: {
		register() { return () => {}; },
		bind() { return key => key; },
	},
});
assert.deepEqual(
	subscribed,
	["sidebar.panellist", "plugins.detail.actions", "plugins.bundle.config", "tool.call.toolview"],
	"ui-extensions 必须以方法调用 slots.subscribe，保留 this",
);

console.log("✅ 客户端 bundle 与设置卡片注册全部通过");
