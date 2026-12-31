package com.xiufeigo.dshremote.nativeui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import com.xiufeigo.dshremote.designsystem.DshCloseIcon
import com.xiufeigo.dshremote.designsystem.DshIconButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import com.xiufeigo.dshremote.designsystem.DshGlassContainer
import com.xiufeigo.dshremote.designsystem.DshSearchIcon
import com.xiufeigo.dshremote.designsystem.DshSurfaceCard
import com.xiufeigo.dshremote.designsystem.DshSurfaceCardVariant
import com.xiufeigo.dshremote.designsystem.DshTextField
import com.xiufeigo.dshremote.designsystem.DshTheme
import com.xiufeigo.dshremote.designsystem.LocalDshGlassBackdrop
import com.xiufeigo.dshremote.designsystem.dshHairlineWidth
import com.xiufeigo.dshremote.glassspike.glassBackdropSource
import com.xiufeigo.dshremote.glassspike.rememberGlassBackdropState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Native `轨迹` (Trajectory) tab inspecting every durable turn/step/tool record in the session.
 */
@Composable
internal fun NativeTrajectoryTab(
	state: NativeTimelineUiState,
	onOpenFilePreview: ((String) -> Unit)? = null,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography

	var filter by remember { mutableStateOf("all") }
	var query by remember { mutableStateOf("") }
	var searchOpen by remember { mutableStateOf(false) }
	val searchFocusRequester = remember { FocusRequester() }
	LaunchedEffect(searchOpen) {
		if (searchOpen) {
			try {
				searchFocusRequester.requestFocus()
			} catch (_: Exception) {
			}
		}
	}
	BackHandler(enabled = searchOpen) {
		query = ""
		searchOpen = false
	}
	val mergedMessages = remember(state.snapshot?.messages) {
		mergeNativeToolMessages(state.snapshot?.messages.orEmpty())
	}
	val filtered = remember(mergedMessages, filter, query) {
		val needle = query.trim()
		mergedMessages.filter { msg ->
			val matchesFilter = when (filter) {
				"tools" -> msg.role == "tool"
				"reasoning" -> msg.role == "assistant"
				"errors" -> msg.status == "error" || msg.resultIsError == true
				else -> true
			}
			val matchesQuery = needle.isEmpty() ||
				msg.text.contains(needle, ignoreCase = true) ||
				msg.toolName?.contains(needle, ignoreCase = true) == true ||
				msg.arguments?.contains(needle, ignoreCase = true) == true
			matchesFilter && matchesQuery
		}
	}

	val density = LocalDensity.current
	val trajBackdrop = rememberGlassBackdropState()
	var filterHeaderHeightPx by remember { mutableIntStateOf(0) }
	val filterHeaderHeightDp = with(density) { filterHeaderHeightPx.toDp() }

	CompositionLocalProvider(LocalDshGlassBackdrop provides trajBackdrop) {
		Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
			Box(
				modifier = Modifier
					.widthIn(max = dims.chatReadingMaxWidth)
					.fillMaxSize(),
			) {
				if (filtered.isEmpty()) {
					Box(
						modifier = Modifier
							.fillMaxWidth()
							.padding(top = filterHeaderHeightDp + spacing.section),
						contentAlignment = Alignment.Center,
					) {
						BasicText("暂无轨迹记录", style = typography.secondary13(colors.labelTertiary))
					}
				} else {
					LazyColumn(
						modifier = Modifier
							.fillMaxSize()
							.glassBackdropSource(trajBackdrop)
							.background(colors.bgBase)
							.padding(horizontal = spacing.xl),
						contentPadding = PaddingValues(top = filterHeaderHeightDp + spacing.md, bottom = spacing.section),
						verticalArrangement = Arrangement.spacedBy(spacing.sm),
					) {
						items(filtered, key = { it.id }) { msg ->
						val timeFmt = remember(msg.timestamp) { formatClockTime(msg.timestamp) }
						DshSurfaceCard(
							variant = if (msg.status == "error" || msg.resultIsError == true) DshSurfaceCardVariant.Error else DshSurfaceCardVariant.Standard,
							contentPadding = spacing.md,
						) {
							Row(
								modifier = Modifier.fillMaxWidth(),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(spacing.sm),
							) {
								Box(
									modifier = Modifier
										.clip(shapes.xs)
										.background(colors.selectorBg)
										.padding(horizontal = spacing.xs + spacing.xxs, vertical = spacing.xxs),
								) {
									BasicText(
										text = when (msg.role) {
											"user" -> "用户"
											"assistant" -> "助手"
											"tool" -> "工具"
											else -> "系统"
										},
										style = typography.microStrong11(colors.labelSecondary),
									)
								}
								BasicText(
									text = "#${msg.seq}",
									style = typography.micro10(colors.labelTertiary),
								)
								BasicText(
									text = timeFmt,
									style = typography.micro10(colors.labelCaption),
								)
								Spacer(Modifier.weight(1f))
								BasicText(
									text = when (msg.status) {
										"running" -> "运行中"
										"error" -> "失败"
										"interrupted" -> "已中断"
										else -> "完成"
									},
									style = typography.micro11(
										if (msg.status == "error") colors.stateErrorPrimary else colors.labelTertiary,
									),
								)
							}
							Spacer(Modifier.height(spacing.xs))
							if (msg.role == "tool") {
								NativeToolCardView(
									message = msg,
									meta = msg.callId?.let { state.toolMetas[it] },
									autoReviewBadge = msg.callId?.let { state.projections.autoReviewByCallId[it] },
									onOpenFilePreview = onOpenFilePreview,
								)
							} else {
								BasicText(
									text = stripMarkdownForPreview(
										msg.text.ifBlank { msg.reasoning.orEmpty().ifBlank { "（无文本内容）" } },
									),
									style = typography.secondary13(colors.labelPrimary),
									maxLines = 4,
									overflow = TextOverflow.Ellipsis,
								)
							}
						}
					}
					}
				}
				DshGlassContainer(
					solidColor = colors.bgBase,
					cornerRadius = spacing.zero,
					showSpecularRim = false,
					glassTintAlpha = if (colors.isDark) 0.64f else 0.74f,
					modifier = Modifier
						.align(Alignment.TopCenter)
						.fillMaxWidth()
						.onSizeChanged { filterHeaderHeightPx = it.height },
				) {
					Column(
						modifier = Modifier
							.fillMaxWidth()
							.padding(horizontal = spacing.xl, vertical = spacing.md),
						verticalArrangement = Arrangement.spacedBy(spacing.sm),
					) {
						Row(
							modifier = Modifier.fillMaxWidth(),
							horizontalArrangement = Arrangement.spacedBy(spacing.sm),
							verticalAlignment = Alignment.CenterVertically,
						) {
							listOf("all" to "全部", "tools" to "工具调用", "reasoning" to "思考与回复", "errors" to "错误").forEach { (id, label) ->
								val selected = filter == id
								Box(
									modifier = Modifier
										.clip(shapes.pill)
										.background(if (selected) colors.stateBusinessTertiary else colors.selectorBg)
										.border(
											dshHairlineWidth(),
											if (selected) colors.stateBusinessPrimary else colors.borderL2,
											shapes.pill,
										)
										.clickable { filter = id }
										.padding(horizontal = spacing.md, vertical = spacing.xs),
								) {
									BasicText(
										text = label,
										style = typography.captionStrong12(
											if (selected) colors.stateBusinessPrimary else colors.labelSecondary,
										),
									)
								}
							}
							Spacer(Modifier.weight(1f))
							DshIconButton(
								contentDesc = "搜索轨迹",
								onClick = {
									searchOpen = !searchOpen
									if (!searchOpen) query = ""
								},
								tint = if (searchOpen) colors.stateBusinessPrimary else colors.labelSecondary,
								iconSize = dims.iconSm,
								containerSize = dims.sidebarActionButtonSize,
							) { tint, size -> DshSearchIcon(tint, size) }
						}
						if (searchOpen) {
							DshTextField(
								value = query,
								onValueChange = { query = it },
								placeholder = "筛选轨迹内容、工具名或参数…",
								compact = true,
								focusRequester = searchFocusRequester,
								leading = { DshSearchIcon(color = colors.labelTertiary, size = dims.iconSm) },
								trailing = {
									DshIconButton(
										contentDesc = "关闭搜索",
										onClick = {
											query = ""
											searchOpen = false
										},
										tint = colors.labelTertiary,
										iconSize = dims.iconXs,
										containerSize = dims.codeToolbarIconButtonSize,
									) { tint, size -> DshCloseIcon(tint, size) }
								},
							)
						}
					}
				}
			}
		}
	}
}

internal fun formatClockTime(epochMs: Long): String {
	if (epochMs <= 0L) return ""
	val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
	return fmt.format(Date(epochMs))
}

private val trajectoryMarkdownLinkRegex = Regex("""\[([^\]]+)\]\([^)]*\)""")
private val trajectoryMarkdownHeadingRegex = Regex("""(?m)^\s{0,3}#{1,6}\s+""")

internal fun stripMarkdownForPreview(raw: String): String = raw
	.replace(trajectoryMarkdownLinkRegex, "$1")
	.replace(trajectoryMarkdownHeadingRegex, "")
	.replace("**", "")
	.replace("__", "")
	.replace("~~", "")
	.replace("`", "")
	.trim()
