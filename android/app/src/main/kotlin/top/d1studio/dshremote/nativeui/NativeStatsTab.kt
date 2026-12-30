package top.d1studio.dshremote.nativeui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import top.d1studio.dshremote.designsystem.DshSurfaceCard
import top.d1studio.dshremote.designsystem.DshSurfaceCardVariant
import top.d1studio.dshremote.designsystem.DshTheme
import java.util.Locale

/**
 * Native `统计` (Statistics) tab displaying whole-session token usage, cache hit rate,
 * generation speed, context breakdown, and per-turn timing ledger.
 */
@Composable
internal fun NativeStatsTab(
	state: NativeTimelineUiState,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val stats = state.projections.sessionStats
	val usage = state.projections.tokenUsage
	val pressure = state.projections.contextPressure
	val breakdown = state.projections.contextBreakdown
	val turns = state.turnMetas

	val turnCount = stats?.turns?.takeIf { it > 0 } ?: turns.size.coerceAtLeast(
		state.snapshot?.messages?.count { it.role == "user" } ?: 0,
	)
	val stepCount = stats?.steps?.takeIf { it > 0 } ?: turns.sumOf { it.stepCount }.coerceAtLeast(
		state.snapshot?.messages?.count { it.role == "tool" || it.role == "assistant" } ?: 0,
	)

	Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
		Column(
			modifier = Modifier
				.fillMaxSize()
				.widthIn(max = dims.chatReadingMaxWidth)
				.verticalScroll(rememberScrollState())
				.padding(horizontal = spacing.xl, vertical = spacing.lg),
			verticalArrangement = Arrangement.spacedBy(spacing.lg),
		) {
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
				MetricCard(title = "轮次 / 步数", value = "$turnCount 轮 · $stepCount 步", modifier = Modifier.weight(1f))
				MetricCard(
					title = "总 Token 用量",
					value = usage?.let { formatCompactTokens(it.totalTokens) } ?: "—",
					modifier = Modifier.weight(1f),
				)
			}
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
				MetricCard(
					title = "缓存命中率",
					value = usage?.cacheHitPercent?.let { "$it%" } ?: "—",
					modifier = Modifier.weight(1f),
				)
				MetricCard(
					title = "生成速度",
					value = stats?.tokensPerSecond?.let { String.format(Locale.US, "%.1f tok/s", it) } ?: "—",
					modifier = Modifier.weight(1f),
				)
			}
			if (stats != null && (stats.llmMs > 0L || stats.toolMs > 0L)) {
				Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
					MetricCard(title = "模型累计耗时", value = formatDurationZh(stats.llmMs), modifier = Modifier.weight(1f))
					MetricCard(title = "工具累计耗时", value = formatDurationZh(stats.toolMs), modifier = Modifier.weight(1f))
				}
			}

			val hasContextData = (pressure != null && pressure.limitTokens > 0) || breakdown.isNotEmpty()
			if (hasContextData) {
				DshSurfaceCard(variant = DshSurfaceCardVariant.Standard, contentPadding = spacing.lg) {
					BasicText("上下文占用", style = typography.bodyStrong14(colors.labelPrimary))
					Spacer(Modifier.height(spacing.sm))
					if (pressure != null && pressure.limitTokens > 0) {
						Row(
							modifier = Modifier.fillMaxWidth(),
							horizontalArrangement = Arrangement.SpaceBetween,
						) {
							BasicText(
								"${formatCompactTokens(pressure.usedTokens)} / ${formatCompactTokens(pressure.limitTokens)} tok",
								style = typography.caption12(colors.labelSecondary),
							)
							BasicText("${pressure.percent}%", style = typography.captionStrong12(colors.labelPrimary))
						}
						Spacer(Modifier.height(spacing.xs))
						Box(
							modifier = Modifier
								.fillMaxWidth()
								.height(dims.progressBarHeight)
								.clip(shapes.pill)
								.background(colors.selectorBg),
						) {
							Box(
								modifier = Modifier
									.fillMaxWidth(pressure.ratio.toFloat().coerceIn(0f, 1f))
									.height(dims.progressBarHeight)
									.clip(shapes.pill)
									.background(
										if (pressure.percent >= 85) colors.stateWarningPrimary else colors.brandPrimary,
									),
							)
						}
					}
					if (breakdown.isNotEmpty()) {
						Spacer(Modifier.height(spacing.md))
						breakdown.forEach { item ->
							Row(
								modifier = Modifier.fillMaxWidth().padding(vertical = spacing.xxs),
								horizontalArrangement = Arrangement.SpaceBetween,
							) {
								BasicText(item.label, style = typography.caption12(colors.labelSecondary))
								BasicText("${formatCompactTokens(item.tokens)} tok", style = typography.caption12(colors.labelPrimary))
							}
						}
					}
				}
			}

			if (turns.isNotEmpty()) {
				DshSurfaceCard(variant = DshSurfaceCardVariant.Standard, contentPadding = spacing.lg) {
					BasicText("轮次明细", style = typography.bodyStrong14(colors.labelPrimary))
					Spacer(Modifier.height(spacing.sm))
					turns.forEach { t ->
						val duration = if (t.startedAt != null && t.endedAt != null) {
							formatDurationZh((t.endedAt - t.startedAt).coerceAtLeast(0L))
						} else if (t.status == "running") "进行中" else "—"
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.padding(vertical = spacing.xs),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(spacing.md),
						) {
							BasicText("第 ${t.turn} 轮", style = typography.secondaryStrong13(colors.labelPrimary))
							BasicText("${t.stepCount} 步", style = typography.caption12(colors.labelTertiary))
							Spacer(Modifier.weight(1f))
							BasicText(
								text = when (t.status) {
									"error" -> "失败"
									"interrupted" -> "已中断"
									"running" -> "运行中"
									else -> "完成"
								},
								style = typography.caption12(
									if (t.status == "error") colors.stateErrorPrimary else colors.labelSecondary,
								),
							)
							BasicText(duration, style = typography.captionStrong12(colors.labelSecondary))
						}
					}
				}
			}
		}
	}
}

@Composable
private fun MetricCard(
	title: String,
	value: String,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography
	DshSurfaceCard(
		modifier = modifier,
		variant = DshSurfaceCardVariant.Standard,
		contentPadding = spacing.lg,
	) {
		BasicText(title, style = typography.caption12(colors.labelTertiary))
		Spacer(Modifier.height(spacing.xs))
		BasicText(value, style = typography.heading16(colors.labelPrimary))
	}
}

internal fun formatCompactTokens(tokens: Long): String = when {
	tokens >= 1_000_000L -> String.format(Locale.US, "%.2fM", tokens / 1_000_000.0)
	tokens >= 1_000L -> String.format(Locale.US, "%.1fK", tokens / 1_000.0)
	else -> tokens.toString()
}

internal fun formatDurationZh(ms: Long): String {
	val sec = ms / 1_000.0
	return if (sec < 60.0) {
		String.format(Locale.US, "%.1f秒", sec)
	} else {
		val whole = (ms / 1_000L).toInt()
		"${whole / 60}分${whole % 60}秒"
	}
}
