package top.d1studio.dshremote.nativeui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import top.d1studio.dshremote.designsystem.DshAnchoredPopover
import top.d1studio.dshremote.designsystem.DshContextRingIcon
import top.d1studio.dshremote.designsystem.DshHairlineDivider
import top.d1studio.dshremote.designsystem.DshTheme
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val periodAliases = mapOf(
	"week" to 10_080,
	"month" to 43_200,
	"year" to 525_600,
	"day" to 1_440,
	"hour" to 60,
	"minute" to 1,
)

private val periodRegex = Regex("""^(\d+)\s*([mhdwy])$""")

internal fun quotaPeriodMinutes(key: String): Int {
	val lower = key.trim().lowercase(Locale.ROOT)
	periodAliases[lower]?.let { return it }
	val m = periodRegex.find(lower) ?: return Int.MAX_VALUE
	val n = m.groupValues[1].toIntOrNull() ?: return Int.MAX_VALUE
	val unit = when (m.groupValues[2]) {
		"m" -> 1
		"h" -> 60
		"d" -> 1_440
		"w" -> 10_080
		"y" -> 525_600
		else -> return Int.MAX_VALUE
	}
	return n * unit
}

internal fun quotaPrimaryWindow(windows: List<NativeQuotaWindow>): NativeQuotaWindow? =
	windows.filter { it.remainingPercent != null }
		.minByOrNull { quotaPeriodMinutes(it.key) }

internal fun quotaWindowLabel(key: String): String = when (key.lowercase(Locale.ROOT)) {
	"5h" -> "滚动"
	"1h" -> "小时"
	"1d" -> "日"
	"7d", "week" -> "周"
	"30d", "month" -> "月"
	"1y", "year" -> "年"
	"balance" -> "余额"
	"bonus" -> "赠送"
	"topup" -> "充值"
	"plan" -> "套餐"
	"period" -> "本期剩余"
	"credits" -> "剩余 / 总量"
	"subscription" -> "订阅额度"
	"expires" -> "订阅到期"
	"blocked" -> "暂停调用"
	"quota" -> "总额度"
	"today" -> "今日"
	"used" -> "已用"
	else -> "窗口"
}

private fun isOfficialStepfun(reading: NativeQuotaReading): Boolean =
	reading.family == "stepfun" && (reading.stepfunSource == "step-plan" || reading.stepfunSource == "balance")

private fun isOfficialMimo(reading: NativeQuotaReading): Boolean =
	reading.family == "mimo" && (reading.mimoSource == "token-plan" || reading.mimoSource == "balance")

private fun hasOfficialQuotaSource(reading: NativeQuotaReading): Boolean =
	isOfficialStepfun(reading) || isOfficialMimo(reading)

internal fun quotaFamilyLabel(reading: NativeQuotaReading): String = when {
	isOfficialStepfun(reading) -> if (reading.stepfunSource == "step-plan") "StepFun 套餐" else "StepFun 钱包"
	isOfficialMimo(reading) -> when {
		reading.mimoError == "unsupported-team" -> "MiMo 团队套餐（ttp-）"
		reading.mimoSource == "token-plan" -> "MiMo 套餐（tp-）"
		else -> "MiMo 钱包（sk-）"
	}
	reading.family == "deepseek-account" -> "DeepSeek 账号"
	reading.family == "deepseek-official" -> "DeepSeek"
	reading.family == "commandcode" -> "Command Code"
	else -> reading.providerLabel ?: reading.family ?: reading.provider ?: "额度"
}

internal fun quotaQueryErrorText(reading: NativeQuotaReading): String {
	if (isOfficialStepfun(reading)) {
		when (reading.stepfunError) {
			"unauthorized" -> return "StepFun 拒绝了请求，请检查「设置 → 模型」中的密钥和 Base URL。"
			"unavailable" -> return "StepFun 用量查询暂时不可用，请稍后刷新。"
			"source-changed" -> return "StepFun 通道配置已更改，请刷新重试。"
			"no-plan" -> return "未找到此密钥对应的 Step Plan，请检查订阅状态和 /step_plan/v1 地址。"
			"limited" -> return "StepFun 查询过于频繁，请稍后重试。"
		}
	}
	if (isOfficialMimo(reading)) {
		when (reading.mimoError) {
			"unsupported-team" -> return "暂不支持用 ttp- 团队密钥查询用量，请在 MiMo 控制台查看。"
			"wrong-key" -> return "请在「设置 → 模型」检查密钥类型。个人套餐使用 tp- 密钥，钱包使用 sk- 密钥。"
			"unauthorized" -> return "MiMo 拒绝了此密钥，请检查「设置 → 模型」中的密钥、区域和查询权限。"
			"source-changed" -> return "MiMo 通道配置已更改，请刷新重试。"
			"unavailable" -> return "MiMo 用量查询暂时不可用，请稍后刷新。"
		}
	}
	return reading.message?.takeIf { it.isNotBlank() } ?: "额度查询失败"
}

private fun formatResetLabel(win: NativeQuotaWindow): String {
	val raw = win.resetsAtIso ?: return ""
	val epochMs = runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull() ?: return ""
	val zone = ZoneId.systemDefault()
	val at = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDateTime()
	val now = LocalDateTime.now(zone)
	val clock = at.format(DateTimeFormatter.ofPattern("HH:mm"))
	val formattedDate = when {
		at.toLocalDate() == now.toLocalDate() -> clock
		at.year == now.year -> at.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
		else -> at.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
	}
	if (win.key == "period") return "本期结束 $formattedDate"
	val diffMs = epochMs - System.currentTimeMillis()
	if (diffMs in 0L until 86_400_000L) {
		val mins = (diffMs / 60_000L).coerceAtLeast(0L)
		val dur = when {
			mins < 1L -> "<1m"
			mins < 60L -> "${mins}m"
			else -> {
				val h = mins / 60L
				val m = mins % 60L
				if (m > 0L) "${h}h${m}m" else "${h}h"
			}
		}
		return "${dur}后重置"
	}
	return "重置 $formattedDate"
}

private fun formatTextReading(win: NativeQuotaWindow): String {
	val text = win.text.orEmpty()
	if (win.key != "expires" || text.isBlank()) return text
	return runCatching {
		if (Regex("""^\d{4}-\d{2}-\d{2}$""").matches(text)) {
			LocalDate.parse(text).format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
		} else {
			Instant.parse(text).atZone(ZoneId.systemDefault())
				.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
		}
	}.getOrDefault(text)
}

private fun formatClockFromMillis(epochMs: Long): String =
	SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochMs))

/**
 * 1:1 native port of `dsh-meter`'s composer dock ring + Liquid Glass quota popover.
 * Pure API-key mode: never prompts for server-side browser login.
 */
@Composable
internal fun NativeQuotaMeterDockItem(
	reading: NativeQuotaReading,
	expanded: Boolean,
	isRefreshing: Boolean,
	onToggle: () -> Unit,
	onDismiss: () -> Unit,
	onRefresh: () -> Unit,
) {
	if (reading.status == "unsupported") return
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography

	val percentWindows = reading.windows.filter { it.remainingPercent != null }
	val textWindows = reading.windows.filter { !it.text.isNullOrBlank() }
	val blocked = textWindows.firstOrNull { it.key == "blocked" }
	val primary = quotaPrimaryWindow(percentWindows)
	val remaining = primary?.remainingPercent
	val primaryText = textWindows.firstOrNull { it.key == "balance" } ?: textWindows.firstOrNull()

	fun toneColor(rem: Double?) = when {
		rem == null -> colors.labelTertiary
		rem <= 10.0 -> colors.stateErrorPrimary
		rem <= 30.0 -> colors.stateWarningPrimary
		else -> colors.labelTertiary
	}

	val triggerTone = when {
		blocked != null || reading.status == "error" -> colors.stateErrorPrimary
		else -> toneColor(remaining)
	}

	Box {
		Row(
			modifier = Modifier
				.clip(shapes.xs)
				.clickable(onClick = onToggle)
				.padding(horizontal = spacing.xs, vertical = spacing.xxs),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.xs),
		) {
			when {
				reading.status == "ok" && blocked != null -> {
					BasicText("暂停调用", style = typography.micro11(colors.stateErrorPrimary), maxLines = 1)
				}
				reading.status == "ok" && remaining != null -> {
					DshContextRingIcon(
						percent = remaining.roundToInt(),
						color = triggerTone,
						trackColor = colors.borderL3,
						size = dims.contextRingSize,
					)
					BasicText(
						text = "${remaining.roundToInt()}%",
						style = typography.micro11(triggerTone),
						maxLines = 1,
					)
				}
				reading.status == "ok" && primaryText != null -> {
					BasicText(
						text = formatTextReading(primaryText),
						style = typography.micro11(colors.labelTertiary),
						maxLines = 1,
					)
				}
				reading.status == "no-credential" -> {
					DshContextRingIcon(
						percent = 0,
						color = colors.labelTertiary,
						trackColor = colors.borderL3,
						size = dims.contextRingSize,
					)
					BasicText(
						text = if (reading.family == "deepseek-account") "未登录账号" else "未配置密钥",
						style = typography.micro11(colors.labelTertiary),
						maxLines = 1,
					)
				}
				reading.status == "error" -> {
					DshContextRingIcon(
						percent = 0,
						color = colors.stateErrorPrimary,
						trackColor = colors.borderL3,
						size = dims.contextRingSize,
					)
					BasicText("!", style = typography.microStrong11(colors.stateErrorPrimary), maxLines = 1)
				}
				else -> {
					DshContextRingIcon(
						percent = 0,
						color = colors.labelTertiary,
						trackColor = colors.borderL3,
						size = dims.contextRingSize,
					)
					BasicText("…", style = typography.micro11(colors.labelTertiary), maxLines = 1)
				}
			}
		}

		DshAnchoredPopover(
			expanded = expanded,
			onDismissRequest = onDismiss,
			width = dims.quotaPopoverWidth,
			preferAbove = true,
			alignEnd = true,
		) {
			Column(
				modifier = Modifier.fillMaxWidth().padding(spacing.md),
				verticalArrangement = Arrangement.spacedBy(spacing.sm),
			) {
				// Header
				Row(
					modifier = Modifier.fillMaxWidth(),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(spacing.sm),
				) {
					Row(
						modifier = Modifier.weight(1f),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(spacing.xs),
					) {
						BasicText(
							text = quotaFamilyLabel(reading),
							style = typography.secondaryStrong13(colors.labelPrimary),
							maxLines = 1,
							overflow = TextOverflow.Ellipsis,
							modifier = Modifier.weight(1f, fill = false),
						)
						if (!hasOfficialQuotaSource(reading)) {
							BasicText("额度限制", style = typography.micro11(colors.labelTertiary), maxLines = 1)
						}
					}
					if (remaining != null) {
						BasicText(
							text = "剩余 ${remaining.roundToInt()}%",
							style = typography.captionStrong12(colors.labelPrimary),
							maxLines = 1,
						)
					}
				}

				when {
					reading.status == "no-credential" -> {
						val msg = if (reading.family == "deepseek-account") {
							"请先在「设置 → 账号」登录 DeepSeek 账号。"
						} else {
							reading.message?.takeIf { it.isNotBlank() } ?: "请在「设置 → 模型」中配置对应 API 密钥后刷新。"
						}
						BasicText(msg, style = typography.caption12(colors.labelSecondary))
					}
					reading.status == "error" -> {
						BasicText(quotaQueryErrorText(reading), style = typography.caption12(colors.stateErrorPrimary))
					}
					percentWindows.isEmpty() && textWindows.isEmpty() -> {
						BasicText("该套餐没有返回用量窗口。", style = typography.caption12(colors.labelTertiary))
					}
					else -> {
						if (percentWindows.size == 1) {
							val single = percentWindows.first()
							val rem = single.remainingPercent ?: 0.0
							val barColor = toneColor(rem)
							Box(
								modifier = Modifier
									.fillMaxWidth()
									.height(dims.quotaBarHeight)
									.clip(shapes.pill)
									.background(colors.interactiveBgHover),
							) {
								Box(
									modifier = Modifier
										.fillMaxWidth((rem / 100.0).toFloat().coerceIn(0.02f, 1f))
										.height(dims.quotaBarHeight)
										.clip(shapes.pill)
										.background(barColor),
								)
							}
							val resetStr = formatResetLabel(single)
							if (resetStr.isNotEmpty() || single.key == "subscription") {
								Row(
									modifier = Modifier.fillMaxWidth(),
									horizontalArrangement = Arrangement.SpaceBetween,
								) {
									if (single.key == "subscription") {
										BasicText("订阅额度", style = typography.micro11(colors.labelSecondary))
									}
									if (resetStr.isNotEmpty()) {
										BasicText(resetStr, style = typography.micro11(colors.labelTertiary))
									}
								}
							}
						} else if (percentWindows.size > 1) {
							Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
								percentWindows.forEach { win ->
									val rem = win.remainingPercent ?: 0.0
									val rowTone = toneColor(rem)
									val resetStr = formatResetLabel(win)
									val valText = if (!win.detail.isNullOrBlank()) {
										"${win.detail} · ${rem.roundToInt()}%"
									} else {
										"${rem.roundToInt()}%"
									}
									Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
										Row(
											modifier = Modifier.fillMaxWidth(),
											verticalAlignment = Alignment.CenterVertically,
											horizontalArrangement = Arrangement.spacedBy(spacing.xs),
										) {
											BasicText(
												text = quotaWindowLabel(win.key),
												style = typography.caption12(colors.labelSecondary),
												maxLines = 1,
											)
											if (win.key != "period" && win.key != "subscription") {
												BasicText(win.key, style = typography.micro11(colors.labelTertiary), maxLines = 1)
											}
											Spacer(Modifier.weight(1f))
											if (resetStr.isNotEmpty()) {
												BasicText(resetStr, style = typography.micro11(colors.labelTertiary), maxLines = 1)
											}
											BasicText(
												text = valText,
												style = typography.captionStrong12(
													if (rem <= 30.0) rowTone else colors.labelPrimary,
												),
												maxLines = 1,
											)
										}
										Box(
											modifier = Modifier
												.fillMaxWidth()
												.height(dims.quotaRowBarHeight)
												.clip(shapes.pill)
												.background(colors.interactiveBgHover),
										) {
											Box(
												modifier = Modifier
													.fillMaxWidth((rem / 100.0).toFloat().coerceIn(0.02f, 1f))
													.height(dims.quotaRowBarHeight)
													.clip(shapes.pill)
													.background(rowTone),
											)
										}
									}
								}
							}
						}

						if (textWindows.isNotEmpty()) {
							Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
								textWindows.forEach { win ->
									val isBlocked = win.key == "blocked"
									Row(
										modifier = Modifier.fillMaxWidth(),
										horizontalArrangement = Arrangement.SpaceBetween,
										verticalAlignment = Alignment.CenterVertically,
									) {
										BasicText(
											text = quotaWindowLabel(win.key),
											style = typography.caption12(if (isBlocked) colors.stateErrorPrimary else colors.labelSecondary),
										)
										BasicText(
											text = formatTextReading(win),
											style = typography.captionStrong12(if (isBlocked) colors.stateErrorPrimary else colors.labelPrimary),
											maxLines = 1,
											overflow = TextOverflow.Ellipsis,
										)
									}
								}
							}
						}
					}
				}

				DshHairlineDivider(color = colors.borderL2)
				Row(
					modifier = Modifier.fillMaxWidth(),
					horizontalArrangement = Arrangement.SpaceBetween,
					verticalAlignment = Alignment.CenterVertically,
				) {
					val timeLabel = reading.fetchedAtMs?.let { "更新于 ${formatClockFromMillis(it)}" } ?: "实时额度"
					BasicText(timeLabel, style = typography.micro11(colors.labelTertiary))
					BasicText(
						text = if (isRefreshing) "刷新中…" else "刷新",
						style = typography.microStrong11(colors.labelSecondary),
						modifier = Modifier
							.clip(shapes.xs)
							.clickable(enabled = !isRefreshing, onClick = onRefresh)
							.padding(horizontal = spacing.sm, vertical = spacing.xxs),
					)
				}
			}
		}
	}
}
