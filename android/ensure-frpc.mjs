import { spawnSync } from "node:child_process";
import { constants as fsConstants, createReadStream, createWriteStream } from "node:fs";
import {
	copyFile,
	mkdtemp,
	mkdir,
	open,
	readFile,
	rename,
	rm,
	stat,
} from "node:fs/promises";
import { createHash, randomUUID } from "node:crypto";
import { tmpdir } from "node:os";
import path from "node:path";
import { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";
import { fileURLToPath } from "node:url";

const androidRoot = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.dirname(androidRoot);
const target = path.join(androidRoot, "jniLibs", "arm64-v8a", "libfrpc.so");

async function nonEmptyFile(file) {
	try {
		const info = await stat(file);
		return info.isFile() && info.size > 0;
	} catch (error) {
		if (error?.code === "ENOENT") return false;
		throw error;
	}
}

async function downloadOfficial(url, destination) {
	console.log(`下载官方 frp Release：${url}`);
	const response = await fetch(url, {
		redirect: "follow",
		signal: AbortSignal.timeout(300_000),
	});
	if (!response.ok) {
		throw new Error(`官方 Release 下载失败：HTTP ${response.status} ${response.statusText} (${url})`);
	}
	if (!response.body) throw new Error(`官方 Release 响应为空：${url}`);
	await pipeline(
		Readable.fromWeb(response.body),
		createWriteStream(destination, { flags: "wx" }),
	);
	if (!(await nonEmptyFile(destination))) throw new Error(`下载结果为空：${url}`);
}

async function sha256(file) {
	const hash = createHash("sha256");
	for await (const chunk of createReadStream(file)) hash.update(chunk);
	return hash.digest("hex");
}

let ownedTempDir = "";
let stagedTarget = "";
try {
	// Fast path is deliberately before package.json/network/temp handling: an existing
	// non-empty arm64 binary is the contract, and this script never rewrites it.
	if (await nonEmptyFile(target)) {
		const info = await stat(target);
		console.log(`frpc 已就位：${target} (${info.size} bytes)`);
	} else {
		// A zero-length file or non-file at the target is an error, not a cache hit.
		try {
			const info = await stat(target);
			throw new Error(`frpc 目标已存在但不是非空普通文件：${target} (size=${info.size})`);
		} catch (error) {
			if (error?.code !== "ENOENT") throw error;
		}

		const packageJson = JSON.parse(await readFile(path.join(repoRoot, "package.json"), "utf8"));
		const version = packageJson?.config?.frpVersion;
		if (typeof version !== "string" || !/^\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?$/.test(version)) {
			throw new Error("根 package.json 的 config.frpVersion 缺失或格式无效");
		}

		const archiveName = `frp_${version}_android_arm64.tar.gz`;
		const archiveRoot = `frp_${version}_android_arm64`;
		const archiveMember = `${archiveRoot}/frpc`;
		const releaseBase = `https://github.com/fatedier/frp/releases/download/v${version}`;
		const checksumsName = "frp_sha256_checksums.txt";

		ownedTempDir = await mkdtemp(path.join(tmpdir(), "dsh-remote-ensure-frpc-"));
		const checksumsPath = path.join(ownedTempDir, checksumsName);
		const archivePath = path.join(ownedTempDir, archiveName);
		await downloadOfficial(`${releaseBase}/${checksumsName}`, checksumsPath);
		await downloadOfficial(`${releaseBase}/${archiveName}`, archivePath);

		const checksumText = await readFile(checksumsPath, "utf8");
		const matches = checksumText
			.split(/\r?\n/)
			.map((line) => line.match(/^([0-9a-fA-F]{64})\s+\*?(.+?)\s*$/))
			.filter((match) => match && match[2] === archiveName);
		if (matches.length !== 1) {
			throw new Error(`${checksumsName} 中必须恰好有一条 ${archiveName} 的 SHA-256`);
		}
		const expectedHash = matches[0][1].toLowerCase();
		const actualHash = await sha256(archivePath);
		if (actualHash !== expectedHash) {
			throw new Error(`frp 压缩包 SHA-256 不匹配：expected ${expectedHash}, actual ${actualHash}`);
		}
		console.log(`官方 SHA-256 校验通过：${archiveName} (${actualHash})`);

		// Extract only the expected regular member into this script's own temp dir.
		// The version is validated above and spawnSync does not invoke a shell.
		const extracted = spawnSync("tar", [
			"-xzf",
			archivePath,
			"-C",
			ownedTempDir,
			archiveMember,
		], {
			env: { ...process.env, TAR_OPTIONS: "" },
			stdio: "inherit",
		});
		if (extracted.error) throw extracted.error;
		if (extracted.status !== 0) throw new Error(`解包 ${archiveMember} 失败（tar exit ${extracted.status}）`);
		const extractedFrpc = path.join(ownedTempDir, archiveRoot, "frpc");
		if (!(await nonEmptyFile(extractedFrpc))) throw new Error(`解包结果不是非空普通文件：${archiveMember}`);

		const targetDir = path.dirname(target);
		await mkdir(targetDir, { recursive: true });
		stagedTarget = path.join(targetDir, `.libfrpc.so.${process.pid}.${randomUUID()}.tmp`);
		await copyFile(extractedFrpc, stagedTarget, fsConstants.COPYFILE_EXCL);
		const handle = await open(stagedTarget, "r+");
		try {
			await handle.sync();
		} finally {
			await handle.close();
		}
		await rename(stagedTarget, target);
		stagedTarget = "";
		if (!(await nonEmptyFile(target))) throw new Error(`frpc 原子安装后校验失败：${target}`);
		console.log(`frpc 已原子就位：${target} (${(await stat(target)).size} bytes, frp v${version})`);
	}
} catch (error) {
	console.error(`ensure-frpc 失败：${error instanceof Error ? error.message : String(error)}`);
	process.exitCode = 1;
} finally {
	if (stagedTarget) await rm(stagedTarget, { force: true });
	if (ownedTempDir) await rm(ownedTempDir, { recursive: true, force: true });
}
