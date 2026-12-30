import { randomUUID } from "node:crypto";
import {
	accessSync, constants, copyFileSync, lstatSync, mkdirSync, readFileSync, readdirSync,
	readlinkSync, renameSync, symlinkSync, unlinkSync, writeFileSync,
} from "node:fs";
import { homedir } from "node:os";
import { dirname, isAbsolute, join, parse, relative, resolve } from "node:path";
import { inspectPatch } from "./cordis-patch.mjs";

const REPO = resolve(import.meta.dirname, "../../..");
const PLUGIN = "dsh-remote-plugin";
const PACKAGES = { farmGateway: "gateway", farmPlugin: "plugin", profilePlugin: "plugin" };
const samePath = (left, right) => relative(left, right) === "";
const recordedPath = (path) => typeof path === "string" && isAbsolute(path)
	&& !path.split(/[/\\]/).includes("..") && resolve(path) !== parse(resolve(path)).root;

function checkProfile(name) {
	if (!name || !/^[\p{L}\p{N}_][\p{L}\p{N}_.-]*$/u.test(name) || name.endsWith(".")
		|| /^(?:node_modules|con|prn|aux|nul|com\d|lpt\d)(?:\.|$)/i.test(name)) {
		throw new Error(`无效的 --profile 参数：${name ?? "缺少名称"}`);
	}
	return name;
}

function options(action) {
	const args = process.argv.slice(2);
	let profile;
	let dry = false;
	let repair = false;
	for (let i = 0; i < args.length; i += 1) {
		const arg = args[i];
		if (arg === "--dry-run") dry = true;
		else if (action === "install" && arg === "--repair") repair = true;
		else if (arg === "--profile" && !profile) profile = checkProfile(args[++i]);
		else throw new Error(`未知或重复的参数：${arg}`);
	}
	const raw = process.env.DSH_HOME ?? join(homedir(), ".dsh");
	if (!recordedPath(raw)) {
		throw new Error("DSH_HOME 必须为指向 DSH 数据目录的绝对路径，不能是根目录");
	}
	return { profile, dry, repair, home: resolve(raw) };
}

// 只有 lstat 的 ENOENT 意味着缺失。不能用 existsSync 忽略权限错误或漏掉悬空链接。
function inspect(path) {
	try {
		return lstatSync(path);
	} catch (error) {
		if (error.code === "ENOENT") return undefined;
		throw error;
	}
}

function directory(path) {
	const stat = inspect(path);
	if (stat && !stat.isDirectory()) throw new Error(`预期普通目录，拒绝通过链接或文件访问：${path}`);
	return !!stat;
}

function readText(path) {
	const stat = inspect(path);
	if (!stat) return undefined;
	if (!stat.isFile() || stat.nlink !== 1) throw new Error(`拒绝修改非常规文件或链接：${path}`);
	return new TextDecoder("utf-8", { fatal: true, ignoreBOM: true }).decode(readFileSync(path));
}

function readMarker(raw, profile, patch, links) {
	if (raw === undefined) return undefined;
	let marker;
	try {
		marker = JSON.parse(raw);
	} catch {
		throw new Error(`profile ${profile} 的 .dsh-remote-plugin.json 损坏`);
	}
	if (marker?.plugin !== PLUGIN || marker.profile !== profile || !recordedPath(marker.repoRoot)
		|| !recordedPath(marker.patchPath) || !samePath(marker.patchPath, patch)
		|| !Object.keys(links).every((key) => recordedPath(marker.links?.[key]) && samePath(marker.links[key], links[key]))) {
		throw new Error(`安装标记与 profile ${profile} 不符，请检查 .dsh-remote-plugin.json`);
	}
	return marker;
}

function inspectBundleManifest(dir, name, marker) {
	const manifestPath = join(dir, "package.json");
	const manifestText = readText(manifestPath);
	if (manifestText === undefined) return undefined;
	const bom = manifestText.startsWith("\uFEFF") ? "\uFEFF" : "";
	let manifest;
	try {
		manifest = JSON.parse(manifestText.slice(bom.length));
	} catch {
		throw new Error(`profile ${name} 的 package.json 损坏`);
	}
	if (manifest === null || typeof manifest !== "object" || Array.isArray(manifest)) {
		throw new Error(`profile ${name} 的 package.json 损坏`);
	}
	const bundles = manifest.dsh?.profile?.bundles;
	if (!Array.isArray(bundles)) return undefined;
	if (manifest.dependencies !== undefined
		&& (manifest.dependencies === null || typeof manifest.dependencies !== "object" || Array.isArray(manifest.dependencies))) {
		throw new Error(`profile ${name} 的 package.json 损坏`);
	}
	const targetDir = join(REPO, "packages", "plugin");
	const targetSpec = `link:${targetDir.replaceAll("\\", "/")}`;
	const hasDep = manifest.dependencies !== undefined && Object.hasOwn(manifest.dependencies, PLUGIN);
	if (hasDep) {
		const existingSpec = manifest.dependencies[PLUGIN];
		if (existingSpec !== targetSpec) {
			const previousDir = marker?.repoRoot && join(marker.repoRoot, "packages", "plugin");
			const existingDir = typeof existingSpec === "string" && existingSpec.startsWith("link:")
				? resolve(dir, existingSpec.slice(5))
				: undefined;
			const owned = existingDir !== undefined
				&& (samePath(existingDir, targetDir) || (previousDir && samePath(existingDir, previousDir)));
			if (!owned) {
				throw new Error(`来源不明的 package.json 依赖项，已保留：${manifestPath} → ${String(existingSpec)}`);
			}
		}
	}
	const body = manifestText.slice(bom.length);
	const eol = body.match(/\r?\n/)?.[0] ?? "\n";
	const indentMatch = body.match(/\r?\n([ \t]+)"/);
	const indent = indentMatch ? (indentMatch[1].startsWith("\t") ? "\t" : indentMatch[1].length) : 2;
	const trailingNewline = body.endsWith("\n") ? eol : "";
	const format = (value) => `${bom}${JSON.stringify(value, null, indent).replaceAll("\n", eol)}${trailingNewline}`;

	const hasBundle = bundles.includes(PLUGIN);
	const present = hasBundle || hasDep;
	const installed = manifest.dependencies?.[PLUGIN] === targetSpec && hasBundle
		? manifestText
		: format({
			...manifest,
			dependencies: { ...(manifest.dependencies ?? {}), [PLUGIN]: targetSpec },
			dsh: {
				...manifest.dsh,
				profile: {
					...manifest.dsh.profile,
					bundles: hasBundle ? bundles : [...bundles, PLUGIN],
				},
			},
		});
	let uninstalled = manifestText;
	if (hasDep || hasBundle) {
		const nextDeps = manifest.dependencies === undefined ? undefined : { ...manifest.dependencies };
		if (nextDeps !== undefined) delete nextDeps[PLUGIN];
		const next = {
			...manifest,
			...(nextDeps === undefined ? {} : { dependencies: nextDeps }),
			dsh: {
				...manifest.dsh,
				profile: {
					...manifest.dsh.profile,
					bundles: bundles.filter((item) => item !== PLUGIN),
				},
			},
		};
		uninstalled = format(next);
	}
	return { path: manifestPath, text: manifestText, present, installed, uninstalled };
}

function inspectProfile(profiles, name) {
	const dir = join(profiles, name);
	const modules = join(dir, "node_modules");
	directory(dir);
	directory(modules);
	const scope = join(profiles, "node_modules", "@dsh-remote");
	const links = {
		farmGateway: join(scope, "gateway"),
		farmPlugin: join(scope, "plugin"),
		profilePlugin: join(modules, PLUGIN),
	};
	const patchPath = join(dir, "cordis.patch.yml");
	const markerPath = join(dir, ".dsh-remote-plugin.json");
	const markerText = readText(markerPath);
	const marker = readMarker(markerText, name, patchPath, links);
	const bundleManifest = inspectBundleManifest(dir, name, marker);
	const patchText = readText(patchPath);
	const patch = inspectPatch(patchText ?? "", PLUGIN);
	// 旧安装无标记，或者升级丢失了标记时，也不能清掉它仍在使用的共享链接。
	const installed = !!marker || patch.present || !!bundleManifest?.present || !!inspect(links.profilePlugin);
	return { name, dir, links, patchPath, patchText, patch, bundleManifest, markerPath, markerText, marker, installed };
}

function selectProfile(home, explicit) {
	const profiles = join(home, "profiles");
	directory(home);
	const entries = directory(profiles) ? readdirSync(profiles, { withFileTypes: true }) : [];
	directory(join(profiles, "node_modules"));
	directory(join(profiles, "node_modules", "@dsh-remote"));
	const available = [];
	for (const entry of entries) {
		if (entry.name.toLowerCase() === "node_modules" || (!entry.isDirectory() && !entry.isSymbolicLink())) continue;
		available.push(inspectProfile(profiles, entry.name));
	}
	const installed = available.filter((p) => p.installed);
	if (!explicit && installed.length > 1) {
		throw new Error(`发现多份安装（${installed.map((p) => p.name).join("、")}），请用 --profile 指定目标`);
	}
	const name = checkProfile(explicit ?? installed[0]?.name ?? (directory(join(profiles, "desktop")) ? "desktop" : "web"));
	const selected = available.find((p) => samePath(p.dir, join(profiles, name))) ?? inspectProfile(profiles, name);
	return { selected, shared: installed.some((p) => p !== selected) };
}

function linkTarget(path) {
	const stat = inspect(path);
	if (!stat) return undefined;
	if (!stat.isSymbolicLink()) throw new Error(`链接位置被普通目录或文件占用，已保留：${path}`);
	// 不对目标做 realpath，仓库搬迁后旧 junction 的目标可能已经不存在。
	return resolve(dirname(path), readlinkSync(path));
}

function planLinks(profile, shared, uninstall) {
	const changes = [];
	for (const [key, pkg] of Object.entries(PACKAGES)) {
		const path = profile.links[key];
		const target = join(REPO, "packages", pkg);
		const current = linkTarget(path);
		const correct = current && samePath(current, target);
		if (current && !correct) {
			// 只承认当前仓库，或该 profile 完整安装标记所记录的旧仓库。绝不按目录名猜归属。
			const previous = profile.marker && join(profile.marker.repoRoot, "packages", pkg);
			if (!previous || !samePath(current, previous)) throw new Error(`来源不明的链接，已保留：${path} → ${current}`);
		}
		if (key !== "profilePlugin" && shared) {
			if (uninstall) continue;
			if (current && !correct) throw new Error(`其他 profile 仍在使用共享链接：${path}`);
		}
		if (uninstall ? !current || !profile.installed : correct) continue;
		changes.push({
			path,
			label: uninstall ? `解除链接 ${path}` : `建立链接 ${path} → ${target}`,
			apply() {
				if (current) {
					if (linkTarget(path) !== current) throw new Error(`预检后链接发生变化：${path}`);
					unlinkSync(path);
				}
				if (!uninstall) {
					mkdirSync(dirname(path), { recursive: true });
					symlinkSync(target, path, process.platform === "win32" ? "junction" : "dir");
				}
			},
		});
	}
	return changes;
}

// 同目录临时文件替换；原 patch 单独保留备份。标记仅在解析、归属和内容复核均通过后移除。
function fileChange(path, before, after, backup = false) {
	return {
		path,
		label: `${after === undefined ? "移除" : "更新"} ${path}`,
		apply() {
			if (readText(path) !== before) throw new Error(`预检后文件发生变化：${path}`);
			if (after === undefined) {
				unlinkSync(path);
				return;
			}
			if (backup && before !== undefined) {
				const dest = `${path}.bak-${new Date().toISOString().replace(/[:.]/g, "-")}-${randomUUID()}`;
				copyFileSync(path, dest, constants.COPYFILE_EXCL);
				console.log(`  原 patch 已备份到 ${dest}`);
			}
			const tmp = `${path}.tmp-${randomUUID()}`;
			writeFileSync(tmp, after, { flag: "wx", mode: 0o600 });
			try {
				renameSync(tmp, path);
			} catch (error) {
				unlinkSync(tmp);
				throw error;
			}
		},
	};
}

function markerFor(profile, host, repair) {
	const pkg = JSON.parse(readFileSync(join(REPO, "packages/plugin/package.json"), "utf8"));
	if (pkg.name !== PLUGIN) throw new Error("插件包名不匹配");
	for (const entry of ["gateway/src/cli.ts", "plugin/lib/index.js"]) {
		const path = join(REPO, "packages", entry);
		if (!inspect(path)?.isFile()) throw new Error(`找不到入口文件：${path}`);
	}
	const previous = profile.marker;
	if (repair && previous && previous.hostVersion !== host.version) {
		console.log(`  宿主版本变化：${previous.hostVersion} → ${host.version}`);
	}
	const now = new Date().toISOString();
	const marker = {
		plugin: PLUGIN, pluginVersion: pkg.version, profile: profile.name,
		installedAt: previous?.installedAt ?? now, updatedAt: now,
		hostVersion: host.version, hostVersionSource: host.source, repoRoot: REPO,
		patchPath: profile.patchPath, links: profile.links,
	};
	return `${JSON.stringify(marker, null, "\t")}\n`;
}

function preflight(change) {
	// 新建路径时检查最近的已存在父目录。避免前几个链接已改才发现最后一个目标不可写。
	let dir = dirname(change.path);
	while (!directory(dir)) {
		if (dir === dirname(dir)) throw new Error(`无法访问根目录 ${dir}`);
		dir = dirname(dir);
	}
	accessSync(dir, constants.W_OK | constants.X_OK);
	if (inspect(change.path)?.isFile()) accessSync(change.path, constants.W_OK);
}

export function runLifecycle(action, detectHostVersion) {
	try {
		const { home, profile, repair, dry } = options(action);
		const uninstall = action === "uninstall";
		const { selected, shared } = selectProfile(home, profile);
		console.log(`▶ ${PLUGIN} ${uninstall ? "卸载" : repair ? "修复" : "安装"}${dry ? "（dry-run）" : ""}`);
		console.log(`  profile: ${selected.dir}`);
		const changes = planLinks(selected, shared, uninstall);
		if (selected.bundleManifest !== undefined) {
			const nextManifest = uninstall ? selected.bundleManifest.uninstalled : selected.bundleManifest.installed;
			if (nextManifest !== selected.bundleManifest.text) {
				changes.push(fileChange(selected.bundleManifest.path, selected.bundleManifest.text, nextManifest));
			}
			// 0.4.x+ bundle 模式下由包内 cordis.patch.yml 挂载，清理用户层重复 insert 避免 unaddressable。
			const patch = selected.patch.uninstalled;
			if (selected.patchText !== undefined && patch !== selected.patchText) {
				changes.push(fileChange(selected.patchPath, selected.patchText, patch, true));
			}
		} else {
			const patch = uninstall ? selected.patch.uninstalled : selected.patch.installed;
			if (patch !== (selected.patchText ?? "")) {
				changes.push(fileChange(selected.patchPath, selected.patchText, patch, true));
			}
		}
		const marker = uninstall ? undefined : markerFor(selected, detectHostVersion(home), repair);
		if (marker !== selected.markerText) changes.push(fileChange(selected.markerPath, selected.markerText, marker));
		for (const change of changes) preflight(change);
		for (const change of changes) {
			console.log(`  ${change.label}`);
			if (!dry) change.apply();
		}
		console.log(dry ? "[dry-run] 未做任何修改" : changes.length ? "操作完成，请重启 DSH Desktop 生效。" : "无需变更。");
	} catch (error) {
		console.error(`[${PLUGIN}] ${error.message}`);
		process.exitCode = 1;
	}
}
