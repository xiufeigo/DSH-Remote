#!/usr/bin/env node
/**
 * Gate V0 静态门禁：
 *   1. 硬门禁（零容忍）：扫描 nativeui/ 所有 .kt 文件（排除注释与字符串），禁止任何 Color(...) / Color.<Name> 颜色字面量。
 *   2. 硬门禁（同步校验）：校验 DshOfficial04Tokens.kt 与 design/tokens.official-dsh-0.4.0-rc.1.snapshot.json 逐字节一致。
 *   3. 视觉字面量债务棘轮：统计 fontSize = *.sp、RoundedCornerShape(*.dp)、*.dp；
 *      区分内容渲染白名单与 W2/W3 待迁移业务 UI 债务，默认不允许高于基线上限。
 *      传 --strict-literals 可在 W2/W3 完成后强制清零非白名单债务。
 *
 * 用法：
 *   node scripts/check-native-design-tokens.mjs [--strict-literals] [--report <path>]
 */
import assert from "node:assert/strict";
import { existsSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { renderKotlinTokens } from "./extract-official-04-tokens.mjs";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const NATIVE_DIR = join(root, "android/app/src/main/kotlin/com/xiufeigo/dshremote/nativeui");
const SNAPSHOT_REL = "design/tokens.official-dsh-0.4.0-rc.1.snapshot.json";
const KOTLIN_REL = "android/app/src/main/kotlin/com/xiufeigo/dshremote/designsystem/DshOfficial04Tokens.kt";

// 内容渲染内部排版几何白名单（非业务 chrome，允许保留必要排版数值）
const CONTENT_RENDERER_ALLOWLIST = {
	"NativeTexView.kt": "TeX 公式排版内部度量常量",
	"NativeTexMarkdownView.kt": "TeX 与 Markdown 混排内部度量常量",
};

// W2/W3 待迁移视觉字面量债务棘轮基线（2026-12-29 已清零；只许降不许升）
const DEBT_RATCHET_BASELINE = {
	"NativeHostSettingsScreen.kt": { fontSizeSp: 0, roundedDp: 0, dp: 0 },
	"NativeImageAttachmentView.kt": { fontSizeSp: 0, roundedDp: 0, dp: 0 },
	"NativeMarkdownView.kt": { fontSizeSp: 0, roundedDp: 0, dp: 0 },
	"NativeSessionsScreen.kt": { fontSizeSp: 0, roundedDp: 0, dp: 0 },
	"NativeSettingsScreen.kt": { fontSizeSp: 0, roundedDp: 0, dp: 0 },
	"NativeWorkspaceFilesScreen.kt": { fontSizeSp: 0, roundedDp: 0, dp: 0 },
};

// W4 / Gate V5 调试 chrome 静态禁令（release 不得包含工程状态行与工程按钮文案）
const FORBIDDEN_DEBUG_CHROME = [
	"NATIVE v1",
	"HOST INBOX WRITES",
	"READ ONLY CACHE",
	"HOST-AUTHORIZED",
	"Open Host settings in WebView",
	"Native BFF ·",
];

function parseArgs(argv) {
	const opts = { strictLiterals: false, report: "" };
	for (let i = 0; i < argv.length; i++) {
		if (argv[i] === "--strict-literals") opts.strictLiterals = true;
		else if (argv[i] === "--report" && argv[i + 1]) opts.report = argv[++i];
		else throw new Error(`Unknown argument: ${argv[i]}`);
	}
	return opts;
}

/** 剥离 Kotlin 行注释、块注释与双引号字符串内容，保留换行以维持准确行号。 */
function stripKotlinCommentsAndStrings(src) {
	let out = "";
	for (let i = 0; i < src.length; i++) {
		const ch = src[i];
		const next = src[i + 1];
		if (ch === "/" && next === "/") {
			while (i < src.length && src[i] !== "\n") { out += " "; i += 1; }
			out += "\n";
			continue;
		}
		if (ch === "/" && next === "*") {
			out += "  ";
			i += 2;
			while (i < src.length && !(src[i] === "*" && src[i + 1] === "/")) {
				out += src[i] === "\n" ? "\n" : " ";
				i += 1;
			}
			out += "  ";
			i += 1;
			continue;
		}
		if (ch === '"') {
			out += '"';
			i += 1;
			while (i < src.length && src[i] !== '"') {
				if (src[i] === "\\") { out += "  "; i += 2; continue; }
				out += src[i] === "\n" ? "\n" : " ";
				i += 1;
			}
			out += '"';
			continue;
		}
		out += ch;
	}
	return out;
}

function lineOf(text, index) {
	let line = 1;
	for (let i = 0; i < index; i++) if (text[i] === "\n") line += 1;
	return line;
}

function main() {
	const opts = parseArgs(process.argv.slice(2));

	// 硬门禁 1：快照与 DshOfficial04Tokens.kt 字节同步
	assert.ok(existsSync(join(root, SNAPSHOT_REL)), `Missing ${SNAPSHOT_REL}`);
	assert.ok(existsSync(join(root, KOTLIN_REL)), `Missing ${KOTLIN_REL}`);
	const snapshot = JSON.parse(readFileSync(join(root, SNAPSHOT_REL), "utf8"));
	const expectedKt = renderKotlinTokens(snapshot);
	const actualKt = readFileSync(join(root, KOTLIN_REL), "utf8");
	assert.equal(actualKt, expectedKt, `${KOTLIN_REL} is out of sync with ${SNAPSHOT_REL}`);

	// 硬门禁 2 + 债务统计
	const files = readdirSync(NATIVE_DIR).filter((f) => f.endsWith(".kt")).sort();
	const colorViolations = [];
	const debugChromeViolations = [];
	const ratchetViolations = [];
	const strictViolations = [];
	const fileStats = [];

	const colorCtorRe = /\bColor\s*\(/g;
	const colorConstRe = /\bColor\.(?:Black|White|Red|Green|Blue|Yellow|Cyan|Magenta|Gray|LightGray|DarkGray|Transparent)\b/g;
	const fontSizeSpRe = /fontSize\s*=\s*\d+(?:\.\d+)?\.sp\b/g;
	const roundedDpRe = /RoundedCornerShape\(\s*\d+(?:\.\d+)?\.dp\s*\)/g;
	const dpLiteralRe = /\b\d+(?:\.\d+)?\.dp\b/g;

	let totalFontSizeSp = 0;
	let totalRoundedDp = 0;
	let totalDp = 0;

	for (const file of files) {
		const raw = readFileSync(join(NATIVE_DIR, file), "utf8");
		const code = stripKotlinCommentsAndStrings(raw);

		for (const phrase of FORBIDDEN_DEBUG_CHROME) {
			const idx = raw.indexOf(phrase);
			if (idx >= 0) {
				debugChromeViolations.push({ file, line: lineOf(raw, idx), match: phrase });
			}
		}

		for (const re of [colorCtorRe, colorConstRe]) {
			re.lastIndex = 0;
			let m;
			while ((m = re.exec(code))) {
				colorViolations.push({ file, line: lineOf(code, m.index), match: m[0] });
			}
		}

		const fontSizeSp = (code.match(fontSizeSpRe) || []).length;
		const roundedDp = (code.match(roundedDpRe) || []).length;
		const dp = (code.match(dpLiteralRe) || []).length;
		const allowlisted = Object.prototype.hasOwnProperty.call(CONTENT_RENDERER_ALLOWLIST, file);

		if (fontSizeSp || roundedDp || dp) {
			fileStats.push({
				file,
				allowlisted,
				allowlistReason: allowlisted ? CONTENT_RENDERER_ALLOWLIST[file] : null,
				fontSizeSp,
				roundedDp,
				dp,
			});
		}

		if (!allowlisted) {
			totalFontSizeSp += fontSizeSp;
			totalRoundedDp += roundedDp;
			totalDp += dp;

			if (opts.strictLiterals && (fontSizeSp > 0 || roundedDp > 0 || dp > 0)) {
				strictViolations.push({ file, fontSizeSp, roundedDp, dp });
			}
			const base = DEBT_RATCHET_BASELINE[file] || { fontSizeSp: 0, roundedDp: 0, dp: 0 };
			if (fontSizeSp > base.fontSizeSp || roundedDp > base.roundedDp || dp > base.dp) {
				ratchetViolations.push({ file, actual: { fontSizeSp, roundedDp, dp }, baseline: base });
			}
		}
	}

	const report = {
		snapshotTag: snapshot.target.tag,
		snapshotCommit: snapshot.target.commit,
		kotlinSynced: true,
		scannedFileCount: files.length,
		colorViolationCount: colorViolations.length,
		colorViolations,
		debugChromeViolationCount: debugChromeViolations.length,
		debugChromeViolations,
		allowlist: CONTENT_RENDERER_ALLOWLIST,
		nonAllowlistedDebtTotals: {
			fontSizeSp: totalFontSizeSp,
			roundedDp: totalRoundedDp,
			dp: totalDp,
		},
		ratchetViolations,
		strictViolations,
		files: fileStats,
	};

	if (opts.report) {
		const reportPath = join(root, opts.report);
		mkdirSync(dirname(reportPath), { recursive: true });
		writeFileSync(reportPath, JSON.stringify(report, null, 2).replace(/\n/g, "\r\n") + "\r\n", "utf8");
	}

	if (colorViolations.length > 0) {
		console.error("FAIL: 检测到 nativeui/ 中硬编码颜色字面量（必须改用 DshTheme.colors）：");
		for (const v of colorViolations) console.error(`  ${v.file}:${v.line}  ${v.match}`);
		process.exitCode = 1;
		return;
	}
	if (debugChromeViolations.length > 0) {
		console.error("FAIL: 检测到 nativeui/ 中遗留调试 chrome 文案（W4/V5 禁令）：");
		for (const v of debugChromeViolations) console.error(`  ${v.file}:${v.line}  "${v.match}"`);
		process.exitCode = 1;
		return;
	}
	if (ratchetViolations.length > 0) {
		console.error("FAIL: nativeui/ 视觉字面量债务超过棘轮基线（禁止新增硬编码 sp/dp）：");
		for (const v of ratchetViolations) {
			console.error(`  ${v.file}: actual=${JSON.stringify(v.actual)} baseline=${JSON.stringify(v.baseline)}`);
		}
		process.exitCode = 1;
		return;
	}
	if (opts.strictLiterals && strictViolations.length > 0) {
		console.error("FAIL (--strict-literals): 仍存在未迁移的视觉字面量债务：");
		for (const v of strictViolations) console.error(`  ${v.file}: ${JSON.stringify(v)}`);
		process.exitCode = 1;
		return;
	}

	console.log(`ok  nativeui/ 硬编码颜色字面量=0，DshOfficial04Tokens.kt 同步通过，扫描 ${files.length} 个文件（W2/W3 待迁移债务：fontSize=${totalFontSizeSp}, roundedDp=${totalRoundedDp}, dp=${totalDp}；白名单 ${Object.keys(CONTENT_RENDERER_ALLOWLIST).length} 文件）`);
}

main();
