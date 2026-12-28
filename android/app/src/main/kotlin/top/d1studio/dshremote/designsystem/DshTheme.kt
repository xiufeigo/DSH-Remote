package top.d1studio.dshremote.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.floor

/**
 * Official DeepSeek Harness 0.4.0-rc.1 semantic color tokens consumed by Native UI.
 * All values come directly from [DshOfficial04Tokens] (generated from the pinned snapshot);
 * no hex literals belong in this layer or in feature screens.
 */
@Immutable
data class DshColorScheme(
	val isDark: Boolean,
	val bgBase: Color,
	val bgLayer1: Color,
	val bgLayer2: Color,
	val bgLayer3: Color,
	val sidebarFill: Color,
	val labelPrimary: Color,
	val labelSecondary: Color,
	val labelTertiary: Color,
	val labelOnColor: Color,
	val labelPrimaryForeground: Color,
	val labelLink: Color,
	val cardFill: Color,
	val borderL1: Color,
	val borderL2: Color,
	val borderL3: Color,
	val borderL4: Color,
	val borderSelected: Color,
	val stateBusinessPrimary: Color,
	val stateDonePrimary: Color,
	val stateSuccessPrimary: Color,
	val stateWarningPrimary: Color,
	val stateErrorPrimary: Color,
	val stateErrorSurface: Color,
	val settingsCardFill: Color,
	val settingsCardStroke: Color,
	val menuSurfaceFill: Color,
	val menuGroupHeaderFill: Color,
	val menuStroke: Color,
	val focusRing: Color,
	val buttonPrimaryFill: Color,
	val buttonPrimaryHover: Color,
	val buttonElevatedFill: Color,
	val buttonFloatingHover: Color,
	val interactiveBgHover: Color,
	val interactiveBgActive: Color,
	val codeBlockBg: Color,
	val inlineCodeBg: Color,
	val toastBg: Color,
	val toastLabel: Color,
)

fun dshColorScheme(darkTheme: Boolean): DshColorScheme = if (darkTheme) {
	DshColorScheme(
		isDark = true,
		bgBase = Color(DshOfficial04Tokens.Dark.bgBase),
		bgLayer1 = Color(DshOfficial04Tokens.Dark.bgLayer1),
		bgLayer2 = Color(DshOfficial04Tokens.Dark.bgLayer2),
		bgLayer3 = Color(DshOfficial04Tokens.Dark.bgLayer3),
		sidebarFill = Color(DshOfficial04Tokens.Dark.sidebarFill),
		labelPrimary = Color(DshOfficial04Tokens.Dark.labelPrimary),
		labelSecondary = Color(DshOfficial04Tokens.Dark.labelSecondary),
		labelTertiary = Color(DshOfficial04Tokens.Dark.labelTertiary),
		labelOnColor = Color(DshOfficial04Tokens.Dark.labelOnColor),
		labelPrimaryForeground = Color(DshOfficial04Tokens.Dark.labelPrimaryForeground),
		labelLink = Color(DshOfficial04Tokens.Dark.labelLink),
		cardFill = Color(DshOfficial04Tokens.Dark.cardFill),
		borderL1 = Color(DshOfficial04Tokens.Dark.borderL1),
		borderL2 = Color(DshOfficial04Tokens.Dark.borderL2),
		borderL3 = Color(DshOfficial04Tokens.Dark.borderL3),
		borderL4 = Color(DshOfficial04Tokens.Dark.borderL4),
		borderSelected = Color(DshOfficial04Tokens.Dark.borderSelected),
		stateBusinessPrimary = Color(DshOfficial04Tokens.Dark.stateBusinessPrimary),
		stateDonePrimary = Color(DshOfficial04Tokens.Dark.stateDonePrimary),
		stateSuccessPrimary = Color(DshOfficial04Tokens.Dark.stateSuccessPrimary),
		stateWarningPrimary = Color(DshOfficial04Tokens.Dark.stateWarningPrimary),
		stateErrorPrimary = Color(DshOfficial04Tokens.Dark.stateErrorPrimary),
		stateErrorSurface = Color(DshOfficial04Tokens.Dark.stateErrorSurface),
		settingsCardFill = Color(DshOfficial04Tokens.Dark.settingsCardFill),
		settingsCardStroke = Color(DshOfficial04Tokens.Dark.settingsCardStroke),
		menuSurfaceFill = Color(DshOfficial04Tokens.Dark.menuSurfaceFill),
		menuGroupHeaderFill = Color(DshOfficial04Tokens.Dark.menuGroupHeaderFill),
		// Official 0.4 menu stroke: dark uses border-l3, light uses border-l1.
		menuStroke = Color(DshOfficial04Tokens.Dark.borderL3),
		focusRing = Color(DshOfficial04Tokens.Dark.focusRing),
		buttonPrimaryFill = Color(DshOfficial04Tokens.Dark.buttonPrimaryFill),
		buttonPrimaryHover = Color(DshOfficial04Tokens.Dark.buttonPrimaryHover),
		buttonElevatedFill = Color(DshOfficial04Tokens.Dark.buttonElevatedFill),
		buttonFloatingHover = Color(DshOfficial04Tokens.Dark.buttonFloatingHover),
		interactiveBgHover = Color(DshOfficial04Tokens.Dark.interactiveBgHover),
		interactiveBgActive = Color(DshOfficial04Tokens.Dark.interactiveBgActive),
		codeBlockBg = Color(DshOfficial04Tokens.Dark.codeBlockBg),
		inlineCodeBg = Color(DshOfficial04Tokens.Dark.inlineCodeBg),
		toastBg = Color(DshOfficial04Tokens.Dark.toastBg),
		toastLabel = Color(DshOfficial04Tokens.Dark.toastLabel),
	)
} else {
	DshColorScheme(
		isDark = false,
		bgBase = Color(DshOfficial04Tokens.Light.bgBase),
		bgLayer1 = Color(DshOfficial04Tokens.Light.bgLayer1),
		bgLayer2 = Color(DshOfficial04Tokens.Light.bgLayer2),
		bgLayer3 = Color(DshOfficial04Tokens.Light.bgLayer3),
		sidebarFill = Color(DshOfficial04Tokens.Light.sidebarFill),
		labelPrimary = Color(DshOfficial04Tokens.Light.labelPrimary),
		labelSecondary = Color(DshOfficial04Tokens.Light.labelSecondary),
		labelTertiary = Color(DshOfficial04Tokens.Light.labelTertiary),
		labelOnColor = Color(DshOfficial04Tokens.Light.labelOnColor),
		labelPrimaryForeground = Color(DshOfficial04Tokens.Light.labelPrimaryForeground),
		labelLink = Color(DshOfficial04Tokens.Light.labelLink),
		cardFill = Color(DshOfficial04Tokens.Light.cardFill),
		borderL1 = Color(DshOfficial04Tokens.Light.borderL1),
		borderL2 = Color(DshOfficial04Tokens.Light.borderL2),
		borderL3 = Color(DshOfficial04Tokens.Light.borderL3),
		borderL4 = Color(DshOfficial04Tokens.Light.borderL4),
		borderSelected = Color(DshOfficial04Tokens.Light.borderSelected),
		stateBusinessPrimary = Color(DshOfficial04Tokens.Light.stateBusinessPrimary),
		stateDonePrimary = Color(DshOfficial04Tokens.Light.stateDonePrimary),
		stateSuccessPrimary = Color(DshOfficial04Tokens.Light.stateSuccessPrimary),
		stateWarningPrimary = Color(DshOfficial04Tokens.Light.stateWarningPrimary),
		stateErrorPrimary = Color(DshOfficial04Tokens.Light.stateErrorPrimary),
		stateErrorSurface = Color(DshOfficial04Tokens.Light.stateErrorSurface),
		settingsCardFill = Color(DshOfficial04Tokens.Light.settingsCardFill),
		settingsCardStroke = Color(DshOfficial04Tokens.Light.settingsCardStroke),
		menuSurfaceFill = Color(DshOfficial04Tokens.Light.menuSurfaceFill),
		menuGroupHeaderFill = Color(DshOfficial04Tokens.Light.menuGroupHeaderFill),
		menuStroke = Color(DshOfficial04Tokens.Light.borderL1),
		focusRing = Color(DshOfficial04Tokens.Light.focusRing),
		buttonPrimaryFill = Color(DshOfficial04Tokens.Light.buttonPrimaryFill),
		buttonPrimaryHover = Color(DshOfficial04Tokens.Light.buttonPrimaryHover),
		buttonElevatedFill = Color(DshOfficial04Tokens.Light.buttonElevatedFill),
		buttonFloatingHover = Color(DshOfficial04Tokens.Light.buttonFloatingHover),
		interactiveBgHover = Color(DshOfficial04Tokens.Light.interactiveBgHover),
		interactiveBgActive = Color(DshOfficial04Tokens.Light.interactiveBgActive),
		codeBlockBg = Color(DshOfficial04Tokens.Light.codeBlockBg),
		inlineCodeBg = Color(DshOfficial04Tokens.Light.inlineCodeBg),
		toastBg = Color(DshOfficial04Tokens.Light.toastBg),
		toastLabel = Color(DshOfficial04Tokens.Light.toastLabel),
	)
}

/** Official 0.4.0-rc.1 corner radius scale (`docs/ui-radius.zh.md`). */
@Immutable
data class DshRadiusScale(
	val xs: Dp = DshOfficial04Tokens.Radii.xsDp.dp,
	val sm: Dp = DshOfficial04Tokens.Radii.smDp.dp,
	val md: Dp = DshOfficial04Tokens.Radii.mdDp.dp,
	val lg: Dp = DshOfficial04Tokens.Radii.lgDp.dp,
	val xl: Dp = DshOfficial04Tokens.Radii.xlDp.dp,
	val panel: Dp = DshOfficial04Tokens.Radii.panelDp.dp,
)

/** Official 0.4.0-rc.1 paired fontSize/lineHeight scale (`gradient-shadow-text.css`). */
@Immutable
data class DshTypeToken(
	val fontSize: TextUnit,
	val lineHeight: TextUnit,
	val fontWeight: Int,
)

@Immutable
data class DshTypographyScale(
	val contentDefault: TextUnit = DshOfficial04Tokens.Typography.contentDefaultSp.sp,
	val secondaryDefault: TextUnit = DshOfficial04Tokens.Typography.secondaryDefaultSp.sp,
	val codeDefault: TextUnit = DshOfficial04Tokens.Typography.codeDefaultSp.sp,
	val terminalDefault: TextUnit = DshOfficial04Tokens.Typography.terminalDefaultSp.sp,
	val xl24: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.xl24SizeSp.sp,
		DshOfficial04Tokens.Typography.xl24LineHeightSp.sp,
		DshOfficial04Tokens.Typography.xl24Weight,
	),
	val l20: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.l20SizeSp.sp,
		DshOfficial04Tokens.Typography.l20LineHeightSp.sp,
		DshOfficial04Tokens.Typography.l20Weight,
	),
	val base16: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.base16SizeSp.sp,
		DshOfficial04Tokens.Typography.base16LineHeightSp.sp,
		DshOfficial04Tokens.Typography.base16Weight,
	),
	val s14: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.s14SizeSp.sp,
		DshOfficial04Tokens.Typography.s14LineHeightSp.sp,
		DshOfficial04Tokens.Typography.s14Weight,
	),
	val xs13: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.xs13SizeSp.sp,
		DshOfficial04Tokens.Typography.xs13LineHeightSp.sp,
		DshOfficial04Tokens.Typography.xs13Weight,
	),
	val xxs12: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.xxs12SizeSp.sp,
		DshOfficial04Tokens.Typography.xxs12LineHeightSp.sp,
		DshOfficial04Tokens.Typography.xxs12Weight,
	),
	val xxxs11: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.xxxs11SizeSp.sp,
		DshOfficial04Tokens.Typography.xxxs11LineHeightSp.sp,
		DshOfficial04Tokens.Typography.xxxs11Weight,
	),
)

/**
 * Matches official `ui-theme/src/client/styles.ts`:
 *   `const width = Math.max(1, Math.floor(0.5 * dpr)) / dpr`
 */
object DshHairline {
	fun physicalPx(density: Float): Int {
		val safeDensity = if (density.isFinite() && density > 0f) density else 1f
		return floor(0.5f * safeDensity).toInt().coerceAtLeast(1)
	}

	fun widthDp(density: Float): Dp {
		val safeDensity = if (density.isFinite() && density > 0f) density else 1f
		return (physicalPx(safeDensity) / safeDensity).dp
	}
}

@Composable
fun dshHairlineWidth(): Dp = DshHairline.widthDp(LocalDensity.current.density)

/**
 * Gate V1.5 retained repository specialization whitelist (SV-01..SV-06).
 * When [enabled] is false, values fall back to the pure official 0.4.0-rc.1 layer
 * so V2 can capture side-by-side pure-official vs specialized baselines.
 */
@Immutable
data class DshSpecializationTokens(
	val enabled: Boolean,
	// SV-01 / SV-02: tablet main card & rightbar push rounded rectangle frame.
	val tabletFrameEnabled: Boolean,
	val tabletCardRadius: Dp,
	val tabletCardBorderWidth: Dp,
	val tabletCardBorderUsesHairline: Boolean,
	// SV-03: tablet drag resize handle touch targets.
	val tabletLeftHandleWidth: Dp,
	val tabletRightHandleWidth: Dp,
	// SV-05: Kimi-style full-screen settings geometry.
	val settingsTopPaddingOffset: Dp,
	val settingsRootMaxWidth: Dp,
	val settingsDetailMaxWidth: Dp,
	val settingsCardRadius: Dp,
	val settingsRowHeight: Dp,
	val settingsRowFontSize: TextUnit,
	// SV-06: server picker control geometry.
	val serverPickerControlHeight: Dp,
	val serverPickerControlRadius: Dp,
	val serverPickerFontSize: TextUnit,
	val serverPickerIconSize: Dp,
)

fun dshSpecializationTokens(
	enabled: Boolean,
	radii: DshRadiusScale = DshRadiusScale(),
	typography: DshTypographyScale = DshTypographyScale(),
): DshSpecializationTokens = if (enabled) {
	DshSpecializationTokens(
		enabled = true,
		tabletFrameEnabled = true,
		tabletCardRadius = 14.dp,
		tabletCardBorderWidth = 1.dp,
		tabletCardBorderUsesHairline = false,
		tabletLeftHandleWidth = 22.dp,
		tabletRightHandleWidth = 24.dp,
		settingsTopPaddingOffset = 64.dp,
		settingsRootMaxWidth = 680.dp,
		settingsDetailMaxWidth = 720.dp,
		settingsCardRadius = 14.dp,
		settingsRowHeight = 52.dp,
		settingsRowFontSize = 14.5.sp,
		serverPickerControlHeight = 32.dp,
		serverPickerControlRadius = radii.sm,
		serverPickerFontSize = typography.s14.fontSize,
		serverPickerIconSize = 14.dp,
	)
} else {
	DshSpecializationTokens(
		enabled = false,
		tabletFrameEnabled = false,
		tabletCardRadius = 0.dp,
		tabletCardBorderWidth = 0.dp,
		tabletCardBorderUsesHairline = true,
		tabletLeftHandleWidth = 8.dp,
		tabletRightHandleWidth = 8.dp,
		settingsTopPaddingOffset = 0.dp,
		settingsRootMaxWidth = 720.dp,
		settingsDetailMaxWidth = 720.dp,
		// Official 0.4 settings card uses --dsw-radius-xl (R20) and hairline stroke.
		settingsCardRadius = radii.xl,
		settingsRowHeight = 52.dp,
		settingsRowFontSize = typography.s14.fontSize,
		serverPickerControlHeight = 36.dp,
		serverPickerControlRadius = radii.md,
		serverPickerFontSize = typography.s14.fontSize,
		serverPickerIconSize = 16.dp,
	)
}

val LocalDshColors = staticCompositionLocalOf { dshColorScheme(darkTheme = false) }
val LocalDshRadii = staticCompositionLocalOf { DshRadiusScale() }
val LocalDshTypography = staticCompositionLocalOf { DshTypographyScale() }
val LocalDshSpecialization = staticCompositionLocalOf { dshSpecializationTokens(enabled = true) }

object DshTheme {
	val colors: DshColorScheme
		@Composable get() = LocalDshColors.current

	val radii: DshRadiusScale
		@Composable get() = LocalDshRadii.current

	val typography: DshTypographyScale
		@Composable get() = LocalDshTypography.current

	val specialization: DshSpecializationTokens
		@Composable get() = LocalDshSpecialization.current

	val focusRingWidth: Dp = DshOfficial04Tokens.FOCUS_RING_WIDTH_DP.dp
}

@Composable
fun DshTheme(
	darkTheme: Boolean = isSystemInDarkTheme(),
	specializationEnabled: Boolean = true,
	content: @Composable () -> Unit,
) {
	val colors = dshColorScheme(darkTheme)
	val radii = DshRadiusScale()
	val typography = DshTypographyScale()
	val specialization = dshSpecializationTokens(
		enabled = specializationEnabled,
		radii = radii,
		typography = typography,
	)
	CompositionLocalProvider(
		LocalDshColors provides colors,
		LocalDshRadii provides radii,
		LocalDshTypography provides typography,
		LocalDshSpecialization provides specialization,
		content = content,
	)
}
