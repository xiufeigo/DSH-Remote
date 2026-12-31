#!/usr/bin/env node
/**
 * Phase 0 视觉基线提取器：从当前 Android 实际生效的 Kimi 路径提取设计 token 与常量。
 *
 * 基线不是 MOBILE_CSS 的旧悬浮鲸鱼/圆角抽屉路径。Android 壳写入 chrome:false + ui:'kimi'
 * （MainActivity.java），走严格 OFF 拆除后挂 html.dshr-kimi：
 *   - packages/gateway/assets/mobile-web.js 的 KIMI_CSS（样式注入 + 全部 Kimi 规则）
 *   - 同一文件 MOBILE_CSS 里在 html.dshr-kimi 下仍能命中的 inset 规则
 *     （html:not(.dshr-mobile):not(.dshr-official-inset)...）
 *   - packages/gateway/src/pwa.ts 的 ANDROID_SESSION_CSS（网关侧注入，与 KIMI_CSS 有重叠规则）
 * 另外记录原生注入的 --dshr-inset-* 输入、外部官方 DSH token 引用。
 *
 * 输出 design/tokens.snapshot.json；不得包含时间戳/机器路径，重复运行字节一致（CRLF）。
 * --check 比对时忽略 CRLF/LF 差异，以便 Windows 工作区与 Linux CI 检出都能通过。
 * 用法：
 *   node scripts/extract-design-tokens.mjs
 *   node scripts/extract-design-tokens.mjs --check
 */
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const MOBILE_FILE = "packages/gateway/assets/mobile-web.js";
const PWA_FILE = "packages/gateway/src/pwa.ts";
const SERVER_PICKER_RAW_FILE = "android/app/src/main/res/raw/server_picker.js";
const OUT_FILE = "design/tokens.snapshot.json";
const OUT_PATH = join(root, OUT_FILE);

const ROOT_CLASS = "dshr-mobile";

function readSource(rel) {
	return readFileSync(join(root, rel), "utf8");
}

function stripLineComment(line) {
	let quote = "";
	let escaped = false;
	for (let i = 0; i < line.length; i++) {
		const ch = line[i];
		if (quote) {
			if (escaped) escaped = false;
			else if (ch === "\\") escaped = true;
			else if (ch === quote) quote = "";
			continue;
		}
		if (ch === "'" || ch === '"') {
			quote = ch;
			continue;
		}
		if (ch === "/" && line[i + 1] === "/") return line.slice(0, i);
	}
	return line;
}

function decodeJsStringLiteral(token) {
	const quote = token[0];
	const body = token.slice(1, -1);
	let out = "";
	for (let i = 0; i < body.length; i++) {
		const ch = body[i];
		if (ch !== "\\") {
			out += ch;
			continue;
		}
		i += 1;
		const next = body[i];
		if (next === "n") out += "\n";
		else if (next === "r") out += "\r";
		else if (next === "t") out += "\t";
		else if (next === "b") out += "\b";
		else if (next === "f") out += "\f";
		else if (next === "v") out += "\v";
		else if (next === "0") out += "\0";
		else if (next === "u") {
			const hex = body.slice(i + 1, i + 5);
			if (/^[0-9a-fA-F]{4}$/.test(hex)) {
				out += String.fromCharCode(parseInt(hex, 16));
				i += 4;
			} else {
				out += "\\u";
			}
		} else if (next === "x") {
			const hex = body.slice(i + 1, i + 3);
			if (/^[0-9a-fA-F]{2}$/.test(hex)) {
				out += String.fromCharCode(parseInt(hex, 16));
				i += 2;
			} else {
				out += "\\x";
			}
		} else if (next === "\n") {
			// 续行
		} else if (next === "\r") {
			if (body[i + 1] === "\n") i += 1;
		} else {
			out += next;
		}
	}
	if (token[token.length - 1] !== quote) throw new Error("unterminated JS string literal");
	return out;
}

function evalJsStringConcat(expr, env) {
	let out = "";
	let i = 0;
	while (i < expr.length) {
		while (i < expr.length && /\s/.test(expr[i])) i++;
		if (i >= expr.length) break;
		if (expr[i] === "+") {
			i++;
			continue;
		}
		if (expr[i] === "'" || expr[i] === '"') {
			const quote = expr[i];
			let j = i + 1;
			let escaped = false;
			while (j < expr.length) {
				const ch = expr[j];
				if (escaped) {
					escaped = false;
					j++;
					continue;
				}
				if (ch === "\\") {
					escaped = true;
					j++;
					continue;
				}
				if (ch === quote) break;
				j++;
			}
			if (j >= expr.length) throw new Error("unterminated string in CSS expression: " + expr.slice(0, 80));
			out += decodeJsStringLiteral(expr.slice(i, j + 1));
			i = j + 1;
			continue;
		}
		const ident = /^[A-Za-z_$][\w$]*/.exec(expr.slice(i));
		if (!ident) throw new Error("unsupported token in CSS expression: " + expr.slice(i, i + 40));
		const name = ident[0];
		if (!Object.prototype.hasOwnProperty.call(env, name)) {
			throw new Error("unknown identifier in CSS expression: " + name);
		}
		out += env[name];
		i += name.length;
	}
	return out;
}

/** 解析 `var NAME = [ '...', '...' ].join('...');` 数组，保留每一条 CSS 行对应的源码行号。 */
function extractStringArray(lines, constName, env = {}) {
	const startRe = new RegExp("\\b(?:var|const|let)\\s+" + constName + "\\s*=\\s*\\[");
	let start = -1;
	for (let i = 0; i < lines.length; i++) {
		if (startRe.test(lines[i])) {
			start = i;
			break;
		}
	}
	if (start < 0) throw new Error("cannot find array " + constName);
	let end = start + 1;
	while (end < lines.length && !/^\s*\]\.join\(\s*['"]/.test(lines[end])) end++;
	if (end >= lines.length) throw new Error("cannot find end of array " + constName);
	const entries = [];
	for (let i = start + 1; i < end; i++) {
		const raw = lines[i];
		const cleaned = stripLineComment(raw).trim();
		if (!cleaned || cleaned.startsWith("//")) continue;
		const expr = cleaned.replace(/,\s*$/, "").trim();
		if (!expr) continue;
		if (expr[0] !== "'" && expr[0] !== '"' && !/^[A-Za-z_$][\w$]*$/.test(expr)) continue;
		const text = evalJsStringConcat(expr, env);
		entries.push({ text, sourceLine: i + 1 });
	}
	return entries;
}

function normalizeSelector(sel) {
	return sel.replace(/\s+/g, " ").replace(/\s*([>+~,])\s*/g, "$1").trim();
}

function splitSelectorGroups(sel) {
	return sel.split(",").map((s) => normalizeSelector(s)).filter(Boolean);
}

function compactValue(value) {
	return value.replace(/\s+/g, "");
}

function hasDarkSelector(sel) {
	return /data-dshr-dark="1"|data-ds-dark-theme|data-theme="dark"/.test(sel);
}

function stripDarkSelector(sel) {
	return normalizeSelector(sel
		.replace(/html\.dshr-kimi\[data-dshr-dark="1"\]/g, "html.dshr-kimi")
		.replace(/html\.dshr-kimi body\[data-ds-dark-theme\]/g, "html.dshr-kimi")
		.replace(/body\[data-ds-dark-theme\]/g, "html.dshr-kimi")
		.replace(/\bhtml\.dshr-kimi\s+html\.dshr-kimi\b/g, "html.dshr-kimi")
		.replace(/\[data-dshr-dark="1"\]/g, "")
		.replace(/\[data-ds-dark-theme\]/g, "")
		.replace(/\[data-theme="dark"\]/g, "")
		.replace(/html\.dshr-kimi\s+html\.dshr-kimi/g, "html.dshr-kimi"));
}

/** 轻量 CSS 解析：数组每一行映射回源码行号；返回带 selector/atRules/declarations 的规则。 */
function parseCssEntries(entries) {
	const rules = [];
	const stack = [];
	let buf = "";
	let bufStartLine = null;

	function currentContext() {
		const ancestors = stack.map((b) => b.prelude);
		let selector = "";
		for (let i = stack.length - 1; i >= 0; i--) {
			if (!stack[i].prelude.startsWith("@")) {
				selector = stack[i].prelude;
				break;
			}
		}
		const atRules = ancestors.filter((p) => p.startsWith("@"));
		return { selector, atRules };
	}

	function flushDeclaration(text, startLine) {
		const trimmed = text.trim();
		if (!trimmed) return;
		const top = stack[stack.length - 1];
		if (!top || top.prelude.startsWith("@")) return;
		const colon = trimmed.indexOf(":");
		if (colon < 0) return;
		const property = trimmed.slice(0, colon).trim();
		const value = trimmed.slice(colon + 1).trim();
		if (!/^(?:--|-)?[A-Za-z][A-Za-z0-9_-]*$/.test(property)) return;
		if (!value) return;
		const ctx = currentContext();
		top.declarations.push({
			property,
			value,
			sourceLine: startLine === null ? top.sourceLine : startLine,
			selector: ctx.selector,
			atRules: ctx.atRules,
		});
	}

	for (const entry of entries) {
		const lines = entry.text.split("\n");
		for (const lineText of lines) {
			for (let i = 0; i < lineText.length; i++) {
				const ch = lineText[i];
				if (ch === "{") {
					const prelude = buf.trim();
					const preludeStart = bufStartLine === null ? entry.sourceLine : bufStartLine;
					buf = "";
					bufStartLine = null;
					const block = {
						prelude,
						selector: prelude,
						atRules: stack.map((b) => b.prelude).filter((p) => p.startsWith("@")),
						sourceLine: preludeStart,
						isAtRule: prelude.startsWith("@"),
						declarations: [],
					};
					stack.push(block);
					if (!block.isAtRule) rules.push(block);
				} else if (ch === "}") {
					if (buf.trim()) flushDeclaration(buf, bufStartLine);
					buf = "";
					bufStartLine = null;
					stack.pop();
				} else if (ch === ";") {
					if (buf.trim()) flushDeclaration(buf, bufStartLine);
					buf = "";
					bufStartLine = null;
				} else {
					if (buf === "" && /\s/.test(ch)) continue;
					if (buf === "" && bufStartLine === null) bufStartLine = entry.sourceLine;
					buf += ch;
				}
			}
			if (buf !== "" && !/\s$/.test(buf)) buf += " ";
		}
	}
	return rules;
}

function collectThemeMaps(rules) {
	const darkBases = new Set();
	for (const rule of rules) {
		if (!hasDarkSelector(rule.selector)) continue;
		for (const group of splitSelectorGroups(rule.selector)) {
			darkBases.add(stripDarkSelector(group));
		}
	}
	for (const rule of rules) {
		if (hasDarkSelector(rule.selector)) {
			rule.theme = "dark";
			continue;
		}
		const groups = splitSelectorGroups(rule.selector);
		if (groups.some((g) => darkBases.has(g))) rule.theme = "light";
		else rule.theme = "both";
	}
	return rules;
}

function ruleScope(rule) {
	if (rule.selector.includes('data-dshr-kimi-mode="tablet"')) return "tablet";
	if (rule.selector.includes('data-dshr-kimi-mode="phone"')) return "phone";
	// dark selectors / other rules: check atRules/media and generic
	return "shared";
}

function isActiveKimiMobileRule(rule) {
	const sel = rule.selector;
	if (!sel.includes(":not(.dshr-mobile)")) return false;
	if (!sel.includes(":not(.dshr-official-inset)")) return false;
	// 排除以 html.dshr-mobile / html.dshr-official-inset 为正向锚点的规则（它们在 Kimi 下不命中）。
	const groups = sel.split(",").map((s) => s.trim());
	return groups.some((g) => g.startsWith("html:not(.dshr-mobile)") || g.startsWith("html:not(.dshr-official-inset)"));
}

function mobileModes(rule) {
	return rule.selector.includes(':not([data-dshr-kimi-mode="tablet"])') ? "phone" : "phone+tablet";
}

function extractVarCalls(value) {
	const calls = [];
	const re = /\bvar\(/g;
	let m;
	while ((m = re.exec(value))) {
		let depth = 1;
		let i = m.index + 4;
		let quote = "";
		while (i < value.length && depth > 0) {
			const ch = value[i];
			if (quote) {
				if (ch === "\\") i++;
				else if (ch === quote) quote = "";
			} else if (ch === "'" || ch === '"') {
				quote = ch;
			} else if (ch === "(") {
				depth++;
			} else if (ch === ")") {
				depth--;
			}
			i++;
		}
		const inner = value.slice(m.index + 4, i - 1);
		let splitAt = -1;
		let d = 0;
		let q = "";
		for (let j = 0; j < inner.length; j++) {
			const ch = inner[j];
			if (q) {
				if (ch === "\\") j++;
				else if (ch === q) q = "";
				continue;
			}
			if (ch === "'" || ch === '"') q = ch;
			else if (ch === "(") d++;
			else if (ch === ")") d--;
			else if (ch === "," && d === 0) {
				splitAt = j;
				break;
			}
		}
		const name = (splitAt >= 0 ? inner.slice(0, splitAt) : inner).trim();
		const fallback = splitAt >= 0 ? inner.slice(splitAt + 1).trim() : "";
		if (/^--[A-Za-z0-9_-]+$/.test(name)) {
			calls.push({ name, fallback, index: m.index });
			for (const nested of extractVarCalls(fallback)) calls.push(nested);
		}
		// 跳过整个 var(...)，嵌套调用只由递归处理，避免重复。
		re.lastIndex = i;
	}
	return calls;
}

function literalOf(value) {
	const matches = value.match(/#[0-9a-fA-F]{3,8}\b|rgba?\([^)]*\)/g);
	return matches && matches.length ? matches[matches.length - 1].replace(/\s+/g, "").toLowerCase() : null;
}

function themeRank(theme) {
	return theme === "light" ? 0 : theme === "dark" ? 1 : 2;
}

function compareText(a, b) {
	return a < b ? -1 : a > b ? 1 : 0;
}

function makeSource(file, line) {
	return { file, line };
}

function addNote(note, text) {
	if (!text) return note;
	if (!note) return text;
	return note + "；" + text;
}

const mobileSrc = readSource(MOBILE_FILE);
const mobileLines = mobileSrc.split(/\r?\n/);
const pwaSrc = readSource(PWA_FILE);
const pwaLines = pwaSrc.split(/\r?\n/);
const serverPickerSrc = existsSync(join(root, SERVER_PICKER_RAW_FILE)) ? readSource(SERVER_PICKER_RAW_FILE) : "";
const serverPickerLines = serverPickerSrc.split(/\r?\n/);
const pkg = JSON.parse(readSource("package.json"));

const kimiEntries = extractStringArray(mobileLines, "KIMI_CSS");
const mobileEntries = extractStringArray(mobileLines, "MOBILE_CSS", { ROOT_CLASS });
const pwaEntries = extractStringArray(pwaLines, "ANDROID_SESSION_CSS");

function extractTemplateStyleEntries(lines) {
	let start = -1;
	for (let i = 0; i < lines.length; i++) {
		if (/style\.textContent\s*=\s*`/.test(lines[i])) {
			start = i + 1;
			break;
		}
	}
	if (start < 0) return [];
	const entries = [];
	for (let i = start; i < lines.length; i++) {
		if (lines[i].includes("`")) break;
		entries.push({ text: lines[i], sourceLine: i + 1 });
	}
	return entries;
}
const serverPickerEntries = extractTemplateStyleEntries(serverPickerLines);

const kimiRules = collectThemeMaps(parseCssEntries(kimiEntries));
const mobileRulesRaw = parseCssEntries(mobileEntries);
const mobileRules = collectThemeMaps(mobileRulesRaw)
	.filter(isActiveKimiMobileRule)
	.map((rule) => ({ ...rule, theme: "both", modes: mobileModes(rule) }));
const pwaRules = collectThemeMaps(parseCssEntries(pwaEntries));
const serverPickerRules = collectThemeMaps(parseCssEntries(serverPickerEntries));

// ---------------------------------------------------------------------------
// 1) 自定义属性（token）与规则常量（constants）
// ---------------------------------------------------------------------------
const tokens = [];
const constants = [];
const tokenDefs = new Map(); // name -> [{ record, theme, literal, value }]

function registerToken(record, literal) {
	if (!tokenDefs.has(record.name)) tokenDefs.set(record.name, []);
	tokenDefs.get(record.name).push({ record, theme: record.theme, literal, value: record.value });
}

function pushToken(record) {
	tokens.push(record);
}

function addKimiDeclarations(rule) {
	const scope = ruleScope(rule);
	const layerForDecl = rule.atRules.length ? "kimi-css.at-rule" : "kimi-css.vars";
	for (const decl of rule.declarations) {
		const theme = rule.theme;
		if (decl.property.startsWith("--")) {
			const layer = rule.atRules.length ? "kimi-css.at-rule" : layerForDecl;
			const rec = {
				kind: "token",
				name: decl.property,
				value: decl.value,
				theme,
				layer,
				source: makeSource(MOBILE_FILE, decl.sourceLine),
				tags: [],
				note: "selector: " + normalizeSelector(rule.selector),
			};
			pushToken(rec);
			registerToken(rec, literalOf(decl.value));
		} else {
			const layer = rule.atRules.length ? "kimi-css.at-rule" : "kimi-css.rule." + scope;
			const rec = {
				kind: "constant",
				name: "",
				property: decl.property,
				value: decl.value,
				theme,
				layer,
				source: makeSource(MOBILE_FILE, decl.sourceLine),
				tags: /var\(--dshr-inset-/.test(decl.value) ? ["inset"] : [],
				note: "selector: " + normalizeSelector(rule.selector) + (rule.atRules.length ? "; atRule: " + rule.atRules.join(" ") : ""),
			};
			constants.push(rec);
		}
	}
}
for (const rule of kimiRules) addKimiDeclarations(rule);

for (const rule of mobileRules) {
	for (const decl of rule.declarations) {
		const rec = {
			kind: decl.property.startsWith("--") ? "token" : "constant",
			name: decl.property,
			property: decl.property,
			value: decl.value,
			theme: "both",
			layer: "mobile-css.inset",
			source: makeSource(MOBILE_FILE, decl.sourceLine),
			tags: ["kimi-mode=" + rule.modes],
			note: "selector: " + normalizeSelector(rule.selector),
		};
		if (decl.property.startsWith("--")) {
			// 当前 MOBILE_CSS 的生效 Kimi inset 规则未定义自定义属性；保留通用处理。
			const sourceIndex = decl.value.match(/var\((--dshr-inset-[a-z]+)/);
			if (sourceIndex) rec.tags.push("inset");
			pushToken(rec);
			registerToken(rec, literalOf(decl.value));
		} else {
			if (/var\(--dshr-inset-/.test(decl.value)) rec.tags.push("inset");
			constants.push(rec);
		}
	}
}

for (const rule of pwaRules) {
	const scope = rule.selector.includes('data-dshr-kimi-mode="tablet"') ? "tablet" : "phone+tablet";
	for (const decl of rule.declarations) {
		if (decl.property.startsWith("--")) {
			const rec = {
				kind: "token",
				name: decl.property,
				value: decl.value,
				theme: rule.theme,
				layer: "android-session-css.vars",
				source: makeSource(PWA_FILE, decl.sourceLine),
				tags: ["override"],
				note: "selector: " + normalizeSelector(rule.selector) + "; applicable=" + scope,
			};
			pushToken(rec);
			registerToken(rec, literalOf(decl.value));
		} else {
			const rec = {
				kind: "constant",
				name: "",
				property: decl.property,
				value: decl.value,
				theme: rule.theme,
				layer: "android-session-css",
				source: makeSource(PWA_FILE, decl.sourceLine),
				tags: [],
				note: "selector: " + normalizeSelector(rule.selector) + "; applicable=" + scope,
			};
			constants.push(rec);
		}
	}
}

for (const rule of serverPickerRules) {
	const scope = "phone+tablet";
	for (const decl of rule.declarations) {
		if (decl.property.startsWith("--")) {
			const rec = {
				kind: "token",
				name: decl.property,
				value: decl.value,
				theme: rule.theme,
				layer: "server-picker-css.vars",
				source: makeSource(SERVER_PICKER_RAW_FILE, decl.sourceLine),
				tags: [],
				note: "selector: " + normalizeSelector(rule.selector) + "; applicable=" + scope,
			};
			pushToken(rec);
			registerToken(rec, literalOf(decl.value));
		} else {
			const rec = {
				kind: "constant",
				name: "",
				property: decl.property,
				value: decl.value,
				theme: rule.theme,
				layer: "server-picker-css",
				source: makeSource(SERVER_PICKER_RAW_FILE, decl.sourceLine),
				tags: [],
				note: "selector: " + normalizeSelector(rule.selector) + "; applicable=" + scope,
			};
			if (/var\(--dshr-inset-/.test(decl.value)) rec.tags.push("inset");
			constants.push(rec);
		}
	}
}

// 原生 inset 输入（__dshRemoteInsets.set 写入 css px，会在运行时覆盖默认 0）。
const insetTokens = [
	{ name: "--dshr-inset-top", line: 3305, env: "env(safe-area-inset-top, 0px)" },
	{ name: "--dshr-inset-bottom", line: 3306, env: "env(safe-area-inset-bottom, 0px)" },
	{ name: "--dshr-inset-left", line: 3307, env: "env(safe-area-inset-left, 0px)" },
	{ name: "--dshr-inset-right", line: 3308, env: "env(safe-area-inset-right, 0px)" },
];
for (const it of insetTokens) {
	const rec = {
		kind: "token",
		name: it.name,
		value: "<native runtime px; default 0px>",
		theme: "both",
		layer: "native.inset-input",
		source: makeSource(MOBILE_FILE, it.line),
		tags: ["native-input", "inset-fallback"],
		note: "原生 __dshRemoteInsets.set 写入 CSS px；规则 fallback: " + it.env,
	};
	pushToken(rec);
	registerToken(rec, null);
}

// ---------------------------------------------------------------------------
// 2) 死 token 扫描 + alias/override 标注
// ---------------------------------------------------------------------------
const consumerSources = [
	mobileSrc,
	pwaSrc,
	serverPickerSrc,
];
const consumerBlob = consumerSources.join("\n");

function rawOccurrences(name) {
	const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
	const re = new RegExp(escaped + "(?![A-Za-z0-9_-])", "g");
	return (consumerBlob.match(re) || []).length;
}

for (const rec of tokens) {
	if (!rec.tags.includes("alias")) {
		if (/^var\(/.test(rec.value.trim())) rec.tags.push("alias");
	}
	if (rec.name.startsWith("--dsw-") || rec.name.startsWith("--dsh-")) {
		if (!rec.tags.includes("override") && rec.layer.startsWith("kimi-css") || rec.layer.startsWith("android-session-css")) {
			if (!rec.tags.includes("override")) rec.tags.push("override");
		}
	}
	if (rec.kind === "token" && rec.name.startsWith("--dshr-")) {
		const defCount = (tokenDefs.get(rec.name) || []).length;
		const occ = rawOccurrences(rec.name);
		if (occ <= defCount) {
			rec.tags.push("suspected-dead");
			rec.note = addNote(rec.note, "suspected-dead: 当前生效源中只有定义/覆盖，没有 var(" + rec.name + ") 消费者（出现 " + occ + " 次 / 定义 " + defCount + " 次）");
		}
	}
}

// ---------------------------------------------------------------------------
// 3) 外部官方 DSH token 引用（仓库未内置真值）
// ---------------------------------------------------------------------------
const allDeclRecords = tokens.filter((r) => r.kind === "token").concat(constants);
const definedNames = new Set(
	tokens.filter((r) => !r.tags.includes("external")).map((r) => r.name)
);

const externalUsage = new Map();
for (const rec of allDeclRecords) {
	for (const call of extractVarCalls(rec.value)) {
		if (definedNames.has(call.name)) continue;
		if (call.name.startsWith("--dshr-inset-")) continue;
		const key = call.name + "|" + rec.theme;
		if (!externalUsage.has(key)) {
			externalUsage.set(key, {
				name: call.name,
				theme: rec.theme,
				usages: [],
			});
		}
		externalUsage.get(key).usages.push({
			file: rec.source.file,
			line: rec.source.line,
			fallback: call.fallback ? call.fallback.replace(/\s+/g, " ") : "",
		});
	}
}

for (const item of externalUsage.values()) {
	const first = item.usages.slice().sort((a, b) => a.line - b.line || compareText(a.file, b.file))[0];
	const fallbacks = Array.from(new Set(item.usages.map((u) => u.fallback || "<none>"))).sort(compareText);
	const literals = Array.from(new Set(item.usages.map((u) => literalOf(u.fallback)).filter(Boolean))).sort(compareText);
	const rec = {
		kind: "external-token",
		name: item.name,
		value: "<external DSH token>",
		theme: item.theme,
		layer: "dsh-official.alias",
		source: makeSource(first.file, first.line),
		tags: literals.length > 1 ? ["external", "diverged"] : ["external"],
		note: "官方 DSH token，仓库未内置真值；引用 " + item.usages.length + " 处；observed fallbacks: " + fallbacks.join(" | "),
	};
	if (literals.length > 1) rec.note += "；diverged: 同主题 fallback 字面量不一致 (" + literals.join(" vs ") + ")";
	pushToken(rec);
}

// ---------------------------------------------------------------------------
// 4) diverged 检测
// ---------------------------------------------------------------------------
const byName = new Map();
for (const rec of tokens) {
	if (rec.kind !== "token") continue;
	if (!byName.has(rec.name)) byName.set(rec.name, []);
	byName.get(rec.name).push(rec);
}

// 4.1 同名同主题、跨层定义值冲突。
for (const [, list] of byName) {
	const groups = new Map();
	for (const rec of list) {
		if (rec.tags.includes("external")) continue;
		const key = rec.theme;
		if (!groups.has(key)) groups.set(key, []);
		groups.get(key).push(rec);
	}
	for (const [theme, entries] of groups) {
		const distinct = Array.from(new Set(entries.map((e) => compactValue(e.value))));
		if (distinct.length <= 1) continue;
		for (const rec of entries) {
			if (!rec.tags.includes("diverged")) rec.tags.push("diverged");
			rec.note = addNote(rec.note, "diverged: 同名同主题(" + theme + ")存在不同定义值: " + distinct.join(" vs "));
		}
	}
}

// 4.2 已知语义相近但值分叉的 token 对。
const pairChecks = [
	{
		a: "--dshr-kimi-sidebar-bg",
		b: "--dshr-shell-canvas",
		label: "当前左栏/平板画布实际使用 --dshr-shell-canvas",
	},
	{
		a: "--dshr-kimi-card-border",
		b: "--dshr-card-frame-border",
		label: "设置卡片描边与平板卡片框描边并行 token",
	},
];
for (const pair of pairChecks) {
	const listA = (byName.get(pair.a) || []).filter((r) => !r.tags.includes("external"));
	const listB = (byName.get(pair.b) || []).filter((r) => !r.tags.includes("external"));
	for (const a of listA) {
		const b = listB.find((x) => x.theme === a.theme || x.theme === "both" || a.theme === "both");
		if (!b) continue;
		const va = literalOf(a.value) || compactValue(a.value);
		const vb = literalOf(b.value) || compactValue(b.value);
		if (va === vb) continue;
		for (const rec of [a, b]) {
			if (!rec.tags.includes("diverged")) rec.tags.push("diverged");
			rec.note = addNote(rec.note, "diverged: " + pair.a + " vs " + pair.b + " (" + pair.label + ") 在当前主题值不同: " + va + " vs " + vb);
		}
	}
}

// 4.3 fallback 字面量与已定义自有 token 的当前值分叉。
function resolveOwnLiteral(name, theme) {
	const defs = (byName.get(name) || []).filter((r) => !r.tags.includes("external"));
	const pick = defs.find((d) => d.theme === theme) || defs.find((d) => d.theme === "both") || defs.find((d) => d.theme !== "dark");
	if (!pick) return null;
	return literalOf(pick.value);
}

function checkOwnFallback(rec) {
	for (const call of extractVarCalls(rec.value)) {
		if (!call.name.startsWith("--dshr-")) continue;
		if (!byName.has(call.name)) continue;
		const fallbackLiteral = literalOf(call.fallback);
		if (!fallbackLiteral) continue;
		const themes = rec.theme === "both" ? ["light", "dark"] : [rec.theme];
		for (const theme of themes) {
			const actual = resolveOwnLiteral(call.name, theme);
			if (!actual) continue;
			if (compactValue(actual) === compactValue(fallbackLiteral)) continue;
			if (!rec.tags.includes("diverged")) rec.tags.push("diverged");
			rec.note = addNote(rec.note, "diverged: fallback " + fallbackLiteral + " 与 " + call.name + "=" + actual + " (" + theme + ") 不一致");
		}
	}
}
for (const rec of allDeclRecords) checkOwnFallback(rec);

// 仅 light 定义的自有 token 标注 dark 继承。
const ownThemesByName = new Map();
for (const rec of tokens) {
	if (rec.kind !== "token" || !rec.layer.startsWith("kimi-css")) continue;
	if (!ownThemesByName.has(rec.name)) ownThemesByName.set(rec.name, new Set());
	ownThemesByName.get(rec.name).add(rec.theme);
}
for (const rec of tokens) {
	if (rec.kind !== "token" || rec.theme !== "light" || !rec.layer.startsWith("kimi-css")) continue;
	const themes = ownThemesByName.get(rec.name);
	if (themes && !themes.has("dark") && !rec.note.includes("dark 未覆盖")) {
		rec.note = addNote(rec.note, "dark 未单独覆盖，继承 light");
	}
}

// ---------------------------------------------------------------------------
// 5) ANDROID_SESSION_CSS 与 KIMI_CSS 重叠规则
// ---------------------------------------------------------------------------
function declMap(rule) {
	const map = new Map();
	for (const d of rule.declarations) {
		const k = d.property;
		if (!map.has(k)) map.set(k, []);
		map.get(k).push(d);
	}
	return map;
}

const kimiRuleBySelector = new Map();
for (const rule of kimiRules) {
	if (rule.atRules.length) continue;
	const key = normalizeSelector(rule.selector);
	if (!kimiRuleBySelector.has(key)) kimiRuleBySelector.set(key, []);
	kimiRuleBySelector.get(key).push(rule);
}

const overlaps = [];
for (const pwaRule of pwaRules) {
	if (pwaRule.atRules.length) continue;
	const key = normalizeSelector(pwaRule.selector);
	const candidates = kimiRuleBySelector.get(key) || [];
	let match = null;
	let status = "none";
	for (const cand of candidates) {
		const pMap = declMap(pwaRule);
		const kMap = declMap(cand);
		const matched = [];
		let identical = pMap.size === kMap.size;
		for (const [prop, pDecls] of pMap) {
			const kDecls = kMap.get(prop);
			if (!kDecls) {
				identical = false;
				continue;
			}
			const pVals = pDecls.map((d) => compactValue(d.value)).sort(compareText);
			const kVals = kDecls.map((d) => compactValue(d.value)).sort(compareText);
			if (pVals.join("\u0000") !== kVals.join("\u0000")) identical = false;
			for (const pd of pDecls) {
				const kd = kDecls.find((x) => compactValue(x.value) === compactValue(pd.value));
				if (kd) matched.push({ p: pd, k: kd });
			}
		}
		if (matched.length === 0) continue;
		if (!match || matched.length > match.matched.length) {
			match = { cand, matched };
			status = identical ? "identical" : "diverged";
		}
	}
	if (!match) continue;
	const pwaLine = pwaRule.sourceLine;
	const kimiLine = match.cand.sourceLine;
	for (const { p, k } of match.matched) {
		const pwaRec = constants.find((c) => c.source.file === PWA_FILE && c.source.line === p.sourceLine && c.value === p.value);
		if (pwaRec) {
			if (!pwaRec.tags.includes("overlap")) pwaRec.tags.push("overlap");
			pwaRec.note = addNote(pwaRec.note, "overlap: mirrors " + MOBILE_FILE + ":" + k.sourceLine + " (" + status + "; rule " + kimiLine + ")");
		}
		const kimiRec = constants.find((c) => c.source.file === MOBILE_FILE && c.source.line === k.sourceLine && c.value === k.value);
		if (kimiRec) {
			if (!kimiRec.tags.includes("overlap")) kimiRec.tags.push("overlap");
			kimiRec.note = addNote(kimiRec.note, "overlap: overlapped by " + PWA_FILE + ":" + p.sourceLine + " (" + status + "; rule " + pwaLine + ")");
		}
	}
	overlaps.push({
		id: "android-session-css:" + pwaLine,
		source: makeSource(PWA_FILE, pwaLine),
		mirrors: makeSource(MOBILE_FILE, kimiLine),
		selector: normalizeSelector(pwaRule.selector),
		status,
		note: "ANDROID_SESSION_CSS 与 KIMI_CSS 重叠规则（网关侧注入，兼容已安装 Android 壳）",
	});
}

// ---------------------------------------------------------------------------
// 6) 常量命名与确定性排序
// ---------------------------------------------------------------------------
const constantNameCount = new Map();
const orderedConstants = constants.slice().sort((a, b) => {
	const rank = (file) => file === MOBILE_FILE ? 0 : file === PWA_FILE ? 1 : 2;
	return rank(a.source.file) - rank(b.source.file) || a.source.line - b.source.line || compareText(a.layer, b.layer) || compareText(a.note, b.note);
});
for (const rec of orderedConstants) {
	const base = "constant." + rec.layer + "." + rec.source.line + "." + rec.property;
	let name = base;
	let n = 1;
	while (constantNameCount.has(name)) {
		n += 1;
		name = base + "#" + n;
	}
	constantNameCount.set(name, 1);
	rec.name = name;
}

function finalizeToken(rec) {
	rec.tags = Array.from(new Set(rec.tags)).sort(compareText);
	if (!rec.tags.length) rec.tags = ["plain"];
	return {
		kind: rec.kind,
		name: rec.name,
		value: rec.value,
		theme: rec.theme,
		layer: rec.layer,
		source: rec.source,
		tags: rec.tags,
		note: rec.tags[0] === "plain" ? rec.note : "tags=" + rec.tags.join(",") + "；" + rec.note,
	};
}
function finalizeConstant(rec) {
	rec.tags = Array.from(new Set(rec.tags)).sort(compareText);
	if (!rec.tags.length) rec.tags = ["plain"];
	return {
		kind: rec.kind,
		name: rec.name,
		value: rec.value,
		theme: rec.theme,
		layer: rec.layer,
		source: rec.source,
		tags: rec.tags,
		note: rec.tags[0] === "plain" ? rec.note : "tags=" + rec.tags.join(",") + "；" + rec.note,
	};
}

const sortedTokens = tokens
	.map(finalizeToken)
	.sort((a, b) =>
		compareText(a.name, b.name)
		|| themeRank(a.theme) - themeRank(b.theme)
		|| compareText(a.layer, b.layer)
		|| compareText(a.source.file, b.source.file)
		|| a.source.line - b.source.line
		|| compareText(a.value, b.value));
const sortedConstants = orderedConstants.map(finalizeConstant);
sortedTokens.push(...sortedConstants);
// 合并后以 kind 区分；tokens 字段仍是统一记录列表，constants 单独保留便于消费。
const allRecords = sortedTokens.slice().sort((a, b) => {
	if (a.kind !== b.kind) return compareText(a.kind, b.kind);
	return compareText(a.name, b.name) || themeRank(a.theme) - themeRank(b.theme)
		|| compareText(a.layer, b.layer) || compareText(a.source.file, b.source.file)
		|| a.source.line - b.source.line || compareText(a.value, b.value);
});

overlaps.sort((a, b) => a.source.line - b.source.line || compareText(a.selector, b.selector));

const snapshot = {
	schemaVersion: 1,
	generator: "scripts/extract-design-tokens.mjs",
	baseline: {
		repository: "DSH-Remote",
		branch: "kotlin",
		// Frozen historical 0.3.0-rc.2 + Kimi snapshot; active repo tracks 0.4.0-rc.1 via design/tokens.official-dsh-0.4.0-rc.1.snapshot.json.
		gatewayVersion: "0.3.0-rc.2.3",
		dshVersion: "0.3.0-rc.2",
		localDshVersion: {
			reported: "0.4.0-rc.1",
			status: "pending-real-device-verification",
			note: "本机安装态只读检查值，仅作为待实测目标；不得混入当前冻结基线。",
		},
		androidSurface: "官方 DeepSeek Harness + 当前生效的 Kimi 增强（html.dshr-kimi / data-dshr-kimi-mode=phone|tablet）",
		androidEntry: {
			ui: "kimi",
			chrome: false,
			source: {
				file: "android/app/src/main/java/com/xiufeigo/dshremote/MainActivity.java",
				lines: [5397, 5398, 5451, 5452],
			},
			note: "chrome:false 走 officialAndroidShell() 严格 OFF 拆除；ui:'kimi' 挂 html.dshr-kimi 后仅启用 KIMI_CSS + 生效 inset 规则；旧 MOBILE_CSS 悬浮鲸鱼/圆角抽屉路径不属于此基线。",
		},
		excluded: [
			"MOBILE_CSS 中以 html.dshr-mobile / html.dshr-official-inset 为锚点的旧移动 chrome 规则",
			"pwa.ts STANDALONE_INSET_CSS（仅 iOS standalone）",
			"旧悬浮鲸鱼、圆角抽屉、旧 topbar/footer 相关 token 与规则",
		],
		glass: {
			off: "布局、字号、间距、圆角、图标和交互必须与基线一致",
			on: "只改变材质与装饰，关键几何变化目标 0，容差不超过既定 1px 门禁",
		},
	},
	sources: [
		{ file: MOBILE_FILE, layers: ["kimi-css", "mobile-css.inset", "native.inset-input"] },
		{ file: PWA_FILE, layers: ["android-session-css"] },
		{ file: SERVER_PICKER_RAW_FILE, layers: ["server-picker-css"] },
	],
	summary: {
		totalRecords: allRecords.length,
		tokens: allRecords.filter((r) => r.kind === "token").length,
		constants: allRecords.filter((r) => r.kind === "constant").length,
		externalTokens: allRecords.filter((r) => r.kind === "external-token").length,
		aliases: allRecords.filter((r) => r.tags.includes("alias")).length,
		diverged: allRecords.filter((r) => r.tags.includes("diverged")).length,
		suspectedDead: allRecords.filter((r) => r.tags.includes("suspected-dead")).length,
		overlaps: overlaps.length,
	},
	overlaps,
	// 统一记录列表：字段固定包含 name/value/theme/layer/source{file,line}/note，外加 kind/tags。
	tokens: allRecords.filter((r) => r.kind === "token" || r.kind === "external-token"),
	constants: allRecords.filter((r) => r.kind === "constant"),
};

const json = JSON.stringify(snapshot, null, 2).replace(/\n/g, "\r\n") + "\r\n";

if (process.argv.includes("--check")) {
	if (!existsSync(OUT_PATH)) {
		console.error(OUT_FILE + " 不存在；请先运行 node scripts/extract-design-tokens.mjs");
		process.exit(1);
	}
	const existing = readFileSync(OUT_PATH, "utf8");
	const normalizeNewlines = (text) => text.replace(/\r\n/g, "\n");
	if (normalizeNewlines(existing) !== normalizeNewlines(json)) {
		console.error(OUT_FILE + " 与当前源码提取结果不一致");
		process.exit(1);
	}
	console.log("ok  " + OUT_FILE + " 与当前源码一致（" + snapshot.summary.totalRecords + " 条记录）");
} else {
	mkdirSync(dirname(OUT_PATH), { recursive: true });
	writeFileSync(OUT_PATH, json, "utf8");
	console.log("wrote " + OUT_FILE + " (" + snapshot.summary.totalRecords + " records: tokens=" + snapshot.summary.tokens
		+ ", constants=" + snapshot.summary.constants + ", external=" + snapshot.summary.externalTokens
		+ ", alias=" + snapshot.summary.aliases + ", diverged=" + snapshot.summary.diverged
		+ ", suspectedDead=" + snapshot.summary.suspectedDead + ", overlaps=" + snapshot.summary.overlaps + ")");
}
