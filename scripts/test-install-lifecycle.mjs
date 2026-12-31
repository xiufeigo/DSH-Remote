#!/usr/bin/env node
// 只在一次性目录里启动安装/卸载 CLI。仓库副本不含 node_modules，也没有可运行的网关。
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import {
	copyFileSync, existsSync, lstatSync, mkdirSync, mkdtempDisposableSync, readFileSync,
	readdirSync, readlinkSync, renameSync, symlinkSync, unlinkSync, writeFileSync,
} from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import test from "node:test";

const plugin = "dsh-remote-plugin";
const scriptDir = resolve(import.meta.dirname, "../packages/plugin/scripts");
const link = (target, path) => symlinkSync(target, path, process.platform === "win32" ? "junction" : "dir");
const text = (file) => readFileSync(file, "utf8");
const put = (file, value) => {
	mkdirSync(dirname(file), { recursive: true });
	writeFileSync(file, value);
};

// lstat + readlink：比较整个假 profile 的内容（含备份、残留、悬空链接），绝不跟随链接。
function snapshot(path) {
	const stat = lstatSync(path, { throwIfNoEntry: false });
	if (!stat) return undefined;
	if (stat.isSymbolicLink()) return ["link", readlinkSync(path)];
	if (stat.isDirectory()) return Object.fromEntries(readdirSync(path).map((name) => [name, snapshot(join(path, name))]));
	return readFileSync(path).toString("base64");
}

function fixture(t) {
	const temp = mkdtempDisposableSync(join(tmpdir(), "dshr-install-"));
	t.after(() => temp.remove());
	const home = join(temp.path, "假 DSH");
	const profiles = join(home, "profiles");
	const repo = join(temp.path, "repo copy");
	const scripts = join(repo, "packages/plugin/scripts");
	mkdirSync(scripts, { recursive: true });
	for (const file of readdirSync(scriptDir).filter((name) => name.endsWith(".mjs"))) {
		copyFileSync(join(scriptDir, file), join(scripts, file));
	}
	put(join(repo, "packages/plugin/package.json"), JSON.stringify({ name: plugin, version: "1.0.0" }));
	put(join(repo, "packages/plugin/lib/index.js"), "");
	put(join(repo, "packages/gateway/src/cli.ts"), "throw Error('not a gateway')");
	const farm = join(profiles, "node_modules/@dsh-remote");
	const profile = (name) => {
		const dir = join(profiles, name);
		return {
			dir, patch: join(dir, "cordis.patch.yml"), marker: join(dir, ".dsh-remote-plugin.json"),
			slot: join(dir, "node_modules", plugin),
		};
	};
	const run = (cmd, args = [], { fail = false, inject = "", dshHome = home } = {}) => {
		const preload = inject ? ["--import", `data:text/javascript,${encodeURIComponent(inject)}`] : [];
		const result = spawnSync(process.execPath, [...preload, join(scripts, `${cmd}.mjs`), ...args], {
			cwd: temp.path,
			encoding: "utf8",
			env: {
				...process.env, DSH_HOME: dshHome, DSH_HOST_VERSION: "mock", HOME: temp.path, USERPROFILE: temp.path,
				XDG_CONFIG_HOME: temp.path, LOCALAPPDATA: temp.path, NODE_OPTIONS: "", NODE_PATH: "",
			},
		});
		assert.ifError(result.error);
		const output = result.stdout + result.stderr;
		assert.equal(result.status, fail ? 1 : 0, `${cmd} ${args.join(" ")}\n${output}`);
		return output;
	};
	const blocked = (cmd, args = [], options = {}) => {
		const before = snapshot(temp.path);
		const output = run(cmd, args, { ...options, fail: true });
		assert.deepEqual(snapshot(temp.path), before, "预检失败时所有目标都应原样保留");
		return output;
	};
	return { home, repo, profiles, farm, profile, run, blocked, root: temp.path };
}

test("空环境 dry-run 不创建目录，默认 web；已有安装优先于后来出现的 desktop", (t) => {
	const f = fixture(t);
	const web = f.profile("web");
	f.run("install", ["--dry-run"]);
	assert.equal(existsSync(f.home), false);
	f.run("install");
	assert.equal(JSON.parse(text(web.marker)).profile, "web");
	mkdirSync(f.profile("desktop").dir);
	unlinkSync(web.slot);
	f.run("install", ["--repair"]);
	assert.ok(lstatSync(web.slot).isSymbolicLink());
	const before = snapshot(f.home);
	for (const cmd of ["install", "uninstall"]) f.run(cmd, ["--dry-run"]);
	assert.deepEqual(snapshot(f.home), before);
	f.run("uninstall");
	assert.equal(existsSync(web.marker), false);
	assert.equal(existsSync(web.slot), false);
	assert.equal(existsSync(join(f.farm, "gateway")), false);
	const after = snapshot(f.home);
	f.run("uninstall");
	assert.deepEqual(snapshot(f.home), after);
});

test("desktop 优先，多安装须指定目标，最后一次卸载才解除共享链接", (t) => {
	const f = fixture(t);
	const desktop = f.profile("desktop");
	mkdirSync(desktop.dir, { recursive: true });
	f.run("install");
	assert.equal(JSON.parse(text(desktop.marker)).profile, "desktop");
	f.run("install", ["--profile", "web"]);
	for (const cmd of ["install", "uninstall"]) assert.match(f.blocked(cmd), /--profile/);
	const shared = snapshot(f.farm);
	f.run("uninstall", ["--profile", "desktop"]);
	assert.deepEqual(snapshot(f.farm), shared);
	assert.ok(existsSync(f.profile("web").slot));
	f.run("uninstall");
	assert.deepEqual(snapshot(f.farm), {});
	assert.ok(existsSync(join(f.repo, "packages/plugin/lib/index.js")));
});

test("无标记旧安装也保留共享引用，嵌套配置和注释中的同名 ID 不计数", (t) => {
	const f = fixture(t);
	const legacy = f.profile("legacy");
	f.run("install", ["--profile", "desktop"]);
	put(legacy.patch, `- insert:\n    - id: ${plugin}\n      name: ${plugin}\n`);
	put(f.profile("other").patch, `# id: ${plugin}\n- insert:\n    - id: other\n      config:\n        id: ${plugin}\n`);
	f.run("uninstall", ["--profile", "desktop"]);
	assert.ok(existsSync(join(f.farm, "plugin")));
	f.run("uninstall");
	assert.deepEqual(snapshot(f.farm), {});
	assert.equal(text(legacy.patch).trim(), "");
});

test("完整 ID、引号、字段顺序、多插件、注释和 CRLF 均按原字节保留", (t) => {
	const f = fixture(t);
	const { patch, dir } = f.profile("desktop");
	const before = [
		"\uFEFF# id: dsh-remote-plugin", "- insert:", "    - id: alpha", "      name: alpha",
		"    # keep me", "    - id: dsh-remote-plugin-extra", "      name: other", "",
	].join("\r\n");
	const after = [
		"    # beta", "    - id: beta # untouched", "      config:", `        id: ${plugin}`,
		"- remove: old", "# tail",
	].join("\r\n");
	const original = before + after;
	put(patch, original);
	f.run("install");
	assert.ok(text(patch).startsWith(original + "\r\n"));
	assert.doesNotMatch(text(patch), /(?<!\r)\n/);
	const backup = readdirSync(dir).find((file) => file.startsWith("cordis.patch.yml.bak-"));
	assert.equal(text(join(dir, backup)), original);
	const mixed = before + `    - name: ${plugin}\r\n      id: '${plugin}' # ours\r\n` + after;
	put(patch, mixed);
	f.run("install", ["--repair"]);
	assert.equal(text(patch), mixed);
	f.run("uninstall");
	assert.equal(text(patch), original);
	f.run("uninstall");
	assert.equal(text(patch), original);
});

test("只删除空 insert 父块，保留相邻注释、相似 ID 和其他操作", (t) => {
	const f = fixture(t);
	const { patch } = f.profile("desktop");
	const prefix = "# header\r\n- insert:\r\n    - id: dsh-remote-plugin-extra\r\n";
	const suffix = "# next\r\n- remove: dsh-remote-plugin\r\n";
	put(patch, prefix + `- insert:\r\n  - id: "${plugin}"\r\n    name: ${plugin}\r\n` + suffix);
	f.run("uninstall");
	assert.equal(text(patch), prefix + suffix);
});

test("已有空列表和文档结束符时，安装在当前文档内且重复运行不复制节点", (t) => {
	const f = fixture(t);
	const { patch } = f.profile("desktop");
	put(patch, "---\r\n# empty\r\n[]\r\n...\r\n");
	f.run("install");
	const expected = `---\r\n# empty\r\n- insert:\r\n    - id: ${plugin}\r\n      name: ${plugin}\r\n...\r\n`;
	assert.equal(text(patch), expected);
	f.run("install");
	assert.equal(text(patch), expected);
	f.run("uninstall");
	assert.equal(text(patch), "---\r\n# empty\r\n...\r\n");
});

test("预检最后一个链接遇到普通目录、普通文件时零修改，用户内容保留", (t) => {
	const f = fixture(t);
	const { slot } = f.profile("web");
	put(join(slot, "user.txt"), "keep");
	for (const cmd of ["install", "uninstall"]) f.blocked(cmd);
	renameSync(slot, `${slot}-saved`);
	put(slot, "manual install");
	f.blocked("install", ["--repair"]);
	f.blocked("uninstall");
});

test("陌生链接与陌生悬空链接不解除，即使已存在安装标记", (t) => {
	const f = fixture(t);
	f.run("install");
	const slot = f.profile("web").slot;
	const other = join(f.root, "someone else", "packages/plugin");
	put(join(other, "user.txt"), "keep");
	unlinkSync(slot);
	link(other, slot);
	for (const dangling of [false, true]) {
		if (dangling) renameSync(other, `${other}-moved`);
		f.blocked("install", ["--repair"]);
		f.blocked("uninstall");
	}
});

test("仓库搬迁后可按原安装标记修复及卸载悬空 junction，不触碰目标", (t) => {
	const f = fixture(t);
	const { slot } = f.profile("web");
	f.run("install");
	const moved = join(f.root, "previous repo");
	const relocate = () => {
		const previous = JSON.parse(text(f.profile("web").marker));
		previous.repoRoot = moved;
		put(f.profile("web").marker, JSON.stringify(previous));
		for (const [key, file] of Object.entries(previous.links)) {
			unlinkSync(file);
			link(join(moved, "packages", key === "farmGateway" ? "gateway" : "plugin"), file);
		}
		assert.equal(existsSync(slot), false);
	};
	relocate();
	f.run("install", ["--repair"]);
	assert.ok(existsSync(slot));
	relocate();
	f.run("uninstall");
	assert.equal(lstatSync(slot, { throwIfNoEntry: false }), undefined);
	assert.deepEqual(snapshot(f.farm), {});
});

test("读取异常、标记损坏、无法解析的 patch 均在任何写入之前中止", (t) => {
	const f = fixture(t);
	f.run("install");
	const { patch, marker, slot } = f.profile("web");
	const savedMarker = text(marker);
	const savedPatch = text(patch);
	for (const [operation, path] of [["readFileSync", patch], ["readlinkSync", slot], ["lstatSync", marker], ["accessSync", marker]]) {
		const inject = `
			import fs from 'node:fs';
			import {syncBuiltinESMExports} from 'node:module';
			const original = fs.${operation};
			fs.${operation} = function(file,...args) {
				if (file === ${JSON.stringify(path)}) throw Object.assign(new Error('mock read failure'), {code:'EACCES'});
				return original(file,...args);
			};
			syncBuiltinESMExports();`;
		for (const cmd of ["install", "uninstall"]) assert.match(f.blocked(cmd, [], { inject }), /mock read failure/);
	}
	for (const [file, value] of [
		[marker, "{"], [marker, "{}"], [marker, savedMarker.replace('"profile": "web"', '"profile": "other"')],
		[patch, "- insert:\n    - id: 'unfinished\n"], [patch, Buffer.from([0xff, 0xfe, 0x00])],
		[patch, `- insert: [{id: ${plugin}}, {id: beta}]\n`],
	]) {
		put(file, value);
		f.blocked("install", ["--repair"]);
		f.blocked("uninstall");
		put(file, file === marker ? savedMarker : savedPatch);
	}
});

test("拒绝越界 profile、错误参数、相对 DSH_HOME 和链接父目录", (t) => {
	const f = fixture(t);
	for (const args of [["--profile"], ["--profile", "../x"], ["--profile", "a\\b"], ["--profile", "node_modules"],
		["--profile", "."], ["--profile", "web", "--profile", "desktop"], ["--dryrun"]]) {
		f.blocked("install", args);
	}
	f.blocked("uninstall", ["--profile", ".."]);
	f.blocked("install", [], { dshHome: "relative" });
	const outside = join(f.root, "outside");
	mkdirSync(outside);
	mkdirSync(f.profiles, { recursive: true });
	link(outside, f.profile("desktop").dir);
	f.blocked("install", ["--profile", "desktop"]);
	f.blocked("uninstall", ["--profile", "desktop"]);
});

test("patch 或标记路径换成链接时，目标和三个安装链接均不改动", (t) => {
	const f = fixture(t);
	f.run("install");
	const { patch, marker } = f.profile("web");
	const external = join(f.root, "outside");
	put(join(external, "note"), "keep");
	for (const file of [patch, marker]) {
		renameSync(file, `${file}.old`);
		link(external, file);
		f.blocked("uninstall");
		f.blocked("install", ["--repair"]);
		unlinkSync(file);
		renameSync(`${file}.old`, file);
	}
});

test("0.4.x profile package.json：写入 bundles/link、清理重复 patch、搬迁修复、阻断陌生依赖并完整卸载", (t) => {
	const f = fixture(t);
	const desktop = f.profile("desktop");
	const manifestPath = join(desktop.dir, "package.json");
	const initialManifest = `${JSON.stringify({
		name: "dsh-profile-desktop",
		private: true,
		dependencies: { "other-plugin": "1.2.3" },
		dsh: { profile: { bundles: ["@deepseek-ai/dsh-base", "other-plugin"] } },
	}, null, 2).replaceAll("\n", "\r\n")}\r\n`;
	const initialPatch = [
		"- insert:",
		"    - id: keep-me",
		"      name: keep-me",
		`    - id: ${plugin}`,
		`      name: ${plugin}`,
		"",
	].join("\r\n");
	put(manifestPath, initialManifest);
	put(desktop.patch, initialPatch);

	// 1. 安装写入 dependencies 与 bundles，同时清理重复 insert
	f.run("install");
	const expectedSpec = `link:${join(f.repo, "packages", "plugin").replaceAll("\\", "/")}`;
	const afterInstall = JSON.parse(text(manifestPath));
	assert.equal(afterInstall.dependencies["other-plugin"], "1.2.3");
	assert.equal(afterInstall.dependencies[plugin], expectedSpec);
	assert.deepEqual(afterInstall.dsh.profile.bundles, ["@deepseek-ai/dsh-base", "other-plugin", plugin]);
	assert.doesNotMatch(text(manifestPath), /(?<!\r)\n/);
	assert.equal(text(desktop.patch), "- insert:\r\n    - id: keep-me\r\n      name: keep-me\r\n");
	assert.ok(readdirSync(desktop.dir).some((file) => file.startsWith("cordis.patch.yml.bak-")));

	// 重复执行保持幂等
	const stableManifest = text(manifestPath);
	const stablePatch = text(desktop.patch);
	const backupCount = readdirSync(desktop.dir).filter((file) => file.startsWith("cordis.patch.yml.bak-")).length;
	f.run("install", ["--repair"]);
	assert.equal(text(manifestPath), stableManifest);
	assert.equal(text(desktop.patch), stablePatch);
	assert.equal(readdirSync(desktop.dir).filter((file) => file.startsWith("cordis.patch.yml.bak-")).length, backupCount);

	// 2. 仓库搬迁后 repair 可依据 marker.repoRoot 一并更新 link 路径与软链
	const moved = join(f.root, "previous repo");
	const movedSpec = `link:${join(moved, "packages", "plugin").replaceAll("\\", "/")}`;
	const previousMarker = JSON.parse(text(desktop.marker));
	previousMarker.repoRoot = moved;
	put(desktop.marker, JSON.stringify(previousMarker));
	put(manifestPath, JSON.stringify({
		...afterInstall,
		dependencies: { ...afterInstall.dependencies, [plugin]: movedSpec },
	}, null, 2));
	for (const [key, file] of Object.entries(previousMarker.links)) {
		unlinkSync(file);
		link(join(moved, "packages", key === "farmGateway" ? "gateway" : "plugin"), file);
	}
	f.run("install", ["--repair"]);
	assert.equal(JSON.parse(text(manifestPath)).dependencies[plugin], expectedSpec);
	assert.ok(existsSync(desktop.slot));

	// 3. 陌生依赖项阻断且零修改
	for (const badSpec of ["1.0.0", `link:${join(f.root, "stranger", "packages", "plugin").replaceAll("\\", "/")}`]) {
		const current = JSON.parse(text(manifestPath));
		put(manifestPath, JSON.stringify({
			...current,
			dependencies: { ...current.dependencies, [plugin]: badSpec },
		}, null, 2));
		assert.match(f.blocked("install", ["--repair"]), /来源不明/);
		assert.match(f.blocked("uninstall"), /来源不明/);
	}

	// 恢复合法依赖后完整卸载，保留用户原有依赖与 bundles
	put(manifestPath, JSON.stringify(afterInstall, null, 2) + "\r\n");
	f.run("uninstall");
	const afterUninstall = JSON.parse(text(manifestPath));
	assert.deepEqual(afterUninstall.dependencies, { "other-plugin": "1.2.3" });
	assert.deepEqual(afterUninstall.dsh.profile.bundles, ["@deepseek-ai/dsh-base", "other-plugin"]);
	assert.equal(existsSync(desktop.marker), false);
	assert.equal(existsSync(desktop.slot), false);
	assert.deepEqual(snapshot(f.farm), {});
});
