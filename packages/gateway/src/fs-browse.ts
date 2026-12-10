/**
 * 宿主机目录浏览与新建目录：供远程浏览器 / Android 壳的目录选择器使用。
 *
 * 仅暴露目录结构（不列文件、不读文件内容），严格校验绝对路径与单段目录名，
 * 通过 opendir 有界窗口流式读取控制内存与延迟。
 */

import type { Dir } from "node:fs";
import { access, mkdir, opendir, readFile, stat } from "node:fs/promises";
import { homedir } from "node:os";
import { join, posix, win32 } from "node:path";

export const MAX_DIRECTORY_ENTRIES = 1000;
export const MAX_PATH_LENGTH = 4096;
export const MAX_DIR_NAME_LENGTH = 255;

export interface DirEntry {
	name: string;
	path: string;
	hidden: boolean;
}

export interface DirCrumb {
	name: string;
	path: string;
}

export interface WorkspaceShortcut {
	name: string;
	path: string;
}

export interface FsListResult {
	ok: true;
	path: string;
	parent: string | null;
	home: string;
	platform: NodeJS.Platform;
	crumbs: DirCrumb[];
	entries: DirEntry[];
	truncated: boolean;
	drives?: string[];
	workspaces?: WorkspaceShortcut[];
}

export type FsBrowseErrorCode =
	| "invalid-path"
	| "invalid-name"
	| "not-found"
	| "not-directory"
	| "permission-denied"
	| "already-exists"
	| "unreadable"
	| "create-failed";

export class FsBrowseError extends Error {
	readonly code: FsBrowseErrorCode;
	readonly httpStatus: number;

	constructor(code: FsBrowseErrorCode, httpStatus: number, message: string) {
		super(message);
		this.name = "FsBrowseError";
		this.code = code;
		this.httpStatus = httpStatus;
	}
}

const WINDOWS_HIDDEN_NAMES = new Set([
	"system volume information",
	"recovery",
	"config.msi",
	"msocache",
	"documents and settings",
	"perflogs",
]);

const WINDOWS_RESERVED_NAME_RE = /^(?:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\.|$)/i;
const WINDOWS_INVALID_CHAR_RE = /[<>:"|?*]/;
const CONTROL_CHAR_RE = /[\x00-\x1f\x7f]/;
const DRIVE_LETTER_ONLY_RE = /^[A-Za-z]:$/;
const WINDOWS_FULLY_QUALIFIED_RE = /^(?:[A-Za-z]:[\\/]|[\\/]{2}[^\\/]+[\\/]+[^\\/]+)/;

const nameCollator = new Intl.Collator(undefined, { numeric: true, sensitivity: "base" });

function pathModuleFor(platform: NodeJS.Platform) {
	return platform === "win32" ? win32 : posix;
}

/** 判断路径是否为完全限定的绝对路径（拒绝相对路径、无盘符根路径、不完整 UNC）。 */
export function fullyQualifiedPath(input: string, platform: NodeJS.Platform = process.platform): boolean {
	if (typeof input !== "string" || input.length === 0 || input.includes("\0")) return false;
	if (platform === "win32") {
		return win32.isAbsolute(input) && WINDOWS_FULLY_QUALIFIED_RE.test(input);
	}
	return posix.isAbsolute(input);
}

function expandHomePrefix(raw: string, home: string, platform: NodeJS.Platform): string {
	if (raw === "~") return home;
	if (raw.startsWith("~/") || (platform === "win32" && raw.startsWith("~\\"))) {
		return pathModuleFor(platform).join(home, raw.slice(2));
	}
	return raw;
}

/** 校验并规范化请求路径；缺省或空串落回 home。 */
export function normalizeRequestedPath(
	rawPath: string | undefined,
	home: string,
	platform: NodeJS.Platform = process.platform,
): string {
	const trimmed = typeof rawPath === "string" ? rawPath.trim() : "";
	let expanded = trimmed.length === 0 ? home : expandHomePrefix(trimmed, home, platform);
	if (platform === "win32" && DRIVE_LETTER_ONLY_RE.test(expanded)) {
		expanded = `${expanded}\\`;
	}
	if (expanded.length === 0 || expanded.length > MAX_PATH_LENGTH || expanded.includes("\0")) {
		throw new FsBrowseError("invalid-path", 400, "请输入完整的绝对路径");
	}
	if (!fullyQualifiedPath(expanded, platform)) {
		throw new FsBrowseError("invalid-path", 400, "请输入完整的绝对路径");
	}
	return pathModuleFor(platform).resolve(expanded);
}

/** 生成从根目录到 target 的面包屑链（每项均可点击跳转）。 */
export function buildCrumbs(target: string, platform: NodeJS.Platform = process.platform): DirCrumb[] {
	const pathMod = pathModuleFor(platform);
	const crumbs: DirCrumb[] = [];
	let current = target;
	for (;;) {
		const parent = pathMod.dirname(current);
		const isRoot = parent === current;
		crumbs.unshift({
			name: isRoot ? current : pathMod.basename(current),
			path: current,
		});
		if (isRoot) return crumbs;
		current = parent;
	}
}

/** 计算上级目录；已在文件系统根时返回 null。 */
export function parentDirectory(target: string, platform: NodeJS.Platform = process.platform): string | null {
	const pathMod = pathModuleFor(platform);
	const parent = pathMod.dirname(target);
	return parent === target ? null : parent;
}

/** 校验新建文件夹名称：只允许单段合法文件夹名。 */
export function validateFolderName(
	rawName: unknown,
	platform: NodeJS.Platform = process.platform,
): string {
	if (typeof rawName !== "string") {
		throw new FsBrowseError("invalid-name", 400, "文件夹名称不能为空");
	}
	const trimmed = rawName.trim();
	if (trimmed.length === 0) {
		throw new FsBrowseError("invalid-name", 400, "文件夹名称不能为空");
	}
	if (trimmed.length > MAX_DIR_NAME_LENGTH) {
		throw new FsBrowseError("invalid-name", 400, "文件夹名称过长");
	}
	if (trimmed === "." || trimmed === "..") {
		throw new FsBrowseError("invalid-name", 400, "文件夹名称不能为 . 或 ..");
	}
	if (trimmed.includes("/") || trimmed.includes("\\") || CONTROL_CHAR_RE.test(trimmed)) {
		throw new FsBrowseError("invalid-name", 400, "文件夹名称不能包含路径分隔符或控制字符");
	}
	if (platform === "win32") {
		if (WINDOWS_INVALID_CHAR_RE.test(trimmed)) {
			throw new FsBrowseError("invalid-name", 400, "文件夹名称不能包含 < > : \" | ? *");
		}
		if (/[. ]$/.test(trimmed)) {
			throw new FsBrowseError("invalid-name", 400, "文件夹名称末尾不能包含点号或空格");
		}
		if (WINDOWS_RESERVED_NAME_RE.test(trimmed)) {
			throw new FsBrowseError("invalid-name", 400, "不能使用 Windows 保留设备名称");
		}
	}
	return trimmed;
}

/** 枚举当前 Windows 可访问的盘符（非 Windows 固定返回空数组）。 */
export async function listWindowsDrives(platform: NodeJS.Platform = process.platform): Promise<string[]> {
	if (platform !== "win32") return [];
	const letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ".split("");
	const found = await Promise.all(
		letters.map(async (letter) => {
			const drive = `${letter}:\\`;
			try {
				await access(drive);
				return drive;
			} catch {
				return null;
			}
		}),
	);
	return found.filter((item): item is string => item !== null);
}

/**
 * 尽力读取宿主 DSH 已登记的工作区列表（~/.dsh/storages/workspace.json），
 * 作为快速跳转入口。读取或解析失败一律静默回退为空数组。
 */
export async function readDshWorkspaces(dshHome?: string): Promise<WorkspaceShortcut[]> {
	try {
		const homeBase = dshHome ?? process.env.DSH_HOME ?? join(homedir(), ".dsh");
		const filePath = join(homeBase, "storages", "workspace.json");
		const raw = await readFile(filePath, "utf8");
		const parsed = JSON.parse(raw) as {
			global?: { workspaceIds?: unknown };
			tables?: { workspaces?: Record<string, { path?: unknown; title?: unknown }> };
		};
		const table = parsed?.tables?.workspaces;
		if (!table || typeof table !== "object") return [];

		const orderedIds = Array.isArray(parsed?.global?.workspaceIds)
			? parsed.global.workspaceIds.filter((id): id is string => typeof id === "string")
			: [];
		const seenIds = new Set<string>();
		const seenPaths = new Set<string>();
		const out: WorkspaceShortcut[] = [];

		const pushRecord = (record: { path?: unknown; title?: unknown } | undefined) => {
			if (!record || typeof record.path !== "string") return;
			const wsPath = record.path.trim();
			if (wsPath.length === 0) return;
			const dedupKey = process.platform === "win32" ? wsPath.toLowerCase() : wsPath;
			if (seenPaths.has(dedupKey)) return;
			seenPaths.add(dedupKey);
			const rawTitle = typeof record.title === "string" ? record.title.trim() : "";
			const fallbackName = pathModuleFor(process.platform).basename(wsPath) || wsPath;
			out.push({ name: rawTitle || fallbackName, path: wsPath });
		};

		for (const id of orderedIds) {
			seenIds.add(id);
			pushRecord(table[id]);
			if (out.length >= 20) return out;
		}
		for (const [id, record] of Object.entries(table)) {
			if (seenIds.has(id)) continue;
			pushRecord(record);
			if (out.length >= 20) break;
		}
		return out;
	} catch {
		return [];
	}
}

interface Candidate {
	name: string;
	isDirectory: boolean;
	isSymbolicLink: boolean;
}

function compareEntries(a: { name: string }, b: { name: string }): number {
	return nameCollator.compare(a.name, b.name);
}

/**
 * 向按名称升序维护的有界窗口插入候选条目。
 * 返回 true 表示窗口满后发生淘汰（即目录内条目超出上限）。
 */
function boundedInsert(window: Candidate[], candidate: Candidate, keep: number): boolean {
	if (window.length >= keep && compareEntries(candidate, window[window.length - 1]!) >= 0) {
		return true;
	}
	let lo = 0;
	let hi = window.length;
	while (lo < hi) {
		const mid = (lo + hi) >>> 1;
		if (compareEntries(candidate, window[mid]!) < 0) hi = mid;
		else lo = mid + 1;
	}
	window.splice(lo, 0, candidate);
	if (window.length > keep) {
		window.pop();
		return true;
	}
	return false;
}

function raceAbort<T>(promise: Promise<T>, signal?: AbortSignal): Promise<T> {
	if (signal === undefined) return promise;
	if (signal.aborted) {
		promise.catch(() => {});
		return Promise.reject(signal.reason instanceof Error ? signal.reason : new DOMException("Aborted", "AbortError"));
	}
	return new Promise<T>((resolve, reject) => {
		const onAbort = () => {
			promise.catch(() => {});
			reject(signal.reason instanceof Error ? signal.reason : new DOMException("Aborted", "AbortError"));
		};
		signal.addEventListener("abort", onAbort, { once: true });
		promise.then(
			(val) => {
				signal.removeEventListener("abort", onAbort);
				resolve(val);
			},
			(err) => {
				signal.removeEventListener("abort", onAbort);
				reject(err);
			},
		);
	});
}

function isHiddenDirName(name: string, platform: NodeJS.Platform): boolean {
	if (name.startsWith(".")) return true;
	if (platform === "win32") {
		if (name.startsWith("$")) return true;
		if (WINDOWS_HIDDEN_NAMES.has(name.toLowerCase())) return true;
	}
	return false;
}

function mapFsError(err: unknown, fallbackCode: FsBrowseErrorCode, fallbackStatus: number, fallbackMessage: string): FsBrowseError {
	const errno = typeof err === "object" && err !== null && "code" in err ? String((err as { code?: unknown }).code) : "";
	if (errno === "ENOENT" || errno === "ENOTDIR") {
		return new FsBrowseError("not-found", 404, "目录不存在");
	}
	if (errno === "EACCES" || errno === "EPERM") {
		return new FsBrowseError("permission-denied", 403, "无权限访问该目录");
	}
	return new FsBrowseError(fallbackCode, fallbackStatus, fallbackMessage);
}

export interface ListDirectoryOptions {
	path?: string;
	includeMeta?: boolean;
	maxEntries?: number;
	dshHome?: string;
	home?: string;
	signal?: AbortSignal;
}

/** 列出指定绝对路径下的一级子目录。 */
export async function listDirectory(options: ListDirectoryOptions = {}): Promise<FsListResult> {
	const platform = process.platform;
	const home = options.home ?? homedir();
	const target = normalizeRequestedPath(options.path, home, platform);
	const maxEntries = typeof options.maxEntries === "number" && options.maxEntries > 0
		? Math.floor(options.maxEntries)
		: MAX_DIRECTORY_ENTRIES;

	let targetStat;
	try {
		targetStat = await raceAbort(stat(target), options.signal);
	} catch (err) {
		if (options.signal?.aborted) throw err;
		throw mapFsError(err, "unreadable", 500, `无法读取目录：${target}`);
	}
	if (!targetStat.isDirectory()) {
		throw new FsBrowseError("not-directory", 400, "该路径不是文件夹");
	}

	const keep = maxEntries + 1;
	const window: Candidate[] = [];
	let evicted = false;

	const opening = opendir(target);
	let dir: Dir;
	try {
		dir = await raceAbort(opening, options.signal);
	} catch (err) {
		void opening.then((handle) => handle.close().catch(() => {}), () => {});
		if (options.signal?.aborted) throw err;
		throw mapFsError(err, "unreadable", 500, `无法打开目录：${target}`);
	}

	try {
		for (;;) {
			const dirent = await raceAbort(dir.read(), options.signal);
			if (dirent === null) break;
			if (!dirent.isDirectory() && !dirent.isSymbolicLink()) continue;
			const candidate: Candidate = {
				name: dirent.name,
				isDirectory: dirent.isDirectory(),
				isSymbolicLink: dirent.isSymbolicLink(),
			};
			if (boundedInsert(window, candidate, keep)) evicted = true;
		}
	} catch (err) {
		if (options.signal?.aborted) throw err;
		throw mapFsError(err, "unreadable", 500, `读取目录失败：${target}`);
	} finally {
		const closing = dir.close();
		if (options.signal?.aborted) {
			closing.catch(() => {});
		} else {
			await closing.catch(() => {});
		}
	}

	const entries: DirEntry[] = [];
	let truncated = evicted;
	for (const candidate of window) {
		if (options.signal?.aborted) {
			throw options.signal.reason instanceof Error ? options.signal.reason : new DOMException("Aborted", "AbortError");
		}
		const entryPath = join(target, candidate.name);
		if (!candidate.isDirectory && candidate.isSymbolicLink) {
			try {
				const st = await raceAbort(stat(entryPath), options.signal);
				if (!st.isDirectory()) continue;
			} catch (err) {
				if (options.signal?.aborted) throw err;
				continue;
			}
		}
		if (entries.length >= maxEntries) {
			truncated = true;
			break;
		}
		entries.push({
			name: candidate.name,
			path: entryPath,
			hidden: isHiddenDirName(candidate.name, platform),
		});
	}

	const parent = parentDirectory(target, platform);
	const includeDrives = platform === "win32" && (options.includeMeta === true || parent === null);
	const includeWorkspaces = options.includeMeta === true;

	const [drives, workspaces] = await Promise.all([
		includeDrives ? listWindowsDrives(platform) : Promise.resolve(undefined),
		includeWorkspaces ? readDshWorkspaces(options.dshHome) : Promise.resolve(undefined),
	]);

	return {
		ok: true,
		path: target,
		parent,
		home,
		platform,
		crumbs: buildCrumbs(target, platform),
		entries,
		truncated,
		...(drives !== undefined ? { drives } : {}),
		...(workspaces !== undefined ? { workspaces } : {}),
	};
}

export interface CreateSubdirectoryOptions {
	path: unknown;
	name: unknown;
	home?: string;
}

/** 在指定父目录下新建一个子文件夹（非递归）。 */
export async function createSubdirectory(
	options: CreateSubdirectoryOptions,
): Promise<{ ok: true; path: string; name: string }> {
	const platform = process.platform;
	if (typeof options.path !== "string" || options.path.trim().length === 0) {
		throw new FsBrowseError("invalid-path", 400, "上级目录路径不能为空");
	}
	const home = options.home ?? homedir();
	const parent = normalizeRequestedPath(options.path, home, platform);
	const name = validateFolderName(options.name, platform);

	let parentStat;
	try {
		parentStat = await stat(parent);
	} catch (err) {
		const errno = typeof err === "object" && err !== null && "code" in err ? String((err as { code?: unknown }).code) : "";
		if (errno === "EACCES" || errno === "EPERM") {
			throw new FsBrowseError("permission-denied", 403, "无权限在此目录新建文件夹");
		}
		throw new FsBrowseError("invalid-path", 400, "上级目录不存在");
	}
	if (!parentStat.isDirectory()) {
		throw new FsBrowseError("not-directory", 400, "上级路径不是文件夹");
	}

	const target = join(parent, name);
	try {
		await mkdir(target);
		return { ok: true, path: target, name };
	} catch (err) {
		const errno = typeof err === "object" && err !== null && "code" in err ? String((err as { code?: unknown }).code) : "";
		if (errno === "EEXIST") {
			throw new FsBrowseError("already-exists", 409, "同名文件夹已存在");
		}
		if (errno === "EACCES" || errno === "EPERM") {
			throw new FsBrowseError("permission-denied", 403, "无权限在此目录新建文件夹");
		}
		if (errno === "ENOENT" || errno === "ENOTDIR") {
			throw new FsBrowseError("invalid-path", 400, "上级目录不存在");
		}
		throw new FsBrowseError("create-failed", 500, "创建文件夹失败");
	}
}
