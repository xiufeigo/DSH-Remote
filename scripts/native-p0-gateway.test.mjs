import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtemp, readFile, rm } from "node:fs/promises";
import { homedir, tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const gatewayScript = join(repoRoot, "scripts", "native-p0-gateway.mjs");
const SECRET_PATTERNS = [
	/dsh-auth-[A-Za-z0-9_-]+=/,
	/dr_device_[A-Za-z0-9_-]+=[^;\s]+/,
	/session-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i,
];

function assertNoRawSecret(text, label) {
	for (const pattern of SECRET_PATTERNS) {
		assert.doesNotMatch(text, pattern, `${label} 不应包含原始敏感值（${pattern}）`);
	}
	assert.ok(!/token=[A-Za-z0-9_-]{20,}/.test(text), `${label} 不应包含 launch token`);
	assert.ok(!text.includes(homedir()), `${label} 不应包含真实 user home 路径`);
}

function runProbe(hostDir, outDir, tempRoot, extraArgs = []) {
	const run = spawnSync(
		process.execPath,
		[gatewayScript, "--host", hostDir, "--out", outDir, "--temp-root", tempRoot, "--boot-timeout-ms", "120000", ...extraArgs],
		{ encoding: "utf8", timeout: 180_000 },
	);
	assert.equal(run.status, 0, `gateway probe 退出非零：\nSTDOUT:\n${run.stdout}\nSTDERR:\n${run.stderr}`);
	return run;
}

test("隔离 0.4 DSH Host + 本仓库 Gateway：只读与显式写集成", { timeout: 360_000 }, async (t) => {
	const hostDir = process.env.NATIVE_P0_HOST_FULL_04 ?? process.env.NATIVE_P0_HOST_FULL;
	if (!hostDir) {
		t.skip("未设置 NATIVE_P0_HOST_FULL_04 / NATIVE_P0_HOST_FULL，跳过 Gateway 集成测试");
		return;
	}
	const tempBase = await mkdtemp(join(tmpdir(), "native-p0-gateway-test-"));
	const tempRoot = join(tempBase, "runs");
	const outRead = join(tempBase, "read");
	const outWrite = join(tempBase, "write");
	try {
		runProbe(hostDir, outRead, tempRoot);
		const readReport = JSON.parse(await readFile(join(outRead, "report.json"), "utf8"));
		const readFacts = JSON.parse(await readFile(join(outRead, "facts.json"), "utf8"));
		const readFramesText = await readFile(join(outRead, "frames.jsonl"), "utf8");
		const readFrames = readFramesText.trim().split(/\r?\n/).filter(Boolean).map(JSON.parse);

		assert.equal(readReport.schemaVersion, "native-p0-gateway-report/v1");
		assert.equal(readReport.allowWrites, false);
		assert.notEqual(readReport.isolation.randomPort, 18443);
		assert.notEqual(readReport.gateway.actualPort, 18443);
		assert.notEqual(readReport.isolation.hostRandomPort, 18443);
		assert.equal(readReport.gateway.role, "desktop");
		assert.equal(readReport.gateway.frpEnabled, false);
		assert.equal(readReport.gateway.nativeApiEnabled, true);
		assert.equal(readReport.probes.gatewayPairing.status, "verified");
		assert.equal(readReport.probes.gatewayLaunchTokenSession.status, "verified");
		assert.equal(readReport.probes.auth.status, "verified");
		assert.equal(readReport.probes.gatewayOriginGate.status, "verified");
		assert.equal(readReport.probes.gatewayOriginGate.wrongOriginHttp, 403);
		assert.equal(readReport.probes.gatewayOriginGate.missingCookieHttp, 401);
		assert.equal(readReport.probes.sessionList.status, "verified");
		assert.equal(readReport.probes.nativeHello.status, "verified");
		assert.equal(readReport.probes.nativeHello.unauthenticatedHttp, 401);
		assert.equal(readReport.probes.nativeHello.authenticatedHttp, 200);
		assert.equal(readReport.probes.nativeHello.apiVersion, "v1");
		assert.equal(readReport.probes.nativeHello.fallbackToWebView, true);
		assert.equal(readReport.probes.nativeHello.features.sessions.list, true);
		assert.equal(readReport.probes.nativeHello.features.sessions.detail, true);
		assert.equal(readReport.probes.nativeHello.features.sessions.events, true);
		assert.equal(readReport.probes.nativeWriteBoundary.status, "verified");
		assert.equal(readReport.probes.nativeWriteBoundary.allowWritesOption, false);
		assert.equal(readReport.probes.nativeWriteBoundary.missingOriginHttp, 403);
		assert.equal(readReport.probes.nativeWriteBoundary.foreignOriginHttp, 403);
		assert.equal(readReport.probes.nativeWriteBoundary.sameOriginHttp, 405);
		assert.equal(readReport.probes.nativeWriteBoundary.sameOriginAllow, "GET");
		assert.equal(readReport.probes.nativeWriteBoundary.sameOriginErrorCode, "method-not-allowed");
		assert.equal(readReport.probes.nativeSessions.status, "verified");
		assert.equal(readReport.probes.nativeSessions.unauthenticatedHttp, 401);
		assert.equal(readReport.probes.nativeSessions.http, 200);
		assert.equal(readReport.probes.nativeSessions.apiVersion, "v1");
		assert.equal(readReport.probes.nativeSessions.itemsCount, 0);
		assert.equal(readReport.probes.nativeSessions.countMatches, true);
		assert.equal(readReport.probes.nativeSessions.whitelistOnly, true);
		assert.equal(readReport.probes.settingsDescribe.status, "verified");
		assert.equal(readReport.probes.nativeHostSettings.status, "verified");
		assert.ok(readReport.probes.nativeHostSettings.namespaceCount > 0);
		assert.ok(readReport.probes.nativeHostSettings.autoGenerateCount > 0);
		assert.equal(readReport.probes.nativeHostSettings.secretValuesProjected, false);
		assert.equal(readReport.probes.nativeHostSettings.unsupportedValuesProjected, false);
		assert.equal(readReport.probes.nativeHostSettings.nativeWriteUsed, false);
		assert.equal(readReport.probes.nativeHostSettingsMutation.nativeWriteUsed, false);
		assert.equal(readReport.probes.nativeSessionsAfterPrompt.status, "skipped-requires-allow-writes");
		assert.equal(readReport.probes.nativeSessionsAfterPrompt.nativeWriteUsed, undefined);
		assert.equal(readReport.probes.nativeSessionSnapshot.status, "skipped-requires-session-or-allow-writes");
		assert.equal(readReport.probes.nativeSessionSnapshot.nativeWriteUsed, false);
		assert.equal(readReport.probes.nativeSessionSnapshotAfterPrompt.status, "skipped-requires-allow-writes");
		assert.equal(readReport.probes.nativeSessionSnapshotAfterPrompt.liveModelTurnClaimed, false);
		assert.equal(readReport.probes.nativeSessionSnapshotAfterPrompt.nativeWriteUsed, false);
		assert.equal(readReport.probes.muxCapture.status, "verified");
		assert.equal(readReport.probes.muxCapture.upgradeStatus, 101);
		assert.equal(readReport.probes.muxCapture.via, "gateway");
		assert.equal(readReport.probes.eventsReady.status, "verified");
		assert.equal(readReport.probes.eventsReady.via, "gateway");
		assert.equal(readReport.probes.sessionCreate.status, "skipped-requires-allow-writes");
		assert.equal(readReport.probes.sessionPrompt.status, "skipped-requires-allow-writes");
		assert.equal(readReport.probes.sessionCancel.status, "skipped-requires-allow-writes");
		assert.equal(readReport.probes.approvalResponse.status, "skipped-requires-allow-writes");
		assert.ok(readFrames.length >= 4);
		assert.ok(readFrames.every((frame) => frame.via === "gateway"));
		assert.ok(readFrames.some((frame) => frame.direction === "server" && frame.valueType === "ready"));
		assert.ok(readFrames.some((frame) => frame.probe === "gateway.muxAfterClose" && frame.valueType === "ready"));

		// 关键区分：Gateway 当前 root launch-token 会话 Cookie 经 mux 关闭后仍有效；
		// direct /connect API-peer Cookie 关闭 mux 后失效（401），但 Gateway 会话不受影响。
		const lifecycle = readReport.probes.gatewayMuxCookieLifecycle;
		assert.equal(lifecycle.status, "verified");
		assert.match(lifecycle.upstreamCookieSource, /root GET \/\?token=/);
		assert.match(lifecycle.upstreamCookieSource, /NOT \/connect API-peer/);
		assert.equal(lifecycle.unaryAfterMuxClose.http, 200);
		assert.equal(lifecycle.unaryAfterMuxClose.resultOk, true);
		assert.equal(lifecycle.secondMuxAfterMuxClose.upgradeStatus, 101);
		assert.equal(lifecycle.secondMuxAfterMuxClose.eventsReadyStatus, "verified");
		assert.equal(lifecycle.upstreamSessionStateAfterMuxClose, "ready");
		assert.equal(lifecycle.gatewayCookiePersistsAfterMuxClose, true);
		assert.equal(readFacts.facts.gatewayMuxCookieLifecycle.status, "verified");

		const direct = readReport.probes.directApiPeerControl;
		assert.equal(direct.status, "verified");
		assert.equal(direct.connectHttp, 302);
		assert.equal(direct.directMux.readyReceived, true);
		assert.equal(direct.beforeMuxRpc.http, 200);
		assert.equal(direct.afterMuxCloseRpc.http, 401);
		assert.equal(direct.directCookieAfterMuxClose, "invalidated-after-mux-close");
		assert.equal(direct.gatewayUnaffectedAfterDirectMuxClose.http, 200);
		assert.equal(direct.gatewayUnaffectedAfterDirectMuxClose.resultOk, true);
		assert.equal(readFacts.facts.directApiPeerControl.status, "verified");

		assert.equal(readFacts.facts.gatewayPairing.status, "verified");
		assert.equal(readFacts.facts.gatewaySameOrigin.status, "verified");
		assert.equal(readFacts.facts.gatewayLaunchTokenSession.status, "verified");
		assert.equal(readFacts.facts.sessionList.status, "verified");
		assert.equal(readFacts.facts.eventsStreamReady.status, "verified");
		assert.equal(readFacts.facts.remoteMuxFrameEnvelope.status, "verified");
		assert.equal(readFacts.facts.sessionCreate.status, "unknown");
		assert.equal(readFacts.facts.sessionPrompt.status, "unknown");
		assert.equal(readFacts.facts.liveModelTurn.status, "unknown");

		for (const [label, text] of [
			["gateway read report", JSON.stringify(readReport)],
			["gateway read facts", await readFile(join(outRead, "facts.json"), "utf8")],
			["gateway read frames", readFramesText],
		]) {
			assertNoRawSecret(text, label);
		}

		runProbe(hostDir, outWrite, tempRoot, ["--allow-writes", "--prompt-wait-ms", "8000"]);
		const writeReport = JSON.parse(await readFile(join(outWrite, "report.json"), "utf8"));
		const writeFacts = JSON.parse(await readFile(join(outWrite, "facts.json"), "utf8"));
		const writeFramesText = await readFile(join(outWrite, "frames.jsonl"), "utf8");
		const writeFrames = writeFramesText.trim().split(/\r?\n/).filter(Boolean).map(JSON.parse);

		assert.equal(writeReport.allowWrites, true);
		assert.equal(writeReport.probes.gatewayPairing.status, "verified");
		assert.equal(writeReport.probes.auth.status, "verified");
		assert.equal(writeReport.probes.sessionList.status, "verified");
		assert.equal(writeReport.probes.nativeHello.status, "verified");
		assert.equal(writeReport.probes.nativeWriteBoundary.status, "verified");
		assert.equal(writeReport.probes.nativeWriteBoundary.allowWritesOption, true);
		assert.equal(writeReport.probes.nativeWriteBoundary.sameOriginHttp, 405, "--allow-writes 不得开启 Native BFF 写端点");
		assert.equal(writeReport.probes.nativeSessions.status, "verified");
		assert.equal(writeReport.probes.nativeSessions.whitelistOnly, true);
		assert.equal(writeReport.probes.nativeHostSettings.status, "verified");
		assert.equal(writeReport.probes.nativeHostSettings.mutationsEnabled, true);
		assert.equal(writeReport.probes.nativeHostSettingsMutation.status, "verified");
		assert.equal(writeReport.probes.nativeHostSettingsMutation.staleHttp, 409);
		assert.equal(writeReport.probes.nativeHostSettingsMutation.staleErrorCode, "settings-conflict");
		assert.equal(writeReport.probes.nativeHostSettingsMutation.originalValueRestored, true);
		assert.equal(writeReport.probes.nativeHostSettingsMutation.nativeWriteUsed, true);
		assert.equal(writeReport.probes.muxCapture.status, "verified");
		assert.equal(writeReport.probes.eventsReady.status, "verified");
		assert.equal(writeReport.probes.gatewayMuxCookieLifecycle.gatewayCookiePersistsAfterMuxClose, true);
		assert.equal(writeReport.probes.sessionCreate.status, "verified");
		assert.equal(writeReport.probes.sessionCreate.sessionIdCreated, true);
		assert.equal(writeReport.probes.sessionListAfterCreate.status, "verified");
		assert.ok(writeReport.probes.sessionListAfterCreate.itemsCount >= 1);
		assert.ok(writeReport.probes.sessionListAfterCreate.itemKeys.includes("sessionId"));
		assert.ok(writeReport.probes.sessionListAfterCreate.itemKeys.includes("projections"));
		assert.equal(writeReport.probes.sessionFollow.status, "verified");
		assert.equal(writeReport.probes.sessionFollow.openingFrame, "snapshot");
		assert.equal(writeReport.probes.sessionFollow.via, "gateway");
		assert.equal(writeReport.probes.nativeSessionSnapshot.status, "verified");
		assert.equal(writeReport.probes.nativeSessionSnapshot.unauthenticatedHttp, 401);
		assert.equal(writeReport.probes.nativeSessionSnapshot.http, 200);
		assert.equal(writeReport.probes.nativeSessionSnapshot.sessionIdMatches, true);
		assert.equal(writeReport.probes.nativeSessionSnapshot.apiVersion, "v1");
		assert.equal(writeReport.probes.nativeSessionSnapshot.cursor, 2);
		assert.equal(writeReport.probes.nativeSessionSnapshot.hasMore, false);
		assert.equal(writeReport.probes.nativeSessionSnapshot.itemsCount, 0);
		assert.equal(writeReport.probes.nativeSessionSnapshot.countMatches, true);
		assert.equal(writeReport.probes.nativeSessionSnapshot.whitelistOnly, true);
		assert.equal(writeReport.probes.nativeSessionSnapshot.diagnostics.ignoredRecords, 3);
		assert.equal(writeReport.probes.nativeSessionSnapshot.projectionsExposed, false);
		assert.equal(writeReport.probes.nativeSessionSnapshot.rawContentExposed, false);
		assert.equal(writeReport.probes.nativeSessionSnapshot.nativeWriteUsed, false);
		assert.equal(writeReport.probes.nativeSessionEvents.status, "verified");
		assert.equal(writeReport.probes.nativeSessionEvents.http, 200);
		assert.equal(writeReport.probes.nativeSessionEvents.sessionIdMatches, true);
		assert.equal(writeReport.probes.nativeSessionEvents.countMatches, true);
		assert.equal(writeReport.probes.nativeSessionEvents.whitelistOnly, true);
		assert.equal(writeReport.probes.nativeSessionEvents.eventResumeClaimed, false);
		assert.equal(writeReport.probes.sessionPrompt.status, "verified");
		assert.equal(writeReport.probes.sessionPrompt.via, "gateway");
		assert.equal(writeReport.probes.sessionPrompt.response.resultOk, true);
		assert.equal(writeReport.probes.sessionPrompt.response.value.accepted, true);
		assert.equal(writeReport.probes.sessionPrompt.turnOutcome.observed, true);
		assert.equal(writeReport.probes.sessionPrompt.turnOutcome.kind, "error");
		assert.equal(writeReport.probes.sessionPrompt.turnOutcome.errorCode, "MISSING_CREDENTIAL");
		assert.equal(writeReport.probes.sessionPrompt.pendingApproval.present, false);
		assert.equal(writeReport.probes.nativeAttachmentUpload.status, "verified");
		assert.equal(writeReport.probes.nativeAttachmentUpload.http, 200);
		assert.equal(writeReport.probes.nativeAttachmentUpload.kind, "file");
		assert.equal(writeReport.probes.nativeAttachmentUpload.sessionIdMatches, true);
		assert.equal(writeReport.probes.nativeAttachmentUpload.receiptIdPresent, true);
		assert.equal(writeReport.probes.nativeAttachmentUpload.attachmentIdPresent, true);
		assert.equal(writeReport.probes.nativeAttachmentUpload.nameMatches, true);
		assert.equal(writeReport.probes.nativeAttachmentUpload.bytesMatch, true);
		assert.equal(writeReport.probes.nativeAttachmentUpload.nativeWriteUsed, true);
		assert.equal(writeReport.probes.nativeImageDownload.status, "verified");
		assert.equal(writeReport.probes.nativeImageDownload.uploadHttp, 200);
		assert.equal(writeReport.probes.nativeImageDownload.uploadKind, "image");
		assert.equal(writeReport.probes.nativeImageDownload.imageReferenceValid, true);
		assert.equal(writeReport.probes.nativeImageDownload.downloadHttp, 200);
		assert.equal(writeReport.probes.nativeImageDownload.bytesMatch, true);
		assert.equal(writeReport.probes.nativeImageDownload.contentTypeMatches, true);
		assert.equal(writeReport.probes.nativeImageDownload.cacheControl, "private, no-store");
		assert.equal(writeReport.probes.nativeDirectoryBrowser.status, "verified");
		assert.equal(writeReport.probes.nativeDirectoryBrowser.http, 200);
		assert.equal(writeReport.probes.nativeDirectoryBrowser.pathMatches, true);
		assert.equal(writeReport.probes.nativeDirectoryBrowser.homePresent, true);
		assert.equal(writeReport.probes.nativeDirectoryBrowser.entriesWithinLimit, true);
		assert.equal(writeReport.probes.nativeDirectoryBrowser.truncatedType, "boolean");
		assert.equal(writeReport.probes.nativeDirectoryBrowser.nativeWriteUsed, false);
		assert.equal(writeReport.probes.nativeSessionWrites.status, "verified");
		assert.equal(writeReport.probes.nativeSessionWrites.prompt.http, 200);
		assert.equal(writeReport.probes.nativeSessionWrites.prompt.accepted, true);
		assert.equal(writeReport.probes.nativeSessionWrites.prompt.sessionIdMatches, true);
		assert.equal(writeReport.probes.nativeSessionWrites.prompt.requestIdMatches, true);
		assert.equal(writeReport.probes.nativeSessionWrites.cancel.http, 200);
		assert.equal(writeReport.probes.nativeSessionWrites.cancel.accepted, true);
		assert.equal(writeReport.probes.nativeSessionWrites.liveModelTurnClaimed, false);
		assert.equal(writeReport.probes.nativeSessionWrites.nativeWriteUsed, true);
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.status, "verified");
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.http, 200);
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.upstreamRpcStatus, "verified");
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.createdSessionPresent, true);
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.whitelistOnly, true);
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.countMatches, true);
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.title.source, "projections.values.title");
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.title.upstreamType, "string");
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.title.nativeType, "string");
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.title.nonEmpty, true);
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.title.withinNativeLimit, true);
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.title.matchesUpstream, true);
		assert.ok(writeReport.probes.nativeSessionsAfterPrompt.title.nativeLength > 0);
		assert.ok(writeReport.probes.nativeSessionsAfterPrompt.title.nativeLength <= 256);
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.projectionsExposed, false);
		assert.equal(writeReport.probes.nativeSessionsAfterPrompt.nativeWriteUsed, false);
		assert.ok(writeReport.probes.nativeSessionsAfterPrompt.itemKeys.every((keys) => !keys.includes("projections") && !keys.includes("unknownField")));
		assert.equal(writeReport.probes.nativeSessionSnapshotAfterPrompt.status, "verified");
		assert.equal(writeReport.probes.nativeSessionSnapshotAfterPrompt.http, 200);
		assert.equal(writeReport.probes.nativeSessionSnapshotAfterPrompt.sessionIdMatches, true);
		assert.equal(writeReport.probes.nativeSessionSnapshotAfterPrompt.userPromptObserved, true);
		assert.equal(writeReport.probes.nativeSessionSnapshotAfterPrompt.nativePromptRequestIdObserved, true);
		assert.equal(writeReport.probes.nativeSessionSnapshotAfterPrompt.nativeAttachmentObserved, true);
		assert.ok(writeReport.probes.nativeSessionSnapshotAfterPrompt.itemsCount >= 1);
		assert.equal(writeReport.probes.nativeSessionSnapshotAfterPrompt.countMatches, true);
		assert.equal(writeReport.probes.nativeSessionSnapshotAfterPrompt.whitelistOnly, true);
		assert.ok(writeReport.probes.nativeSessionSnapshotAfterPrompt.textTypes.every((type) => type === "string"));
		assert.ok(writeReport.probes.nativeSessionSnapshotAfterPrompt.timestampTypes.every((type) => type === "number"));
		assert.equal(writeReport.probes.nativeSessionSnapshotAfterPrompt.projectionsExposed, false);
		assert.equal(writeReport.probes.nativeSessionSnapshotAfterPrompt.rawContentExposed, false);
		assert.equal(writeReport.probes.nativeSessionSnapshotAfterPrompt.liveModelTurnClaimed, false);
		assert.equal(writeReport.probes.nativeSessionSnapshotAfterPrompt.nativeWriteUsed, false);
		assert.equal(writeReport.probes.approvalResponse.status, "skipped-no-pending-waterfall");
		assert.equal(writeReport.probes.sessionCancel.status, "verified");
		assert.equal(writeReport.probes.sessionCancel.response.resultOk, true);
		assert.equal(writeReport.probes.sessionCancel.response.value.accepted, true);
		assert.ok(writeReport.probes.sessionCancel.via === "gateway");

		assert.equal(writeFacts.facts.sessionCreate.status, "verified");
		assert.equal(writeFacts.facts.sessionListAfterCreate.status, "verified");
		assert.equal(writeFacts.facts.sessionFollow.status, "verified");
		assert.equal(writeFacts.facts.sessionPrompt.status, "verified");
		assert.equal(writeFacts.facts.sessionCancel.status, "verified");
		assert.equal(writeFacts.facts.liveModelTurn.status, "unknown");
		assert.equal(writeFacts.facts.liveModelTurn.observed, "error:MISSING_CREDENTIAL");
		assert.equal(writeFacts.facts.approvalAnswer.status, "unknown");
		assert.equal(writeFacts.facts.approvalAnswer.observed, "skipped-no-pending-waterfall");
		assert.ok(writeFacts.capabilityGaps.some((gap) => gap.capability === "model-credentials-and-live-prompt" && gap.status === "blocked"));
		assert.ok(writeFacts.capabilityGaps.some((gap) => gap.capability === "approval-answer" && gap.status === "blocked"));
		assert.ok(writeFrames.length >= 30);
		assert.ok(writeFrames.every((frame) => frame.via === "gateway"));
		assert.ok(writeFrames.some((frame) => frame.valueType === "event" && frame.eventType === "turn/end"));

		for (const [label, text] of [
			["gateway write report", JSON.stringify(writeReport)],
			["gateway write facts", await readFile(join(outWrite, "facts.json"), "utf8")],
			["gateway write frames", writeFramesText],
		]) {
			assertNoRawSecret(text, label);
		}
	} finally {
		const relBase = resolve(tempBase);
		const relTmp = resolve(tmpdir());
		if (relBase.startsWith(relTmp) && relBase.includes("native-p0-gateway-test-")) {
			await rm(tempBase, { recursive: true, force: true, maxRetries: 3, retryDelay: 100 });
		}
	}
});
