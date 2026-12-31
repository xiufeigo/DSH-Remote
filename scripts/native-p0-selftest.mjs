import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtemp, readdir, readFile, rm } from "node:fs/promises";
import { homedir, tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import {
	createSanitizer,
	describeShape,
	sanitizeMuxFrame,
	sanitizeRpcResponse,
} from "./native-p0-lib.mjs";

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const probeScript = join(repoRoot, "scripts", "native-p0-probe.mjs");
const contractsGoldenDir = join(repoRoot, "contracts", "v0", "golden");
const SECRET_PATTERNS = [
	/dsh-auth-[A-Za-z0-9_-]+=/, // 真实 auth Cookie 值
	/dr_device_[A-Za-z0-9_-]+=[^;\s]+/,
	/session-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i,
];

function assertNoRawSecret(text, label) {
	for (const pattern of SECRET_PATTERNS) {
		assert.doesNotMatch(text, pattern, `${label} 不应包含原始敏感值（${pattern}）`);
	}
	assert.ok(!text.includes(`token=${encodeURIComponent("x")}`) && !/token=[A-Za-z0-9_-]{20,}/.test(text), `${label} 不应包含 launch token`);
	assert.ok(!text.includes(homedir()), `${label} 不应包含真实 user home 路径`);
}

test("sanitizer 脱敏 token/Cookie/正文/路径与 id，同时保留结构与 seq", () => {
	const sanitizer = createSanitizer({
		tempRoot: "C:\\Temp\\native-p0-run-abc",
		dshHome: "C:\\Temp\\native-p0-run-abc\\dsh-home",
		dshRemoteHome: "C:\\Temp\\native-p0-run-abc\\dsh-remote-home",
		workspace: "C:\\Temp\\native-p0-run-abc\\workspace",
	});
	const value = sanitizer.sanitize({
		token: "launch-secret-token",
		cookie: "dsh-auth-abc=secret",
		authorization: "Bearer secret",
		tokenUsage: { outputTokens: 12, cacheReadTokens: 3 },
		sessionId: "session-011fe6e1-1bcb-4016-b5ae-5ae9f1389022",
		text: "完整用户正文不应泄露",
		content: [{ type: "text", text: "用户消息" }],
		cwd: "C:\\Temp\\native-p0-run-abc\\workspace",
		nested: { seq: 7, type: "turn/end", reason: { kind: "error", error: { code: "MISSING_CREDENTIAL", message: "凭据缺失正文" } } },
	});
	assert.equal(value.token, "[REDACTED]");
	assert.equal(value.cookie, "[REDACTED]");
	assert.equal(value.authorization, "[REDACTED]");
	assert.deepEqual(value.tokenUsage, { outputTokens: 12, cacheReadTokens: 3 });
	assert.match(value.sessionId, /^sha256:[0-9a-f]{16}$/);
	assert.equal(value.text.redactedText, true);
	assert.equal(value.text.length, "完整用户正文不应泄露".length);
	assert.equal(value.content[0].text.redactedText, true);
	assert.equal(value.cwd, "<TEMP_WORKSPACE>");
	assert.equal(value.nested.seq, 7);
	assert.equal(value.nested.type, "turn/end");
	assert.equal(value.nested.reason.error.code, "MISSING_CREDENTIAL");
	assert.equal(value.nested.reason.error.message.redactedText, true);
	const text = JSON.stringify(value);
	assert.ok(!text.includes("完整用户正文"));
	assert.ok(!text.includes("用户消息"));
	assert.ok(!text.includes("凭据缺失正文"));
	assert.ok(!text.includes("launch-secret-token"));
	assert.ok(!text.includes("session-011fe6e1"));
	assert.ok(!text.includes("C:\\Temp\\native-p0-run-abc"));
});

test("sanitizeMuxFrame 保留 wireType/valueType/eventType/seq 与 schema shape", () => {
	const sanitizer = createSanitizer({});
	const raw = JSON.stringify({
		type: "item",
		streamId: "follow",
		value: {
			type: "event",
			event: {
				type: "user/message",
				seq: 9,
				time: 123,
				data: {
					content: [{ type: "text", text: "很长的用户输入正文" }],
					source: { kind: "user", rpcId: "11111111-2222-3333-4444-555555555555" },
				},
			},
		},
	});
	const entry = sanitizeMuxFrame("server", raw, sanitizer, { probe: "test", endpoint: "session/follow" });
	assert.equal(entry.json, true);
	assert.equal(entry.wireType, "item");
	assert.equal(entry.streamId, "follow");
	assert.equal(entry.valueType, "event");
	assert.equal(entry.eventType, "user/message");
	assert.equal(entry.seq, 9);
	assert.equal(entry.endpoint, "session/follow");
	const shape = describeShape(entry.frame.value.event.data);
	assert.equal(shape.type, "object");
	const text = JSON.stringify(entry);
	assert.ok(!text.includes("很长的用户输入正文"));
	assert.ok(!text.includes("11111111-2222-3333-4444-555555555555"));
});

test("sanitizeRpcResponse 保留 envelope/错误码与 value 结构", () => {
	const sanitizer = createSanitizer({});
	const response = {
		http: 200,
		contentType: "application/json",
		isJson: true,
		rpcIdMatches: true,
		envelope: {
			type: "server-response",
			rpcId: "11111111-2222-3333-4444-555555555555",
			result: { ok: false, error: { code: "gateway/invocation-unavailable", message: "no endpoint", details: {} } },
		},
	};
	const summary = sanitizeRpcResponse(response, sanitizer);
	assert.equal(summary.envelopeType, "server-response");
	assert.equal(summary.rpcIdMatches, true);
	assert.equal(summary.resultOk, false);
	assert.equal(summary.error.code, "gateway/invocation-unavailable");
});

test("CLI 默认拒绝真实用户配置目录，且缺少参数时非零退出", () => {
	const missing = spawnSync(process.execPath, [probeScript], { encoding: "utf8" });
	assert.notEqual(missing.status, 0);
	const blockedOut = join(homedir(), ".dsh", "native-p0-selftest-should-not-create");
	const blocked = spawnSync(
		process.execPath,
		[probeScript, "--host", repoRoot, "--out", blockedOut, "--temp-root", join(tmpdir(), "native-p0-selftest-temp")],
		{ encoding: "utf8" },
	);
	assert.notEqual(blocked.status, 0);
	assert.match(`${blocked.stdout}\n${blocked.stderr}`, /不能使用真实用户配置目录/);
	const help = spawnSync(process.execPath, [probeScript, "--help"], { encoding: "utf8" });
	assert.equal(help.status, 0);
	assert.match(help.stdout, /--allow-writes/);
});

test("golden facts 只用 verified/unknown，且不含原始 token/Cookie/sessionId/真实 home", async () => {
	const entries = await readdir(contractsGoldenDir);
	const files = entries.filter((name) => name.endsWith(".facts.json") || name.endsWith(".frames.jsonl"));
	assert.ok(files.length >= 4, "contracts/v0/golden 应至少包含 fixture/full 两套 facts+frames");
	for (const file of files) {
		const text = await readFile(join(contractsGoldenDir, file), "utf8");
		assertNoRawSecret(text, file);
		if (file.endsWith(".facts.json")) {
			const facts = JSON.parse(text);
			assert.equal(facts.schemaVersion, "native-p0-facts/v0");
			assert.deepEqual([...facts.statusVocabulary].sort(), ["unknown", "verified"]);
			for (const [name, fact] of Object.entries(facts.facts)) {
				assert.ok(["verified", "unknown"].includes(fact.status), `${file}:${name} status 非法`);
				assert.equal(typeof fact.observed, "string", `${file}:${name} observed 缺失`);
				assert.equal(typeof fact.source, "string", `${file}:${name} source 缺失`);
				if (fact.status === "verified") assert.ok(fact.evidence !== undefined, `${file}:${name} verified 必须有 evidence`);
			}
			assert.ok(Array.isArray(facts.capabilityGaps));
			assert.notEqual(facts.isolation.randomPort, 18443);
		} else {
			for (const line of text.trim().split(/\r?\n/).filter(Boolean)) {
				const frame = JSON.parse(line);
				assert.equal(typeof frame.direction, "string", `${file} frame 缺少 direction`);
				assert.equal(typeof frame.wireType, "string", `${file} frame 缺少 wireType`);
				assert.equal(frame.json, true, `${file} 只应包含 JSON 帧摘要`);
			}
		}
	}
});

test("0.4 与 Gateway golden 覆盖 verified/unknown 边界与 Cookie 生命周期差异", async () => {
	const readFacts = async (name) => JSON.parse(await readFile(join(contractsGoldenDir, name), "utf8"));
	const d04 = await readFacts("dsh-0.4.0-rc.1-full-host.facts.json");
	assert.equal(d04.host.packages["@deepseek-ai/dsh"], "0.4.0-rc.1");
	for (const key of ["auth", "rpcEnvelope", "remoteMuxFrameEnvelope", "eventsStreamReady", "sessionList"]) {
		assert.equal(d04.facts[key].status, "verified", `0.4 只读 facts.${key} 应为 verified`);
	}
	for (const key of ["sessionCreate", "sessionFollow", "sessionPrompt", "sessionCancel", "approvalAnswer", "liveModelTurn"]) {
		assert.equal(d04.facts[key].status, "unknown", `0.4 默认只读 facts.${key} 应为 unknown`);
	}
	assert.equal(d04.facts.sessionPrompt.observed, "skipped-requires-allow-writes");
	assert.equal(d04.isolation.realUserConfigUsed, false);

	const d04w = await readFacts("dsh-0.4.0-rc.1-full-host-write-probe.facts.json");
	for (const key of ["sessionCreate", "sessionFollow", "sessionPrompt", "sessionCancel"]) {
		assert.equal(d04w.facts[key].status, "verified", `0.4 显式写 facts.${key} 应为 verified`);
	}
	assert.equal(d04w.facts.liveModelTurn.status, "unknown");
	assert.match(d04w.facts.liveModelTurn.observed, /error:MISSING_CREDENTIAL/);
	assert.equal(d04w.facts.approvalAnswer.status, "unknown");
	assert.equal(d04w.facts.approvalAnswer.observed, "skipped-no-pending-waterfall");

	const gw = await readFacts("dsh-0.4.0-rc.1-gateway.facts.json");
	assert.equal(gw.host.packages["@deepseek-ai/dsh"], "0.4.0-rc.1");
	assert.equal(gw.host.gateway?.role, "desktop");
	assert.match(gw.host.gateway?.implementation ?? "", /GatewayServer/);
	assert.equal(gw.facts.gatewayPairing.status, "verified");
	assert.equal(gw.facts.gatewaySameOrigin.status, "verified");
	assert.equal(gw.facts.gatewaySameOrigin.evidence.wrongOriginHttp, 403);
	assert.equal(gw.facts.gatewaySameOrigin.evidence.missingCookieHttp, 401);
	assert.equal(gw.facts.gatewaySameOrigin.evidence.sameOriginRpcHttp, 200);
	assert.equal(gw.facts.gatewayLaunchTokenSession.status, "verified");
	assert.equal(gw.facts.gatewayLaunchTokenSession.evidence.transport.includes("/connect"), false);
	assert.equal(gw.facts.sessionList.status, "verified");
	assert.equal(gw.facts.eventsStreamReady.status, "verified");
	assert.equal(gw.facts.remoteMuxFrameEnvelope.status, "verified");
	assert.equal(gw.facts.gatewayMuxCookieLifecycle.status, "verified");
	assert.equal(gw.facts.gatewayMuxCookieLifecycle.evidence.unaryAfterMuxClose.http, 200);
	assert.equal(gw.facts.gatewayMuxCookieLifecycle.evidence.unaryAfterMuxClose.resultOk, true);
	assert.equal(gw.facts.gatewayMuxCookieLifecycle.evidence.secondMuxAfterMuxClose.upgradeStatus, 101);
	assert.equal(gw.facts.gatewayMuxCookieLifecycle.evidence.secondMuxAfterMuxClose.eventsReadyStatus, "verified");
	assert.equal(gw.facts.gatewayMuxCookieLifecycle.evidence.gatewayCookiePersistsAfterMuxClose, true);
	assert.equal(gw.facts.directApiPeerControl.status, "verified");
	assert.equal(gw.facts.directApiPeerControl.evidence.directCookieAfterMuxClose, "invalidated-after-mux-close");
	assert.equal(gw.facts.directApiPeerControl.evidence.afterMuxCloseRpc.http, 401);
	assert.equal(gw.facts.directApiPeerControl.evidence.gatewayUnaffectedAfterDirectMuxClose.http, 200);
	assert.equal(gw.facts.directApiPeerControl.evidence.gatewayUnaffectedAfterDirectMuxClose.resultOk, true);
	assert.equal(gw.facts.sessionCreate.status, "unknown");
	assert.equal(gw.facts.sessionPrompt.status, "unknown");

	const gwW = await readFacts("dsh-0.4.0-rc.1-gateway-write-probe.facts.json");
	for (const key of ["sessionCreate", "sessionListAfterCreate", "sessionFollow", "sessionPrompt", "sessionCancel"]) {
		assert.equal(gwW.facts[key].status, "verified", `Gateway 显式写 facts.${key} 应为 verified`);
	}
	assert.ok(gwW.facts.sessionListAfterCreate.evidence.itemKeys.includes("sessionId"));
	assert.ok(gwW.facts.sessionListAfterCreate.evidence.itemKeys.includes("projections"));
	assert.equal(gwW.facts.liveModelTurn.status, "unknown");
	assert.match(gwW.facts.liveModelTurn.observed, /error:MISSING_CREDENTIAL/);
	assert.equal(gwW.facts.approvalAnswer.status, "unknown");
	assert.equal(gwW.facts.approvalAnswer.observed, "skipped-no-pending-waterfall");
	assert.ok(gwW.capabilityGaps.some((gap) => gap.capability === "model-credentials-and-live-prompt" && gap.status === "blocked"));
	assert.ok(gwW.capabilityGaps.some((gap) => gap.capability === "approval-answer" && gap.status === "blocked"));
});

test("隔离官方 fixture 运行：auth verified、缺 session controller 与 $events source 报 capability gap", async (t) => {
	const hostDir = process.env.NATIVE_P0_HOST_FIXTURE;
	if (!hostDir) {
		t.skip("未设置 NATIVE_P0_HOST_FIXTURE，跳过夹具集成运行");
		return;
	}
	const tempBase = await mkdtemp(join(tmpdir(), "native-p0-selftest-"));
	const outDir = join(tempBase, "out");
	const tempRoot = join(tempBase, "runs");
	try {
		const run = spawnSync(
			process.execPath,
			[probeScript, "--host", hostDir, "--out", outDir, "--temp-root", tempRoot],
			{ encoding: "utf8", timeout: 90_000 },
		);
		assert.equal(run.status, 0, `probe 退出非零：${run.stdout}\n${run.stderr}`);
		const report = JSON.parse(await readFile(join(outDir, "report.json"), "utf8"));
		assert.equal(report.schemaVersion, "native-p0-report/v1");
		assert.equal(report.allowWrites, false);
		assert.notEqual(report.isolation.randomPort, 18443);
		assert.equal(report.probes.auth.status, "verified");
		assert.equal(report.probes.rpcEnvelope.status, "verified");
		assert.equal(report.probes.muxCapture.status, "verified");
		assert.equal(report.probes.sessionList.status, "capability-gap");
		assert.equal(report.probes.eventsReady.status, "capability-gap");
		assert.equal(report.probes.sessionCreate.status, "skipped-requires-allow-writes");
		assert.equal(report.probes.sessionPrompt.status, "skipped-requires-allow-writes");
		assert.equal(report.probes.approvalResponse.status, "skipped-requires-allow-writes");
		assert.ok(report.capabilityGaps.some((gap) => gap.capability === "session-controller" && gap.status === "missing"));
		assert.ok(report.capabilityGaps.some((gap) => gap.capability === "$events-forwarded-event-source" && gap.status === "missing"));
		assert.equal(report.facts.facts.sessionList.status, "unknown");
		assert.equal(report.facts.facts.eventsStreamReady.status, "unknown");
		assert.equal(report.facts.facts.auth.status, "verified");
		assert.equal(report.facts.facts.sessionPrompt.status, "unknown");
		const frames = (await readFile(join(outDir, "frames.jsonl"), "utf8")).trim().split(/\r?\n/).filter(Boolean).map(JSON.parse);
		assert.ok(frames.some((frame) => frame.direction === "client" && frame.wireType === "open" && frame.endpoint === "$events"));
		assert.ok(frames.some((frame) => frame.direction === "server" && frame.wireType === "error" && frame.errorCode === "gateway/service-unavailable"));
		const texts = [JSON.stringify(report), await readFile(join(outDir, "facts.json"), "utf8"), await readFile(join(outDir, "frames.jsonl"), "utf8")];
		for (const text of texts) assertNoRawSecret(text, "fixture 运行输出");
	} finally {
		await rm(tempBase, { recursive: true, force: true, maxRetries: 3, retryDelay: 100 });
	}
});
