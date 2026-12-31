#!/usr/bin/env node
/**
 * node scripts/install.mjs [--profile <名称>] [--repair] [--dry-run]
 * 复用已安装的 profile，首次安装优先 desktop，否则 web。
 */
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { runLifecycle } from "./lifecycle.mjs";

/**
 * PLG-01：尽力读取所适配的 DSH 宿主版本（写进安装标记）。
 * 优先级：env DSH_HOST_VERSION → DSH Desktop 安装位置的 payload-manifest.json
 * （frontend.version）→ dsh-web-frontend 包 package.json → 官方桌面侧的
 * profile 包农场（~/.dsh/profiles/node_modules/@deepseek-ai/dsh，两代桌面
 * 通用）→ "unknown"。读不到不阻塞安装：标记里记 "unknown"，--repair 仍能
 * 按链接/行本身体检。
 */
function detectHostVersion(dshHome) {
	const fromEnv = process.env.DSH_HOST_VERSION;
	if (typeof fromEnv === "string" && fromEnv.trim().length > 0) {
		return { version: fromEnv.trim(), source: "env:DSH_HOST_VERSION" };
	}
	const home = process.env.USERPROFILE || process.env.HOME || "";
	const configHome = process.env.XDG_CONFIG_HOME || join(home, ".config");
	if (process.env.DSH_HOME === undefined) {
		const localAppData = process.env.LOCALAPPDATA || join(home, "AppData", "Local");
		const officialBases = process.platform === "win32"
			? [
				join(localAppData, "Programs", "DeepSeek Harness"),
				join(localAppData, "DeepSeek Harness"),
			]
			: process.platform === "darwin"
				? [
					"/Applications/DeepSeek Harness.app/Contents",
					join(home, "Applications", "DeepSeek Harness.app", "Contents"),
				]
				: [
					"/opt/DeepSeek Harness",
					"/opt/deepseek-harness",
					join(home, ".local", "share", "DeepSeek Harness"),
				];
		const runtimeSubdir = process.platform === "darwin" ? "Resources" : "resources";
		for (const base of officialBases) {
			try {
				const runtimePath = join(base, runtimeSubdir, "runtime", "primary-runtime", "runtime.json");
				const runtimeManifest = JSON.parse(readFileSync(runtimePath, "utf8"));
				const version = runtimeManifest?.desktopVersion;
				if (typeof version === "string" && version.length > 0) {
					return { version, source: runtimePath };
				}
			} catch { /* 尝试下一个来源 */ }
		}
	}
	const bases = process.env.DSH_HOME !== undefined ? [] : process.platform === "win32"
		? [join(process.env.LOCALAPPDATA || join(home, "AppData", "Local"), "DSH Desktop")]
		: process.platform === "darwin"
			? [join(home, "Library", "Application Support", "DSH Desktop")]
			: [join(configHome, "DSH Desktop"), join(home, ".local", "share", "DSH Desktop")];
	for (const base of bases) {
		try {
			const manifest = JSON.parse(readFileSync(join(base, "payload", "payload-manifest.json"), "utf8"));
			const version = manifest?.frontend?.version;
			if (typeof version === "string" && version.length > 0) {
				return { version, source: join(base, "payload", "payload-manifest.json") };
			}
		} catch { /* 尝试下一个来源 */ }
		try {
			const frontendPkgPath = join(base, "payload", "app", "node_modules", "@deepseek-ai", "dsh-web-frontend", "package.json");
			const frontendPkg = JSON.parse(readFileSync(frontendPkgPath, "utf8"));
			if (typeof frontendPkg.version === "string" && frontendPkg.version.length > 0) {
				return { version: frontendPkg.version, source: frontendPkgPath };
			}
		} catch { /* 尝试下一个来源 */ }
	}
	// 官方桌面（DeepSeek Harness）：宿主版本与 profile 农场里的 @deepseek-ai/dsh
	// 包一致（农场即宿主运行时的包集，CLI/桌面两代通用）。
	try {
		const farmDshPath = join(dshHome, "profiles", "node_modules", "@deepseek-ai", "dsh", "package.json");
		const farmDsh = JSON.parse(readFileSync(farmDshPath, "utf8"));
		if (typeof farmDsh.version === "string" && farmDsh.version.length > 0) {
			return { version: farmDsh.version, source: farmDshPath };
		}
	} catch { /* 尝试下一个来源 */ }
	return { version: "unknown", source: "not-detected" };
}

runLifecycle("install", detectHostVersion);
