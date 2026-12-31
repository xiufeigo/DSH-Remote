#!/usr/bin/env node
/**
 * Gate V1：从 pin tag 的官方 DeepSeek Harness 0.4.0-rc.1 源码确定性提取设计 token 快照，
 * 并生成/校验 Kotlin designsystem 常量文件。
 *
 * 纪律：
 *   - 仅读取官方源码 CSS/TS/JSON，不安装依赖、不构建官方包（本机 Node 24.18.0 < 官方声明 24.22.3）。
 *   - 不覆盖历史 0.3 + Kimi 快照 design/tokens.snapshot.json。
 *   - 输出不含时间戳或机器路径，所有键排序保证字节确定性（JSON 为 CRLF，Kotlin 为 LF）。
 *
 * 用法：
 *   node scripts/extract-official-04-tokens.mjs --source scratch/official-dsh-0.4.0-rc.1 --write-kotlin --verify-bundle <client.js>
 *   node scripts/extract-official-04-tokens.mjs --check [--source <dir>] [--offline]
 */
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const DEFAULT_SOURCE = join(root, "scratch/official-dsh-0.4.0-rc.1");
const SNAPSHOT_REL = "design/tokens.official-dsh-0.4.0-rc.1.snapshot.json";
const SNAPSHOT_PATH = join(root, SNAPSHOT_REL);
const KOTLIN_REL = "android/app/src/main/kotlin/top/d1studio/dshremote/designsystem/DshOfficial04Tokens.kt";
const KOTLIN_PATH = join(root, KOTLIN_REL);
const VERIFY_REPORT_REL = "scratch/native-visual-alignment-20261228/v1-verification.json";

const TARGET = {
	repo: "https://github.com/deepseek-ai/deepseek-harness",
	tag: "dsh-v0.4.0-rc.1",
	commit: "a27af8b2726eccfcbdbffc1c79b5100248bb81bc",
	version: "0.4.0-rc.1",
	license: "MIT",
};

const STYLESHEETS = [
	"base.css",
	"corner-shape.css",
	"design-platform.css",
	"focus.css",
	"onboarding.css",
	"scrollbar.css",
	"gradient-shadow-text.css",
	"shiki.css",
	"brand-font.css",
];

// Kotlin designsystem 语义槽位 -> 官方 0.4.0-rc.1 权威 token（禁止自造颜色字面量）
const ANDROID_COLOR_MAPPING = {
	bgBase: "--dsw-alias-bg-base",
	bgLayer1: "--dsw-alias-bg-layer-1",
	bgLayer2: "--dsw-alias-bg-layer-2",
	bgLayer3: "--dsw-alias-bg-layer-3",
	bgMask1: "--dsw-alias-bg-mask-1",
	brandPrimary: "--dsw-alias-brand-primary",
	sidebarFill: "--dsw-specific-sidebar-fill",
	userBubbleBg: "--dsw-specific-bubble",
	inputMajorBg: "--dsw-specific-input-major",
	selectorBg: "--dsw-specific-selector",
	guideHeroTint: "--dsw-specific-guide-hero",
	labelPrimary: "--dsw-alias-label-primary",
	labelSecondary: "--dsw-alias-label-secondary",
	labelTertiary: "--dsw-alias-label-tertiary",
	labelCaption: "--dsw-alias-label-caption",
	labelOnColor: "--dsw-alias-label-on-color",
	labelInverted: "--dsw-alias-label-primary-inverted",
	labelPrimaryBluish: "--dsw-alias-label-primary-bluish",
	labelPrimaryForeground: "--dsw-alias-label-primary-foreground",
	labelLink: "--dsw-alias-link",
	deepDivingLabel: "--dsw-alias-label-deep-diving",
	deepDivingShimmer: "--dsw-alias-label-deep-diving-shimmer",
	cardFill: "--dsw-alias-card-fill",
	borderL1: "--dsw-alias-border-l1",
	borderL2: "--dsw-alias-border-l2",
	borderL3: "--dsw-alias-border-l3",
	borderL4: "--dsw-alias-border-l4",
	borderSelected: "--dsw-alias-border-selected",
	stateBusinessPrimary: "--dsw-alias-state-business-primary",
	stateBusinessTertiary: "--dsw-alias-state-business-tertiary",
	stateDonePrimary: "--dsw-alias-state-done-primary",
	stateSuccessPrimary: "--dsw-alias-state-success-primary",
	stateWarningPrimary: "--dsw-alias-state-warn-primary",
	stateWarningSecondary: "--dsw-alias-state-warn-secondary",
	stateWarningSurface: "--dsw-alias-state-warn-tertiary",
	stateErrorPrimary: "--dsw-alias-state-error-primary",
	stateErrorSurface: "--dsw-alias-file-diff-deleted-bg",
	settingsCardFill: "--dsw-alias-settings-card-fill",
	settingsCardStroke: "--dsw-alias-settings-card-stroke",
	menuSurfaceFill: "--dsw-menu-surface-fill",
	menuGroupHeaderFill: "--dsw-alias-menu-group-header-fill",
	focusRing: "--dsw-alias-state-business-primary",
	buttonPrimaryFill: "--dsw-alias-button-primary-fill",
	buttonPrimaryHover: "--dsw-alias-button-primary-hover",
	buttonInfoFill: "--dsw-alias-button-info-fill",
	buttonInfoHover: "--dsw-alias-button-info-hover",
	buttonToolbarFill: "--dsw-alias-button-tool-bar-fill",
	buttonToolbarHover: "--dsw-alias-button-tool-bar-hover",
	buttonElevatedFill: "--dsw-alias-button-elevated-fill",
	buttonFloatingFill: "--dsw-alias-button-floating-fill",
	buttonFloatingHover: "--dsw-alias-button-floating-hover",
	interactiveBgHover: "--dsw-alias-interactive-bg-hover",
	interactiveBgHoverSolid: "--dsw-alias-interactive-bg-hover-solid",
	interactiveBgHoverDanger: "--dsw-alias-interactive-bg-hover-danger",
	interactiveBgActive: "--dsw-alias-interactive-bg-active",
	switchThumb: "--dsw-alias-switch-thumb",
	codeBlockBg: "--dsw-alias-markdown-code-block",
	codeBlockBannerBg: "--dsw-alias-markdown-code-block-banner",
	inlineCodeBg: "--dsw-alias-markdown-inline-code",
	markdownTagBg: "--dsw-alias-markdown-tag",
	diffAddedBg: "--dsw-alias-file-diff-added-bg",
	diffAddedMarker: "--dsw-alias-file-diff-added-marker",
	diffDeletedMarker: "--dsw-alias-file-diff-deleted-marker",
	toastBg: "--dsw-alias-toast-bg",
	toastLabel: "--dsw-alias-toast-label",
	shikiConstant: "--shiki-token-constant",
	shikiString: "--shiki-token-string",
	shikiStringExpression: "--shiki-token-string-expression",
	shikiComment: "--shiki-token-comment",
	shikiKeyword: "--shiki-token-keyword",
	shikiParameter: "--shiki-token-parameter",
	shikiFunction: "--shiki-token-function",
	shikiPunctuation: "--shiki-token-punctuation",
	shikiLink: "--shiki-token-link",
};

const ANDROID_RADIUS_MAPPING = {
	xs: "--dsw-radius-xs",
	sm: "--dsw-radius-sm",
	md: "--dsw-radius-md",
	lg: "--dsw-radius-lg",
	xl: "--dsw-radius-xl",
	panel: "--dsw-radius-panel",
};

function parseArgs(argv) {
	const opts = {
		source: DEFAULT_SOURCE,
		check: false,
		offline: false,
		writeKotlin: false,
		verifyBundle: "",
	};
	for (let i = 0; i < argv.length; i++) {
		const a = argv[i];
		if (a === "--check") opts.check = true;
		else if (a === "--offline") opts.offline = true;
		else if (a === "--write-kotlin") opts.writeKotlin = true;
		else if (a === "--source" && argv[i + 1]) opts.source = argv[++i];
		else if (a === "--verify-bundle" && argv[i + 1]) opts.verifyBundle = argv[++i];
		else throw new Error(`Unknown argument: ${a}`);
	}
	return opts;
}

function sha256(input) {
	return createHash("sha256").update(input).digest("hex");
}

function sortKeys(obj) {
	if (Array.isArray(obj)) return obj.map(sortKeys);
	if (obj && typeof obj === "object") {
		const out = {};
		for (const k of Object.keys(obj).sort()) {
			out[k] = sortKeys(obj[k]);
		}
		return out;
	}
	return obj;
}

function stripCssComments(css) {
	let out = "";
	for (let i = 0; i < css.length; i++) {
		if (css[i] === "/" && css[i + 1] === "*") {
			const end = css.indexOf("*/", i + 2);
			if (end < 0) break;
			// 保留换行以维持准确源码行号
			const chunk = css.slice(i, end + 2);
			out += chunk.replace(/[^\n]/g, "");
			i = end + 1;
			continue;
		}
		out += css[i];
	}
	return out;
}

function parseCssCustomProps(css, relFile) {
	const cleaned = stripCssComments(css);
	const blocks = [];
	const stack = [];
	let buf = "";
	let bufLine = 1;
	let line = 1;

	function flushDecl(text, declLine) {
		const trimmed = text.trim();
		if (!trimmed) return;
		const top = stack[stack.length - 1];
		if (!top || top.isAtRule) return;
		const colon = trimmed.indexOf(":");
		if (colon < 0) return;
		const prop = trimmed.slice(0, colon).trim();
		const value = trimmed.slice(colon + 1).replace(/\s+/g, " ").trim();
		if (!prop.startsWith("--") || !value) return;
		top.decls.push({ prop, value, line: declLine, file: relFile });
	}

	for (let i = 0; i < cleaned.length; i++) {
		const ch = cleaned[i];
		if (ch === "\n") {
			line += 1;
			if (buf && !/\s$/.test(buf)) buf += " ";
			continue;
		}
		if (ch === "{") {
			const prelude = buf.replace(/\s+/g, " ").trim();
			const block = {
				selector: prelude,
				isAtRule: prelude.startsWith("@"),
				atRules: stack.filter((b) => b.isAtRule).map((b) => b.selector),
				decls: [],
			};
			stack.push(block);
			if (!block.isAtRule) blocks.push(block);
			buf = "";
			bufLine = line;
		} else if (ch === "}") {
			flushDecl(buf, bufLine);
			buf = "";
			stack.pop();
			bufLine = line;
		} else if (ch === ";") {
			flushDecl(buf, bufLine);
			buf = "";
			bufLine = line;
		} else {
			if (!buf && /\s/.test(ch)) continue;
			if (!buf) bufLine = line;
			buf += ch;
		}
	}
	return blocks;
}

function classifySelector(block) {
	const sel = block.selector.replace(/\s+/g, " ").trim();
	const at = block.atRules.join(" ");
	if (at.includes("@property")) return "skip";
	if (sel.includes("data-platform='darwin'") || sel.includes('data-platform="darwin"')) {
		return sel.includes("data-ds-dark-theme") ? "darwin-dark" : "darwin-light";
	}
	if (sel.includes("data-menu-material")) {
		return sel.includes("data-ds-dark-theme") ? "component-dark" : "component-light";
	}
	if (sel === "body[data-ds-dark-theme]" || sel === "html[data-theme=\"dark\"]" || sel === "html[data-theme='dark']") {
		return "dark";
	}
	if (sel === ":root" || sel === "body" || sel === "body, body *" || sel === "body,body *") {
		return "light";
	}
	return "other";
}

// ---------------------------------------------------------------------------
// 纯 JS 颜色解析器（支持 hex / rgb / rgba / rgb(r g b / a) / color-mix / light-dark / var）
// ---------------------------------------------------------------------------
function clamp01(n) {
	return Math.max(0, Math.min(1, n));
}

function clamp255(n) {
	return Math.max(0, Math.min(255, Math.round(n)));
}

function byteToHex(b) {
	return clamp255(b).toString(16).toUpperCase().padStart(2, "0");
}

function rgbaToArgbHex(c) {
	const a = clamp255(c.a * 255);
	return `0x${byteToHex(a)}${byteToHex(c.r)}${byteToHex(c.g)}${byteToHex(c.b)}`;
}

function rgbaToCss(c) {
	const r = clamp255(c.r);
	const g = clamp255(c.g);
	const b = clamp255(c.b);
	const a = Math.round(clamp01(c.a) * 1000) / 1000;
	if (a >= 1) return `#${byteToHex(r)}${byteToHex(g)}${byteToHex(b)}`.toLowerCase();
	return `rgba(${r}, ${g}, ${b}, ${a})`;
}

function splitTopLevelArgs(str, sep = ",") {
	const out = [];
	let depth = 0;
	let start = 0;
	for (let i = 0; i < str.length; i++) {
		const ch = str[i];
		if (ch === "(") depth += 1;
		else if (ch === ")") depth -= 1;
		else if (ch === sep && depth === 0) {
			out.push(str.slice(start, i).trim());
			start = i + 1;
		}
	}
	out.push(str.slice(start).trim());
	return out;
}

function parseColorLiteral(expr) {
	const s = expr.trim().toLowerCase();
	if (s === "transparent") return { r: 0, g: 0, b: 0, a: 0 };
	if (s === "white") return { r: 255, g: 255, b: 255, a: 1 };
	if (s === "black") return { r: 0, g: 0, b: 0, a: 1 };
	if (/^#[0-9a-f]{3}$/.test(s)) {
		return {
			r: parseInt(s[1] + s[1], 16),
			g: parseInt(s[2] + s[2], 16),
			b: parseInt(s[3] + s[3], 16),
			a: 1,
		};
	}
	if (/^#[0-9a-f]{4}$/.test(s)) {
		return {
			r: parseInt(s[1] + s[1], 16),
			g: parseInt(s[2] + s[2], 16),
			b: parseInt(s[3] + s[3], 16),
			a: parseInt(s[4] + s[4], 16) / 255,
		};
	}
	if (/^#[0-9a-f]{6}$/.test(s)) {
		return {
			r: parseInt(s.slice(1, 3), 16),
			g: parseInt(s.slice(3, 5), 16),
			b: parseInt(s.slice(5, 7), 16),
			a: 1,
		};
	}
	if (/^#[0-9a-f]{8}$/.test(s)) {
		return {
			r: parseInt(s.slice(1, 3), 16),
			g: parseInt(s.slice(3, 5), 16),
			b: parseInt(s.slice(5, 7), 16),
			a: parseInt(s.slice(7, 9), 16) / 255,
		};
	}
	const rgbMatch = /^rgba?\((.*)\)$/.exec(s);
	if (rgbMatch) {
		const inner = rgbMatch[1].trim();
		const parseAlpha = (t) => t.endsWith("%") ? clamp01(parseFloat(t) / 100) : clamp01(parseFloat(t));
		if (inner.includes("/")) {
			const [channelsPart, alphaPart] = inner.split("/").map((p) => p.trim());
			const nums = channelsPart.split(/\s+/).map(parseFloat);
			if (nums.length === 3 && nums.every(Number.isFinite)) {
				return { r: nums[0], g: nums[1], b: nums[2], a: parseAlpha(alphaPart) };
			}
		} else {
			const parts = inner.split(",").map((p) => p.trim());
			if (parts.length === 3 || parts.length === 4) {
				const nums = parts.slice(0, 3).map(parseFloat);
				const a = parts.length === 4 ? parseAlpha(parts[3]) : 1;
				if (nums.every(Number.isFinite) && Number.isFinite(a)) {
					return { r: nums[0], g: nums[1], b: nums[2], a };
				}
			}
		}
	}
	return null;
}

function parseColorMix(expr, map, theme, stack) {
	const m = /^color-mix\((.*)\)$/i.exec(expr.trim());
	if (!m) return null;
	const args = splitTopLevelArgs(m[1], ",");
	if (args.length !== 3) return null;
	const space = args[0].toLowerCase().trim();
	if (space !== "in srgb") return null;

	const parseStop = (token) => {
		const pctMatch = /\s+(\d+(?:\.\d+)?)%$/.exec(token);
		if (pctMatch) {
			return {
				colorExpr: token.slice(0, pctMatch.index).trim(),
				pct: parseFloat(pctMatch[1]) / 100,
			};
		}
		return { colorExpr: token.trim(), pct: null };
	};
	const a = parseStop(args[1]);
	const b = parseStop(args[2]);
	const c1 = resolveColor(a.colorExpr, map, theme, stack);
	const c2 = resolveColor(b.colorExpr, map, theme, stack);
	if (!c1 || !c2) return null;

	let p1 = a.pct;
	let p2 = b.pct;
	if (p1 === null && p2 === null) { p1 = 0.5; p2 = 0.5; }
	else if (p1 === null) p1 = clamp01(1 - p2);
	else if (p2 === null) p2 = clamp01(1 - p1);
	const sum = p1 + p2;
	if (sum <= 0) return null;
	const w1 = p1 / sum;
	const w2 = p2 / sum;
	// CSS Color 4 color-mix 使用预乘 alpha 插值
	const alpha = c1.a * w1 + c2.a * w2;
	if (alpha <= 0) return { r: 0, g: 0, b: 0, a: 0 };
	const r = (c1.r * c1.a * w1 + c2.r * c2.a * w2) / alpha;
	const g = (c1.g * c1.a * w1 + c2.g * c2.a * w2) / alpha;
	const bl = (c1.b * c1.a * w1 + c2.b * c2.a * w2) / alpha;
	return { r, g, b: bl, a: clamp01(alpha) };
}

function resolveColor(expr, map, theme, stack = new Set()) {
	const s = String(expr || "").trim();
	if (!s) return null;
	const lit = parseColorLiteral(s);
	if (lit) return lit;

	const varM = /^var\((.*)\)$/i.exec(s);
	if (varM) {
		const args = splitTopLevelArgs(varM[1], ",");
		const name = args[0].trim();
		const fallback = args.length > 1 ? args.slice(1).join(",").trim() : "";
		if (!stack.has(name) && map.has(name)) {
			const nextStack = new Set(stack);
			nextStack.add(name);
			const res = resolveColor(map.get(name).value, map, theme, nextStack);
			if (res) return res;
		}
		if (fallback) return resolveColor(fallback, map, theme, stack);
		return null;
	}

	const ldM = /^light-dark\((.*)\)$/i.exec(s);
	if (ldM) {
		const args = splitTopLevelArgs(ldM[1], ",");
		if (args.length === 2) {
			return resolveColor(theme === "dark" ? args[1] : args[0], map, theme, stack);
		}
	}

	if (/^color-mix\(/i.test(s)) {
		return parseColorMix(s, map, theme, stack);
	}
	return null;
}

function resolvePlainValue(expr, map, stack = new Set()) {
	const s = String(expr || "").trim();
	const varM = /^var\((.*)\)$/i.exec(s);
	if (!varM) return s;
	const args = splitTopLevelArgs(varM[1], ",");
	const name = args[0].trim();
	const fallback = args.length > 1 ? args.slice(1).join(",").trim() : "";
	if (!stack.has(name) && map.has(name)) {
		const next = new Set(stack);
		next.add(name);
		return resolvePlainValue(map.get(name).value, map, next);
	}
	return fallback ? resolvePlainValue(fallback, map, stack) : s;
}

function parsePxNumber(val) {
	const m = /^(\d+(?:\.\d+)?)px$/.exec(String(val || "").trim());
	return m ? Number(m[1]) : null;
}

function extractFromSource(sourceDir) {
	assert.ok(existsSync(sourceDir), `Official source directory not found: ${sourceDir}`);
	const pkgPath = join(sourceDir, "package.json");
	const pkg = JSON.parse(readFileSync(pkgPath, "utf8"));
	assert.equal(pkg.version, TARGET.version, `Expected official package.json version ${TARGET.version}, got ${pkg.version}`);

	const stylesDir = join(sourceDir, "packages/client/ui-theme/src/styles");
	const sourceFiles = [];
	const lightMap = new Map();
	const darkOverrides = new Map();
	const darwinLight = {};
	const darwinDark = {};
	const componentLight = {};
	const componentDark = {};

	for (const file of STYLESHEETS) {
		const full = join(stylesDir, file);
		if (!existsSync(full)) continue;
		const rel = `packages/client/ui-theme/src/styles/${file}`;
		const raw = readFileSync(full, "utf8");
		sourceFiles.push({ path: rel, sha256: sha256(raw) });
		const blocks = parseCssCustomProps(raw, rel);
		for (const block of blocks) {
			const bucket = classifySelector(block);
			for (const decl of block.decls) {
				if (bucket === "light") lightMap.set(decl.prop, decl);
				else if (bucket === "dark") darkOverrides.set(decl.prop, decl);
				else if (bucket === "darwin-light") darwinLight[decl.prop] = decl.value;
				else if (bucket === "darwin-dark") darwinDark[decl.prop] = decl.value;
				else if (bucket === "component-light") componentLight[decl.prop] = decl.value;
				else if (bucket === "component-dark") componentDark[decl.prop] = decl.value;
			}
		}
	}

	const darkMap = new Map(lightMap);
	for (const [k, v] of darkOverrides.entries()) darkMap.set(k, v);

	const stylesTsRel = "packages/client/ui-theme/src/client/styles.ts";
	const stylesTs = readFileSync(join(sourceDir, stylesTsRel), "utf8");
	sourceFiles.push({ path: stylesTsRel, sha256: sha256(stylesTs) });
	const hairlineMatch = /const width = ([^\n;]+)/.exec(stylesTs);

	const radiusExcRel = "packages/client/ui-theme/tests/expected/radius-exceptions.expected.json";
	const radiusExcPath = join(sourceDir, radiusExcRel);
	let radiusExceptions = {};
	if (existsSync(radiusExcPath)) {
		const raw = readFileSync(radiusExcPath, "utf8");
		sourceFiles.push({ path: radiusExcRel, sha256: sha256(raw) });
		radiusExceptions = sortKeys(JSON.parse(raw));
	}

	const allNames = Array.from(new Set([...lightMap.keys(), ...darkOverrides.keys()])).sort();
	const aliases = {};
	const primitives = {};
	let resolvedColorLightCount = 0;
	let resolvedColorDarkCount = 0;
	let dynamicCount = 0;

	for (const name of allNames) {
		const lDecl = lightMap.get(name);
		const dDecl = darkOverrides.get(name) || lDecl;
		const cLight = lDecl ? resolveColor(lDecl.value, lightMap, "light") : null;
		const cDark = dDecl ? resolveColor(dDecl.value, darkMap, "dark") : null;
		const isAlias = name.startsWith("--dsw-alias-") || name.startsWith("--dsw-specific-") || name === "--dsw-menu-surface-fill";
		const entry = {
			rawLight: lDecl ? lDecl.value : null,
			rawDark: dDecl ? dDecl.value : null,
			resolvedLight: cLight ? rgbaToCss(cLight) : (lDecl ? resolvePlainValue(lDecl.value, lightMap) : null),
			resolvedDark: cDark ? rgbaToCss(cDark) : (dDecl ? resolvePlainValue(dDecl.value, darkMap) : null),
			argbLight: cLight ? rgbaToArgbHex(cLight) : null,
			argbDark: cDark ? rgbaToArgbHex(cDark) : null,
			sourceFile: lDecl ? lDecl.file : dDecl.file,
			sourceLine: lDecl ? lDecl.line : dDecl.line,
		};
		if (cLight) resolvedColorLightCount += 1;
		if (cDark) resolvedColorDarkCount += 1;
		if (entry.rawLight && /var\(--dsh-content-font-|var\(--dsh-code-font-|calc\(/.test(entry.rawLight)) dynamicCount += 1;

		if (isAlias) aliases[name] = entry;
		else primitives[name] = entry;
	}

	// 构建 Android designsystem 映射（强制每个槽位都来自真实官方 token 且可解析）
	const colors = {};
	for (const [slot, tokenName] of Object.entries(ANDROID_COLOR_MAPPING)) {
		const rec = aliases[tokenName] || primitives[tokenName];
		assert.ok(rec, `Missing official 0.4 token for Android slot "${slot}": ${tokenName}`);
		assert.ok(rec.argbLight && rec.argbDark, `Official token "${tokenName}" for slot "${slot}" failed to resolve to ARGB`);
		colors[slot] = {
			token: tokenName,
			argbLight: rec.argbLight,
			argbDark: rec.argbDark,
			cssLight: rec.resolvedLight,
			cssDark: rec.resolvedDark,
		};
	}

	const radii = {};
	for (const [slot, tokenName] of Object.entries(ANDROID_RADIUS_MAPPING)) {
		const rec = primitives[tokenName];
		assert.ok(rec, `Missing official 0.4 radius token "${tokenName}"`);
		const px = parsePxNumber(rec.resolvedLight);
		assert.ok(px !== null, `Radius token "${tokenName}" is not px: ${rec.resolvedLight}`);
		radii[slot] = { token: tokenName, dp: px };
	}

	const typography = {
		contentDefaultSp: 14,
		contentMinSp: 10,
		contentMaxSp: 22,
		secondaryDefaultSp: 13,
		codeDefaultSp: 11,
		codeMinSp: 10,
		codeMaxSp: 16,
		terminalDefaultSp: 13,
		terminalMinSp: 10,
		terminalMaxSp: 20,
		scale: {
			xl24: { token: "--dsw-font-xl-24", fontSizeSp: 24, lineHeightSp: 32, fontWeight: 600 },
			l20: { token: "--dsw-font-l-20", fontSizeSp: 20, lineHeightSp: 28, fontWeight: 500 },
			base16: { token: "--dsw-font-base-16", fontSizeSp: 16, lineHeightSp: 24, fontWeight: 400 },
			baseStrong16: { token: "--dsw-font-base-strong-16", fontSizeSp: 16, lineHeightSp: 24, fontWeight: 500 },
			s14: { token: "--dsw-font-s-14", fontSizeSp: 14, lineHeightSp: 22, fontWeight: 400 },
			sStrong14: { token: "--dsw-font-s-strong-14", fontSizeSp: 14, lineHeightSp: 22, fontWeight: 500 },
			xs13: { token: "--dsw-font-xs-13", fontSizeSp: 13, lineHeightSp: 20, fontWeight: 400 },
			xsStrong13: { token: "--dsw-font-xs-strong-13", fontSizeSp: 13, lineHeightSp: 20, fontWeight: 500 },
			xxs12: { token: "--dsw-font-xxs-12", fontSizeSp: 12, lineHeightSp: 18, fontWeight: 400 },
			xxsStrong12: { token: "--dsw-font-xxs-strong-12", fontSizeSp: 12, lineHeightSp: 18, fontWeight: 500 },
			xxxs11: { token: "--dsw-font-xxxs-11", fontSizeSp: 11, lineHeightSp: 14, fontWeight: 400 },
			xxxsStrong11: { token: "--dsw-font-xxxs-strong-11", fontSizeSp: 11, lineHeightSp: 14, fontWeight: 500 },
		},
	};

	const focusRingWidthPx = parsePxNumber(primitives["--dsw-focus-ring-width"]?.resolvedLight);
	assert.equal(focusRingWidthPx, 2, "Expected --dsw-focus-ring-width to be 2px");
	const scrollbarWidthPx = parsePxNumber(primitives["--dsh-scrollbar-width"]?.resolvedLight);

	const bodyObj = sortKeys({
		schemaVersion: 1,
		target: TARGET,
		sourceFiles: sourceFiles.sort((a, b) => a.path.localeCompare(b.path)),
		summary: {
			totalTokens: allNames.length,
			aliasCount: Object.keys(aliases).length,
			primitiveCount: Object.keys(primitives).length,
			resolvedColorLightCount,
			resolvedColorDarkCount,
			dynamicCount,
			radiusExceptionFiles: Object.keys(radiusExceptions).length,
		},
		hairlineSpec: {
			token: "--dsh-hairline-width",
			formula: hairlineMatch ? hairlineMatch[1].trim() : "Math.max(1, Math.floor(0.5 * dpr)) / dpr",
			physicalPxFormula: "max(1, floor(0.5 * density))",
			sourceFile: stylesTsRel,
		},
		geometry: {
			focusRingWidthDp: focusRingWidthPx,
			scrollbarWidthDp: scrollbarWidthPx,
			cornerShape: "superellipse(1.5)",
			menuBackdropFilter: primitives["--dsw-menu-backdrop-filter"]?.rawLight || null,
			maskBlur: primitives["--dsw-mask-blur"]?.rawLight || null,
		},
		platformOverrides: {
			darwinLight,
			darwinDark,
			componentLight,
			componentDark,
		},
		radiusExceptions,
		primitives,
		aliases,
		androidDesignSystemMapping: {
			colors,
			radii,
			typography,
			focusRingWidthDp: focusRingWidthPx,
		},
	});

	const canonicalBody = JSON.stringify(bodyObj);
	const snapshot = {
		...bodyObj,
		checksums: {
			canonicalBodySha256: sha256(canonicalBody),
		},
	};

	return { snapshot, lightMap, darkOverrides };
}

export function renderKotlinTokens(snapshot) {
	const m = snapshot.androidDesignSystemMapping;
	const colorKeys = Object.keys(m.colors).sort();
	const radiusKeys = Object.keys(m.radii).sort();
	const typoKeys = Object.keys(m.typography.scale).sort();
	const lines = [
		"// GENERATED FILE — DO NOT EDIT MANUALLY.",
		`// Source: ${SNAPSHOT_REL}`,
		`// Official target: ${snapshot.target.repo} @ ${snapshot.target.tag} (${snapshot.target.commit})`,
		"// Regenerate: node scripts/extract-official-04-tokens.mjs --source scratch/official-dsh-0.4.0-rc.1 --write-kotlin",
		"package top.d1studio.dshremote.designsystem",
		"",
		"object DshOfficial04Tokens {",
		`\tconst val SNAPSHOT_TAG: String = "${snapshot.target.tag}"`,
		`\tconst val SNAPSHOT_VERSION: String = "${snapshot.target.version}"`,
		`\tconst val SNAPSHOT_COMMIT: String = "${snapshot.target.commit}"`,
		`\tconst val SNAPSHOT_SHA256: String = "${snapshot.checksums.canonicalBodySha256}"`,
		`\tconst val FOCUS_RING_WIDTH_DP: Int = ${m.focusRingWidthDp}`,
		`\tconst val MENU_STROKE_LIGHT_TOKEN: String = "--dsw-alias-border-l1"`,
		`\tconst val MENU_STROKE_DARK_TOKEN: String = "--dsw-alias-border-l3"`,
		"",
		"\tobject Light {",
		...colorKeys.map((k) => `\t\tconst val ${k}: Long = ${m.colors[k].argbLight}L // ${m.colors[k].token} (${m.colors[k].cssLight})`),
		"\t}",
		"",
		"\tobject Dark {",
		...colorKeys.map((k) => `\t\tconst val ${k}: Long = ${m.colors[k].argbDark}L // ${m.colors[k].token} (${m.colors[k].cssDark})`),
		"\t}",
		"",
		"\tobject Radii {",
		...radiusKeys.map((k) => `\t\tconst val ${k}Dp: Int = ${m.radii[k].dp} // ${m.radii[k].token}`),
		"\t}",
		"",
		"\tobject Typography {",
		`\t\tconst val contentDefaultSp: Int = ${m.typography.contentDefaultSp}`,
		`\t\tconst val secondaryDefaultSp: Int = ${m.typography.secondaryDefaultSp}`,
		`\t\tconst val codeDefaultSp: Int = ${m.typography.codeDefaultSp}`,
		`\t\tconst val terminalDefaultSp: Int = ${m.typography.terminalDefaultSp}`,
		...typoKeys.map((k) => {
			const t = m.typography.scale[k];
			return `\t\tconst val ${k}SizeSp: Int = ${t.fontSizeSp} // ${t.token}\n\t\tconst val ${k}LineHeightSp: Int = ${t.lineHeightSp}\n\t\tconst val ${k}Weight: Int = ${t.fontWeight}`;
		}),
		"\t}",
		"}",
		"",
	];
	return lines.join("\n");
}

function verifyAgainstBundle(bundlePath, lightMap, darkOverrides) {
	const raw = readFileSync(bundlePath, "utf8");
	// 已发布 lib/client.js 内联了编译后的 CSS，提取其中的 --dsw-* / --dsh-* 声明
	const declRe = /(--(?:dsw|dsh)-[a-zA-Z0-9-]+)\s*:\s*([^;}{\\]+)/g;
	const bundleMap = new Map();
	let m;
	while ((m = declRe.exec(raw))) {
		const name = m[1];
		const value = m[2].replace(/\s+/g, " ").trim();
		if (!bundleMap.has(name)) bundleMap.set(name, new Set());
		bundleMap.get(name).add(value);
	}

	const norm = (v) => String(v || "").replace(/\s+/g, "").toLowerCase();
	const normColorAware = (v, map, theme) => {
		const rawVal = String(v || "").trim();
		const c = parseColorLiteral(rawVal) || resolveColor(rawVal, map, theme);
		return c ? rgbaToArgbHex(c) : norm(rawVal);
	};
	const checkedTokens = [];
	const mismatches = [];
	const missingInBundle = [];

	for (const slot of Object.values(ANDROID_COLOR_MAPPING)) {
		if (checkedTokens.includes(slot)) continue;
		checkedTokens.push(slot);
		const expectedSet = new Set();
		const darkMap = new Map(lightMap);
		for (const [k, v] of darkOverrides.entries()) darkMap.set(k, v);
		if (lightMap.has(slot)) expectedSet.add(normColorAware(lightMap.get(slot).value, lightMap, "light"));
		if (darkOverrides.has(slot)) expectedSet.add(normColorAware(darkOverrides.get(slot).value, darkMap, "dark"));
		const actualSet = bundleMap.get(slot);
		if (!actualSet) {
			missingInBundle.push(slot);
			continue;
		}
		const normActual = new Set(Array.from(actualSet).map((v) => {
			const c = parseColorLiteral(v);
			return c ? rgbaToArgbHex(c) : norm(v);
		}));
		const missingVals = Array.from(expectedSet).filter((v) => !normActual.has(v));
		if (missingVals.length > 0) {
			// var(...) 引用在源和 bundle 中可能直接同名
			const rawExpected = new Set();
			if (lightMap.has(slot)) rawExpected.add(norm(lightMap.get(slot).value));
			if (darkOverrides.has(slot)) rawExpected.add(norm(darkOverrides.get(slot).value));
			const rawActual = new Set(Array.from(actualSet).map(norm));
			const stillMissing = Array.from(rawExpected).filter((v) => !rawActual.has(v));
			if (stillMissing.length > 0) {
				mismatches.push({
					token: slot,
					expected: Array.from(expectedSet),
					bundle: Array.from(normActual),
				});
			}
		}
	}

	// 检查半径 token 是否一致
	for (const tokenName of Object.values(ANDROID_RADIUS_MAPPING)) {
		checkedTokens.push(tokenName);
		const expected = norm(lightMap.get(tokenName)?.value);
		const actualSet = bundleMap.get(tokenName);
		if (!actualSet) {
			missingInBundle.push(tokenName);
			continue;
		}
		const normActual = new Set(Array.from(actualSet).map(norm));
		if (!normActual.has(expected)) {
			mismatches.push({ token: tokenName, expected: [expected], bundle: Array.from(normActual) });
		}
	}

	const report = {
		target: TARGET,
		bundleVerified: true,
		bundleContainsTokenCount: bundleMap.size,
		checkedTokenCount: checkedTokens.length,
		mismatchCount: mismatches.length,
		missingInBundleCount: missingInBundle.length,
		mismatches,
		missingInBundle,
		status: mismatches.length === 0 ? "pass" : "mismatch",
	};
	const reportPath = join(root, VERIFY_REPORT_REL);
	mkdirSync(dirname(reportPath), { recursive: true });
	writeFileSync(reportPath, JSON.stringify(report, null, 2).replace(/\n/g, "\r\n") + "\r\n", "utf8");
	return report;
}

function validateSnapshotOffline(snapshot) {
	assert.equal(snapshot.schemaVersion, 1, "schemaVersion must be 1");
	assert.equal(snapshot.target?.tag, TARGET.tag, `target.tag must be ${TARGET.tag}`);
	assert.equal(snapshot.target?.commit, TARGET.commit, `target.commit must be ${TARGET.commit}`);
	assert.equal(snapshot.target?.version, TARGET.version, `target.version must be ${TARGET.version}`);
	const { checksums, ...bodyObj } = snapshot;
	const expectedHash = sha256(JSON.stringify(sortKeys(bodyObj)));
	assert.equal(checksums?.canonicalBodySha256, expectedHash, "canonicalBodySha256 mismatch");
	const rawText = JSON.stringify(snapshot);
	assert.doesNotMatch(rawText, /[A-Za-z]:\\\\|\/Users\/|\/home\//, "snapshot must not contain machine paths");
	for (const [slot, rec] of Object.entries(snapshot.androidDesignSystemMapping?.colors || {})) {
		assert.match(rec.argbLight, /^0x[0-9A-F]{8}$/, `invalid argbLight for ${slot}`);
		assert.match(rec.argbDark, /^0x[0-9A-F]{8}$/, `invalid argbDark for ${slot}`);
	}
}

function main() {
	const opts = parseArgs(process.argv.slice(2));
	const hasSource = !opts.offline && existsSync(join(opts.source, "packages/client/ui-theme/src/styles/design-platform.css"));

	if (opts.check) {
		assert.ok(existsSync(SNAPSHOT_PATH), `Missing snapshot: ${SNAPSHOT_REL}`);
		const diskJson = readFileSync(SNAPSHOT_PATH, "utf8");
		const parsed = JSON.parse(diskJson);
		validateSnapshotOffline(parsed);
		const normalizeNewlines = (text) => text.replace(/\r\n/g, "\n");

		if (hasSource) {
			const { snapshot } = extractFromSource(opts.source);
			const renderedJson = JSON.stringify(snapshot, null, 2).replace(/\n/g, "\r\n") + "\r\n";
			assert.equal(normalizeNewlines(diskJson), normalizeNewlines(renderedJson), `${SNAPSHOT_REL} differs from deterministic extraction of ${opts.source}`);
		}
		assert.ok(existsSync(KOTLIN_PATH), `Missing generated Kotlin file: ${KOTLIN_REL}`);
		const diskKt = readFileSync(KOTLIN_PATH, "utf8");
		const renderedKt = renderKotlinTokens(parsed);
		assert.equal(normalizeNewlines(diskKt), normalizeNewlines(renderedKt), `${KOTLIN_REL} differs from ${SNAPSHOT_REL}; regenerate with --write-kotlin`);
		console.log(`ok  ${SNAPSHOT_REL} 与 ${KOTLIN_REL} 校验通过（${hasSource ? "online+source" : "offline"}，${parsed.summary.totalTokens} tokens，${parsed.summary.aliasCount} aliases）`);
		return;
	}

	assert.ok(hasSource, `Official source missing at ${opts.source}`);
	const { snapshot, lightMap, darkOverrides } = extractFromSource(opts.source);
	const renderedJson = JSON.stringify(snapshot, null, 2).replace(/\n/g, "\r\n") + "\r\n";
	mkdirSync(dirname(SNAPSHOT_PATH), { recursive: true });
	writeFileSync(SNAPSHOT_PATH, renderedJson, "utf8");
	console.log(`wrote ${SNAPSHOT_REL} (${snapshot.summary.totalTokens} tokens, ${snapshot.summary.aliasCount} aliases, sha256=${snapshot.checksums.canonicalBodySha256.slice(0, 12)})`);

	if (opts.writeKotlin) {
		const renderedKt = renderKotlinTokens(snapshot);
		mkdirSync(dirname(KOTLIN_PATH), { recursive: true });
		writeFileSync(KOTLIN_PATH, renderedKt, "utf8");
		console.log(`wrote ${KOTLIN_REL}`);
	}

	if (opts.verifyBundle) {
		assert.ok(existsSync(opts.verifyBundle), `Bundle not found: ${opts.verifyBundle}`);
		const report = verifyAgainstBundle(opts.verifyBundle, lightMap, darkOverrides);
		console.log(`verify-bundle: status=${report.status} checked=${report.checkedTokenCount} mismatches=${report.mismatchCount} missing=${report.missingInBundleCount} -> ${VERIFY_REPORT_REL}`);
		if (report.mismatches.length > 0) {
			console.error(JSON.stringify(report.mismatches, null, 2));
			process.exitCode = 1;
		}
	}
}

const isMain = process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1];
if (isMain) {
	main();
}
