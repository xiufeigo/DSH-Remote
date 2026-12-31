#!/usr/bin/env node
/**
 * 客户端 bundle 加载测试：在 Node 里模拟壳的 window.__ModuleLoader__ 与模块表，
 * 真实执行 lib/client.js 工厂体，验证：
 *   1. 包装器形状正确、工厂可执行（CJS 垫片生效）；
 *   2. 导出 apply/inject/name；inject 只依赖 slots（移动适配已移交给 Android App 注入）；
 *   3. apply 后保留 settings.plugin.item 卡片（key 对齐宿主命名空间），
 *      并新增 0.2.x 的 settings.plugins.tab 双槽位注册。
 */

import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";

const repoRoot = join(dirname(fileURLToPath(import.meta.url)), "..");
// pnpm 严格布局：react 系 devDeps 在 plugin 包内解析
const pluginRequire = createRequire(join(repoRoot, "packages/plugin/package.json"));

const code = await readFile(join(repoRoot, "packages/plugin/lib/client.js"), "utf8");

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
		return null;
	},
	createElement() {
		return makeNode();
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
assert.deepEqual(exports.inject, ["slots"], "客户端插件只应依赖 slots 服务");
assert.equal(exports.name, "dsh-remote-plugin");
assert.ok(styles.length === 1 && styles[0].dataset.plugin === "dsh-remote-plugin", "应安装卡片样式表");

// ── SSR 渲染冒烟：抓组件渲染期崩溃 ──
// 卡片默认折叠，SSR 只渲染头部；展开态的表单在浏览器端由数据加载后渲染。
const React = pluginRequire("react");
const { renderToString } = pluginRequire("react-dom/server");
const html = renderToString(React.createElement(exports.DshRemoteSettingsCard));
for (const marker of ["DSH Remote", "手机远程访问本机 DSH", "xtcp + stcp", 'aria-expanded="false"']) {
	assert.ok(html.includes(marker), `渲染产物应包含「${marker}」`);
}
console.log("✓ SSR 渲染通过（折叠态头部完整，长度", html.length, "字符）");

// 模拟槽位上下文，验证设置卡片注册（四槽位：0.1.x item 卡片 + 0.2.x plugins.tab + 0.4.x bundle.config + settings.section）。
const registrations = [];
const injected = [];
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
};
exports.apply(ctx);

assert.deepEqual(
	injected,
	["settings.plugin.item", "settings.plugins.tab", "plugins.bundle.config", "settings.section"],
	"应四槽位注册（0.1.x 卡片 + 0.2.x tab + 0.4.x bundle.config + settings.section）",
);
assert.equal(registrations.length, 4);
const [legacyItem, modernTab, bundleConfig, settingsSection] = registrations;
// 0.1.x：卡片 key 必须等于宿主半边 settings.register 的命名空间（dsh-remote），
// 否则设置页 describe() 对不上 key，卡片会被整个过滤掉。
assert.equal(legacyItem.options.name, "settings.plugin.item");
assert.equal(legacyItem.options.id, "dsh-remote");
assert.equal(legacyItem.options.key, "dsh-remote");
assert.equal(typeof legacyItem.component, "function", "设置卡片应为 React 组件函数");
// 0.2.x：tab 列表槽需要显式 id/order/label（单一贡献时整页直显，无需 key）。
assert.equal(modernTab.options.name, "settings.plugins.tab");
assert.equal(modernTab.options.id, "dsh-remote");
assert.equal(modernTab.options.order, 40);
assert.equal(modernTab.options.label, "DSH Remote");
assert.equal(typeof modernTab.component, "function", "tab 容器应为 React 组件函数");
// 0.4.x+：插件详情页 config 槽（key 须等于包名 dsh-remote-plugin）且默认展开。
assert.equal(bundleConfig.options.name, "plugins.bundle.config");
assert.equal(bundleConfig.options.key, "dsh-remote-plugin");
assert.equal(typeof bundleConfig.component, "function", "bundle config 应为 React 组件函数");
const bundleHtml = renderToString(React.createElement(bundleConfig.component));
assert.ok(bundleHtml.includes('aria-expanded="true"'), "0.4.x 插件详情页应直接展开渲染");
// 0.4.x+：全局设置页 section 槽且默认展开。
assert.equal(settingsSection.options.name, "settings.section");
assert.equal(settingsSection.options.id, "dsh-remote");
assert.equal(settingsSection.options.order, 90);
assert.equal(settingsSection.options.label, "DSH Remote");
assert.equal(typeof settingsSection.component, "function", "settings section 应为 React 组件函数");
const sectionHtml = renderToString(React.createElement(settingsSection.component));
assert.ok(sectionHtml.includes('aria-expanded="true"'), "0.4.x 设置页应直接展开渲染");

console.log("✅ 客户端 bundle 与设置卡片注册全部通过");
