#!/usr/bin/env node
/**
 * Linux CI 用 LF 源码重建 sourcemap。Windows 工作区是 CRLF，tsdown 会把
 * `\r\n` 写进 sourcesContent，导致 bundle 同步检查失败。构建后统一成 `\n`。
 */
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const file = join(dirname(fileURLToPath(import.meta.url)), "..", "lib", "client.js.map");
const text = readFileSync(file, "utf8");
const normalized = text.replaceAll("\\r\\n", "\\n");
if (normalized !== text) writeFileSync(file, normalized);
