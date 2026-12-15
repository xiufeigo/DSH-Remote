#!/usr/bin/env node
// DSH-Remote 版本号工具。规则详见 docs/versioning.md。
//   show                             显示当前版本、基线、发版号、APK versionCode
//   check [--tag v<完整版本号>]       校验待构建版本，输出 APK 版本 JSON
//   next [--base 0.2.3-rc.1]         只打印下一个版本号，不改文件
//   bump [--base 0.2.3-rc.1]         递增发版号，切换基线时从 1 开始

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

// 仅接收可无歧义排序的上游阶段。所有段都用规范十进制，拒绝 01 等同码别名。
const VERSION_RE = /^(\d+)\.(\d+)\.(\d+)(?:-(alpha|beta|rc)\.(\d+))?\.(\d+)$/;
const STAGE = { alpha: 0, beta: 100, rc: 200, stable: 300 };

function parseVersion(version) {
	const m = typeof version === "string" && VERSION_RE.exec(version);
	if (!m) throw new Error(`版本 "${version}" 应为 M.m.p[-alpha.N|-beta.N|-rc.N].发版号`);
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
	// 每个 M.m.p 分配 301 个阶段，末位为发版号。order 也用于跨新旧编码比较基线。
	const order = (core * 301 + stage) * 100 + release;
	let versionCode = order;
	// 存量 APK 全是 RC。保留至 0.2.2 的 RC 编码，使当前基线能继续逐次 +1。
	if (core <= 202 && channel === "rc") versionCode = (core * 100 + Number(serial)) * 100 + release;
	if (version === "0.1.1-rc.2.5") versionCode = 31; // 最早的 Manifest 写死为 31
	if (versionCode >= 2_100_000_000) throw new Error(`版本 "${version}" 的 versionCode ${versionCode} 超出 Android 范围`);
	return { version, dshVersion, release, order, versionCode };
}

function requireUpgrade(candidate, previous) {
	// 旧基线的正式版按新编码计算时也可能比已发布 RC 的 code 大，须同时检查两者。
	if (candidate.order <= previous.order || candidate.versionCode <= previous.versionCode) {
		throw new Error(`版本与 versionCode 必须严格递增，无法从 ${previous.version} (${previous.versionCode}) 升级到 ${candidate.version} (${candidate.versionCode})`);
	}
}

function checkHistory(candidate, allowRebuild) {
	// 没有 .git 的源码包、缺少标签的浅克隆也不能低于迁移时已发布的最高值。
	const versions = new Set(["0.2.2-rc.1.4"]);
	if (existsSync(path.join(root, ".git"))) {
		const tags = execFileSync("git", ["tag", "--list", "v[0-9]*"], { cwd: root, encoding: "utf8" });
		for (const tag of tags.split(/\r?\n/)) {
			if (tag) versions.add(tag.slice(1));
		}
	}
	for (const version of versions) {
		// 构建可重打最高版本（包括触发 release 的标签本身），bump 不得复用已有号。
		if (allowRebuild && version === candidate.version) continue;
		requireUpgrade(candidate, parseVersion(version));
	}
}

function readState() {
	// 写入前一次解析三个文件，避免副本损坏时只更新了根版本。
	const files = pkgFiles.map((file) => {
		const text = readFileSync(file, "utf8");
		return { file, pkg: JSON.parse(text), eol: text.includes("\r\n") ? "\r\n" : "\n" };
	});
	const { version, dshVersion } = files[0].pkg;
	const current = parseVersion(version);
	// 兼容没有 dshVersion 的旧文件，显式声明时必须与完整版本精确匹配。
	if (dshVersion !== undefined && dshVersion !== current.dshVersion) {
		throw new Error(`dshVersion "${dshVersion}" 与 version "${version}" 的基线不一致`);
	}
	for (const { file, pkg } of files.slice(1)) {
		if (pkg.version !== version) throw new Error(`${path.relative(root, file)} 的版本与根版本 ${version} 不一致`);
	}
	return { files, current };
}

function writeAll(files, { version, dshVersion }) {
	for (const { file, pkg, eol } of files) {
		pkg.version = version;
		if (file === pkgFiles[0]) pkg.dshVersion = dshVersion;
		writeFileSync(file, JSON.stringify(pkg, null, 2).replaceAll("\n", eol) + eol);
	}
}

// OPS-07：bump 后自动同步 docs/versioning.md「当前状态」快照表，
// 避免状态表与根 package.json 漂移。定位不到对应行时降级为手动义务提示。
const VERSIONING_DOC = path.join(root, "docs", "versioning.md");

function syncVersioningDoc({ version, dshVersion, release }) {
	let text;
	try {
		text = readFileSync(VERSIONING_DOC, "utf8");
	} catch {
		console.warn(`⚠ 无法读取 ${path.relative(root, VERSIONING_DOC)}，跳过状态表自动同步`);
		return;
	}
	// 注意：行尾用 [ \t]* 而非 \s*——\s 会吞掉换行，空行相邻时会破坏文档结构
	const rows = [
		{
			label: "deepseek-harness 基线",
			re: /^\|[ \t]*deepseek-harness 基线[ \t]*\|.*\|[ \t]*$/m,
			to: `| deepseek-harness 基线 | \`${dshVersion}\` |`,
		},
		{
			label: "当前已发布版本",
			re: /^\|[ \t]*当前已发布版本[ \t]*\|.*\|[ \t]*$/m,
			to: `| 当前已发布版本 | \`${version}\`（tag \`v${version}\`） |`,
		},
		{
			label: "下一次发布",
			re: /^\|[ \t]*下一次发布[ \t]*\|.*\|[ \t]*$/m,
			to: release === 99
				? "| 下一次发布 | 发版号已到 `.99`，请用 `--base` 切换到更新的基线 |"
				: `| 下一次发布 | \`${dshVersion}.${release + 1}\` |`,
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
	const { files, current } = readState();
	const usage = "用法：show / check [--tag v<版本号>] / next 或 bump [--base <基线>]";
	switch (cmd) {
		case "show": {
			if (rest.length) throw new Error(usage);
			console.log(`${current.version}  （harness 基线 ${current.dshVersion}，发版号 ${current.release}，versionCode ${current.versionCode}）`);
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
			if (rest.length && (rest.length !== 2 || rest[0] !== "--base")) throw new Error(usage);
			const base = rest[1];
			if (base === current.dshVersion) throw new Error(`基线本来就是 ${base}，直接递增发版号即可`);
			if (base === undefined && current.release === 99) {
				throw new Error("当前基线的发版号已到 .99，请用 --base 切换到更新的基线");
			}
			const next = parseVersion(base === undefined ? `${current.dshVersion}.${current.release + 1}` : `${base}.1`);
			requireUpgrade(next, current);
			checkHistory(next, false);
			if (cmd === "next") {
				console.log(next.version);
				break;
			}
			writeAll(files, next);
			console.log(`✓ ${current.version} → ${next.version}（versionCode ${current.versionCode} → ${next.versionCode}）`);
			for (const f of pkgFiles) console.log(`  已更新 ${path.relative(root, f)}`);
			syncVersioningDoc(next);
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
