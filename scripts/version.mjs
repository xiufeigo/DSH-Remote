#!/usr/bin/env node
// DSH-Remote 版本号工具。规则详见 docs/versioning.md。
//   show                                   显示当前版本、日期/旧基线、发布次数、APK versionCode、harness 基线
//   check [--tag v<完整版本号>]             校验待构建版本，输出 APK 版本 JSON
//   next [--date YYYYMMDD|YYYY.MMDD] [--dsh <基线>]  只打印下一个版本号，不改文件
//   bump [--date YYYYMMDD|YYYY.MMDD] [--dsh <基线>]  递增当日发布次数或跨日重置为 .1，可选同步 harness 基线

import { execFileSync } from "node:child_process";
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const pkgFiles = [
	path.join(root, "package.json"),
	path.join(root, "packages", "gateway", "package.json"),
	path.join(root, "packages", "plugin", "package.json"),
];

// 新版本格式：{YYYY}.{月日}.{发布次数}。月日不带前导零，1–9 月为 3 位（如 2027.101.1），
// 10–12 月为 4 位（如 2026.1231.1）。带前导零的 2027.0101.1 不是合法 semver。
const SEMVER_DATE_VERSION_RE = /^(\d{4})\.(\d{3,4})\.(\d+)$/;
// 仅用于读取上一轮二段式日期版本（如 20261231.1）。
const LEGACY_DATE_VERSION_RE = /^(\d{8})\.(\d+)$/;
// 仅用于读取迁移前的历史标签/基线（0.x.y[-alpha|-beta|-rc.N].R）。
const LEGACY_VERSION_RE = /^(\d+)\.(\d+)\.(\d+)(?:-(alpha|beta|rc)\.(\d+))?\.(\d+)$/;
const DSH_BASELINE_RE = /^\d+\.\d+\.\d+(?:-(?:alpha|beta|rc)\.\d+)?$/;
const STAGE = { alpha: 0, beta: 100, rc: 200, stable: 300 };
const CURRENT_FORMAT_HINT = "YYYY.月日.发布次数（如 2026.1231.1、2027.101.1）";

function todayDateString() {
	return new Intl.DateTimeFormat("en-CA", {
		timeZone: "Asia/Shanghai",
		year: "numeric",
		month: "2-digit",
		day: "2-digit",
	})
		.format(new Date())
		.replaceAll("-", "");
}

function monthDaySegment(datePart) {
	return String(Number(datePart.slice(4, 8)));
}

function formatDateVersion(datePart, release) {
	return `${datePart.slice(0, 4)}.${monthDaySegment(datePart)}.${release}`;
}

function expandMonthDay(version, segment) {
	if (segment.length > 1 && segment.startsWith("0")) {
		throw new Error(`版本 "${version}" 的月日不能带前导零（收到 "${segment}"）`);
	}
	let mm;
	let dd;
	if (segment.length === 3) {
		mm = Number(segment.slice(0, 1));
		dd = Number(segment.slice(1));
	} else if (segment.length === 4) {
		mm = Number(segment.slice(0, 2));
		dd = Number(segment.slice(2));
	} else {
		throw new Error(`版本 "${version}" 应为 ${CURRENT_FORMAT_HINT}`);
	}
	return `${String(mm).padStart(2, "0")}${String(dd).padStart(2, "0")}`;
}

function normalizeDateInput(raw) {
	if (typeof raw !== "string" || raw.length === 0) {
		throw new Error(`日期 "${raw}" 应为 YYYYMMDD 或 YYYY.MMDD`);
	}
	if (/^\d{8}$/.test(raw)) return raw;
	const padded = /^(\d{4})\.(\d{4})$/.exec(raw);
	if (padded) return `${padded[1]}${padded[2]}`;
	const unpadded = /^(\d{4})\.(\d{3})$/.exec(raw);
	if (unpadded) return `${unpadded[1]}${expandMonthDay(raw, unpadded[2])}`;
	throw new Error(`日期 "${raw}" 应为 YYYYMMDD 或 YYYY.MMDD`);
}

function parseReleaseCount(version, count) {
	if (count.length > 2 || (count.length > 1 && count.startsWith("0"))) {
		throw new Error(`版本 "${version}" 的发布次数须 <100 且不带前导零（收到 "${count}"）`);
	}
	const release = Number(count);
	if (!release) throw new Error(`版本 "${version}" 的发布次数必须在 1..99 之间`);
	return release;
}

function parseCalendarDate(version, datePart) {
	const yyyy = Number(datePart.slice(0, 4));
	const mm = Number(datePart.slice(4, 6));
	const dd = Number(datePart.slice(6, 8));
	if (yyyy < 2026 || yyyy > 4099) {
		throw new Error(`版本 "${version}" 的年份必须在 2026..4099 之间（收到 ${yyyy}）`);
	}
	const dt = new Date(Date.UTC(yyyy, mm - 1, dd));
	if (dt.getUTCFullYear() !== yyyy || dt.getUTCMonth() + 1 !== mm || dt.getUTCDate() !== dd) {
		throw new Error(`版本 "${version}" 包含无效日期 "${datePart}"`);
	}
	return { yyyy, mm, dd };
}

function dateVersionCode(yyyy, mm, dd, release, version) {
	const versionCode = (yyyy - 2000) * 1_000_000 + mm * 10_000 + dd * 100 + release;
	if (versionCode >= 2_100_000_000) {
		throw new Error(`版本 "${version}" 的 versionCode ${versionCode} 超出 Android 范围`);
	}
	return versionCode;
}

function parseSemverDateVersion(version) {
	const m = typeof version === "string" && SEMVER_DATE_VERSION_RE.exec(version);
	if (!m) throw new Error(`版本 "${version}" 应为 ${CURRENT_FORMAT_HINT}`);
	const [, year, monthDay, count] = m;
	const datePart = `${year}${expandMonthDay(version, monthDay)}`;
	const { yyyy, mm, dd } = parseCalendarDate(version, datePart);
	const release = parseReleaseCount(version, count);
	if (formatDateVersion(datePart, release) !== version) {
		throw new Error(`版本 "${version}" 应为 ${CURRENT_FORMAT_HINT}`);
	}
	const versionCode = dateVersionCode(yyyy, mm, dd, release, version);
	const order = 1_000_000_000 + versionCode;
	return { era: 2, version, datePart, release, order, versionCode };
}

function parseLegacyDateVersion(version) {
	const m = typeof version === "string" && LEGACY_DATE_VERSION_RE.exec(version);
	if (!m) throw new Error(`版本 "${version}" 应为 ${CURRENT_FORMAT_HINT}`);
	const [, datePart, count] = m;
	const { yyyy, mm, dd } = parseCalendarDate(version, datePart);
	const release = parseReleaseCount(version, count);
	const versionCode = dateVersionCode(yyyy, mm, dd, release, version);
	const order = 1_000_000_000 + versionCode;
	return { era: 1, version, datePart, release, order, versionCode };
}

function parseLegacyVersion(version) {
	const m = typeof version === "string" && LEGACY_VERSION_RE.exec(version);
	if (!m) throw new Error(`版本 "${version}" 应为 ${CURRENT_FORMAT_HINT}`);
	const [, major, minor, patch, channel = "stable", serial = "0", count] = m;
	for (const part of [major, minor, patch, serial, count]) {
		if (part.length > 2 || (part.length > 1 && part.startsWith("0"))) {
			throw new Error(`版本 "${version}" 各数字段须 <100 且不带前导零（收到 "${part}"）`);
		}
	}
	const release = Number(count);
	if (!release) throw new Error(`版本 "${version}" 的发版号必须在 1..99 之间`);
	const dshVersion = version.slice(0, version.lastIndexOf("."));
	const core = (Number(major) * 100 + Number(minor)) * 100 + Number(patch);
	const stage = STAGE[channel] + Number(serial);
	const order = (core * 301 + stage) * 100 + release;
	let versionCode = order;
	if (core <= 202 && channel === "rc") versionCode = (core * 100 + Number(serial)) * 100 + release;
	if (version === "0.1.1-rc.2.5") versionCode = 31;
	if (versionCode >= 2_100_000_000) {
		throw new Error(`版本 "${version}" 的 versionCode ${versionCode} 超出 Android 范围`);
	}
	return { era: 0, version, dshVersion, release, order, versionCode };
}

function isDateEra(parsed) {
	return parsed.era === 1 || parsed.era === 2;
}

function sameLogicalDateVersion(a, b) {
	return isDateEra(a) && isDateEra(b) && a.datePart === b.datePart && a.release === b.release;
}

function parseVersion(version, { allowLegacy = true } = {}) {
	if (typeof version === "string" && SEMVER_DATE_VERSION_RE.test(version)) {
		return parseSemverDateVersion(version);
	}
	if (typeof version === "string" && LEGACY_DATE_VERSION_RE.test(version)) {
		if (!allowLegacy) {
			throw new Error(`版本 "${version}" 应为 ${CURRENT_FORMAT_HINT}`);
		}
		return parseLegacyDateVersion(version);
	}
	if (!allowLegacy) {
		throw new Error(`版本 "${version}" 应为 ${CURRENT_FORMAT_HINT}`);
	}
	return parseLegacyVersion(version);
}

function requireUpgrade(candidate, previous) {
	if (candidate.era < previous.era || candidate.order <= previous.order || candidate.versionCode <= previous.versionCode) {
		throw new Error(`版本与 versionCode 必须严格递增，无法从 ${previous.version} (${previous.versionCode}) 升级到 ${candidate.version} (${candidate.versionCode})`);
	}
}

function checkHistory(candidate, allowRebuild) {
	// 没有 .git 的源码包、缺少标签的浅克隆也不能低于迁移前已发布的基线值。
	const versions = new Set(["0.2.2-rc.1.4"]);
	if (existsSync(path.join(root, ".git"))) {
		const tags = execFileSync("git", ["tag", "--list", "v[0-9]*"], { cwd: root, encoding: "utf8" });
		for (const tag of tags.split(/\r?\n/)) {
			if (tag) versions.add(tag.slice(1));
		}
	}
	for (const version of versions) {
		const previous = parseVersion(version, { allowLegacy: true });
		if (allowRebuild && (version === candidate.version || sameLogicalDateVersion(candidate, previous))) continue;
		requireUpgrade(candidate, previous);
	}
}

function readState() {
	// 写入前一次解析三个文件，避免副本损坏时只更新了根版本。
	const files = pkgFiles.map((file) => {
		const text = readFileSync(file, "utf8");
		return { file, pkg: JSON.parse(text), eol: text.includes("\r\n") ? "\r\n" : "\n" };
	});
	const { version, dshVersion } = files[0].pkg;
	const current = parseVersion(version, { allowLegacy: true });
	if (dshVersion !== undefined && !DSH_BASELINE_RE.test(dshVersion)) {
		throw new Error(`dshVersion "${dshVersion}" 格式无效，应为 M.m.p[-alpha.N|-beta.N|-rc.N]`);
	}
	if (current.era === 0 && dshVersion !== undefined && dshVersion !== current.dshVersion) {
		throw new Error(`dshVersion "${dshVersion}" 与旧版本 "${version}" 的基线不一致`);
	}
	for (const { file, pkg } of files.slice(1)) {
		if (pkg.version !== version) throw new Error(`${path.relative(root, file)} 的版本与根版本 ${version} 不一致`);
	}
	return { files, current, dshVersion };
}

function writeAll(files, { version }, nextDshVersion) {
	for (const { file, pkg, eol } of files) {
		pkg.version = version;
		if (file === pkgFiles[0] && nextDshVersion !== undefined) pkg.dshVersion = nextDshVersion;
		writeFileSync(file, JSON.stringify(pkg, null, 2).replaceAll("\n", eol) + eol);
	}
}

function parseNextBumpArgs(args, usage) {
	let date;
	let dsh;
	for (let i = 0; i < args.length; i += 1) {
		const flag = args[i];
		const value = args[i + 1];
		if (flag === "--date" && value !== undefined && date === undefined) {
			date = value;
			i += 1;
		} else if (flag === "--dsh" && value !== undefined && dsh === undefined) {
			dsh = value;
			i += 1;
		} else {
			throw new Error(usage);
		}
	}
	return { date, dsh };
}

const VERSIONING_DOC = path.join(root, "docs", "versioning.md");

function syncVersioningDoc(next, nextDshVersion) {
	let text;
	try {
		text = readFileSync(VERSIONING_DOC, "utf8");
	} catch {
		console.warn(`⚠ 无法读取 ${path.relative(root, VERSIONING_DOC)}，跳过状态表自动同步`);
		return;
	}
	const rows = [
		{
			label: "deepseek-harness 基线",
			re: /^\|[ \t]*deepseek-harness 基线[ \t]*\|.*\|[ \t]*$/m,
			to: `| deepseek-harness 基线 | \`${nextDshVersion}\` |`,
		},
		{
			label: "当前已发布版本",
			re: /^\|[ \t]*当前已发布版本[ \t]*\|.*\|[ \t]*$/m,
			to: `| 当前已发布版本 | \`${next.version}\`（tag \`v${next.version}\`） |`,
		},
		{
			label: "下一次发布",
			re: /^\|[ \t]*下一次发布[ \t]*\|.*\|[ \t]*$/m,
			to: next.release === 99
				? "| 下一次发布 | 当日发布次数已到 `.99`，下次发布从次日 `.1` 开始 |"
				: `| 下一次发布 | 同日再发为 \`${formatDateVersion(next.datePart, next.release + 1)}\`，跨日则为 \`<新年.月日>.1\` |`,
		},
	];
	let updated = text;
	for (const row of rows) {
		if (!row.re.test(updated)) {
			console.warn(`⚠ docs/versioning.md 未找到「${row.label}」行，请手动更新当前状态表`);
			continue;
		}
		updated = updated.replace(row.re, row.to);
	}
	if (updated !== text) {
		writeFileSync(VERSIONING_DOC, updated);
		console.log(`  已同步 ${path.relative(root, VERSIONING_DOC)} 当前状态表`);
	}
}

function main([cmd = "show", ...rest]) {
	const { files, current, dshVersion } = readState();
	const usage = "用法：show / check [--tag v<版本号>] / next 或 bump [--date YYYYMMDD|YYYY.MMDD] [--dsh <基线>]";
	switch (cmd) {
		case "show": {
			if (rest.length) throw new Error(usage);
			const origin = isDateEra(current)
				? `日期 ${current.datePart.slice(0, 4)}.${monthDaySegment(current.datePart)}`
				: `旧基线 ${current.dshVersion}`;
			console.log(`${current.version}  （${origin}，发布次数 ${current.release}，versionCode ${current.versionCode}，harness 基线 ${dshVersion ?? "-"}）`);
			break;
		}
		case "check": {
			if (rest.length && (rest.length !== 2 || rest[0] !== "--tag")) throw new Error(usage);
			const { version, versionCode } = current;
			if (rest.length && rest[1] !== `v${version}`) throw new Error(`tag ${rest[1]} 与 package.json 版本 v${version} 不一致`);
			checkHistory(current, true);
			console.log(JSON.stringify({ version, versionCode }));
			break;
		}
		case "next":
		case "bump": {
			const opts = parseNextBumpArgs(rest, usage);
			const targetDate = normalizeDateInput(opts.date ?? todayDateString());
			// 先校验日期格式与合法日历日期
			parseVersion(formatDateVersion(targetDate, 1), { allowLegacy: false });
			const candidateStr = isDateEra(current) && current.datePart === targetDate
				? (() => {
					if (current.release >= 99) {
						throw new Error(`当日 (${targetDate.slice(0, 4)}.${monthDaySegment(targetDate)}) 发布次数已到 .99 上限，请等待次日或通过 --date 指定新日期`);
					}
					return formatDateVersion(targetDate, current.release + 1);
				})()
				: formatDateVersion(targetDate, 1);
			const nextDshVersion = opts.dsh ?? dshVersion ?? "0.4.1-alpha.1";
			if (!DSH_BASELINE_RE.test(nextDshVersion)) {
				throw new Error(`dshVersion "${nextDshVersion}" 格式无效，应为 M.m.p[-alpha.N|-beta.N|-rc.N]`);
			}
			const next = parseVersion(candidateStr, { allowLegacy: false });
			requireUpgrade(next, current);
			checkHistory(next, false);
			if (cmd === "next") {
				console.log(next.version);
				break;
			}
			writeAll(files, next, nextDshVersion);
			console.log(`✓ ${current.version} → ${next.version}（versionCode ${current.versionCode} → ${next.versionCode}，harness 基线 ${nextDshVersion}）`);
			for (const f of pkgFiles) console.log(`  已更新 ${path.relative(root, f)}`);
			syncVersioningDoc(next, nextDshVersion);
			const tag = `v${next.version}`;
			console.log(`
下一步发布：
  git add -A && git commit -m "release: ${tag}"
  git tag ${tag}
  git push && git push origin ${tag}
推送 tag 后 CI 会校验一致性并自动打包发布 GitHub Release。`);
			break;
		}
		default:
			throw new Error(usage);
	}
}

try {
	main(process.argv.slice(2));
} catch (err) {
	console.error(`✗ ${err.message}`);
	process.exitCode = 1;
}
