package com.xiufeigo.dshremote.designsystem

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.xiufeigo.dshremote.glassspike.GlassBackdropState
import com.xiufeigo.dshremote.glassspike.GlassMode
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
	val bgMask1: Color,
	val bgModulePlatform: Color,
	val sidebarNavItemActive: Color,
	val appearanceSelectedFill: Color,
	val appearanceSelectedBorder: Color,
	val brandPrimary: Color,
	val sidebarFill: Color,
	val userBubbleBg: Color,
	val inputMajorBg: Color,
	val selectorBg: Color,
	val guideHeroTint: Color,
	val labelPrimary: Color,
	val labelSecondary: Color,
	val labelTertiary: Color,
	val labelCaption: Color,
	val labelOnColor: Color,
	val labelInverted: Color,
	val labelPrimaryBluish: Color,
	val labelPrimaryForeground: Color,
	val labelLink: Color,
	val deepDivingLabel: Color,
	val deepDivingShimmer: Color,
	val cardFill: Color,
	val borderL1: Color,
	val borderL2: Color,
	val borderL3: Color,
	val borderL4: Color,
	val borderSelected: Color,
	val stateBusinessPrimary: Color,
	val stateBusinessTertiary: Color,
	val stateDonePrimary: Color,
	val stateSuccessPrimary: Color,
	val stateWarningPrimary: Color,
	val stateWarningSecondary: Color,
	val stateWarningSurface: Color,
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
	val buttonInfoFill: Color,
	val buttonInfoHover: Color,
	val buttonToolbarFill: Color,
	val buttonToolbarHover: Color,
	val buttonElevatedFill: Color,
	val buttonFloatingFill: Color,
	val buttonFloatingHover: Color,
	val interactiveBgHover: Color,
	val interactiveBgHoverSolid: Color,
	val interactiveBgHoverDanger: Color,
	val interactiveBgActive: Color,
	val switchThumb: Color,
	val codeBlockBg: Color,
	val codeBlockBannerBg: Color,
	val inlineCodeBg: Color,
	val markdownTagBg: Color,
	val diffAddedBg: Color,
	val diffAddedMarker: Color,
	val diffDeletedMarker: Color,
	val toastBg: Color,
	val toastLabel: Color,
	val shikiConstant: Color,
	val shikiString: Color,
	val shikiStringExpression: Color,
	val shikiComment: Color,
	val shikiKeyword: Color,
	val shikiParameter: Color,
	val shikiFunction: Color,
	val shikiPunctuation: Color,
	val shikiLink: Color,
	val glassRimTopLeft: Color,
	val glassRimBottomRight: Color,
	val glassOuterContour: Color,
	val glassAmbientShadow: Color,
	val glassHeaderFeather: Color,
	val glassInputTint: Color,
	val glassMenuFrostedFill: Color,
	val effortNormalAccent: Color,
	val effortTrackFill: Color,
	val effortUltraAccent: Color,
	val effortUltraGradientStart: Color,
	val effortUltraGradientMid: Color,
	val effortUltraGradientEnd: Color,
	val heroAmbientGlowStart: Color,
	val heroAmbientGlowEnd: Color,
	val terminalBg: Color,
	val terminalFg: Color,
	val transparent: Color = Color.Transparent,
)

fun dshColorScheme(darkTheme: Boolean): DshColorScheme = if (darkTheme) {
	DshColorScheme(
		isDark = true,
		bgBase = Color(DshOfficial04Tokens.Dark.bgBase),
		bgLayer1 = Color(DshOfficial04Tokens.Dark.bgLayer1),
		bgLayer2 = Color(DshOfficial04Tokens.Dark.bgLayer2),
		bgLayer3 = Color(DshOfficial04Tokens.Dark.bgLayer3),
		bgMask1 = Color(DshOfficial04Tokens.Dark.bgMask1),
		bgModulePlatform = Color(0xFF353638),
		sidebarNavItemActive = Color(0xFF43454A),
		appearanceSelectedFill = Color(0xFF43454A),
		appearanceSelectedBorder = Color(0xFF979DA6),
		brandPrimary = Color(DshOfficial04Tokens.Dark.brandPrimary),
		sidebarFill = Color(DshOfficial04Tokens.Dark.sidebarFill),
		userBubbleBg = Color(DshOfficial04Tokens.Dark.userBubbleBg),
		inputMajorBg = Color(DshOfficial04Tokens.Dark.inputMajorBg),
		selectorBg = Color(DshOfficial04Tokens.Dark.selectorBg),
		guideHeroTint = Color(DshOfficial04Tokens.Dark.guideHeroTint),
		labelPrimary = Color(DshOfficial04Tokens.Dark.labelPrimary),
		labelSecondary = Color(DshOfficial04Tokens.Dark.labelSecondary),
		labelTertiary = Color(DshOfficial04Tokens.Dark.labelTertiary),
		labelCaption = Color(DshOfficial04Tokens.Dark.labelCaption),
		labelOnColor = Color(DshOfficial04Tokens.Dark.labelOnColor),
		labelInverted = Color(DshOfficial04Tokens.Dark.labelInverted),
		labelPrimaryBluish = Color(DshOfficial04Tokens.Dark.labelPrimaryBluish),
		labelPrimaryForeground = Color(DshOfficial04Tokens.Dark.labelPrimaryForeground),
		labelLink = Color(DshOfficial04Tokens.Dark.labelLink),
		deepDivingLabel = Color(DshOfficial04Tokens.Dark.deepDivingLabel),
		deepDivingShimmer = Color(DshOfficial04Tokens.Dark.deepDivingShimmer),
		cardFill = Color(DshOfficial04Tokens.Dark.cardFill),
		borderL1 = Color(DshOfficial04Tokens.Dark.borderL1),
		borderL2 = Color(DshOfficial04Tokens.Dark.borderL2),
		borderL3 = Color(DshOfficial04Tokens.Dark.borderL3),
		borderL4 = Color(DshOfficial04Tokens.Dark.borderL4),
		borderSelected = Color(DshOfficial04Tokens.Dark.borderSelected),
		stateBusinessPrimary = Color(DshOfficial04Tokens.Dark.stateBusinessPrimary),
		stateBusinessTertiary = Color(DshOfficial04Tokens.Dark.stateBusinessTertiary),
		stateDonePrimary = Color(DshOfficial04Tokens.Dark.stateDonePrimary),
		stateSuccessPrimary = Color(DshOfficial04Tokens.Dark.stateSuccessPrimary),
		stateWarningPrimary = Color(DshOfficial04Tokens.Dark.stateWarningPrimary),
		stateWarningSecondary = Color(DshOfficial04Tokens.Dark.stateWarningSecondary),
		stateWarningSurface = Color(DshOfficial04Tokens.Dark.stateWarningSurface),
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
		buttonInfoFill = Color(DshOfficial04Tokens.Dark.buttonInfoFill),
		buttonInfoHover = Color(DshOfficial04Tokens.Dark.buttonInfoHover),
		buttonToolbarFill = Color(DshOfficial04Tokens.Dark.buttonToolbarFill),
		buttonToolbarHover = Color(DshOfficial04Tokens.Dark.buttonToolbarHover),
		buttonElevatedFill = Color(DshOfficial04Tokens.Dark.buttonElevatedFill),
		buttonFloatingFill = Color(DshOfficial04Tokens.Dark.buttonFloatingFill),
		buttonFloatingHover = Color(DshOfficial04Tokens.Dark.buttonFloatingHover),
		interactiveBgHover = Color(DshOfficial04Tokens.Dark.interactiveBgHover),
		interactiveBgHoverSolid = Color(DshOfficial04Tokens.Dark.interactiveBgHoverSolid),
		interactiveBgHoverDanger = Color(DshOfficial04Tokens.Dark.interactiveBgHoverDanger),
		interactiveBgActive = Color(DshOfficial04Tokens.Dark.interactiveBgActive),
		switchThumb = Color(DshOfficial04Tokens.Dark.switchThumb),
		codeBlockBg = Color(DshOfficial04Tokens.Dark.codeBlockBg),
		codeBlockBannerBg = Color(DshOfficial04Tokens.Dark.codeBlockBannerBg),
		inlineCodeBg = Color(DshOfficial04Tokens.Dark.inlineCodeBg),
		markdownTagBg = Color(DshOfficial04Tokens.Dark.markdownTagBg),
		diffAddedBg = Color(DshOfficial04Tokens.Dark.diffAddedBg),
		diffAddedMarker = Color(DshOfficial04Tokens.Dark.diffAddedMarker),
		diffDeletedMarker = Color(DshOfficial04Tokens.Dark.diffDeletedMarker),
		toastBg = Color(DshOfficial04Tokens.Dark.toastBg),
		toastLabel = Color(DshOfficial04Tokens.Dark.toastLabel),
		shikiConstant = Color(DshOfficial04Tokens.Dark.shikiConstant),
		shikiString = Color(DshOfficial04Tokens.Dark.shikiString),
		shikiStringExpression = Color(DshOfficial04Tokens.Dark.shikiStringExpression),
		shikiComment = Color(DshOfficial04Tokens.Dark.shikiComment),
		shikiKeyword = Color(DshOfficial04Tokens.Dark.shikiKeyword),
		shikiParameter = Color(DshOfficial04Tokens.Dark.shikiParameter),
		shikiFunction = Color(DshOfficial04Tokens.Dark.shikiFunction),
		shikiPunctuation = Color(DshOfficial04Tokens.Dark.shikiPunctuation),
		shikiLink = Color(DshOfficial04Tokens.Dark.shikiLink),
		glassRimTopLeft = Color(0x54FFFFFF),
		glassRimBottomRight = Color(0x22FFFFFF),
		glassOuterContour = Color(0x22FFFFFF),
		glassAmbientShadow = Color(0x42000000),
		glassHeaderFeather = Color(0xCC151517),
		glassInputTint = Color(0xFF20242C),
		glassMenuFrostedFill = Color(0xF81E222A),
		effortNormalAccent = Color(0xFF38BDF8),
		effortTrackFill = Color(0xFF0EA5E9),
		effortUltraAccent = Color(0xFFA855F7),
		effortUltraGradientStart = Color(0xFF1D4ED8),
		effortUltraGradientMid = Color(0xFF6D28D9),
		effortUltraGradientEnd = Color(0xFFA855F7),
		heroAmbientGlowStart = Color(0x2238BDF8),
		heroAmbientGlowEnd = Color(0x18818CF8),
		terminalBg = Color(0xFF0F1218),
		terminalFg = Color(0xFFE5EAF3),
	)
} else {
	DshColorScheme(
		isDark = false,
		bgBase = Color(DshOfficial04Tokens.Light.bgBase),
		bgLayer1 = Color(DshOfficial04Tokens.Light.bgLayer1),
		bgLayer2 = Color(DshOfficial04Tokens.Light.bgLayer2),
		bgLayer3 = Color(DshOfficial04Tokens.Light.bgLayer3),
		bgMask1 = Color(DshOfficial04Tokens.Light.bgMask1),
		bgModulePlatform = Color(0xFFF5F6F7),
		sidebarNavItemActive = Color(0xFFEBEEF2),
		appearanceSelectedFill = Color(0xFFEBEEF2),
		appearanceSelectedBorder = Color(0xFF61666B),
		brandPrimary = Color(DshOfficial04Tokens.Light.brandPrimary),
		sidebarFill = Color(DshOfficial04Tokens.Light.sidebarFill),
		userBubbleBg = Color(DshOfficial04Tokens.Light.userBubbleBg),
		inputMajorBg = Color(DshOfficial04Tokens.Light.inputMajorBg),
		selectorBg = Color(DshOfficial04Tokens.Light.selectorBg),
		guideHeroTint = Color(DshOfficial04Tokens.Light.guideHeroTint),
		labelPrimary = Color(DshOfficial04Tokens.Light.labelPrimary),
		labelSecondary = Color(DshOfficial04Tokens.Light.labelSecondary),
		labelTertiary = Color(DshOfficial04Tokens.Light.labelTertiary),
		labelCaption = Color(DshOfficial04Tokens.Light.labelCaption),
		labelOnColor = Color(DshOfficial04Tokens.Light.labelOnColor),
		labelInverted = Color(DshOfficial04Tokens.Light.labelInverted),
		labelPrimaryBluish = Color(DshOfficial04Tokens.Light.labelPrimaryBluish),
		labelPrimaryForeground = Color(DshOfficial04Tokens.Light.labelPrimaryForeground),
		labelLink = Color(DshOfficial04Tokens.Light.labelLink),
		deepDivingLabel = Color(DshOfficial04Tokens.Light.deepDivingLabel),
		deepDivingShimmer = Color(DshOfficial04Tokens.Light.deepDivingShimmer),
		cardFill = Color(DshOfficial04Tokens.Light.cardFill),
		borderL1 = Color(DshOfficial04Tokens.Light.borderL1),
		borderL2 = Color(DshOfficial04Tokens.Light.borderL2),
		borderL3 = Color(DshOfficial04Tokens.Light.borderL3),
		borderL4 = Color(DshOfficial04Tokens.Light.borderL4),
		borderSelected = Color(DshOfficial04Tokens.Light.borderSelected),
		stateBusinessPrimary = Color(DshOfficial04Tokens.Light.stateBusinessPrimary),
		stateBusinessTertiary = Color(DshOfficial04Tokens.Light.stateBusinessTertiary),
		stateDonePrimary = Color(DshOfficial04Tokens.Light.stateDonePrimary),
		stateSuccessPrimary = Color(DshOfficial04Tokens.Light.stateSuccessPrimary),
		stateWarningPrimary = Color(DshOfficial04Tokens.Light.stateWarningPrimary),
		stateWarningSecondary = Color(DshOfficial04Tokens.Light.stateWarningSecondary),
		stateWarningSurface = Color(DshOfficial04Tokens.Light.stateWarningSurface),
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
		buttonInfoFill = Color(DshOfficial04Tokens.Light.buttonInfoFill),
		buttonInfoHover = Color(DshOfficial04Tokens.Light.buttonInfoHover),
		buttonToolbarFill = Color(DshOfficial04Tokens.Light.buttonToolbarFill),
		buttonToolbarHover = Color(DshOfficial04Tokens.Light.buttonToolbarHover),
		buttonElevatedFill = Color(DshOfficial04Tokens.Light.buttonElevatedFill),
		buttonFloatingFill = Color(DshOfficial04Tokens.Light.buttonFloatingFill),
		buttonFloatingHover = Color(DshOfficial04Tokens.Light.buttonFloatingHover),
		interactiveBgHover = Color(DshOfficial04Tokens.Light.interactiveBgHover),
		interactiveBgHoverSolid = Color(DshOfficial04Tokens.Light.interactiveBgHoverSolid),
		interactiveBgHoverDanger = Color(DshOfficial04Tokens.Light.interactiveBgHoverDanger),
		interactiveBgActive = Color(DshOfficial04Tokens.Light.interactiveBgActive),
		switchThumb = Color(DshOfficial04Tokens.Light.switchThumb),
		codeBlockBg = Color(DshOfficial04Tokens.Light.codeBlockBg),
		codeBlockBannerBg = Color(DshOfficial04Tokens.Light.codeBlockBannerBg),
		inlineCodeBg = Color(DshOfficial04Tokens.Light.inlineCodeBg),
		markdownTagBg = Color(DshOfficial04Tokens.Light.markdownTagBg),
		diffAddedBg = Color(DshOfficial04Tokens.Light.diffAddedBg),
		diffAddedMarker = Color(DshOfficial04Tokens.Light.diffAddedMarker),
		diffDeletedMarker = Color(DshOfficial04Tokens.Light.diffDeletedMarker),
		toastBg = Color(DshOfficial04Tokens.Light.toastBg),
		toastLabel = Color(DshOfficial04Tokens.Light.toastLabel),
		shikiConstant = Color(DshOfficial04Tokens.Light.shikiConstant),
		shikiString = Color(DshOfficial04Tokens.Light.shikiString),
		shikiStringExpression = Color(DshOfficial04Tokens.Light.shikiStringExpression),
		shikiComment = Color(DshOfficial04Tokens.Light.shikiComment),
		shikiKeyword = Color(DshOfficial04Tokens.Light.shikiKeyword),
		shikiParameter = Color(DshOfficial04Tokens.Light.shikiParameter),
		shikiFunction = Color(DshOfficial04Tokens.Light.shikiFunction),
		shikiPunctuation = Color(DshOfficial04Tokens.Light.shikiPunctuation),
		shikiLink = Color(DshOfficial04Tokens.Light.shikiLink),
		glassRimTopLeft = Color(0xFAFFFFFF),
		glassRimBottomRight = Color(0xA6FFFFFF),
		glassOuterContour = Color(0x110F172A),
		glassAmbientShadow = Color(0x140F172A),
		glassHeaderFeather = Color(0xD9FFFFFF),
		glassInputTint = Color(0xFFFFFFFF),
		glassMenuFrostedFill = Color(0xFCFFFFFF),
		effortNormalAccent = Color(0xFF0284C7),
		effortTrackFill = Color(0xFF0088FF),
		effortUltraAccent = Color(0xFF7C3AED),
		effortUltraGradientStart = Color(0xFF1D4ED8),
		effortUltraGradientMid = Color(0xFF6D28D9),
		effortUltraGradientEnd = Color(0xFFA855F7),
		heroAmbientGlowStart = Color(0x2060A5FA),
		heroAmbientGlowEnd = Color(0x16A78BFA),
		terminalBg = Color(0xFF11151D),
		terminalFg = Color(0xFFE8EDF5),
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

/** Shared spacing scale derived from official 0.4 CSS modules. */
@Immutable
data class DshSpacingScale(
	val zero: Dp = 0.dp,
	val xxs: Dp = 2.dp,
	val xs: Dp = 4.dp,
	val sm: Dp = 6.dp,
	val md: Dp = 8.dp,
	val lg: Dp = 12.dp,
	val xl: Dp = 16.dp,
	val xxl: Dp = 20.dp,
	val xxxl: Dp = 24.dp,
	val section: Dp = 32.dp,
)

/** Shared layout dimensions so feature screens carry zero raw `.dp` literals. */
@Immutable
data class DshDimensions(
	val touchTargetMin: Dp = 44.dp,
	val buttonMdHeight: Dp = 36.dp,
	val buttonSmHeight: Dp = 30.dp,
	val inputMinHeight: Dp = 40.dp,
	val composerCircleSize: Dp = 32.dp,
	val switchWidth: Dp = 36.dp,
	val switchHeight: Dp = 20.dp,
	val switchThumbSize: Dp = 16.dp,
	val switchTrackPadding: Dp = 2.dp,
	val statusDotSize: Dp = 8.dp,
	val smallDotSize: Dp = 6.dp,
	val diffMarkerWidth: Dp = 3.dp,
	val borderStandard: Dp = 1.dp,
	val quoteBorderWidth: Dp = 2.dp,
	val tabletBreakpoint: Dp = 600.dp,
	val tabletOuterInset: Dp = 8.dp,
	val tabletTopInset: Dp = 6.dp,
	val tabletGestureBottomTrim: Dp = 2.dp,
	val tabletPaneGap: Dp = 8.dp,
	val tabletCenterMinWidth: Dp = 400.dp,
	val tabletDragPillWidth: Dp = 3.dp,
	val tabletDragPillHeight: Dp = 44.dp,
	val tabletRightPanelDefaultWidth: Dp = 440.dp,
	val tabletRightPanelMinWidth: Dp = 300.dp,
	val tabletRightPanelMaxWidth: Dp = 960.dp,
	val tabletLeftSidebarDefaultWidth: Dp = 280.dp,
	val tabletLeftSidebarMinWidth: Dp = 264.dp,
	val tabletLeftSidebarMaxWidth: Dp = 420.dp,
	val tabletLeftRailWidth: Dp = 56.dp,
	val fileTreeRowHorizontalPadding: Dp = 10.dp,
	val fileTreeRowVerticalPadding: Dp = 8.dp,
	val mobileDrawerMaxWidth: Dp = 300.dp,
	val floatingScrollToBottomSize: Dp = 34.dp,
	val heroContentMaxWidth: Dp = 720.dp,
	val toolCardMaxCollapsedHeight: Dp = 160.dp,
	val toastBottomOffset: Dp = 84.dp,
	val serverPickerMenuMaxHeight: Dp = 320.dp,
	val glassBlurRadius: Dp = 24.dp,
	val glassEdgeWidth: Dp = 20.dp,
	val glassRefraction: Dp = 12.dp,
	val headerFeatherHeight: Dp = 14.dp,
	val sessionsMaxWidth: Dp = 840.dp,
	val chatContentMaxWidth: Dp = 880.dp,
	val composerCardMaxWidth: Dp = 912.dp,
	val overlaySheetMaxHeight: Dp = 540.dp,
	val directoryListMaxHeight: Dp = 240.dp,
	val attachmentsMaxHeight: Dp = 190.dp,
	val composerInputMinHeight: Dp = 44.dp,
	val composerInputMaxHeight: Dp = 140.dp,
	val questionInputMinHeight: Dp = 42.dp,
	val questionInputMaxHeight: Dp = 84.dp,
	val imageMaxHeight: Dp = 360.dp,
	val tableCellWidth: Dp = 150.dp,
	val topBarMinHeight: Dp = 56.dp,
	val conversationHeaderMinHeight: Dp = 76.dp,
	val conversationTitleRowMinHeight: Dp = 30.dp,
	val sessionRowMinHeight: Dp = 32.dp,
	val sessionRowCompactHeight: Dp = 32.dp,
	val workspaceRowHeight: Dp = 32.dp,
	val sidebarNavRowHeight: Dp = 32.dp,
	val sidebarHeaderHeight: Dp = 60.dp,
	val sidebarNewSessionHeight: Dp = 38.dp,
	val sidebarSectionHeaderHeight: Dp = 36.dp,
	val sidebarSearchHeight: Dp = 36.dp,
	val sidebarLeadingSlotWidth: Dp = 16.dp,
	val sidebarInlinePadding: Dp = 8.dp,
	val sidebarControlOuterInset: Dp = 12.dp,
	val sidebarRowOuterInset: Dp = 11.dp,
	val sidebarRowInnerStartPad: Dp = 9.dp,
	val sidebarRowInnerEndPad: Dp = 8.dp,
	val sidebarHeaderStartPad: Dp = 16.dp,
	val sidebarSectionStartPad: Dp = 20.dp,
	val sidebarLabelGap: Dp = 6.dp,
	val sidebarOverflowTitleStartPad: Dp = 31.dp,
	val sidebarOverflowRowHeight: Dp = 28.dp,
	val sidebarFooterRowHeight: Dp = 44.dp,
	val sidebarFooterTriggerPad: Dp = 6.dp,
	val sidebarActionButtonSize: Dp = 28.dp,
	val sidebarRailButtonSize: Dp = 36.dp,
	val serverPickerPillHeight: Dp = 36.dp,
	val serverPickerPillRadius: Dp = 10.dp,
	val serverPickerRowMinHeight: Dp = 52.dp,
	val menuRowHeight: Dp = 34.dp,
	val menuDenseRowHeight: Dp = 30.dp,
	val disclosureRowHeight: Dp = 24.dp,
	val turnProcessHeaderHeight: Dp = 33.dp,
	val actionIconButtonSize: Dp = 28.dp,
	val codeToolbarIconButtonSize: Dp = 24.dp,
	val tabUnderlineHeight: Dp = 2.dp,
	val tabGap: Dp = 28.dp,
	val chipHeight: Dp = 28.dp,
	val popoverNarrowWidth: Dp = 240.dp,
	val popoverCompactWidth: Dp = 280.dp,
	val popoverWideWidth: Dp = 340.dp,
	val modalFormWidth: Dp = 440.dp,
	val modalWideWidth: Dp = 560.dp,
	val modalTallMaxHeight: Dp = 600.dp,
	val popoverAboveComposerOffset: Dp = 56.dp,
	val rightTabBarHeight: Dp = 38.dp,
	val filesHeaderHeight: Dp = 38.dp,
	val rightTabHeight: Dp = 28.dp,
	val rightTabMinWidth: Dp = 80.dp,
	val rightTabMaxWidth: Dp = 170.dp,
	val rightTabSlotWidth: Dp = 10.dp,
	val rightTabDividerHeight: Dp = 14.dp,
	val fileTreeIndentStep: Dp = 22.dp,
	val fileTreeRowVertPad: Dp = 5.dp,
	val fileTreeRowHorizPad: Dp = 10.dp,
	val fileTreeIconGap: Dp = 6.dp,
	val fileTreeGlyphSize: Dp = 16.dp,
	val floatingDiagButtonSize: Dp = 32.dp,
	val guideCompassSize: Dp = 56.dp,
	val guideCardMaxWidth: Dp = 300.dp,
	val guideCardMinHeight: Dp = 56.dp,
	val guideArtworkSize: Dp = 22.dp,
	val fileTypeIconSize: Dp = 18.dp,
	val fileCardWidth: Dp = 240.dp,
	val fileCardHeight: Dp = 64.dp,
	val attachmentThumbSize: Dp = 64.dp,
	val attachmentSingleImageMax: Dp = 240.dp,
	val attachmentRemoveBadgeSize: Dp = 18.dp,
	val turnNavRailWidth: Dp = 28.dp,
	val turnNavDotDiameter: Dp = 8.dp,
	val turnNavDotPitch: Dp = 14.dp,
	val turnNavPreviewWidth: Dp = 360.dp,
	val chatReadingMaxWidth: Dp = 768.dp,
	val composerMaxWidth: Dp = 800.dp,
	val heroEditorMinHeight: Dp = 52.dp,
	val heroWhaleSize: Dp = 34.dp,
	val avatarCircleSize: Dp = 24.dp,
	val settingsBackCircleSize: Dp = 36.dp,
	val settingsAvatarLargeSize: Dp = 40.dp,
	val settingsModalWidth: Dp = 824.dp,
	val settingsModalMaxHeight: Dp = 800.dp,
	val settingsModalViewportMargin: Dp = 24.dp,
	val settingsNavRailWidth: Dp = 212.dp,
	val settingsHeaderHeight: Dp = 54.dp,
	val settingsNavCellHeight: Dp = 40.dp,
	val settingsSectionMaxWidth: Dp = 720.dp,
	val settingsAvatarSize: Dp = 32.dp,
	val settingsFontStepperMinWidth: Dp = 72.dp,
	val settingsAddButtonHeight: Dp = 44.dp,
	val settingsInputHeight: Dp = 32.dp,
	val settingsPresetCardMinWidth: Dp = 268.dp,
	val settingsCandidateListMaxHeight: Dp = 320.dp,
	val settingsAdvancedPopoverWidth: Dp = 336.dp,
	val contextRingSize: Dp = 14.dp,
	val elevationSoft: Dp = 4.dp,
	val elevationPanel: Dp = 6.dp,
	val elevationProminent: Dp = 12.dp,
	val iconXs: Dp = 12.dp,
	val iconSm: Dp = 14.dp,
	val iconMd: Dp = 16.dp,
	val iconLg: Dp = 18.dp,
	val iconXl: Dp = 20.dp,
	val iconBrandWidth: Dp = 24.dp,
	val drawerBreakpoint: Dp = 768.dp,
	val treeIndentStep: Dp = 12.dp,
	val userBubbleMaxWidthFraction: Float = 0.702f,
	val progressBarHeight: Dp = 6.dp,
	val uploadProgressHeight: Dp = 2.dp,
	val sessionPanelWidth: Dp = 300.dp,
	val todoDockMaxHeight: Dp = 180.dp,
	val codeViewerLineNoWidth: Dp = 44.dp,
	val statsMetricMinWidth: Dp = 80.dp,
	val toolBadgeMaxHeight: Dp = 224.dp,
	val menuMaxHeight: Dp = 420.dp,
	val tableCellMinWidth: Dp = 72.dp,
	val tableCellMaxWidth: Dp = 260.dp,
	val effortPopoverWidth: Dp = 276.dp,
	val modelListPopoverWidth: Dp = 296.dp,
	val modelListMaxHeight: Dp = 360.dp,
	val markdownImageMaxHeight: Dp = 320.dp,
	val effortSliderHeight: Dp = 36.dp,
	val effortSliderThumbSize: Dp = 30.dp,
	val effortSliderDotSize: Dp = 4.dp,
	val pluginRailWidth: Dp = 256.dp,
	val pluginHeroIconSize: Dp = 48.dp,
	val pluginListIconSize: Dp = 24.dp,
	val terminalMinHeight: Dp = 240.dp,
	val terminalPad: Dp = 8.dp,
	val browserToolbarHeight: Dp = 38.dp,
	val composerTextStartPad: Dp = 14.dp,
	val composerTextEndPad: Dp = 12.dp,
	val composerCardTopPad: Dp = 10.dp,
	val composerToolbarPad: Dp = 8.dp,
	val composerToolbarGap: Dp = 12.dp,
	val composerDockedInputMinHeight: Dp = 36.dp,
	val composerCompactBreakpoint: Dp = 440.dp,
	val quotaPopoverWidth: Dp = 272.dp,
	val quotaBarHeight: Dp = 4.dp,
	val quotaRowBarHeight: Dp = 3.dp,
	val statsPopoverWidth: Dp = 252.dp,
	val heroGlowSize: Dp = 320.dp,
	val dotSeparatorSize: Dp = 2.dp,
	val toolCardOuterStartPad: Dp = 4.dp,
	val footerOpticalStartOffset: Dp = (-6).dp,
	val userBubblePadH: Dp = 16.dp,
	val userBubblePadV: Dp = 10.dp,
	val userFooterGap: Dp = 20.dp,
	val taskDockHeight: Dp = 36.dp,
	val taskProgressTrackHeight: Dp = 8.dp,
	val todoPanelHorizontalInset: Dp = 16.dp,
	val contextBarHeight: Dp = 4.dp,
	val floatingDiagSize: Dp = 34.dp,
	val rightTabTopPad: Dp = 10.dp,
	val rightTabStartPad: Dp = 10.dp,
	val rightTabEndPad: Dp = 6.dp,
	val openTargetButtonHeight: Dp = 24.dp,
	val guideHeroGap: Dp = 30.dp,
	val guideEntryGap: Dp = 14.dp,
	val rightSplitMinWidth: Dp = 480.dp,
	val guideCardOfficialMaxWidth: Dp = 380.dp,
	val guideCardPadH: Dp = 20.dp,
	val guideCardPadV: Dp = 14.dp,
	val guideOfficialArtworkSize: Dp = 26.dp,
	val pluginTopBarHeight: Dp = 52.dp,
	val pluginSubTabHeight: Dp = 38.dp,
	val pluginRailArtworkSize: Dp = 36.dp,
	val automationsMaxWidth: Dp = 680.dp,
	val singleRowHeaderHeight: Dp = 50.dp,
	val railTopPad: Dp = 18.dp,
	val railBottomPad: Dp = 6.dp,
	val railHorizPad: Dp = 10.dp,
	val railItemGap: Dp = 12.dp,
	val heroWhaleTitleGap: Dp = 10.dp,
	val heroTitleBadgeGap: Dp = 7.dp,
	val chatTabGap: Dp = 32.dp,
)

/** Shared Compose shapes aligned to official 0.4 radius tokens and SV-01/SV-05 specialization. */
@Immutable
data class DshShapes(
	val xs: Shape,
	val sm: Shape,
	val md: Shape,
	val lg: Shape,
	val xl: Shape,
	val panel: Shape,
	val pill: Shape,
	val circle: Shape,
	val tabletCard: Shape,
	val settingsCard: Shape,
)

fun dshShapes(
	radii: DshRadiusScale = DshRadiusScale(),
	specialization: DshSpecializationTokens = dshSpecializationTokens(enabled = true, radii = radii),
): DshShapes = DshShapes(
	xs = RoundedCornerShape(radii.xs),
	sm = RoundedCornerShape(radii.sm),
	md = RoundedCornerShape(radii.md),
	lg = RoundedCornerShape(radii.lg),
	xl = RoundedCornerShape(radii.xl),
	panel = RoundedCornerShape(radii.panel),
	pill = CircleShape,
	circle = CircleShape,
	tabletCard = RoundedCornerShape(specialization.tabletCardRadius),
	settingsCard = RoundedCornerShape(specialization.settingsCardRadius),
)

/** Official 0.4.0-rc.1 paired fontSize/lineHeight scale (`gradient-shadow-text.css`). */
@Immutable
data class DshTypeToken(
	val fontSize: TextUnit,
	val lineHeight: TextUnit,
	val fontWeight: Int,
) {
	fun toTextStyle(
		color: Color = Color.Unspecified,
		fontFamily: FontFamily = FontFamily.Default,
		weightOverride: FontWeight? = null,
	): TextStyle = TextStyle(
		color = color,
		fontSize = fontSize,
		lineHeight = lineHeight,
		fontWeight = weightOverride ?: FontWeight(fontWeight),
		fontFamily = fontFamily,
	)
}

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
	val l18Strong: DshTypeToken = DshTypeToken(18.sp, 28.sp, 500),
	val base16: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.base16SizeSp.sp,
		DshOfficial04Tokens.Typography.base16LineHeightSp.sp,
		DshOfficial04Tokens.Typography.base16Weight,
	),
	val baseStrong16: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.baseStrong16SizeSp.sp,
		DshOfficial04Tokens.Typography.baseStrong16LineHeightSp.sp,
		DshOfficial04Tokens.Typography.baseStrong16Weight,
	),
	val s14: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.s14SizeSp.sp,
		DshOfficial04Tokens.Typography.s14LineHeightSp.sp,
		DshOfficial04Tokens.Typography.s14Weight,
	),
	val sStrong14: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.sStrong14SizeSp.sp,
		DshOfficial04Tokens.Typography.sStrong14LineHeightSp.sp,
		DshOfficial04Tokens.Typography.sStrong14Weight,
	),
	val xs13: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.xs13SizeSp.sp,
		DshOfficial04Tokens.Typography.xs13LineHeightSp.sp,
		DshOfficial04Tokens.Typography.xs13Weight,
	),
	val xsStrong13: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.xsStrong13SizeSp.sp,
		DshOfficial04Tokens.Typography.xsStrong13LineHeightSp.sp,
		DshOfficial04Tokens.Typography.xsStrong13Weight,
	),
	val xxs12: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.xxs12SizeSp.sp,
		DshOfficial04Tokens.Typography.xxs12LineHeightSp.sp,
		DshOfficial04Tokens.Typography.xxs12Weight,
	),
	val xxsStrong12: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.xxsStrong12SizeSp.sp,
		DshOfficial04Tokens.Typography.xxsStrong12LineHeightSp.sp,
		DshOfficial04Tokens.Typography.xxsStrong12Weight,
	),
	val xxxs11: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.xxxs11SizeSp.sp,
		DshOfficial04Tokens.Typography.xxxs11LineHeightSp.sp,
		DshOfficial04Tokens.Typography.xxxs11Weight,
	),
	val xxxsStrong11: DshTypeToken = DshTypeToken(
		DshOfficial04Tokens.Typography.xxxsStrong11SizeSp.sp,
		DshOfficial04Tokens.Typography.xxxsStrong11LineHeightSp.sp,
		DshOfficial04Tokens.Typography.xxxsStrong11Weight,
	),
) {
	fun display24(color: Color = Color.Unspecified): TextStyle = xl24.toTextStyle(color = color)
	fun title20(color: Color = Color.Unspecified): TextStyle = l20.toTextStyle(color = color)
	fun title18(color: Color = Color.Unspecified): TextStyle = l18Strong.toTextStyle(color = color)
	fun heading16(color: Color = Color.Unspecified): TextStyle = baseStrong16.toTextStyle(color = color)
	fun body14(color: Color = Color.Unspecified): TextStyle = s14.toTextStyle(color = color)
	fun bodyStrong14(color: Color = Color.Unspecified): TextStyle = sStrong14.toTextStyle(color = color)
	fun secondary13(color: Color = Color.Unspecified): TextStyle = xs13.toTextStyle(color = color)
	fun secondaryStrong13(color: Color = Color.Unspecified): TextStyle = xsStrong13.toTextStyle(color = color)
	fun caption12(color: Color = Color.Unspecified): TextStyle = xxs12.toTextStyle(color = color)
	fun captionStrong12(color: Color = Color.Unspecified): TextStyle = xxsStrong12.toTextStyle(color = color)
	fun micro11(color: Color = Color.Unspecified): TextStyle = xxxs11.toTextStyle(color = color)
	fun microStrong11(color: Color = Color.Unspecified): TextStyle = xxxsStrong11.toTextStyle(color = color)
	fun code12(color: Color = Color.Unspecified): TextStyle =
		xxs12.toTextStyle(color = color, fontFamily = FontFamily.Monospace)
	fun codeBanner11(color: Color = Color.Unspecified): TextStyle =
		TextStyle(
			color = color,
			fontSize = DshOfficial04Tokens.Typography.xxxs11SizeSp.sp,
			lineHeight = DshOfficial04Tokens.Typography.xxs12LineHeightSp.sp,
			fontWeight = FontWeight(DshOfficial04Tokens.Typography.xxxs11Weight),
			fontFamily = FontFamily.Monospace,
		)
	fun markdownBody(color: Color = Color.Unspecified): TextStyle =
		TextStyle(
			color = color,
			fontSize = contentDefault,
			lineHeight = base16.lineHeight,
			fontWeight = FontWeight(s14.fontWeight),
		)
	fun markdownH1(color: Color = Color.Unspecified): TextStyle =
		TextStyle(color = color, fontSize = 21.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
	fun markdownH2(color: Color = Color.Unspecified): TextStyle =
		TextStyle(color = color, fontSize = 19.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
	fun markdownH3(color: Color = Color.Unspecified): TextStyle =
		TextStyle(color = color, fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
	fun markdownH4(color: Color = Color.Unspecified): TextStyle =
		TextStyle(color = color, fontSize = 14.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
	fun hero26(color: Color = Color.Unspecified): TextStyle =
		TextStyle(color = color, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium)
	fun code11(color: Color = Color.Unspecified): TextStyle =
		TextStyle(color = color, fontSize = 11.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal, fontFamily = FontFamily.Monospace)
	fun micro10(color: Color = Color.Unspecified): TextStyle =
		TextStyle(color = color, fontSize = 10.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal)
	fun inlineCode12(color: Color = Color.Unspecified): TextStyle =
		TextStyle(color = color, fontSize = 12.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal, fontFamily = FontFamily.Monospace)
	fun previewBadgeMono11(color: Color = Color.Unspecified): TextStyle =
		TextStyle(color = color, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Monospace)
	fun durationMono14(color: Color = Color.Unspecified): TextStyle =
		TextStyle(color = color, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal, fontFamily = FontFamily.Monospace)
	fun settingsTitle17(color: Color = Color.Unspecified): TextStyle =
		TextStyle(color = color, fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
	fun settingsRow(specialization: DshSpecializationTokens, color: Color = Color.Unspecified): TextStyle =
		TextStyle(
			color = color,
			fontSize = specialization.settingsRowFontSize,
			lineHeight = s14.lineHeight,
			fontWeight = FontWeight(s14.fontWeight),
		)
}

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

/** Safely reads Android reduced-motion animator scale; returns false in JVM tests. */
fun isDshReducedMotion(context: Context?): Boolean {
	if (context == null) return false
	return try {
		val scale = Settings.Global.getFloat(
			context.contentResolver,
			Settings.Global.ANIMATOR_DURATION_SCALE,
			1f,
		)
		scale <= 0f
	} catch (_: Throwable) {
		false
	}
}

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
val LocalDshSpacing = staticCompositionLocalOf { DshSpacingScale() }
val LocalDshDimensions = staticCompositionLocalOf { DshDimensions() }
val LocalDshTypography = staticCompositionLocalOf { DshTypographyScale() }
val LocalDshSpecialization = staticCompositionLocalOf { dshSpecializationTokens(enabled = true) }
val LocalDshShapes = staticCompositionLocalOf { dshShapes() }
val LocalDshReducedMotion = staticCompositionLocalOf { false }
val LocalDshGlassMode = staticCompositionLocalOf { GlassMode.G0 }
val LocalDshGlassShimmer = staticCompositionLocalOf { false }
val LocalDshGlassBackdrop = staticCompositionLocalOf<GlassBackdropState?> { null }

private val ansi16DarkColors = listOf(
	Color(0xFF30363D), Color(0xFFF87171), Color(0xFF4ADE80), Color(0xFFFACC15),
	Color(0xFF60A5FA), Color(0xFFC084FC), Color(0xFF22D3EE), Color(0xFFE2E8F0),
	Color(0xFF64748B), Color(0xFFFCA5A5), Color(0xFF86EFAC), Color(0xFFFDE047),
	Color(0xFF93C5FD), Color(0xFFD8B4FE), Color(0xFF67E8F9), Color(0xFFF8FAFC),
)

private val ansi16LightColors = listOf(
	Color(0xFF1F2328), Color(0xFFCF222E), Color(0xFF116329), Color(0xFF9A6700),
	Color(0xFF0969DA), Color(0xFF8250DF), Color(0xFF1B7C83), Color(0xFF57606A),
	Color(0xFF6E7781), Color(0xFFA40E26), Color(0xFF1A7F37), Color(0xFF7D4E00),
	Color(0xFF218BFF), Color(0xFFA475F9), Color(0xFF3192AA), Color(0xFF24292F),
)

/** Converts a runtime-computed ANSI color code (`0x0100000X` indexed or `0xFFRRGGBB` RGB) to a Compose Color. */
fun dshAnsiArgbToColor(argb: Int, fallback: Color, isDark: Boolean = true): Color = when {
	argb == 0 -> fallback
	(argb ushr 24) == 0x01 -> {
		val idx = (argb and 0x0F).coerceIn(0, 15)
		if (isDark) ansi16DarkColors[idx] else ansi16LightColors[idx]
	}
	else -> Color(argb)
}

object DshTheme {
	val colors: DshColorScheme
		@Composable get() = LocalDshColors.current

	val radii: DshRadiusScale
		@Composable get() = LocalDshRadii.current

	val spacing: DshSpacingScale
		@Composable get() = LocalDshSpacing.current

	val dimensions: DshDimensions
		@Composable get() = LocalDshDimensions.current

	val shapes: DshShapes
		@Composable get() = LocalDshShapes.current

	val typography: DshTypographyScale
		@Composable get() = LocalDshTypography.current

	val specialization: DshSpecializationTokens
		@Composable get() = LocalDshSpecialization.current

	val reducedMotion: Boolean
		@Composable get() = LocalDshReducedMotion.current

	val glassMode: GlassMode
		@Composable get() = LocalDshGlassMode.current

	val glassShimmer: Boolean
		@Composable get() = LocalDshGlassShimmer.current

	val focusRingWidth: Dp = DshOfficial04Tokens.FOCUS_RING_WIDTH_DP.dp
}

@Composable
fun DshTheme(
	darkTheme: Boolean = isSystemInDarkTheme(),
	specializationEnabled: Boolean = true,
	reducedMotion: Boolean? = null,
	glassMode: GlassMode = GlassMode.G0,
	glassShimmer: Boolean = true,
	content: @Composable () -> Unit,
) {
	val context = LocalContext.current
	val colors = remember(darkTheme) { dshColorScheme(darkTheme) }
	val radii = remember { DshRadiusScale() }
	val spacing = remember { DshSpacingScale() }
	val dimensions = remember { DshDimensions() }
	val typography = remember { DshTypographyScale() }
	val specialization = remember(specializationEnabled, radii, typography) {
		dshSpecializationTokens(
			enabled = specializationEnabled,
			radii = radii,
			typography = typography,
		)
	}
	val shapes = remember(radii, specialization) { dshShapes(radii, specialization) }
	val effectiveReducedMotion = reducedMotion ?: remember(context) { isDshReducedMotion(context) }
	val effectiveGlassShimmer = glassShimmer && !effectiveReducedMotion
	val view = LocalView.current
	if (!view.isInEditMode) {
		SideEffect {
			var ctx: Context? = view.context
			while (ctx is ContextWrapper && ctx !is Activity) {
				ctx = ctx.baseContext
			}
			val window = (ctx as? Activity)?.window ?: return@SideEffect
			val controller = WindowCompat.getInsetsController(window, view)
			controller.isAppearanceLightStatusBars = !darkTheme
			controller.isAppearanceLightNavigationBars = !darkTheme
		}
	}
	CompositionLocalProvider(
		LocalDshColors provides colors,
		LocalDshRadii provides radii,
		LocalDshSpacing provides spacing,
		LocalDshDimensions provides dimensions,
		LocalDshTypography provides typography,
		LocalDshSpecialization provides specialization,
		LocalDshShapes provides shapes,
		LocalDshReducedMotion provides effectiveReducedMotion,
		LocalDshGlassMode provides glassMode,
		LocalDshGlassShimmer provides effectiveGlassShimmer,
		content = content,
	)
}
