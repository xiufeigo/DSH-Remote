/**
 * 持久化层：`<home>/` 下的设备表、配对码、frp 密钥与审计日志。
 *
 * 布局：
 *   config.json            配置（见 config.ts）
 *   state/secrets.json     frp authToken、访客 secretKey 等机密（首次自动生成）
 *   state/devices.json     已配对设备（只存 Token 的 SHA-256，不存原文）
 *   state/pending-codes.json  待使用的一次性配对码（CLI 写入、守护进程消费）
 *   logs/audit.jsonl       审计日志（追加写）
 *   certs/                 网关自签证书
 *   frp/frpc.toml          生成的 frpc 配置
 */

import { createHash, randomBytes, timingSafeEqual } from "node:crypto";
import { chmod, copyFile, mkdir, readFile, rename, appendFile, stat as statFile, unlink, writeFile } from "node:fs/promises";
import { dirname, join } from "node:path";
import {
	DEFAULT_CONFIG,
	mergeConfig,
	resolveHome,
	type GatewayConfig,
} from "./config.ts";

export interface DeviceRecord {
	id: string;
	name: string;
	tokenHash: string;
	/** 桌面公网登录时绑定的访客密钥哈希；不存明文，改密钥后旧会话失效。 */
	credentialHash?: string;
	createdAt: string;
	lastSeenAt: string;
	revokedAt?: string;
}

export interface PendingCode {
	code: string;
	expiresAt: string;
	note?: string;
}

function isRecord(value: unknown): value is Record<string, unknown> {
	return value !== null && typeof value === "object" && !Array.isArray(value);
}

function isDevice(value: unknown): value is DeviceRecord {
	return isRecord(value)
		&& typeof value.id === "string" && value.id.length > 0
		&& typeof value.name === "string"
		&& typeof value.tokenHash === "string" && /^[0-9a-f]{64}$/.test(value.tokenHash)
		&& typeof value.createdAt === "string" && Number.isFinite(Date.parse(value.createdAt))
		&& typeof value.lastSeenAt === "string" && Number.isFinite(Date.parse(value.lastSeenAt))
		&& (value.credentialHash === undefined || typeof value.credentialHash === "string")
		&& (value.revokedAt === undefined || (typeof value.revokedAt === "string" && Number.isFinite(Date.parse(value.revokedAt))));
}

interface SecretsFile {
	/** frpc↔frps 登录密钥 */
	frpAuthToken: string;
	/** stcp/xtcp 与桌面公网登录共用的访客密钥 */
	frpVisitorKey: string;
	/**
	 * 管理端点共享密钥（P0-2）。回环 socket 源地址无法区分「本机 CLI/插件」与
	 * 「同机反代（frpc 隧道/宿主 Caddy）转来的公网流量」，admin 门禁必须叠加
	 * 此密钥；同机消费方读出后经 x-dshr-admin-token 头回传，公网侧无从获取。
	 */
	adminToken: string;
	/** 设备 Cookie 名后缀。127.0.0.1 不区分端口，多台电脑必须靠它隔离。 */
	instanceId: string;
	/** edge 前置门禁 Token 的 SHA-256（hex）；由 DSHR_ACCESS_TOKEN 首启时写入，只存哈希 */
	accessTokenHash?: string;
}

export class Store {
	/** GW-07：POSIX 上敏感文件一律 0o600 落盘（Windows 忽略 mode，无副作用）。 */
	static readonly FILE_MODE = 0o600;
	/** GW-07：POSIX 上数据目录一律 0o700。 */
	static readonly DIR_MODE = 0o700;

	readonly home: string;
	private devicesCache?: { at: number; mtimeMs: number; devices: DeviceRecord[]; byTokenHash: Map<string, DeviceRecord> };
	private constructor(home: string) {
		this.home = home;
	}

	static async open(explicitHome?: string): Promise<Store> {
		const home = resolveHome(explicitHome);
		const subDirs = ["state", "logs", "certs", "frp"];
		for (const dir of subDirs) {
			await mkdir(join(home, dir), { recursive: true });
		}
		// GW-07：POSIX 下启动时把数据根目录与各子目录权限收敛为 0o700
		//（含已存在目录——老安装按默认 umask 755 落盘的，一次收敛到位）。
		// 收敛失败不阻塞启动（如挂载卷不支持 chmod），属纵深防御而非核心功能。
		if (process.platform !== "win32") {
			for (const dir of [home, ...subDirs.map((name) => join(home, name))]) {
				await chmod(dir, Store.DIR_MODE).catch(() => {});
			}
		}
		return new Store(home);
	}

	path(...segments: string[]): string {
		return join(this.home, ...segments);
	}

	// ---------- 通用原子写 ----------

	async writeAtomic(relPath: string, data: string): Promise<void> {
		const target = this.path(relPath);
		await mkdir(dirname(target), { recursive: true });
		const tmp = `${target}.tmp-${process.pid}-${Date.now()}`;
		await writeFile(tmp, data, { encoding: "utf8", mode: Store.FILE_MODE });
		try {
			await renameWithRetry(tmp, target);
		} finally {
			// 成功时 tmp 已被 rename 走（ENOENT 静默）；失败时清理残留临时文件（GW-01）
			await unlink(tmp).catch(() => {});
		}
	}

	async readJson<T>(relPath: string): Promise<T | undefined> {
		try {
			const text = await readFile(this.path(relPath), "utf8");
			// 只有一次性配对码消费后会主动写入空文件。
			if (relPath === "state/pending-codes.json" && text === "") return undefined;
			return JSON.parse(text) as T;
		} catch (error) {
			if ((error as NodeJS.ErrnoException).code === "ENOENT") return undefined;
			if (error instanceof SyntaxError) throw new Error(`${relPath} 已损坏，拒绝覆盖原文件`);
			throw error;
		}
	}

	// ---------- 配置 ----------

	private async readConfigPatch(): Promise<Record<string, unknown>> {
		const patch = await this.readJson<unknown>("config.json");
		if (patch === undefined) return {};
		if (!isRecord(patch) || ["frp", "auth", "mobile", "tls", "ws"].some((key) => patch[key] !== undefined && !isRecord(patch[key]))) {
			throw new Error("config.json 数据结构异常，拒绝覆盖原文件");
		}
		return patch;
	}

	async loadConfig(): Promise<GatewayConfig> {
		return mergeConfig(DEFAULT_CONFIG, await this.readConfigPatch());
	}

	/**
	 * GW-09：增量回写——仅在磁盘原始补丁上更新给定字段后整体写回。
	 * 典型场景：autoFixUpstreamPort 只回写 `upstreamPort`，
	 * 环境变量覆盖（角色/监听面等）保持「重启即失效、不落盘」的承诺。
	 */
	async patchDiskConfig(updates: Record<string, unknown>): Promise<void> {
		// 端口探测期间配置可能被外部编辑，重新读取以保留最新内容并发现损坏。
		const next = { ...await this.readConfigPatch(), ...updates };
		await this.writeAtomic("config.json", `${JSON.stringify(next, null, "\t")}\n`);
	}

	// ---------- 机密 ----------

	async ensureSecrets(): Promise<SecretsFile> {
		const existing = await this.readSecretsFile();
		if (existing?.frpAuthToken && existing?.frpVisitorKey && existing?.adminToken && existing?.instanceId) {
			return existing;
		}
		// 兼容旧版 secrets.json（缺哪个补哪个，其余保留）。损坏文件不在这里重生。
		const fresh: SecretsFile = {
			...existing,
			frpAuthToken: existing?.frpAuthToken ?? randomBytes(32).toString("base64url"),
			frpVisitorKey: existing?.frpVisitorKey ?? randomBytes(32).toString("base64url"),
			adminToken: existing?.adminToken ?? randomBytes(32).toString("base64url"),
			instanceId: existing?.instanceId ?? randomBytes(8).toString("hex"),
			...(existing?.accessTokenHash ? { accessTokenHash: existing.accessTokenHash } : {}),
		};
		await this.writeAtomic("state/secrets.json", `${JSON.stringify(fresh, null, "\t")}\n`);
		return fresh;
	}

	/** 缺失当没有；JSON 损坏则留备份并抛错，禁止静默换掉全部密钥。 */
	private async readSecretsFile(): Promise<SecretsFile | undefined> {
		const relPath = "state/secrets.json";
		let text: string;
		try {
			text = await readFile(this.path(relPath), "utf8");
		} catch (error) {
			if ((error as NodeJS.ErrnoException).code === "ENOENT") return undefined;
			throw error;
		}
		try {
			const value: unknown = JSON.parse(text);
			if (!isRecord(value) || ["frpAuthToken", "frpVisitorKey", "adminToken", "instanceId", "accessTokenHash"]
				.some((key) => value[key] !== undefined && typeof value[key] !== "string")) {
				throw new Error(`${relPath} 数据结构异常，拒绝重新生成密钥`);
			}
			return value as unknown as SecretsFile;
		} catch (error) {
			if (!(error instanceof SyntaxError)) throw error;
			const src = this.path(relPath);
			const backup = `${src}.corrupt-${Date.now()}`;
			try {
				await copyFile(src, backup);
			} catch {
				throw new Error(`${relPath} 已损坏，备份失败，原文件已保留`);
			}
			throw new Error(`state/secrets.json 已损坏，已备份到 ${backup}，拒绝重新生成密钥`);
		}
	}

	/** 写入（或轮换）edge 门禁 Token 哈希；相同值跳过落盘。 */
	async setAccessTokenHash(hash: string): Promise<void> {
		const secrets = await this.ensureSecrets();
		if (secrets.accessTokenHash === hash) return;
		await this.writeAtomic(
			"state/secrets.json",
			`${JSON.stringify({ ...secrets, accessTokenHash: hash }, null, "\t")}\n`,
		);
	}

	// ---------- 设备 ----------

	async listDevices(): Promise<DeviceRecord[]> {
		// 会话 UI 每次请求都会查设备表：热路径直接返回内存数组；
		// 超过短 TTL 时先 stat 比对 mtimeMs，未变化则跳过 readFile + JSON.parse + 校验。
		const now = Date.now();
		if (this.devicesCache !== undefined) {
			if (now - this.devicesCache.at < 2000) {
				return this.devicesCache.devices;
			}
			const mtimeMs = await statMtimeMs(this.path("state/devices.json"));
			if (mtimeMs === this.devicesCache.mtimeMs) {
				this.devicesCache.at = now;
				return this.devicesCache.devices;
			}
		}
		const mtimeMs = await statMtimeMs(this.path("state/devices.json"));
		const file = await this.readJson<unknown>("state/devices.json");
		const devices = file === undefined ? [] : isRecord(file) ? file.devices : undefined;
		if (!Array.isArray(devices) || !devices.every(isDevice)) {
			throw new Error("state/devices.json 数据结构异常，拒绝覆盖原文件");
		}
		this.devicesCache = { at: Date.now(), mtimeMs, devices, byTokenHash: buildTokenIndex(devices) };
		return devices;
	}

	async saveDevices(devices: DeviceRecord[]): Promise<void> {
		await this.writeAtomic("state/devices.json", `${JSON.stringify({ devices }, null, "\t")}\n`);
		const mtimeMs = await statMtimeMs(this.path("state/devices.json"));
		this.devicesCache = { at: Date.now(), mtimeMs, devices, byTokenHash: buildTokenIndex(devices) };
	}

	async deviceByToken(token: string, credentialHash?: string): Promise<DeviceRecord | undefined> {
		const hash = hashToken(token);
		await this.listDevices();
		const hit = this.devicesCache?.byTokenHash.get(hash);
		if (hit === undefined || hit.revokedAt !== undefined) return undefined;
		if (!safeEqualHex(hit.tokenHash, hash)) return undefined;
		if (credentialHash !== undefined && hit.credentialHash !== credentialHash) return undefined;
		return hit;
	}

	private deviceWriteChain: Promise<unknown> = Promise.resolve();

	private enqueueDeviceWrite<T>(fn: () => Promise<T>): Promise<T> {
		const run = this.deviceWriteChain.then(fn, fn);
		this.deviceWriteChain = run.then(() => undefined, () => undefined);
		return run;
	}

	private async readDevicesFresh(): Promise<DeviceRecord[]> {
		this.devicesCache = undefined;
		return this.listDevices();
	}

	async addDevice(name: string, credentialHash?: string, reuseMatching = false): Promise<{ device: DeviceRecord; token: string }> {
		return this.enqueueDeviceWrite(async () => {
			const token = randomBytes(32).toString("base64url");
			const now = new Date().toISOString();
			const deviceName = name.trim().length > 0 ? name.trim().slice(0, 64) : "未命名设备";
			const devices = await this.readDevicesFresh();
			if (reuseMatching && credentialHash !== undefined) {
				const existing = devices.find((candidate) => !candidate.revokedAt
					&& candidate.credentialHash === credentialHash
					&& candidate.name === deviceName);
				if (existing !== undefined) {
					existing.tokenHash = hashToken(token);
					existing.lastSeenAt = now;
					await this.saveDevices(devices);
					await this.audit("device_reused", { id: existing.id, name: existing.name });
					return { device: existing, token };
				}
			}
			const device: DeviceRecord = {
				id: `dev-${randomBytes(4).toString("hex")}`,
				name: deviceName,
				tokenHash: hashToken(token),
				...(credentialHash === undefined ? {} : { credentialHash }),
				createdAt: now,
				lastSeenAt: now,
			};
			devices.push(device);
			await this.saveDevices(devices);
			await this.audit("device_paired", { id: device.id, name: device.name });
			return { device, token };
		});
	}

	async touchDevice(id: string): Promise<void> {
		const cached = this.devicesCache?.devices.find((candidate) => candidate.id === id);
		if (cached !== undefined) {
			const seen = Date.parse(cached.lastSeenAt);
			if (Number.isFinite(seen) && Date.now() - seen < 60_000) return;
		}
		return this.enqueueDeviceWrite(async () => {
			const devices = await this.readDevicesFresh();
			const device = devices.find((candidate) => candidate.id === id);
			if (device === undefined) return;
			// 节流：最近 60 秒内已刷新过则跳过落盘。判定用上面的缓存；只有要写时才重读。
			if (Date.now() - new Date(device.lastSeenAt).getTime() < 60_000) return;
			device.lastSeenAt = new Date().toISOString();
			await this.saveDevices(devices);
		});
	}

	async revokeDevice(id: string): Promise<boolean> {
		return this.enqueueDeviceWrite(async () => {
			const devices = await this.readDevicesFresh();
			const device = devices.find((candidate) => candidate.id === id && !candidate.revokedAt);
			if (device === undefined) return false;
			device.revokedAt = new Date().toISOString();
			await this.saveDevices(devices);
			await this.audit("device_revoked", { id });
			return true;
		});
	}

	// ---------- 一次性配对码（CLI 写入 / 守护进程消费） ----------

	/**
	 * SEC-01：进程级核销闸。「读文件 → 校验 → 置空」整条链排入互斥队列串行执行：
	 * 先到者完成置空落盘后，后续并发只能读到空文件返回 false，
	 * 一次性语义不再被 read-check-write 之间的异步间隙突破。
	 * put 也走同一队列，避免消费写空与新码签发互相覆盖。
	 * 多实例并发由 CLI-01 的单实例进程锁兜底。
	 */
	private pendingCodeChain: Promise<unknown> = Promise.resolve();

	private enqueuePendingCode<T>(fn: () => Promise<T>): Promise<T> {
		const run = this.pendingCodeChain.then(fn);
		// 队列永不因单次失败断裂：失败只影响本次调用者
		this.pendingCodeChain = run.then(() => undefined, () => undefined);
		return run;
	}

	async putPendingCode(code: string, ttlMinutes: number, note?: string): Promise<PendingCode> {
		return this.enqueuePendingCode(async () => {
			const pending: PendingCode = { code, expiresAt: new Date(Date.now() + ttlMinutes * 60_000).toISOString(), note };
			await this.writeAtomic("state/pending-codes.json", `${JSON.stringify(pending, null, "\t")}\n`);
			return pending;
		});
	}

	/** 校验并消费配对码：有效返回 true（同时删除），否则 false。 */
	async consumePendingCode(code: string): Promise<boolean> {
		return this.enqueuePendingCode(async () => {
			const pending = await this.readJson<PendingCode>("state/pending-codes.json");
			if (pending === undefined) return false;
			if (new Date(pending.expiresAt).getTime() < Date.now()) {
				await this.writeAtomic("state/pending-codes.json", "");
				return false;
			}
			if (!safeEqualUtf8(pending.code, code)) return false;
			// 到这里本次核销已在队列内原子胜出；先置空落盘再返回
			await this.writeAtomic("state/pending-codes.json", "");
			return true;
		});
	}

	// ---------- 审计 ----------

	static readonly AUDIT_MAX_BYTES = 5 * 1024 * 1024;

	async audit(event: string, details: Record<string, unknown> = {}): Promise<void> {
		const auditPath = this.path("logs", "audit.jsonl");
		// 简单轮转：超过 5MB 归档为 .1（保留一代，个人使用足够）
		try {
			const info = await statFile(auditPath);
			if (info !== undefined && info.size > Store.AUDIT_MAX_BYTES) {
				await rename(auditPath, `${auditPath}.1`);
			}
		} catch {
			// 轮转失败不阻塞审计
		}
		const line = `${JSON.stringify({ at: new Date().toISOString(), event, ...details })}\n`;
		// GW-07：mode 只在文件创建时生效，收敛新建审计日志的权限
		await appendFile(auditPath, line, { encoding: "utf8", mode: Store.FILE_MODE }).catch(() => {});
	}
}

/**
 * GW-01：Windows 上杀毒/索引服务短暂持锁会让 `rename` 抛 EPERM/EBUSY/EACCES，
 * 对这三类错误指数退避重试最多 3 次（50ms → 100ms → 200ms），其余错误直接抛出。
 */
async function renameWithRetry(tmp: string, target: string): Promise<void> {
	const maxRetries = 3;
	for (let attempt = 0; ; attempt++) {
		try {
			await rename(tmp, target);
			return;
		} catch (error) {
			const code = (error as NodeJS.ErrnoException).code;
			const retryable = code === "EPERM" || code === "EBUSY" || code === "EACCES";
			if (!retryable || attempt >= maxRetries) throw error;
			await new Promise((resolve) => setTimeout(resolve, 50 * 2 ** attempt));
		}
	}
}

export function hashToken(token: string): string {
	return createHash("sha256").update(token, "utf8").digest("hex");
}

function buildTokenIndex(devices: DeviceRecord[]): Map<string, DeviceRecord> {
	const index = new Map<string, DeviceRecord>();
	for (const device of devices) {
		if (!device.revokedAt) index.set(device.tokenHash, device);
	}
	return index;
}

async function statMtimeMs(filePath: string): Promise<number> {
	try {
		return (await statFile(filePath)).mtimeMs;
	} catch (error) {
		if ((error as NodeJS.ErrnoException).code === "ENOENT") return -1;
		return 0;
	}
}

function safeEqualHex(a: string, b: string): boolean {
	if (a.length !== b.length) return false;
	return timingSafeEqual(Buffer.from(a, "utf8"), Buffer.from(b, "utf8"));
}

function safeEqualUtf8(a: string, b: string): boolean {
	const bufA = Buffer.from(a, "utf8");
	const bufB = Buffer.from(b, "utf8");
	if (bufA.length !== bufB.length) return false;
	return timingSafeEqual(bufA, bufB);
}
