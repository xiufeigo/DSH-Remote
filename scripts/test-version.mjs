#!/usr/bin/env node
// node --test scripts/test-version.mjs
// 在独立目录运行 CLI，所有 bump 和 Git 标签均限于临时副本。
import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";

function fixture(t, version = "0.2.2-rc.1.4", dshVersion = version.slice(0, version.lastIndexOf("."))) {
	const cwd = mkdtempSync(join(tmpdir(), "dshr-version-"));
	t.after(() => rmSync(cwd, { recursive: true }));
	for (const dir of ["scripts", "docs", "packages/gateway", "packages/plugin"]) mkdirSync(join(cwd, dir), { recursive: true });
	const script = join(cwd, "scripts/version.mjs");
	const doc = join(cwd, "docs/versioning.md");
	copyFileSync(new URL("./version.mjs", import.meta.url), script);
	copyFileSync(new URL("../docs/versioning.md", import.meta.url), doc);
	const packages = ["package.json", "packages/gateway/package.json", "packages/plugin/package.json"].map((p) => join(cwd, p));
	for (const file of packages) {
		const pkg = file === packages[0] ? { version, dshVersion } : { version };
		writeFileSync(file, JSON.stringify(pkg) + "\r\n");
	}
	const env = { ...process.env, GIT_CONFIG_NOSYSTEM: "1", GIT_CONFIG_GLOBAL: join(cwd, "empty.gitconfig") };
	delete env.GIT_DIR;
	delete env.GIT_WORK_TREE;
	const read = (file) => readFileSync(file, "utf8");
	const snapshot = () => [...packages, doc].map(read);
	const run = (argv) => spawnSync(process.execPath, [script, ...argv], { cwd, env, encoding: "utf8" });
	function ok(...argv) {
		const result = run(argv);
		assert.equal(result.status, 0, result.stderr);
		return result.stdout.trim();
	}
	function reject(reason, ...argv) {
		const before = snapshot();
		const result = run(argv);
		assert.equal(result.status, 1, argv.join(" "));
		assert.match(result.stderr, reason);
		assert.deepEqual(snapshot(), before, `校验失败时写了文件：${argv.join(" ")}`);
	}
	function tags(...versions) {
		const git = (...argv) => execFileSync("git", argv, { cwd, env, input: "fixture", encoding: "utf8" }).trim();
		git("init", "--quiet", "--template=");
		const oid = git("hash-object", "-w", "--stdin");
		for (const v of versions) git("update-ref", `refs/tags/v${v}`, oid);
	}
	return { ok, reject, tags, packages, doc: () => read(doc), check: (...argv) => JSON.parse(ok("check", ...argv)) };
}

test("存量 APK 保留历史 versionCode，当前 RC 可继续递增", (t) => {
	for (const [version, code] of [
		["0.1.1-rc.2.5", 31],
		["0.1.1-rc.2.6", 1010206],
		["0.1.5-rc.1.5", 1050105],
		["0.2.0-rc.2.27", 2000227],
	]) {
		assert.match(fixture(t, version).ok("show"), new RegExp(`versionCode ${code}\\b`));
	}
	const f = fixture(t);
	assert.deepEqual(f.check("--tag", "v0.2.2-rc.1.4"), { version: "0.2.2-rc.1.4", versionCode: 2020104 });
	f.reject(/tag .* 不一致/, "check", "--tag", "v0.2.2-rc.1.5");
	assert.equal(f.ok("next"), "0.2.2-rc.1.5");
	f.ok("bump");
	assert.deepEqual(f.check(), { version: "0.2.2-rc.1.5", versionCode: 2020105 });
	for (const file of f.packages) {
		const text = readFileSync(file, "utf8");
		assert.equal(JSON.parse(text).version, "0.2.2-rc.1.5");
		assert.doesNotMatch(text, /(?<!\r)\n/);
	}
});

test(".99 拒绝进位和虚假的下一版，仍可从最后一个 RC 升到正式版", (t) => {
	const f = fixture(t, "0.2.2-rc.99.98");
	f.ok("bump");
	assert.equal(f.check().versionCode, 2029999);
	assert.match(f.doc(), /\| 下一次发布 \| .*--base/);
	assert.doesNotMatch(f.doc(), /0\.2\.2-rc\.99\.100/);
	f.reject(/\.99.*--base/, "next");
	f.reject(/\.99.*--base/, "bump");
	assert.equal(f.ok("next", "--base", "0.2.2"), "0.2.2.1");
	f.ok("bump", "--base", "0.2.2");
	assert.deepEqual(f.check(), { version: "0.2.2.1", versionCode: 6110201 });
	assert.match(f.doc(), /\| deepseek-harness 基线 \| `0\.2\.2` \|/);
	assert.match(f.doc(), /\| 下一次发布 \| `0\.2\.2\.2` \|/);
	f.reject(/严格递增/, "bump", "--base", "0.2.2-rc.99");
});

test("同一补丁的 alpha、beta、rc、正式版按阶段排序，下一补丁可回到 alpha", (t) => {
	const f = fixture(t, "0.2.3-alpha.99.99");
	let previous = f.check().versionCode;
	for (const base of ["0.2.3-beta.0", "0.2.3-beta.99", "0.2.3-rc.0", "0.2.3-rc.99", "0.2.3", "0.2.4-alpha.0"]) {
		f.ok("bump", "--base", base);
		const { version, versionCode } = f.check();
		assert.equal(version, `${base}.1`);
		assert.ok(versionCode > previous);
		previous = versionCode;
	}
	f.reject(/严格递增/, "bump", "--base", "0.2.3-rc.99");
	f.reject(/基线本来就是/, "bump", "--base", "0.2.4-alpha.0");
});

test("旧基线即使套用新编码得到更大的整数，也不能回退或复用历史发版号", (t) => {
	const f = fixture(t);
	for (const base of ["0.2.1", "0.2.1-rc.99", "0.2.2-beta.99", "0.2.2-rc.0"]) {
		f.reject(/严格递增/, "bump", "--base", base);
	}
	const stale = fixture(t, "0.2.2-rc.1.3");
	stale.reject(/2020104/, "check");
	stale.reject(/2020104/, "bump");
	fixture(t, "0.2.1.1").reject(/2020104/, "check");
});

test("校验所有分支标签，允许重建最高版本，拒绝降级和 bump 撞号", (t) => {
	const f = fixture(t);
	f.tags("0.2.2-rc.1.5", "0.1.1-rc.2.5", "0.2.2-rc.1.4");
	f.reject(/2020105/, "check", "--tag", "v0.2.2-rc.1.4");
	f.reject(/2020105/, "next");
	f.reject(/2020105/, "bump");
	f.ok("bump", "--base", "0.2.2-rc.2");
	f.tags("0.2.2-rc.2.1");
	assert.equal(f.check("--tag", "v0.2.2-rc.2.1").versionCode, 2020201);
});

test("逐段限制、Android 总上限、参数和文件一致性都在写入前校验", (t) => {
	const f = fixture(t);
	for (const base of ["100.0.0", "0.100.0", "0.3.100", "0.3.0-rc.100", "0.03.0", "0.3.0-rc.01"]) {
		f.reject(/<100/, "bump", "--base", base);
	}
	for (const base of ["0.3.0-preview.1", "0.3.0-rc1", "0.3.0-rc.1.2", "0.3.0+meta", ""]) {
		f.reject(/应为/, "bump", "--base", base);
	}
	f.reject(/超出 Android 范围/, "bump", "--base", "7.0.0");
	f.reject(/用法/, "bump", "--base");
	f.reject(/用法/, "bump", "--bsae", "0.3.0");
	fixture(t, "0.3.0.100").reject(/<100/, "bump", "--base", "0.4.0");
	fixture(t, "0.3.0.0").reject(/1\.\.99/, "check");
	fixture(t, "0.2.2-rc.1.4", "0.2.1-rc.1").reject(/基线不一致/, "bump");
	writeFileSync(f.packages[2], '{"version":"0.2.2-rc.1.3"}');
	f.reject(/不一致/, "check");
	f.reject(/不一致/, "bump");
});
