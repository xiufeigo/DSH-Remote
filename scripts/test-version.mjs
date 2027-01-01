#!/usr/bin/env node
// node --test scripts/test-version.mjs
// 在独立目录运行 CLI，所有 bump 和 Git 标签均限于临时副本。
import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";

function fixture(t, version = "0.4.0-rc.1.1", dshVersion = "0.4.0-rc.1") {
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

test("历史 0.x 与二段式日期版本兼容读取，并单向升级到 2026.1230.1（保留 CRLF）", (t) => {
	for (const [version, dsh, code] of [
		["0.1.1-rc.2.5", "0.1.1-rc.2", 31],
		["0.2.2-rc.1.4", "0.2.2-rc.1", 2020104],
		["0.4.0-rc.1.1", "0.4.0-rc.1", 12060101],
		["20261230.1", "0.4.1-alpha.1", 26123001],
		["20261231.1", "0.4.1-alpha.1", 26123101],
	]) {
		assert.match(fixture(t, version, dsh).ok("show"), new RegExp(`versionCode ${code}\\b`));
	}
	const f = fixture(t);
	assert.deepEqual(f.check("--tag", "v0.4.0-rc.1.1"), { version: "0.4.0-rc.1.1", versionCode: 12060101 });
	f.reject(/tag .* 不一致/, "check", "--tag", "v2026.1230.1");
	assert.equal(f.ok("next", "--date", "20261230", "--dsh", "0.4.1-alpha.1"), "2026.1230.1");
	assert.equal(f.ok("next", "--date", "2026.1230", "--dsh", "0.4.1-alpha.1"), "2026.1230.1");
	f.ok("bump", "--date", "20261230", "--dsh", "0.4.1-alpha.1");
	assert.deepEqual(f.check("--tag", "v2026.1230.1"), { version: "2026.1230.1", versionCode: 26123001 });
	for (const file of f.packages) {
		const text = readFileSync(file, "utf8");
		assert.equal(JSON.parse(text).version, "2026.1230.1");
		assert.doesNotMatch(text, /(?<!\r)\n/);
	}
	assert.equal(JSON.parse(readFileSync(f.packages[0], "utf8")).dshVersion, "0.4.1-alpha.1");
	assert.match(f.doc(), /\| deepseek-harness 基线 \| `0\.4\.1-alpha\.1` \|/);
	assert.match(f.doc(), /\| 当前已发布版本 \| `2026\.1230\.1`（tag `v2026\.1230\.1`） \|/);
	assert.match(f.doc(), /\| 下一次发布 \| 同日再发为 `2026\.1230\.2`/);
});

test("同日递增 .1 -> .2 -> .99，拒绝 .100，跨日自动重置为 .1", (t) => {
	const f = fixture(t, "2026.1230.1", "0.4.1-alpha.1");
	assert.equal(f.ok("next", "--date", "2026.1230"), "2026.1230.2");
	f.ok("bump", "--date", "20261230");
	assert.deepEqual(f.check(), { version: "2026.1230.2", versionCode: 26123002 });
	assert.equal(f.ok("next", "--date", "20261231"), "2026.1231.1");
	f.ok("bump", "--date", "2026.1231");
	assert.deepEqual(f.check(), { version: "2026.1231.1", versionCode: 26123101 });

	const nearCap = fixture(t, "2026.1230.98", "0.4.1-alpha.1");
	nearCap.ok("bump", "--date", "20261230");
	assert.equal(nearCap.check().versionCode, 26123099);
	assert.match(nearCap.doc(), /已到 `\.99`/);
	nearCap.reject(/\.99/, "next", "--date", "20261230");
	nearCap.reject(/\.99/, "bump", "--date", "20261230");
	assert.equal(nearCap.ok("next", "--date", "20261231"), "2026.1231.1");
});

test("二段式当前版本 bump 后只产出三段式，且同日递增发布次数", (t) => {
	const f = fixture(t, "20261231.1", "0.4.1-alpha.1");
	assert.equal(f.ok("next", "--date", "20261231"), "2026.1231.2");
	f.ok("bump", "--date", "2026.1231");
	assert.deepEqual(f.check("--tag", "v2026.1231.2"), { version: "2026.1231.2", versionCode: 26123102 });
});

test("校验所有分支标签，允许重建最高版本，拒绝降级和 bump 撞号", (t) => {
	const f = fixture(t, "2026.1230.1", "0.4.1-alpha.1");
	f.tags("0.1.1-rc.2.5", "0.4.0-rc.1.1", "20261230.1", "20261230.2");
	f.reject(/26123002/, "check", "--tag", "v2026.1230.1");
	f.reject(/26123002/, "next", "--date", "20261230");
	f.reject(/26123002/, "bump", "--date", "20261230");

	const highest = fixture(t, "2026.1230.2", "0.4.1-alpha.1");
	highest.tags("0.4.0-rc.1.1", "20261230.2", "2026.1230.2");
	assert.equal(highest.check("--tag", "v2026.1230.2").versionCode, 26123002);
	highest.reject(/严格递增/, "bump", "--date", "20261229");

	const remapped = fixture(t, "2026.1231.1", "0.4.1-alpha.1");
	remapped.tags("0.4.0-rc.1.1", "20261231.1");
	assert.deepEqual(remapped.check("--tag", "v2026.1231.1"), { version: "2026.1231.1", versionCode: 26123101 });
	assert.equal(remapped.ok("next", "--date", "20261231"), "2026.1231.2");
});

test("1–9 月版本号去掉月日前导零，拒绝 2027.0101.1", (t) => {
	const f = fixture(t, "2026.1231.1", "0.4.1-alpha.1");
	assert.equal(f.ok("next", "--date", "20270101"), "2027.101.1");
	assert.equal(f.ok("next", "--date", "2027.0101"), "2027.101.1");
	assert.equal(f.ok("next", "--date", "2027.101"), "2027.101.1");
	f.ok("bump", "--date", "20270101");
	assert.deepEqual(f.check("--tag", "v2027.101.1"), { version: "2027.101.1", versionCode: 27010101 });
	assert.match(f.ok("show"), /日期 2027\.101\b/);
	assert.equal(f.ok("next", "--date", "20270101"), "2027.101.2");
	assert.equal(f.ok("next", "--date", "20270110"), "2027.110.1");
	assert.equal(f.ok("next", "--date", "20271001"), "2027.1001.1");
	fixture(t, "2027.0101.1", "0.4.1-alpha.1").reject(/前导零|应为/, "check");
});

test("严格校验日期合法性、发布次数、参数和文件一致性", (t) => {
	const f = fixture(t, "2026.1230.1", "0.4.1-alpha.1");
	for (const badDate of ["20260229", "20260230", "20261301", "20260010", "20261200", "2026123", "20251231", "2026.0229", "2026.12", "2026.32", ""]) {
		f.reject(/应为|无效日期|年份/, "bump", "--date", badDate);
	}
	f.reject(/用法/, "bump", "--base", "0.4.1");
	f.reject(/用法/, "bump", "--date");
	f.reject(/用法/, "bump", "--dte", "20261231");
	f.reject(/dshVersion/, "bump", "--date", "20261231", "--dsh", "bad-ver");
	fixture(t, "2026.1230.0", "0.4.1-alpha.1").reject(/1\.\.99/, "check");
	fixture(t, "2026.1230.01", "0.4.1-alpha.1").reject(/前导零/, "check");
	fixture(t, "2026.1230.100", "0.4.1-alpha.1").reject(/<100/, "check");
	fixture(t, "20261230.0", "0.4.1-alpha.1").reject(/1\.\.99/, "check");
	fixture(t, "0.4.0-rc.1.1", "0.3.0-rc.1").reject(/基线不一致/, "bump");
	writeFileSync(f.packages[2], '{"version":"2026.1230.2"}');
	f.reject(/不一致/, "check");
	f.reject(/不一致/, "bump");
});
