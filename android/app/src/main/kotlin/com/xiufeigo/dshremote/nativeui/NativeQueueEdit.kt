package com.xiufeigo.dshremote.nativeui

data class NativeQueueEdit(val id: String, val original: String, val text: String = original, val saving: Boolean = false)

internal fun NativeTimelineUiState.finishQueueEdit(saved: Boolean) =
	copy(isUpdatingQueue = false, queueEdit = if (saved) null else queueEdit?.copy(saving = false))

/** Defer until the acknowledgement arrives: the queue may publish a removal before RPC success. */
internal fun NativeTimelineUiState.recoverDepartedQueueEdit(): NativeTimelineUiState {
	val edit = queueEdit ?: return this
	if (edit.saving || !projections.hasInboxProjection || projections.inboxItems.any { it.id == edit.id }) return this
	if (edit.text.isBlank() || edit.text == edit.original) return copy(queueEdit = null)
	if (pendingPrompt != null || isSending || isRestoringComposer || persistenceBlocked) return this
	val merged = if (draft.isEmpty()) edit.text else "$draft\n${edit.text}"
	if (merged.length > MAX_DRAFT_LENGTH) return this
	return copy(queueEdit = null, draft = merged, mutationNotice = "消息已离队，未保存的编辑已追加到草稿")
}

internal class NativeQueueActions(vm: NativeTimelineViewModel) {
	val edit = vm::editQueuedMessage
	val remove = vm::removeQueuedMessage
	val steer = vm::steerQueuedMessage
	val resume = vm::resumeMessageQueue
}
