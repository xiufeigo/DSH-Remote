/**
 * 远程目录选择器前端脚本资产：`assets/dir-picker.js`（懒加载）。
 *
 * 与 mobile.ts 同构：按 mtime + size 指纹热重载，进程内预压缩 br/gzip + ETag。
 */

import { createHash } from "node:crypto";
import { readFile, stat } from "node:fs/promises";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { promisify } from "node:util";
import { brotliCompress, constants as zlibConstants, gzip } from "node:zlib";
import { selectGatewayEncoding } from "./proxy.ts";

const brotliCompressAsync = promisify(brotliCompress);
const gzipAsync = promisify(gzip);

export const DIR_PICKER_SCRIPT_PATH = "/__dsh_remote__/dir-picker.js";

const MODULE_DIR = dirname(fileURLToPath(import.meta.url));
const ASSET_PATH = join(MODULE_DIR, "..", "assets", "dir-picker.js");

export interface DirPickerScriptVariant {
	etag: string;
	body: Buffer;
	encoding?: "br" | "gzip";
}

export interface DirPickerScriptAsset {
	etag: string;
	body: Buffer;
	br: DirPickerScriptVariant;
	gzip: DirPickerScriptVariant;
}

let cache: DirPickerScriptAsset | undefined;
let cacheStamp = "";
let missingWarned = false;
let loading: Promise<DirPickerScriptAsset | undefined> | undefined;

async function assetStamp(): Promise<string> {
	try {
		const st = await stat(ASSET_PATH);
		return `${st.mtimeMs}:${st.size}`;
	} catch {
		return "";
	}
}

export async function loadDirPickerScript(): Promise<DirPickerScriptAsset | undefined> {
	const stamp = await assetStamp();
	if (cache !== undefined && (stamp === "" || stamp === cacheStamp)) return cache;
	if (loading === undefined) {
		loading = loadAsset(stamp).finally(() => {
			loading = undefined;
		});
	}
	return loading;
}

async function loadAsset(stamp: string): Promise<DirPickerScriptAsset | undefined> {
	try {
		const body = await readFile(ASSET_PATH);
		const hash = createHash("sha256").update(body).digest("hex").slice(0, 32);
		const etag = `"${hash}"`;
		const [brBody, gzipBody] = await Promise.all([
			brotliCompressAsync(body, {
				params: {
					[zlibConstants.BROTLI_PARAM_QUALITY]: 9,
					[zlibConstants.BROTLI_PARAM_SIZE_HINT]: body.length,
				},
			}),
			gzipAsync(body, { level: 9 }),
		]);
		cache = {
			etag,
			body,
			br: { etag: `"${hash}-br"`, body: brBody, encoding: "br" },
			gzip: { etag: `"${hash}-gz"`, body: gzipBody, encoding: "gzip" },
		};
		cacheStamp = stamp;
		return cache;
	} catch {
		if (!missingWarned) {
			missingWarned = true;
			console.error(`[dsh-remote] 目录选择器脚本缺失：${ASSET_PATH}`);
		}
		return undefined;
	}
}

export function selectDirPickerVariant(
	asset: DirPickerScriptAsset,
	acceptEncoding: unknown,
): DirPickerScriptVariant {
	const encoding = selectGatewayEncoding(acceptEncoding);
	if (encoding === "br") return asset.br;
	if (encoding === "gzip") return asset.gzip;
	return { etag: asset.etag, body: asset.body };
}
