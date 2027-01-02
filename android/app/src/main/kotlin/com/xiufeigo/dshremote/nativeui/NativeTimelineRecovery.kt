package com.xiufeigo.dshremote.nativeui

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

internal const val TIMELINE_BOOTSTRAP_TIMEOUT_MS = 12_000L

/** Only a snapshot completes the handshake. Unrelated mux traffic must not extend
 * the deadline, and an established idle conversation may be silent indefinitely. */
internal suspend fun Flow<NativeTimelineEvent>.collectTimeline(
	timeoutMs: Long = TIMELINE_BOOTSTRAP_TIMEOUT_MS,
	consume: suspend (NativeTimelineEvent) -> Unit,
) = coroutineScope {
	val deadline = launch {
		delay(timeoutMs)
		throw NativeApiException("timeout", null, "Conversation snapshot timed out")
	}
	try {
		collect { event ->
			ensureActive()
			if (event is NativeTimelineBootstrapEvent || event is NativeTimelineSnapshotEvent) deadline.cancel()
			consume(event)
		}
	} finally {
		deadline.cancel()
	}
}

internal fun NativeTimelineUiState.afterStreamFailure(code: String): NativeTimelineUiState {
	val issue = nativeConnectionIssue(code)
	val report = snapshot == null || issue?.stopsAutomaticReconnect == true
	return copy(
		isLoading = false,
		isRefreshing = false,
		liveConnected = false,
		liveError = code,
		pendingApproval = null,
		pendingQuestion = null,
		questionDrafts = emptyMap(),
		controlsStale = true,
		controlsPanel = null,
		pendingDangerPermission = null,
		dangerConfirmed = false,
		errorCode = if (report) code else errorCode,
		errorMessage = if (report) issue?.guidance ?: NativeStrings.conversationRetrying else errorMessage,
	)
}

internal fun NativeTimelineUiState.shouldResumeTimeline(tunnelRestarted: Boolean, backgroundMs: Long): Boolean {
	if (nativeConnectionIssue(errorCode)?.stopsAutomaticReconnect == true ||
		nativeConnectionIssue(liveError)?.stopsAutomaticReconnect == true) return false
	if (tunnelRestarted || snapshot == null || showingCachedReadModel) return true
	if (capabilities?.sessionEvents != true) return backgroundMs >= 20_000L
	if (!liveConnected) return true
	// After a full WebSocket ping interval an apparently live socket may be stale.
	// Don't interrupt active user interactions; a "running" flag older than 2 min is likely stale too.
	val runningProbablyStale = sessionActivity != "running" || backgroundMs >= 120_000L
	return backgroundMs >= 20_000L && pendingQuestion == null && pendingApproval == null &&
		pendingDangerPermission == null && !isSending && runningProbablyStale
}
