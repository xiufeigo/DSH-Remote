package com.xiufeigo.dshremote.designsystem

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.xiufeigo.dshremote.glassspike.GlassBackdropState
import com.xiufeigo.dshremote.glassspike.GlassMode
import com.xiufeigo.dshremote.glassspike.GlassSurface

/** Official DeepSeek Harness 0.4.0-rc.1 elevation levels (`gradient-shadow-text.css`). */
enum class DshElevationLevel {
	None,
	Soft,
	Panel,
	Prominent,
}

/** Official DeepSeek Harness 0.4.0-rc.1 button variants (`Button.module.css`). */
enum class DshButtonVariant {
	Primary,
	Info,
	Elevated,
	Outline,
	Ghost,
	Danger,
}

/** Official DeepSeek Harness 0.4.0-rc.1 button size tiers (`docs/ui-radius.zh.md`). */
enum class DshButtonSize {
	Sm,
	Md,
}

@Composable
fun DshButton(
	label: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	variant: DshButtonVariant = DshButtonVariant.Primary,
	size: DshButtonSize = DshButtonSize.Md,
	contentDesc: String? = null,
	leadingIcon: (@Composable (Color) -> Unit)? = null,
	trailingIcon: (@Composable (Color) -> Unit)? = null,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val hairline = dshHairlineWidth()
	var focused by remember { mutableStateOf(false) }

	val shape = if (size == DshButtonSize.Sm) shapes.sm else shapes.md
	val minHeight = if (size == DshButtonSize.Sm) dims.buttonSmHeight else dims.buttonMdHeight
	val horizontalPad = if (size == DshButtonSize.Sm) spacing.md + spacing.xxs else spacing.lg + spacing.xxs
	val verticalPad = if (size == DshButtonSize.Sm) spacing.xs else spacing.sm
	val textStyle = if (size == DshButtonSize.Sm) typography.captionStrong12() else typography.bodyStrong14()

	val bgColor = when (variant) {
		DshButtonVariant.Primary -> colors.buttonPrimaryFill
		DshButtonVariant.Info -> colors.buttonInfoFill
		DshButtonVariant.Elevated -> colors.buttonElevatedFill
		DshButtonVariant.Outline -> Color.Transparent
		DshButtonVariant.Ghost -> Color.Transparent
		DshButtonVariant.Danger -> colors.interactiveBgHoverDanger
	}
	val fgColor = when (variant) {
		DshButtonVariant.Primary -> colors.labelPrimaryForeground
		DshButtonVariant.Info -> colors.labelOnColor
		DshButtonVariant.Elevated -> colors.labelPrimary
		DshButtonVariant.Outline -> colors.labelPrimary
		DshButtonVariant.Ghost -> colors.labelSecondary
		DshButtonVariant.Danger -> colors.stateErrorPrimary
	}
	val borderWidth = when {
		focused -> DshTheme.focusRingWidth
		variant == DshButtonVariant.Elevated || variant == DshButtonVariant.Outline -> hairline
		variant == DshButtonVariant.Danger -> dims.borderStandard
		else -> spacing.zero
	}
	val borderColor = when {
		focused -> colors.focusRing
		variant == DshButtonVariant.Elevated || variant == DshButtonVariant.Outline -> colors.borderL3
		variant == DshButtonVariant.Danger -> colors.stateErrorPrimary.copy(alpha = 0.45f)
		else -> Color.Transparent
	}

	Box(
		modifier = modifier
			.alpha(if (enabled) 1f else 0.4f)
			.heightIn(min = minHeight)
			.clip(shape)
			.background(bgColor)
			.then(if (borderWidth > spacing.zero) Modifier.border(borderWidth, borderColor, shape) else Modifier)
			.onFocusChanged { focused = it.isFocused }
			.clickable(enabled = enabled, onClick = onClick)
			.padding(horizontal = horizontalPad, vertical = verticalPad)
			.semantics {
				this.role = Role.Button
				if (contentDesc != null) this.contentDescription = contentDesc
			},
		contentAlignment = Alignment.Center,
	) {
		Row(
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.xs + 2.dp),
		) {
			if (leadingIcon != null) leadingIcon(fgColor)
			BasicText(
				text = label,
				style = textStyle.copy(color = fgColor),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
			if (trailingIcon != null) trailingIcon(fgColor)
		}
	}
}

/** Compact official 0.4 chip trigger (Hero workspace/preset, Composer permission/model). */
@Composable
fun DshChipButton(
	label: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	active: Boolean = false,
	secondaryLabel: String? = null,
	labelColor: Color = DshTheme.colors.labelPrimary,
	secondaryColor: Color = DshTheme.colors.labelTertiary,
	leadingTint: Color? = null,
	labelFontWeight: FontWeight = FontWeight.Medium,
	leadingIcon: (@Composable (Color) -> Unit)? = null,
	trailingIcon: (@Composable (Color) -> Unit)? = null,
	contentDesc: String? = null,
	shape: Shape = DshTheme.shapes.sm,
	iconOnly: Boolean = false,
	secondaryContent: (@Composable () -> Unit)? = null,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	var focused by remember { mutableStateOf(false) }

	Row(
		modifier = modifier
			.alpha(if (enabled) 1f else 0.45f)
			.heightIn(min = dims.chipHeight)
			.clip(shape)
			.background(if (active) colors.interactiveBgHover else Color.Transparent)
			.then(if (focused) Modifier.border(DshTheme.focusRingWidth, colors.focusRing, shape) else Modifier)
			.onFocusChanged { focused = it.isFocused }
			.clickable(enabled = enabled, onClick = onClick)
			.padding(start = spacing.md, end = spacing.xs + spacing.xxs, top = spacing.xs, bottom = spacing.xs)
			.semantics {
				this.role = Role.Button
				if (contentDesc != null) this.contentDescription = contentDesc
			},
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(spacing.xs),
	) {
		if (leadingIcon != null) leadingIcon(leadingTint ?: colors.labelSecondary)
		if (!iconOnly) {
			BasicText(
				text = label,
				style = DshTheme.typography.secondaryStrong13(color = labelColor).copy(fontWeight = labelFontWeight),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.weight(1f, fill = false),
			)
			if (secondaryContent != null) {
				secondaryContent()
			} else if (!secondaryLabel.isNullOrBlank()) {
				BasicText(
					text = secondaryLabel,
					style = DshTheme.typography.secondary13(color = secondaryColor),
					maxLines = 1,
					overflow = TextOverflow.Clip,
				)
			}
		}
		if (trailingIcon != null) trailingIcon(colors.labelCaption)
	}
}

/** Official 0.4 SegmentedControl (`docs/ui-radius.zh.md`: outer R12, padding 4dp, inner R8). */
@Composable
fun DshSegmentedControl(
	options: List<String>,
	selectedIndex: Int,
	onSelect: (Int) -> Unit,
	modifier: Modifier = Modifier,
	compact: Boolean = false,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val shapes = DshTheme.shapes
	Row(
		modifier = modifier
			.clip(shapes.md)
			.background(colors.selectorBg)
			.padding(if (compact) spacing.xxs else spacing.xs),
		horizontalArrangement = Arrangement.spacedBy(spacing.xxs),
		verticalAlignment = Alignment.CenterVertically,
	) {
		options.forEachIndexed { idx, label ->
			val selected = idx == selectedIndex
			Box(
				modifier = Modifier
					.then(if (compact) Modifier else Modifier.weight(1f))
					.heightIn(min = if (compact) 24.dp else 30.dp)
					.clip(shapes.sm)
					.background(if (selected) colors.bgBase else Color.Transparent)
					.then(
						if (selected) Modifier.border(dshHairlineWidth(), colors.borderL2, shapes.sm)
						else Modifier,
					)
					.clickable { onSelect(idx) }
					.padding(
						horizontal = if (compact) spacing.sm else spacing.md,
						vertical = if (compact) spacing.xxs else spacing.xs,
					)
					.semantics { this.role = Role.Tab },
				contentAlignment = Alignment.Center,
			) {
				BasicText(
					text = label,
					style = when {
						compact && selected -> DshTheme.typography.captionStrong12(color = colors.labelPrimary)
						compact -> DshTheme.typography.caption12(color = colors.labelSecondary)
						selected -> DshTheme.typography.secondaryStrong13(color = colors.labelPrimary)
						else -> DshTheme.typography.secondary13(color = colors.labelSecondary)
					},
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
				)
			}
		}
	}
}

/**
 * Official 0.4 32dp circular icon control (`InputBar.module.css` `.add`, `.primary`).
 * Outer clickable container preserves a comfortable touch target while painting the 32dp circle.
 */
@Composable
fun DshCircleIconButton(
	glyph: String,
	contentDesc: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	backgroundColor: Color = DshTheme.colors.selectorBg,
	contentColor: Color = DshTheme.colors.labelPrimary,
) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	var focused by remember { mutableStateOf(false) }

	Box(
		modifier = modifier
			.size(dims.touchTargetMin)
			.clip(CircleShape)
			.onFocusChanged { focused = it.isFocused }
			.clickable(enabled = enabled, onClick = onClick)
			.semantics {
				this.role = Role.Button
				this.contentDescription = contentDesc
			},
		contentAlignment = Alignment.Center,
	) {
		Box(
			modifier = Modifier
				.alpha(if (enabled) 1f else 0.4f)
				.size(dims.composerCircleSize)
				.clip(CircleShape)
				.background(backgroundColor)
				.then(
					if (focused) {
						Modifier.border(DshTheme.focusRingWidth, colors.focusRing, CircleShape)
					} else {
						Modifier
					},
				),
			contentAlignment = Alignment.Center,
		) {
			BasicText(
				text = glyph,
				style = DshTheme.typography.heading16(color = contentColor),
				maxLines = 1,
			)
		}
	}
}

/** Official 0.4 Switch (`Switch.module.css`: 36x20dp capsule track, 16dp circular thumb). */
@Composable
fun DshSwitch(
	checked: Boolean,
	onCheckedChange: (Boolean) -> Unit,
	contentDesc: String,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	var focused by remember { mutableStateOf(false) }

	val trackBg = if (checked) colors.brandPrimary else colors.borderL3
	val thumbBg = if (checked) colors.labelPrimaryForeground else colors.switchThumb

	Box(
		modifier = modifier
			.alpha(if (enabled) 1f else 0.5f)
			.size(width = dims.switchWidth, height = dims.switchHeight)
			.clip(shapes.pill)
			.background(trackBg)
			.then(
				if (focused) {
					Modifier.border(DshTheme.focusRingWidth, colors.focusRing, shapes.pill)
				} else {
					Modifier
				},
			)
			.onFocusChanged { focused = it.isFocused }
			.clickable(enabled = enabled) { onCheckedChange(!checked) }
			.padding(dims.switchTrackPadding)
			.semantics {
				this.role = Role.Switch
				this.contentDescription = contentDesc
			},
		contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
	) {
		Box(
			modifier = Modifier
				.size(dims.switchThumbSize)
				.clip(shapes.circle)
				.background(thumbBg),
		)
	}
}

/** Official 0.4 R12 text input field (`Input.module.css`) with Liquid Glass G1/G2 support. */
@Composable
fun DshTextField(
	value: String,
	onValueChange: (String) -> Unit,
	placeholder: String,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	singleLine: Boolean = true,
	minLines: Int = 1,
	maxLines: Int = if (singleLine) 1 else 4,
	imeAction: ImeAction = ImeAction.Default,
	keyboardType: KeyboardType = KeyboardType.Text,
	contentDesc: String? = null,
	visualTransformation: VisualTransformation = VisualTransformation.None,
	glass: Boolean = true,
	compact: Boolean = false,
	focusRequester: FocusRequester? = null,
	leading: (@Composable () -> Unit)? = null,
	trailing: (@Composable () -> Unit)? = null,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val radii = DshTheme.radii
	val typography = DshTheme.typography
	val hairline = dshHairlineWidth()
	val glassMode = DshTheme.glassMode
	val useGlass = glass && glassMode != GlassMode.G0
	var focused by remember { mutableStateOf(false) }

	val cornerRadius = if (compact) (if (useGlass) radii.xl else radii.sm) else radii.md
	val borderWidth = if (focused) (if (compact && useGlass) dims.borderStandard else DshTheme.focusRingWidth) else if (useGlass) dims.borderStandard else hairline
	val borderColor = if (focused) (if (compact && useGlass) colors.focusRing.copy(alpha = 0.6f) else colors.focusRing) else if (useGlass) colors.glassOuterContour else colors.borderL4
	val hPad = if (compact) spacing.md else spacing.lg
	val vPad = if (compact) spacing.xs + spacing.xxs else spacing.md
	val minH = if (compact) dims.sidebarSearchHeight else dims.inputMinHeight
	val activeBackdrop = if (useGlass) LocalDshGlassBackdrop.current else null

	DshGlassContainer(
		solidColor = if (useGlass) colors.glassInputTint else colors.bgLayer1,
		cornerRadius = cornerRadius,
		modifier = modifier
			.fillMaxWidth()
			.heightIn(min = minH),
		borderWidth = borderWidth,
		borderColor = borderColor,
		backdrop = activeBackdrop,
		allowGlass = useGlass,
		frostedRimWithoutBackdrop = useGlass && activeBackdrop == null,
		elevatedHalo = useGlass,
		glassTintAlpha = if (compact) (if (colors.isDark) 0.48f else 0.62f) else (if (colors.isDark) 0.48f else 0.64f),
		contentPadding = PaddingValues(horizontal = hPad, vertical = vPad),
	) {
		BasicTextField(
			value = value,
			onValueChange = onValueChange,
			singleLine = singleLine,
			minLines = minLines,
			maxLines = maxLines,
			enabled = enabled,
			keyboardOptions = KeyboardOptions(imeAction = imeAction, keyboardType = keyboardType),
			visualTransformation = visualTransformation,
			textStyle = (if (compact) typography.secondary13(color = if (enabled) colors.labelPrimary else colors.labelTertiary)
			else typography.body14(color = if (enabled) colors.labelPrimary else colors.labelTertiary)),
			cursorBrush = SolidColor(colors.stateBusinessPrimary),
			modifier = Modifier
				.fillMaxWidth()
				.align(Alignment.CenterStart)
				.then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
				.onFocusChanged { focused = it.isFocused }
				.then(
					if (contentDesc != null) {
						Modifier.semantics { this.contentDescription = contentDesc }
					} else {
						Modifier
					},
				),
			decorationBox = { innerTextField ->
				Row(
					modifier = Modifier.fillMaxWidth(),
					verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
					horizontalArrangement = Arrangement.spacedBy(spacing.sm),
				) {
					if (leading != null) leading()
					Box(
						modifier = Modifier.weight(1f),
						contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
					) {
						if (value.isEmpty()) {
							BasicText(
								text = placeholder,
								style = (if (compact) typography.secondary13(color = colors.labelCaption)
								else typography.body14(color = colors.labelCaption)),
								maxLines = if (singleLine) 1 else 2,
								overflow = TextOverflow.Ellipsis,
							)
						}
						innerTextField()
					}
					if (trailing != null) trailing()
				}
			},
		)
	}
}

enum class DshSurfaceCardVariant {
	Standard,
	Raised,
	Settings,
	Composer,
	Menu,
	Error,
	Notice,
}

/**
 * Draws a soft, airy multi-layer ambient shadow strictly OUTSIDE the rounded-rect silhouette
 * so ZERO shadow pixels ever darken the interior of translucent Liquid Glass surfaces.
 */
private fun Modifier.dshGlassOuterHalo(
	cornerRadius: Dp,
	shadowColor: Color,
	prominent: Boolean = false,
): Modifier = this.drawBehind {
	val rPx = cornerRadius.toPx().coerceAtMost(size.minDimension / 2f)
	val innerPath = Path().apply {
		addRoundRect(RoundRect(rect = Rect(Offset.Zero, size), cornerRadius = CornerRadius(rPx, rPx)))
	}
	val scale = if (prominent) 1.35f else 1f
	val baseAlpha = shadowColor.alpha
	val layers = listOf(
		Triple(1.5.dp.toPx() * scale, 1.dp.toPx() * scale, 0.52f),
		Triple(4.dp.toPx() * scale, 2.5.dp.toPx() * scale, 0.34f),
		Triple(8.dp.toPx() * scale, 4.5.dp.toPx() * scale, 0.22f),
		Triple(14.dp.toPx() * scale, 7.dp.toPx() * scale, 0.11f),
	)
	clipPath(innerPath, ClipOp.Difference) {
		layers.forEach { (spread, yOffset, factor) ->
			val rr = rPx + spread
			drawRoundRect(
				color = shadowColor.copy(alpha = (baseAlpha * factor).coerceIn(0f, 1f)),
				topLeft = Offset(-spread, -spread + yOffset),
				size = Size(size.width + spread * 2f, size.height + spread * 2f),
				cornerRadius = CornerRadius(rr, rr),
			)
		}
	}
}

/**
 * Shared glass surface container preserving identical outer geometry across G0/G1/G2.
 * Falls back directly to solid color when [allowGlass] is false, mode is [GlassMode.G0],
 * or [backdrop] is null. Shimmer animates only when [DshTheme.glassShimmer] is true.
 */
@Composable
fun DshGlassContainer(
	solidColor: Color,
	cornerRadius: Dp,
	modifier: Modifier = Modifier,
	borderWidth: Dp = 0.dp,
	borderColor: Color = Color.Transparent,
	backdrop: GlassBackdropState? = LocalDshGlassBackdrop.current,
	allowGlass: Boolean = true,
	frostedRimWithoutBackdrop: Boolean = false,
	showSpecularRim: Boolean = true,
	elevatedHalo: Boolean = false,
	prominentHalo: Boolean = false,
	glassTintAlpha: Float? = null,
	contentPadding: PaddingValues = PaddingValues(0.dp),
	content: @Composable BoxScope.() -> Unit,
) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val glassMode = DshTheme.glassMode
	val useBackdropGlass = allowGlass && glassMode != GlassMode.G0 && backdrop != null
	val isLensShape = cornerRadius > 0.dp && showSpecularRim
	val useRimBorder = (useBackdropGlass || frostedRimWithoutBackdrop) && glassMode != GlassMode.G0 && borderWidth > 0.dp && showSpecularRim
	val shimmerActive = useBackdropGlass && isLensShape && glassMode == GlassMode.G2 && DshTheme.glassShimmer
	val phaseState = if (shimmerActive) {
		val transition = rememberInfiniteTransition(label = "dsh_glass_shimmer")
		transition.animateFloat(
			initialValue = 0f,
			targetValue = 1f,
			animationSpec = infiniteRepeatable(
				animation = tween(durationMillis = 6000, easing = LinearEasing),
				repeatMode = RepeatMode.Restart,
			),
			label = "dsh_glass_phase",
		)
	} else {
		null
	}
	val shape = RoundedCornerShape(cornerRadius)
	val haloModifier = if (elevatedHalo && glassMode != GlassMode.G0 && (useBackdropGlass || frostedRimWithoutBackdrop)) {
		Modifier.dshGlassOuterHalo(cornerRadius, colors.glassAmbientShadow, prominentHalo)
	} else {
		Modifier
	}
	val borderModifier = when {
		borderWidth <= 0.dp -> Modifier
		useRimBorder -> Modifier
			.border(dshHairlineWidth(), colors.glassOuterContour, shape)
			.drawWithContent {
				drawContent()
				val inset = 0.75.dp.toPx()
				val strokeW = 1.dp.toPx()
				val rr = (cornerRadius.toPx() - inset).coerceAtLeast(0f)
				drawRoundRect(
					brush = Brush.linearGradient(
						colors = listOf(
							colors.glassRimTopLeft,
							colors.glassRimBottomRight.copy(alpha = colors.glassRimBottomRight.alpha * 0.35f),
							colors.glassRimBottomRight,
						),
						start = Offset.Zero,
						end = Offset(size.width, size.height),
					),
					topLeft = Offset(inset, inset),
					size = Size((size.width - inset * 2f).coerceAtLeast(0f), (size.height - inset * 2f).coerceAtLeast(0f)),
					cornerRadius = CornerRadius(rr, rr),
					style = Stroke(width = strokeW),
				)
			}
		else -> Modifier.border(borderWidth, borderColor, shape)
	}
	val resolvedTintAlpha = glassTintAlpha ?: if (colors.isDark) 0.48f else 0.62f

	if (!useBackdropGlass) {
		val fill = if (frostedRimWithoutBackdrop && glassMode != GlassMode.G0) {
			if (solidColor.alpha < 1f) solidColor else solidColor.copy(alpha = if (colors.isDark) 0.96f else 0.98f)
		} else {
			solidColor
		}
		Box(
			modifier = modifier
				.then(haloModifier)
				.clip(shape)
				.background(fill)
				.then(borderModifier)
				.padding(contentPadding),
			content = content,
		)
	} else {
		GlassSurface(
			modifier = modifier
				.then(haloModifier)
				.then(borderModifier),
			mode = glassMode,
			backdrop = backdrop,
			cornerRadius = cornerRadius,
			solidColor = solidColor,
			fallbackColor = solidColor.copy(alpha = 1f),
			tintColor = solidColor,
			tintAlpha = resolvedTintAlpha,
			blurRadius = dims.glassBlurRadius,
			edgeWidth = dims.glassEdgeWidth,
			refraction = if (isLensShape) dims.glassRefraction else 0.dp,
			highlight = if (isLensShape) (if (colors.isDark) 0.24f else 0.30f) else 0f,
			highlightPhase = { phaseState?.value ?: 0f },
			contentPadding = contentPadding,
			content = content,
		)
	}
}

@Composable
fun DshSurfaceCard(
	modifier: Modifier = Modifier,
	variant: DshSurfaceCardVariant = DshSurfaceCardVariant.Standard,
	contentPadding: Dp? = null,
	backdrop: GlassBackdropState? = LocalDshGlassBackdrop.current,
	frostedWithoutBackdrop: Boolean = false,
	elevation: DshElevationLevel = when (variant) {
		DshSurfaceCardVariant.Composer -> DshElevationLevel.Soft
		DshSurfaceCardVariant.Menu -> DshElevationLevel.Prominent
		else -> DshElevationLevel.None
	},
	content: @Composable ColumnScope.() -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val radii = DshTheme.radii
	val spec = DshTheme.specialization
	val hairline = dshHairlineWidth()
	val glassMode = DshTheme.glassMode

	val cornerRadius = when (variant) {
		DshSurfaceCardVariant.Standard,
		DshSurfaceCardVariant.Raised,
		DshSurfaceCardVariant.Menu,
		DshSurfaceCardVariant.Error,
		DshSurfaceCardVariant.Notice -> radii.lg
		DshSurfaceCardVariant.Settings -> spec.settingsCardRadius
		DshSurfaceCardVariant.Composer -> radii.panel
	}
	val allowGlass = variant == DshSurfaceCardVariant.Composer ||
		variant == DshSurfaceCardVariant.Menu ||
		variant == DshSurfaceCardVariant.Settings
	val isGlassRendered = allowGlass && glassMode != GlassMode.G0 && (backdrop != null || frostedWithoutBackdrop)
	val backgroundColor = when (variant) {
		DshSurfaceCardVariant.Standard -> colors.bgLayer1
		DshSurfaceCardVariant.Raised -> if (colors.isDark) colors.bgLayer2 else colors.cardFill
		DshSurfaceCardVariant.Settings -> if (spec.enabled) {
			if (colors.isDark) colors.bgLayer1 else colors.bgBase
		} else {
			colors.settingsCardFill
		}
		DshSurfaceCardVariant.Composer -> colors.inputMajorBg
		DshSurfaceCardVariant.Menu -> if (!isGlassRendered) {
			if (colors.isDark) colors.bgLayer1 else colors.bgBase
		} else if (backdrop == null) {
			colors.glassMenuFrostedFill
		} else {
			colors.glassInputTint
		}
		DshSurfaceCardVariant.Error -> colors.stateErrorSurface
		DshSurfaceCardVariant.Notice -> colors.cardFill
	}
	val borderWidth = when {
		isGlassRendered && variant != DshSurfaceCardVariant.Error && variant != DshSurfaceCardVariant.Notice -> dims.borderStandard
		variant == DshSurfaceCardVariant.Settings -> if (spec.enabled) dims.borderStandard else hairline
		variant == DshSurfaceCardVariant.Error || variant == DshSurfaceCardVariant.Notice -> dims.borderStandard
		else -> hairline
	}
	val borderColor = when (variant) {
		DshSurfaceCardVariant.Standard -> colors.borderL3
		DshSurfaceCardVariant.Raised -> colors.borderL2
		DshSurfaceCardVariant.Settings -> if (spec.enabled) colors.borderL3 else colors.settingsCardStroke
		DshSurfaceCardVariant.Composer -> colors.borderL2
		DshSurfaceCardVariant.Menu -> colors.menuStroke
		DshSurfaceCardVariant.Error -> colors.stateErrorPrimary.copy(alpha = 0.35f)
		DshSurfaceCardVariant.Notice -> colors.stateBusinessPrimary.copy(alpha = 0.35f)
	}
	val resolvedPadding = contentPadding ?: when (variant) {
		DshSurfaceCardVariant.Menu -> spacing.xs
		DshSurfaceCardVariant.Composer -> spacing.md
		DshSurfaceCardVariant.Settings -> spacing.zero
		else -> spacing.lg
	}
	val shadowDp = when (elevation) {
		DshElevationLevel.None -> 0.dp
		DshElevationLevel.Soft -> if (colors.isDark) 2.dp else dims.elevationSoft
		DshElevationLevel.Panel -> if (colors.isDark) 4.dp else dims.elevationPanel
		DshElevationLevel.Prominent -> if (colors.isDark) 8.dp else dims.elevationProminent
	}
	val shape = RoundedCornerShape(cornerRadius)
	val shadowMod = if (!isGlassRendered && shadowDp > 0.dp) Modifier.shadow(elevation = shadowDp, shape = shape, clip = false) else Modifier
	val cardTintAlpha = when (variant) {
		DshSurfaceCardVariant.Composer -> if (colors.isDark) 0.48f else 0.62f
		DshSurfaceCardVariant.Menu -> if (colors.isDark) 0.52f else 0.64f
		DshSurfaceCardVariant.Settings -> if (colors.isDark) 0.58f else 0.68f
		else -> if (colors.isDark) 0.56f else 0.66f
	}

	DshGlassContainer(
		solidColor = backgroundColor,
		cornerRadius = cornerRadius,
		modifier = modifier.then(shadowMod),
		borderWidth = borderWidth,
		borderColor = borderColor,
		backdrop = backdrop,
		allowGlass = allowGlass,
		frostedRimWithoutBackdrop = frostedWithoutBackdrop && allowGlass,
		elevatedHalo = isGlassRendered && elevation != DshElevationLevel.None,
		prominentHalo = isGlassRendered && elevation == DshElevationLevel.Prominent,
		glassTintAlpha = cardTintAlpha,
		contentPadding = PaddingValues(resolvedPadding),
	) {
		Column(modifier = Modifier.fillMaxWidth(), content = content)
	}
}

internal class DshPopoverPortalEntry(
	val id: String,
	anchorBoundsInWindow: Rect,
	width: Dp,
	preferAbove: Boolean,
	alignEnd: Boolean,
	offsetY: Dp,
	backdrop: GlassBackdropState?,
	onDismissRequest: () -> Unit,
	content: @Composable ColumnScope.() -> Unit,
) {
	var anchorBoundsInWindow by mutableStateOf(anchorBoundsInWindow)
	var width by mutableStateOf(width)
	var preferAbove by mutableStateOf(preferAbove)
	var alignEnd by mutableStateOf(alignEnd)
	var offsetY by mutableStateOf(offsetY)
	var backdrop by mutableStateOf(backdrop)
	var onDismissRequest by mutableStateOf(onDismissRequest)
	var content by mutableStateOf(content)
}

internal class DshPopoverPortalState {
	val entries = mutableStateListOf<DshPopoverPortalEntry>()

	fun upsert(
		id: String,
		anchorBoundsInWindow: Rect,
		width: Dp,
		preferAbove: Boolean,
		alignEnd: Boolean,
		offsetY: Dp,
		backdrop: GlassBackdropState?,
		onDismissRequest: () -> Unit,
		content: @Composable ColumnScope.() -> Unit,
	) {
		val existing = entries.firstOrNull { it.id == id }
		if (existing != null) {
			existing.anchorBoundsInWindow = anchorBoundsInWindow
			existing.width = width
			existing.preferAbove = preferAbove
			existing.alignEnd = alignEnd
			existing.offsetY = offsetY
			existing.backdrop = backdrop
			existing.onDismissRequest = onDismissRequest
			existing.content = content
		} else {
			entries += DshPopoverPortalEntry(
				id = id,
				anchorBoundsInWindow = anchorBoundsInWindow,
				width = width,
				preferAbove = preferAbove,
				alignEnd = alignEnd,
				offsetY = offsetY,
				backdrop = backdrop,
				onDismissRequest = onDismissRequest,
				content = content,
			)
		}
	}

	fun remove(id: String) {
		entries.removeAll { it.id == id }
	}
}

internal val LocalDshPopoverPortal = staticCompositionLocalOf<DshPopoverPortalState?> { null }

/**
 * In-window Compose portal host mounted strictly OUTSIDE every `.glassBackdropSource(...)` subtree
 * so anchored popovers share the Activity's ViewRootImpl and render real G1 blur + G2 AGSL refraction.
 */
@Composable
internal fun DshPopoverPortalHost(
	modifier: Modifier = Modifier,
	content: @Composable () -> Unit,
) {
	val portalState = remember { DshPopoverPortalState() }
	var hostOffsetInWindow by remember { mutableStateOf(Offset.Zero) }
	val density = LocalDensity.current
	val marginPx = with(density) { 12.dp.roundToPx() }

	CompositionLocalProvider(LocalDshPopoverPortal provides portalState) {
		Box(
			modifier = modifier.onGloballyPositioned { coords ->
				hostOffsetInWindow = coords.boundsInWindow().topLeft
			},
		) {
			content()
			val topEntry = portalState.entries.lastOrNull()
			if (topEntry != null) {
				BackHandler { topEntry.onDismissRequest() }
				// Background sibling scrim catches outside taps without stealing child clicks or typing inside the card.
				Box(
					modifier = Modifier
						.fillMaxSize()
						.pointerInput(topEntry.id) {
							detectTapGestures { topEntry.onDismissRequest() }
						},
				)
				portalState.entries.forEach { entry ->
					val offsetPx = with(density) { entry.offsetY.roundToPx() }
					val localAnchor = IntRect(
						left = (entry.anchorBoundsInWindow.left - hostOffsetInWindow.x).roundToInt(),
						top = (entry.anchorBoundsInWindow.top - hostOffsetInWindow.y).roundToInt(),
						right = (entry.anchorBoundsInWindow.right - hostOffsetInWindow.x).roundToInt(),
						bottom = (entry.anchorBoundsInWindow.bottom - hostOffsetInWindow.y).roundToInt(),
					)
					Layout(
						modifier = Modifier.fillMaxSize(),
						content = {
							Box(
								modifier = Modifier.pointerInput(entry.id) {
									awaitEachGesture {
										val down = awaitFirstDown(pass = PointerEventPass.Final)
										if (!down.isConsumed) down.consume()
									}
								},
							) {
								DshSurfaceCard(
									modifier = Modifier
										.width(entry.width)
										.heightIn(max = DshTheme.dimensions.menuMaxHeight),
									variant = DshSurfaceCardVariant.Menu,
									elevation = DshElevationLevel.Prominent,
									backdrop = entry.backdrop,
									frostedWithoutBackdrop = entry.backdrop == null,
									content = entry.content,
								)
							}
						},
					) { measurables, constraints ->
						val placeable = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
						val winW = constraints.maxWidth
						val winH = constraints.maxHeight
						val desiredX = if (entry.alignEnd) localAnchor.right - placeable.width else localAnchor.left
						val maxX = (winW - placeable.width - marginPx).coerceAtLeast(marginPx)
						val x = desiredX.coerceIn(marginPx, maxX)
						val spaceAbove = localAnchor.top - marginPx - offsetPx
						val spaceBelow = winH - localAnchor.bottom - marginPx - offsetPx
						val placeAbove = if (entry.preferAbove) {
							spaceAbove >= placeable.height || spaceAbove >= spaceBelow
						} else {
							spaceBelow < placeable.height && spaceAbove > spaceBelow
						}
						val rawY = if (placeAbove) {
							localAnchor.top - offsetPx - placeable.height
						} else {
							localAnchor.bottom + offsetPx
						}
						val maxY = (winH - placeable.height - marginPx).coerceAtLeast(marginPx)
						val y = rawY.coerceIn(marginPx, maxY)
						layout(winW, winH) {
							placeable.place(x, y)
						}
					}
				}
			}
		}
	}
}

/**
 * Anchored floating popover (`MenuSurface`, R16 outer / 4dp padding / Prominent elevation).
 * Projects through [LocalDshPopoverPortal] (in-window Liquid Glass with G1 blur + G2 refraction)
 * when hosted inside [DshTabletShellFrame], falling back to `Popup` only for isolated previews.
 */
@Composable
fun DshAnchoredPopover(
	expanded: Boolean,
	onDismissRequest: () -> Unit,
	width: Dp = DshTheme.dimensions.popoverCompactWidth,
	preferAbove: Boolean = false,
	alignEnd: Boolean = false,
	offsetY: Dp = 6.dp,
	backdrop: GlassBackdropState? = null,
	content: @Composable ColumnScope.() -> Unit,
) {
	if (!expanded) return
	val portal = LocalDshPopoverPortal.current
	val activeBackdrop = backdrop ?: LocalDshGlassBackdrop.current
	val entryId = remember { java.util.UUID.randomUUID().toString() }
	var anchorRect by remember { mutableStateOf<Rect?>(null) }
	val latestDismiss by rememberUpdatedState(onDismissRequest)
	val latestContent by rememberUpdatedState(content)

	if (portal != null) {
		val currentRect = anchorRect
		fun pushToPortal(rect: Rect) {
			portal.upsert(
				id = entryId,
				anchorBoundsInWindow = rect,
				width = width,
				preferAbove = preferAbove,
				alignEnd = alignEnd,
				offsetY = offsetY,
				backdrop = activeBackdrop,
				onDismissRequest = { latestDismiss() },
				content = { latestContent() },
			)
		}
		// Zero-size anchor probe measures the enclosing trigger Box only while expanded.
		Layout(
			modifier = Modifier.onGloballyPositioned { coords ->
				val target = coords.parentLayoutCoordinates?.takeIf { it.isAttached } ?: coords
				val next = target.boundsInWindow()
				if (anchorRect != next) {
					anchorRect = next
					pushToPortal(next)
				}
			},
			content = {},
		) { _, _ ->
			layout(0, 0) {}
		}
		SideEffect {
			if (currentRect != null) {
				pushToPortal(currentRect)
			}
		}
		DisposableEffect(portal, entryId) {
			onDispose { portal.remove(entryId) }
		}
		return
	}

	val density = LocalDensity.current
	val offsetPx = with(density) { offsetY.roundToPx() }
	val marginPx = with(density) { 12.dp.roundToPx() }
	val positionProvider = remember(preferAbove, alignEnd, offsetPx, marginPx) {
		object : PopupPositionProvider {
			override fun calculatePosition(
				anchorBounds: IntRect,
				windowSize: IntSize,
				layoutDirection: LayoutDirection,
				popupContentSize: IntSize,
			): IntOffset {
				val desiredX = if (alignEnd) {
					anchorBounds.right - popupContentSize.width
				} else {
					anchorBounds.left
				}
				val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
				val x = desiredX.coerceIn(marginPx, maxX)
				val spaceAbove = anchorBounds.top - marginPx - offsetPx
				val spaceBelow = windowSize.height - anchorBounds.bottom - marginPx - offsetPx
				val placeAbove = if (preferAbove) {
					spaceAbove >= popupContentSize.height || spaceAbove >= spaceBelow
				} else {
					spaceBelow < popupContentSize.height && spaceAbove > spaceBelow
				}
				val rawY = if (placeAbove) {
					anchorBounds.top - offsetPx - popupContentSize.height
				} else {
					anchorBounds.bottom + offsetPx
				}
				val maxY = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
				return IntOffset(x, rawY.coerceIn(marginPx, maxY))
			}
		}
	}
	Popup(
		popupPositionProvider = positionProvider,
		onDismissRequest = onDismissRequest,
		properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
	) {
		DshSurfaceCard(
			modifier = Modifier
				.width(width)
				.heightIn(max = DshTheme.dimensions.menuMaxHeight),
			variant = DshSurfaceCardVariant.Menu,
			elevation = DshElevationLevel.Prominent,
			backdrop = null,
			frostedWithoutBackdrop = true,
			content = content,
		)
	}
}

/** Official 0.4 centered modal dialog over `--dsw-alias-bg-mask-1` scrim. */
@Composable
fun DshModalDialog(
	onDismissRequest: () -> Unit,
	maxWidth: Dp = DshTheme.dimensions.modalFormWidth,
	cornerRadius: Dp = DshTheme.radii.xl,
	content: @Composable ColumnScope.() -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	Dialog(
		onDismissRequest = onDismissRequest,
		properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = true),
	) {
		Box(
			modifier = Modifier
				.fillMaxSize()
				.background(colors.bgMask1)
				.imePadding()
				.clickable(onClick = onDismissRequest)
				.padding(horizontal = spacing.xl, vertical = spacing.xxl),
			contentAlignment = Alignment.Center,
		) {
			val shape = RoundedCornerShape(cornerRadius)
			Column(
				modifier = Modifier
					.widthIn(max = maxWidth)
					.fillMaxWidth()
					.shadow(elevation = if (colors.isDark) 8.dp else dims.elevationProminent, shape = shape)
					.clip(shape)
					.background(colors.bgLayer1)
					.border(dshHairlineWidth(), colors.menuStroke, shape)
					.pointerInput(Unit) { detectTapGestures { } }
					.padding(spacing.xl),
				content = content,
			)
		}
	}
}

/** Official 0.4 `Menu` row (`34dp` height, `R12` corner radius). */
@Composable
fun DshMenuRow(
	label: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	subtitle: String? = null,
	selected: Boolean = false,
	destructive: Boolean = false,
	enabled: Boolean = true,
	leadingIcon: (@Composable (Color) -> Unit)? = null,
	trailing: (@Composable () -> Unit)? = null,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val fg = when {
		destructive -> colors.stateErrorPrimary
		!enabled -> colors.labelCaption
		else -> colors.labelPrimary
	}
	Row(
		modifier = modifier
			.fillMaxWidth()
			.heightIn(min = dims.menuRowHeight)
			.clip(shapes.md)
			.background(if (selected) colors.interactiveBgHover else Color.Transparent)
			.clickable(enabled = enabled, onClick = onClick)
			.padding(horizontal = spacing.md, vertical = spacing.sm)
			.semantics { this.role = Role.Button },
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(spacing.sm + 2.dp),
	) {
		if (leadingIcon != null) {
			Box(modifier = Modifier.size(dims.iconMd), contentAlignment = Alignment.Center) {
				leadingIcon(if (destructive) colors.stateErrorPrimary else colors.labelSecondary)
			}
		}
		Column(modifier = Modifier.weight(1f)) {
			BasicText(
				text = label,
				style = DshTheme.typography.secondary13(color = fg).copy(
					fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
				),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
			if (!subtitle.isNullOrBlank()) {
				BasicText(
					text = subtitle,
					style = DshTheme.typography.micro11(color = colors.labelTertiary),
					maxLines = 2,
					overflow = TextOverflow.Ellipsis,
				)
			}
		}
		if (trailing != null) {
			trailing()
		} else if (selected) {
			DshCheckIcon(color = colors.stateBusinessPrimary, size = dims.iconSm)
		}
	}
}

@Composable
fun DshMenuDivider(modifier: Modifier = Modifier) {
	DshHairlineDivider(
		modifier = modifier.padding(horizontal = DshTheme.spacing.md, vertical = 3.dp),
		color = DshTheme.colors.borderL2,
	)
}

@Composable
fun DshMenuSectionHeader(title: String, modifier: Modifier = Modifier) {
	BasicText(
		text = title,
		style = DshTheme.typography.captionStrong12(color = DshTheme.colors.labelTertiary),
		maxLines = 1,
		modifier = modifier.padding(start = DshTheme.spacing.md, end = DshTheme.spacing.md, top = 6.dp, bottom = 3.dp),
	)
}

/** Smooth rotating 14dp activity ring (`StateDot state="ongoing"`). */
@Composable
fun DshSpinningArc(
	modifier: Modifier = Modifier,
	size: Dp = 14.dp,
	color: Color = DshTheme.colors.labelTertiary,
) {
	val reducedMotion = DshTheme.reducedMotion
	val angle = if (reducedMotion) {
		0f
	} else {
		val infinite = rememberInfiniteTransition(label = "dsh_spin")
		val value by infinite.animateFloat(
			initialValue = 0f,
			targetValue = 360f,
			animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
			label = "dsh_spin_angle",
		)
		value
	}
	Canvas(modifier = modifier.size(size)) {
		val sw = (this.size.width * 0.12f).coerceAtLeast(1.4f)
		val inset = sw / 2f
		val arcSize = Size(this.size.width - sw, this.size.height - sw)
		drawArc(color.copy(alpha = 0.25f), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(sw))
		drawArc(color, angle, 110f, false, Offset(inset, inset), arcSize, style = Stroke(sw, cap = StrokeCap.Round))
	}
}

/** Physical-pixel hairline divider matching official `--dsh-hairline-width`. */
@Composable
fun DshHairlineDivider(
	modifier: Modifier = Modifier,
	vertical: Boolean = false,
	color: Color = DshTheme.colors.borderL2,
) {
	val hairline = dshHairlineWidth()
	Box(
		modifier = modifier
			.then(if (vertical) Modifier.fillMaxHeight().width(hairline) else Modifier.fillMaxWidth().height(hairline))
			.background(color),
	)
}

@Composable
fun DshStatusDot(
	color: Color,
	modifier: Modifier = Modifier,
	size: Dp = DshTheme.dimensions.statusDotSize,
) {
	Box(
		modifier = modifier
			.size(size)
			.clip(CircleShape)
			.background(color),
	)
}

@Composable
fun DshTopBar(
	title: String,
	modifier: Modifier = Modifier,
	subtitle: String? = null,
	leading: (@Composable RowScope.() -> Unit)? = null,
	actions: (@Composable RowScope.() -> Unit)? = null,
	showDivider: Boolean = true,
	minHeight: Dp = DshTheme.dimensions.topBarMinHeight,
	compact: Boolean = false,
	backdrop: GlassBackdropState? = LocalDshGlassBackdrop.current,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val typography = DshTheme.typography

	DshGlassContainer(
		solidColor = colors.bgBase,
		cornerRadius = spacing.zero,
		modifier = modifier.fillMaxWidth(),
		backdrop = backdrop,
		allowGlass = backdrop != null,
		glassTintAlpha = if (colors.isDark) 0.62f else 0.72f,
	) {
		Column(modifier = Modifier.fillMaxWidth()) {
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.heightIn(min = minHeight)
					.padding(horizontal = spacing.lg, vertical = spacing.sm),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.md),
			) {
				if (leading != null) leading()
				Column(modifier = Modifier.weight(1f)) {
					BasicText(
						text = title,
						style = if (compact) {
							typography.bodyStrong14(color = colors.labelPrimary)
						} else {
							typography.settingsTitle17(color = colors.labelPrimary)
						},
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
					)
					if (!subtitle.isNullOrBlank()) {
						BasicText(
							text = subtitle,
							style = typography.caption12(color = colors.labelTertiary),
							maxLines = 1,
							overflow = TextOverflow.Ellipsis,
						)
					}
				}
				if (actions != null) actions()
			}
			if (showDivider) DshHairlineDivider(color = colors.borderL3)
		}
	}
}

/** Official 0.4 floating scroll-to-bottom button (`ChatView.module.css` `.toBottom`: 34dp circle + panel shadow). */
@Composable
fun DshFloatingScrollToBottomButton(
	visible: Boolean,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	contentDesc: String = "回到底部",
	backdrop: GlassBackdropState? = LocalDshGlassBackdrop.current,
) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val reducedMotion = DshTheme.reducedMotion
	val circleRadius = dims.floatingScrollToBottomSize / 2

	AnimatedVisibility(
		visible = visible,
		modifier = modifier,
		enter = if (reducedMotion) fadeIn(tween(0)) else fadeIn(tween(140)),
		exit = if (reducedMotion) fadeOut(tween(0)) else fadeOut(tween(140)),
	) {
		Box(
			modifier = Modifier
				.size(dims.touchTargetMin)
				.clip(CircleShape)
				.clickable(onClick = onClick)
				.semantics {
					this.role = Role.Button
					this.contentDescription = contentDesc
				},
			contentAlignment = Alignment.Center,
		) {
			val useGlass = DshTheme.glassMode != GlassMode.G0
			DshGlassContainer(
				solidColor = colors.buttonFloatingFill,
				cornerRadius = circleRadius,
				borderWidth = dims.borderStandard,
				borderColor = if (useGlass) colors.glassOuterContour else colors.borderL3,
				backdrop = backdrop,
				allowGlass = true,
				elevatedHalo = useGlass,
				glassTintAlpha = if (colors.isDark) 0.50f else 0.64f,
				modifier = Modifier
					.size(dims.floatingScrollToBottomSize)
					.then(
						if (!useGlass) Modifier.shadow(elevation = if (colors.isDark) 4.dp else dims.elevationPanel, shape = CircleShape)
						else Modifier,
					),
			) {
				Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
					DshArrowDownIcon(color = colors.labelPrimary, size = dims.iconMd)
				}
			}
		}
	}
}

/** Lightweight official 0.4 pill toast overlay (`toastBg` / `toastLabel`). */
@Composable
fun DshToast(
	message: String?,
	modifier: Modifier = Modifier,
	backdrop: GlassBackdropState? = LocalDshGlassBackdrop.current,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val radii = DshTheme.radii
	val reducedMotion = DshTheme.reducedMotion

	AnimatedVisibility(
		visible = !message.isNullOrBlank(),
		modifier = modifier,
		enter = if (reducedMotion) fadeIn(tween(0)) else fadeIn(tween(140)),
		exit = if (reducedMotion) fadeOut(tween(0)) else fadeOut(tween(140)),
	) {
		DshGlassContainer(
			solidColor = colors.toastBg,
			cornerRadius = radii.xl,
			backdrop = backdrop,
			allowGlass = backdrop != null,
			contentPadding = PaddingValues(horizontal = spacing.xl, vertical = spacing.md),
		) {
			BasicText(
				text = message.orEmpty(),
				style = DshTheme.typography.captionStrong12(color = colors.toastLabel),
				maxLines = 2,
				overflow = TextOverflow.Ellipsis,
			)
		}
	}
}

/** Menu / picker selectable row (`MenuSurface.module.css` + `docs/ui-radius.zh.md` R12). */
@Composable
fun DshSelectableOptionRow(
	label: String,
	selected: Boolean,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	description: String? = null,
	meta: String? = null,
	enabled: Boolean = true,
	roleType: Role = Role.Button,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography

	Row(
		modifier = modifier
			.fillMaxWidth()
			.clip(shapes.md)
			.background(if (selected) colors.interactiveBgHover else Color.Transparent)
			.clickable(enabled = enabled, onClick = onClick)
			.padding(horizontal = spacing.lg, vertical = spacing.md + spacing.xxs)
			.semantics { this.role = roleType },
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(spacing.md),
	) {
		Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
			BasicText(
				text = label,
				style = if (selected) typography.bodyStrong14(colors.labelPrimary) else typography.body14(colors.labelPrimary),
				maxLines = 2,
				overflow = TextOverflow.Ellipsis,
			)
			if (!description.isNullOrBlank()) {
				BasicText(
					text = description,
					style = typography.caption12(colors.labelSecondary),
				)
			}
			if (!meta.isNullOrBlank()) {
				BasicText(
					text = meta,
					style = typography.micro11(colors.labelTertiary),
				)
			}
		}
		if (selected) {
			DshCheckIcon(color = colors.stateBusinessPrimary)
		}
	}
}

/** SV-05 Kimi-style settings group container (falls back to official 0.4 R20 card when specialization is OFF). */
@Composable
fun DshKimiSettingsGroup(
	modifier: Modifier = Modifier,
	title: String? = null,
	isDetail: Boolean = false,
	content: @Composable ColumnScope.() -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val spec = DshTheme.specialization
	val maxWidth = if (isDetail) spec.settingsDetailMaxWidth else spec.settingsRootMaxWidth

	Column(
		modifier = modifier
			.fillMaxWidth()
			.widthIn(max = maxWidth),
		verticalArrangement = Arrangement.spacedBy(spacing.sm),
	) {
		if (!title.isNullOrBlank()) {
			BasicText(
				text = title,
				style = DshTheme.typography.captionStrong12(color = colors.labelTertiary),
				modifier = Modifier.padding(horizontal = spacing.xs),
			)
		}
		DshSurfaceCard(
			modifier = Modifier.fillMaxWidth(),
			variant = DshSurfaceCardVariant.Settings,
			contentPadding = spacing.zero,
			content = content,
		)
	}
}

/** SV-05 settings row (52dp height, 14.5sp when specialized / 14sp pure 0.4). */
@Composable
fun DshKimiSettingsRow(
	title: String,
	modifier: Modifier = Modifier,
	subtitle: String? = null,
	value: String? = null,
	destructive: Boolean = false,
	showChevron: Boolean = false,
	trailing: (@Composable RowScope.() -> Unit)? = null,
	onClick: (() -> Unit)? = null,
	contentDesc: String? = null,
	roleType: Role = Role.Button,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val spec = DshTheme.specialization
	val typography = DshTheme.typography
	val titleColor = if (destructive) colors.stateErrorPrimary else colors.labelPrimary

	Row(
		modifier = modifier
			.fillMaxWidth()
			.heightIn(min = spec.settingsRowHeight)
			.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
			.padding(horizontal = spacing.xl, vertical = spacing.md)
			.then(
				if (onClick != null || contentDesc != null) {
					Modifier.semantics {
						this.role = roleType
						if (contentDesc != null) this.contentDescription = contentDesc
					}
				} else {
					Modifier
				},
			),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(spacing.lg),
	) {
		Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
			BasicText(
				text = title,
				style = typography.settingsRow(spec, color = titleColor).copy(
					fontWeight = if (destructive) FontWeight.Medium else FontWeight.Normal,
				),
				maxLines = 2,
				overflow = TextOverflow.Ellipsis,
			)
			if (!subtitle.isNullOrBlank()) {
				BasicText(
					text = subtitle,
					style = typography.caption12(color = colors.labelTertiary),
				)
			}
		}
		if (!value.isNullOrBlank()) {
			BasicText(
				text = value,
				style = typography.secondary13(color = colors.labelSecondary),
				maxLines = 2,
				overflow = TextOverflow.Ellipsis,
			)
		}
		if (trailing != null) trailing()
		if (showChevron) {
			DshChevronRightIcon(color = colors.labelCaption)
		}
	}
}

/** SV-06 server picker / compact nav control row. */
@Composable
fun DshServerPickerRow(
	label: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	meta: String? = null,
	destructive: Boolean = false,
	online: Boolean? = null,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val spec = DshTheme.specialization
	val shape = RoundedCornerShape(spec.serverPickerControlRadius)
	val hairline = dshHairlineWidth()
	val textColor = if (destructive) colors.stateErrorPrimary else colors.labelPrimary

	Row(
		modifier = modifier
			.fillMaxWidth()
			.heightIn(min = spec.serverPickerControlHeight)
			.clip(shape)
			.background(colors.bgLayer1)
			.border(hairline, colors.borderL2, shape)
			.clickable(onClick = onClick)
			.padding(horizontal = spacing.md, vertical = spacing.xs)
			.semantics { this.role = Role.Button },
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(spacing.sm),
	) {
		DshServerIcon(color = if (destructive) colors.stateErrorPrimary else colors.labelSecondary)
		if (online != null) {
			DshStatusDot(
				color = if (online) colors.stateSuccessPrimary else colors.labelCaption,
				size = dims.smallDotSize,
			)
		}
		BasicText(
			text = label,
			style = DshTheme.typography.body14(color = textColor).copy(fontSize = spec.serverPickerFontSize),
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier.weight(1f),
		)
		if (meta == null) {
			DshChevronDownIcon(color = colors.labelTertiary)
		} else {
			BasicText(
				text = meta,
				style = DshTheme.typography.caption12(color = colors.labelTertiary),
				maxLines = 1,
			)
		}
	}
}

val LocalDshLeftSidebarEffectiveCollapsed = compositionLocalOf { false }
val LocalDshShellStableMaxCenterWidthPx = compositionLocalOf { 0 }
private val LocalDshResizeWidth = compositionLocalOf { { 0 } }

/**
 * Single-line controls can be revealed through a moving viewport. Keep their
 * layer at a stable width during the gesture and restore normal ellipsizing on
 * release. Never use this on wrapping text, editors or the conversation list.
 */
@Composable
internal fun Modifier.dshResizeViewport(align: Alignment.Horizontal = Alignment.Start): Modifier {
	val resizeWidth = LocalDshResizeWidth.current
	return clipToBounds().layout { measurable, constraints ->
		val width = resizeWidth()
		if (width > 0 && constraints.hasFixedWidth) {
			val child = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
			val x = align.align(child.width, constraints.maxWidth, layoutDirection)
			layout(constraints.maxWidth, child.height) { child.placeWithLayer(x, 0) }
		} else {
			val child = measurable.measure(constraints)
			layout(child.width, child.height) { child.place(0, 0) }
		}
	}
}

@Composable
fun DshCollapsedSidebarLeadingControls(
	openSidebarDesc: String,
	onOpenSidebar: () -> Unit,
	modifier: Modifier = Modifier,
	newSessionDesc: String? = null,
	onNewSession: (() -> Unit)? = null,
	observeEffectiveCollapse: Boolean = false,
) {
	if (observeEffectiveCollapse && !LocalDshLeftSidebarEffectiveCollapsed.current) return
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	Row(
		modifier = modifier,
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(spacing.xs),
	) {
		DshIconButton(
			contentDesc = openSidebarDesc,
			onClick = onOpenSidebar,
			tint = colors.labelSecondary,
		) { tint, size -> DshSidebarToggleIcon(tint, size) }
		if (onNewSession != null && newSessionDesc != null) {
			DshIconButton(
				contentDesc = newSessionDesc,
				onClick = onNewSession,
				tint = colors.labelSecondary,
			) { tint, size -> DshNewChatIcon(tint, size) }
		}
	}
}

val LocalDshCenterLiveEdgeInsetPx = compositionLocalOf { { 0f } }

@Composable
fun Modifier.dshPinToLiveStartEdge(): Modifier {
	val insetProvider = LocalDshCenterLiveEdgeInsetPx.current
	return this.graphicsLayer { translationX = insetProvider() }
}

@Composable
fun Modifier.dshPinToLiveEndEdge(): Modifier {
	val insetProvider = LocalDshCenterLiveEdgeInsetPx.current
	return this.graphicsLayer { translationX = -insetProvider() }
}

@Composable
fun DshUnderlineTabItem(
	label: String,
	selected: Boolean,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	Box(
		modifier = modifier
			.clip(shapes.xs)
			.clickable(onClick = onClick)
			.drawBehind {
				if (selected) {
					val h = dims.tabUnderlineHeight.toPx()
					drawRect(
						color = colors.stateBusinessPrimary,
						topLeft = Offset(0f, size.height - h),
						size = Size(size.width, h),
					)
				}
			}
			.padding(top = spacing.xs, bottom = spacing.sm + dims.tabUnderlineHeight),
	) {
		BasicText(
			text = label,
			style = typography.secondary13(
				if (selected) colors.stateBusinessPrimary else colors.labelSecondary,
			).copy(fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal),
		)
	}
}

/**
 * Tablet frame container implementing SV-01 (center card rounded frame), SV-02 (rightbar push
 * rounded frame), SV-03 (touch resize handles on both sides), SV-04 (reduced-motion respect),
 * S04 collapsible left sidebar on tablets (collapsing to 0dp like Desktop AppFrame), and S03 modal drawer on phones.
 * When specialization is OFF, renders the pure official 0.4 flat edge-to-edge layout.
 */
@Composable
fun DshTabletShellFrame(
	modifier: Modifier = Modifier,
	leftSidebar: (@Composable BoxScope.(collapsed: Boolean) -> Unit)? = null,
	leftSidebarCollapsed: Boolean = false,
	leftSidebarCollapsedProvider: (() -> Boolean)? = null,
	stabilizeCenterMinWidth: Dp? = null,
	mobileDrawerOpen: Boolean = false,
	onOpenMobileDrawer: () -> Unit = {},
	onDismissMobileDrawer: () -> Unit = {},
	rightPanel: (@Composable BoxScope.() -> Unit)? = null,
	rightPanelOpen: Boolean = rightPanel != null,
	rightPanelExpanded: Boolean = false,
	initialLeftWidthDp: Float? = null,
	initialRightWidthDp: Float? = null,
	onPaneWidthsChanged: (leftDp: Float?, rightDp: Float?) -> Unit = { _, _ -> },
	resizeSidebarDesc: String = "调整左侧栏宽度",
	resizeSidePanelDesc: String = "调整右侧栏宽度",
	closeSidebarDesc: String = "收起侧边栏",
	mainContent: @Composable BoxScope.() -> Unit,
) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val spec = DshTheme.specialization
	val shapes = DshTheme.shapes
	val density = LocalDensity.current
	val reducedMotion = DshTheme.reducedMotion
	val hairline = dshHairlineWidth()
	var preferredLeftDp by remember(initialLeftWidthDp) {
		mutableFloatStateOf(
			initialLeftWidthDp?.coerceIn(DshTabletColumnConstants.SIDEBAR_MIN_DP, DshTabletColumnConstants.SIDEBAR_MAX_DP)
				?: DshTabletColumnConstants.SIDEBAR_DEFAULT_DP,
		)
	}
	var preferredRightDp by remember(initialRightWidthDp) {
		mutableStateOf(initialRightWidthDp?.coerceAtLeast(DshTabletColumnConstants.RIGHTBAR_MIN_DP))
	}
	var draggingLeft by remember { mutableStateOf(false) }
	var draggingRight by remember { mutableStateOf(false) }
	// Read transient widths only in measure/placement. The shell and its providers
	// only need to recompose when the gesture starts or the preference is committed.
	var dragRightDp by remember { mutableFloatStateOf(0f) }

	val topAndHorizontalInsets = WindowInsets.statusBars
		.union(WindowInsets.displayCutout)
		.union(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
	val navBottomPx = WindowInsets.navigationBars.getBottom(density)
	val tappableBottomPx = WindowInsets.tappableElement.getBottom(density)
	val navBottomDp = with(density) { navBottomPx.toDp() }

	// Keep the original portal inset/coordinate space (including popup bounds), but choose its
	// backdrop from the same inset-safe width used by the columns. The shell background remains
	// outside the insets so landscape cutouts never expose a transparent strip.
	val horizontalInsets = topAndHorizontalInsets.only(WindowInsetsSides.Horizontal)
	val layoutDirection = LocalLayoutDirection.current
	val topInsetPx = topAndHorizontalInsets.getTop(density)
	val drawerDrag = remember { DshMobileDrawerDragState(mobileDrawerOpen) }
	BoxWithConstraints(modifier = modifier.fillMaxSize()) {
		val availableWidthPx = dshShellAvailableWidthPx(
			constraints.maxWidth,
			horizontalInsets.getLeft(density, layoutDirection),
			horizontalInsets.getRight(density, layoutDirection),
		)
		val availableWidthDp = with(density) { availableWidthPx.toDp() }
		val shellPolicy = computeDshShellFramePolicy(availableWidthDp.value, dims.drawerBreakpoint.value, spec.tabletFrameEnabled)
		val drawerMaxWidthDp = (availableWidthDp - 48.dp)
			.coerceAtMost(dims.mobileDrawerMaxWidth)
			.coerceAtLeast(0.dp)
		val drawerWidthPx = with(density) { drawerMaxWidthDp.toPx() }
		DshPopoverPortalHost(
			modifier = Modifier
				.fillMaxSize()
				.background(if (shellPolicy.useFrames) colors.sidebarFill else colors.bgBase)
				// Only the compact layout below follows the keyboard; tablet columns keep their height.
				.windowInsetsPadding(topAndHorizontalInsets),
		) {
		Box(modifier = Modifier.fillMaxSize()) {
		val viewportMaxWidth = availableWidthDp
		val isTablet = shellPolicy.isTablet
		val useFrames = shellPolicy.useFrames
		val outerInset = if (useFrames) dims.tabletOuterInset else DshTheme.spacing.zero
		val topInset = if (useFrames) dims.tabletTopInset else DshTheme.spacing.zero
		val bottomInset = when {
			!useFrames -> navBottomDp
			tappableBottomPx > 0 -> navBottomDp + outerInset
			navBottomPx > 0 -> (navBottomDp - dims.tabletGestureBottomTrim).coerceAtLeast(dims.tabletTopInset)
			else -> outerInset
		}
		val seamGap = if (useFrames) dims.tabletPaneGap else DshTheme.spacing.zero
		val cardBorderWidth = if (spec.tabletCardBorderUsesHairline) hairline else spec.tabletCardBorderWidth

		if (isTablet) {
			val requestedLeftCollapsed = leftSidebarCollapsedProvider?.invoke() ?: leftSidebarCollapsed
			val innerWidthDp = (viewportMaxWidth - outerInset * 2).value.coerceAtLeast(0f)
			val closedCols = computeDshTabletColumns(
				viewportDp = innerWidthDp,
				leftCollapsed = requestedLeftCollapsed,
				preferredLeftDp = preferredLeftDp,
				rightOpen = false,
				preferredRightDp = preferredRightDp,
				rightExpanded = false,
				seamGapDp = seamGap.value,
			)
			val openCols = computeDshTabletColumns(
				viewportDp = innerWidthDp,
				leftCollapsed = requestedLeftCollapsed,
				preferredLeftDp = preferredLeftDp,
				rightOpen = true,
				preferredRightDp = preferredRightDp,
				rightExpanded = false,
				seamGapDp = seamGap.value,
			)
			val expandedCols = computeDshTabletColumns(
				viewportDp = innerWidthDp,
				leftCollapsed = requestedLeftCollapsed,
				preferredLeftDp = preferredLeftDp,
				rightOpen = true,
				preferredRightDp = preferredRightDp,
				rightExpanded = true,
				seamGapDp = seamGap.value,
			)
			val effectiveRightOpen = rightPanel != null && rightPanelOpen && openCols.showRightPanel
			val effectiveRightExpanded = effectiveRightOpen && rightPanelExpanded
			val activeLeftCollapsed = when {
				effectiveRightExpanded -> expandedCols.leftEffectiveCollapsed
				effectiveRightOpen -> openCols.leftEffectiveCollapsed
				else -> closedCols.leftEffectiveCollapsed
			}
			val leftOpenAnim = remember { Animatable(if (activeLeftCollapsed) 0f else 1f) }
			var committedLeftCollapsed by remember { mutableStateOf(activeLeftCollapsed) }
			LaunchedEffect(activeLeftCollapsed, reducedMotion, draggingLeft) {
				val target = if (activeLeftCollapsed) 0f else 1f
				if (reducedMotion || draggingLeft) {
					committedLeftCollapsed = activeLeftCollapsed
					leftOpenAnim.snapTo(target)
				} else {
					leftOpenAnim.animateTo(
						targetValue = target,
						animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
					)
					committedLeftCollapsed = activeLeftCollapsed
				}
			}
			val openAnim = remember { Animatable(if (effectiveRightOpen) 1f else 0f) }
			val expandAnim = remember { Animatable(if (effectiveRightExpanded) 1f else 0f) }
			var committedCenterOpen by remember { mutableStateOf(effectiveRightOpen) }
			LaunchedEffect(effectiveRightOpen, reducedMotion, draggingRight) {
				val target = if (effectiveRightOpen) 1f else 0f
				if (reducedMotion || draggingRight) {
					committedCenterOpen = effectiveRightOpen
					openAnim.snapTo(target)
				} else {
					openAnim.animateTo(
						targetValue = target,
						animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
					)
					committedCenterOpen = effectiveRightOpen
				}
			}
			LaunchedEffect(effectiveRightExpanded, reducedMotion) {
				val target = if (effectiveRightExpanded) 1f else 0f
				if (reducedMotion) {
					expandAnim.snapTo(target)
				} else {
					expandAnim.animateTo(
						targetValue = target,
						animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
					)
				}
			}
			val leftPillAlpha by animateFloatAsState(
				targetValue = if (draggingLeft) 0.75f else 0f,
				animationSpec = tween(durationMillis = if (reducedMotion) 0 else 140),
				label = "leftDragPillAlpha",
			)
			val rightPillAlpha by animateFloatAsState(
				targetValue = if (draggingRight) 0.75f else 0f,
				animationSpec = tween(durationMillis = if (reducedMotion) 0 else 140),
				label = "rightDragPillAlpha",
			)
			val hasLeft = leftSidebar != null
			val expandedSidebarWidthDp = preferredLeftDp.coerceIn(
				DshTabletColumnConstants.SIDEBAR_MIN_DP,
				DshTabletColumnConstants.SIDEBAR_MAX_DP,
			).dp
			val dockedRightWidthDp = openCols.rightDp.dp
			val rightDockedCenterWidthDp = computeDshTabletColumns(
				viewportDp = innerWidthDp,
				leftCollapsed = activeLeftCollapsed,
				preferredLeftDp = preferredLeftDp,
				rightOpen = true,
				preferredRightDp = preferredRightDp,
				rightExpanded = false,
				seamGapDp = seamGap.value,
			).centerDp.dp
			val rightClosedCenterWidthDp = computeDshTabletColumns(
				viewportDp = innerWidthDp,
				leftCollapsed = activeLeftCollapsed,
				preferredLeftDp = preferredLeftDp,
				rightOpen = false,
				preferredRightDp = preferredRightDp,
				rightExpanded = false,
				seamGapDp = seamGap.value,
			).centerDp.dp
			val leftFullyHidden = activeLeftCollapsed && committedLeftCollapsed
			val stableMaxCenterWidthPx = with(density) { innerWidthDp.dp.roundToPx().coerceAtLeast(0) }
			val minStableCenterPx = with(density) { stabilizeCenterMinWidth?.roundToPx() ?: Int.MAX_VALUE }
			val seamPxSnapshot = with(density) { seamGap.roundToPx() }
			val hairlinePxSnapshot = with(density) { hairline.roundToPx().coerceAtLeast(1) }
			val expandedSidebarPxSnapshot = with(density) { expandedSidebarWidthDp.roundToPx().coerceAtLeast(0) }
			val expandedTwoColCenterPx = (
				stableMaxCenterWidthPx - (
					if (hasLeft) expandedSidebarPxSnapshot + (if (useFrames) seamPxSnapshot else hairlinePxSnapshot) else 0
				)
			).coerceAtLeast(0)
			val rightSettledClosed = !effectiveRightOpen && !committedCenterOpen && !rightPanelExpanded
			val useZeroLayoutLeftSlide = hasLeft &&
				!draggingLeft &&
				!draggingRight &&
				rightSettledClosed &&
				expandedTwoColCenterPx >= minStableCenterPx
			val latestUseZeroLayoutLeftSlide by rememberUpdatedState(useZeroLayoutLeftSlide)
			val latestLeftFullyHidden by rememberUpdatedState(leftFullyHidden)
			val latestLeftReadyForDrag by rememberUpdatedState(!activeLeftCollapsed && !committedLeftCollapsed)
			val latestDraggingLeft by rememberUpdatedState(draggingLeft)
			val latestDraggingRight by rememberUpdatedState(draggingRight)
			val latestHasLeft by rememberUpdatedState(hasLeft)
			val latestHasRight by rememberUpdatedState(rightPanel != null)
			val latestExpandedSidebarPx by rememberUpdatedState(expandedSidebarPxSnapshot)
			val latestDockedRightPx by rememberUpdatedState(with(density) { dockedRightWidthDp.roundToPx().coerceAtLeast(0) })
			val latestSeamPx by rememberUpdatedState(seamPxSnapshot)
			val latestHairlinePx by rememberUpdatedState(hairlinePxSnapshot)
			val latestMinStableCenterPx by rememberUpdatedState(minStableCenterPx)
			val computeZeroLayoutAfterLeftX = remember(useFrames) {
				{
					val leftOpenP = leftOpenAnim.value.coerceIn(0f, 1f)
					val visualLeftW = if (latestHasLeft) (latestExpandedSidebarPx * leftOpenP).roundToInt().coerceAtLeast(0) else 0
					val leftGapPx = when {
						!latestHasLeft -> 0
						useFrames -> (latestSeamPx * leftOpenP).roundToInt()
						leftOpenP > 0.001f -> latestHairlinePx
						else -> 0
					}
					visualLeftW + leftGapPx
				}
			}
			val cardClipPath = remember { Path() }
			val liveCenterEdgeInsetPxProvider = remember(useFrames, stableMaxCenterWidthPx) {
				{
					if (latestDraggingLeft || latestDraggingRight) {
						0f
					} else {
						val openP = openAnim.value.coerceIn(0f, 1f)
						val expP = expandAnim.value.coerceIn(0f, 1f)
						val rightSliding = (openP > 0.001f && openP < 0.999f) || expP > 0.001f
						if (rightSliding) {
							0f
						} else {
							val leftOpenP = leftOpenAnim.value.coerceIn(0f, 1f)
							val visualLeftW = if (latestHasLeft) (latestExpandedSidebarPx * leftOpenP).roundToInt().coerceAtLeast(0) else 0
							val leftGapPx = when {
								!latestHasLeft -> 0
								useFrames -> (latestSeamPx * leftOpenP).roundToInt()
								leftOpenP > 0.001f -> latestHairlinePx
								else -> 0
							}
							val afterLeftX = visualLeftW + leftGapPx
							val visualRightW = if (latestHasRight) (latestDockedRightPx * openP).roundToInt().coerceAtLeast(0) else 0
							val rightGapPx = when {
								!latestHasRight -> 0
								useFrames -> (latestSeamPx * openP).roundToInt()
								openP > 0.001f -> latestHairlinePx
								else -> 0
							}
							val liveBoxW = (stableMaxCenterWidthPx - afterLeftX - visualRightW - rightGapPx).coerceAtLeast(0)
							if (stableMaxCenterWidthPx > liveBoxW && liveBoxW >= latestMinStableCenterPx) {
								(stableMaxCenterWidthPx - liveBoxW) / 2f
							} else {
								0f
							}
						}
					}
				}
			}
			val activeColsForDrag = if (effectiveRightOpen) openCols else closedCols
			val latestDragCols by rememberUpdatedState(activeColsForDrag)
			val latestInnerWidthDp by rememberUpdatedState(innerWidthDp)

			CompositionLocalProvider(
				LocalDshLeftSidebarEffectiveCollapsed provides (if (leftSidebar == null) true else activeLeftCollapsed),
				LocalDshShellStableMaxCenterWidthPx provides stableMaxCenterWidthPx,
				LocalDshResizeWidth provides remember(stableMaxCenterWidthPx) {
					{ if (draggingRight) stableMaxCenterWidthPx else 0 }
				},
				LocalDshCenterLiveEdgeInsetPx provides liveCenterEdgeInsetPxProvider,
			) {
			Box(
				modifier = Modifier
					.fillMaxSize()
					.padding(start = outerInset, end = outerInset, top = topInset, bottom = bottomInset)
					.clipToBounds(),
			) {
				Layout(
					modifier = Modifier.fillMaxSize(),
					content = {
						if (leftSidebar != null) {
							Box(
								modifier = Modifier
									.layoutId("left")
									.fillMaxHeight()
									.then(if (leftFullyHidden) Modifier.clearAndSetSemantics {} else Modifier)
									.background(colors.sidebarFill),
								content = { leftSidebar(false) },
							)
							if (!useFrames) {
								Box(
									modifier = Modifier
										.layoutId("leftDiv")
										.width(hairline)
										.fillMaxHeight()
										.background(colors.borderL3),
								)
							}
						}
						Box(
							modifier = Modifier
								.layoutId("center")
								.fillMaxHeight()
								.then(
									if (useZeroLayoutLeftSlide) {
										Modifier.drawWithContent {
											val leftX = computeZeroLayoutAfterLeftX().toFloat()
											if (useFrames) {
												val r = spec.tabletCardRadius.toPx()
												cardClipPath.rewind()
												cardClipPath.addRoundRect(
													RoundRect(
														rect = Rect(leftX, 0f, size.width, size.height),
														cornerRadius = CornerRadius(r, r),
													),
												)
												clipPath(cardClipPath) {
													drawRect(
														color = colors.bgBase,
														topLeft = Offset(leftX, 0f),
														size = Size((size.width - leftX).coerceAtLeast(0f), size.height),
													)
													this@drawWithContent.drawContent()
												}
												val strokePx = cardBorderWidth.toPx()
												if (strokePx > 0f) {
													val half = strokePx * 0.5f
													val cr = (r - half).coerceAtLeast(0f)
													drawRoundRect(
														color = colors.borderL3,
														topLeft = Offset(leftX + half, half),
														size = Size(
															(size.width - leftX - strokePx).coerceAtLeast(0f),
															(size.height - strokePx).coerceAtLeast(0f),
														),
														cornerRadius = CornerRadius(cr, cr),
														style = Stroke(width = strokePx),
													)
												}
											} else {
												cardClipPath.rewind()
												cardClipPath.addRect(Rect(leftX, 0f, size.width, size.height))
												clipPath(cardClipPath) {
													drawRect(
														color = colors.bgBase,
														topLeft = Offset(leftX, 0f),
														size = Size((size.width - leftX).coerceAtLeast(0f), size.height),
													)
													this@drawWithContent.drawContent()
												}
											}
										}
									} else if (useFrames) {
										Modifier
											.clip(shapes.tabletCard)
											.background(colors.bgBase)
											.border(cardBorderWidth, colors.borderL3, shapes.tabletCard)
									} else {
										Modifier.background(colors.bgBase)
									},
								)
								.clipToBounds(),
						) {
							Layout(
								modifier = Modifier.fillMaxSize().clipToBounds(),
								content = { Box(modifier = Modifier.fillMaxSize(), content = mainContent) },
							) { innerMeasurables, innerConstraints ->
								val boxW = innerConstraints.maxWidth
								val boxH = innerConstraints.maxHeight
								if (latestUseZeroLayoutLeftSlide) {
									val contentPlaceable = innerMeasurables.first().measure(Constraints.fixed(boxW, boxH))
									layout(boxW, boxH) {
										contentPlaceable.placeRelativeWithLayer(0, 0) {
											translationX = computeZeroLayoutAfterLeftX() / 2f
										}
									}
								} else {
									val openPNow = openAnim.value
									val expPNow = expandAnim.value
									val rightIsSliding = (openPNow > 0.001f && openPNow < 0.999f) || expPNow > 0.001f
									val targetContentW = when {
										draggingLeft || draggingRight -> boxW
										!rightIsSliding -> if (stableMaxCenterWidthPx > boxW && boxW >= minStableCenterPx) stableMaxCenterWidthPx else boxW
										committedCenterOpen || expPNow > 0.001f -> rightDockedCenterWidthDp.roundToPx().coerceAtLeast(0)
										else -> rightClosedCenterWidthDp.roundToPx().coerceAtLeast(0)
									}
									val contentPlaceable = innerMeasurables.first().measure(Constraints.fixed(targetContentW, boxH))
									layout(boxW, boxH) {
										val tx = (boxW - targetContentW) / 2f
										contentPlaceable.placeRelativeWithLayer(0, 0) { translationX = tx }
									}
								}
							}
						}
						if (rightPanel != null) {
							if (!useFrames) {
								Box(
									modifier = Modifier
										.layoutId("rightDiv")
										.width(hairline)
										.fillMaxHeight()
										.background(colors.borderL3),
								)
							}
							Box(
								modifier = Modifier
									.layoutId("right")
									.fillMaxHeight()
									.then(if (!effectiveRightOpen) Modifier.clearAndSetSemantics {} else Modifier)
									.then(
										if (useFrames) {
											Modifier
												.clip(shapes.tabletCard)
												.background(colors.bgBase)
												.border(cardBorderWidth, colors.borderL3, shapes.tabletCard)
										} else {
											Modifier.background(colors.bgBase)
										},
									),
								content = rightPanel,
							)
						}
					},
				) { measurables, constraints ->
					val maxW = constraints.maxWidth
					val maxH = constraints.maxHeight
					val seamPx = seamGap.roundToPx()
					val hairlinePx = hairline.roundToPx().coerceAtLeast(1)
					val expandedSidebarW = expandedSidebarWidthDp.roundToPx().coerceAtLeast(0)
					val dockedRightW = (if (draggingRight) dragRightDp.dp else dockedRightWidthDp).roundToPx().coerceAtLeast(0)

					if (latestUseZeroLayoutLeftSlide) {
						val leftPlaceable = measurables.firstOrNull { it.layoutId == "left" }
							?.measure(Constraints.fixed(expandedSidebarW, maxH))
						val leftDivPlaceable = measurables.firstOrNull { it.layoutId == "leftDiv" }
							?.measure(Constraints.fixed(hairlinePx, maxH))
						val centerPlaceable = measurables.firstOrNull { it.layoutId == "center" }
							?.measure(Constraints.fixed(maxW, maxH))
						val rightPlaceable = measurables.firstOrNull { it.layoutId == "right" }
							?.measure(Constraints.fixed(dockedRightW, maxH))
						val hideLeftNow = latestLeftFullyHidden
						layout(maxW, maxH) {
							centerPlaceable?.placeRelative(0, 0)
							if (leftPlaceable != null) {
								if (hideLeftNow) {
									leftPlaceable.placeRelativeWithLayer(-expandedSidebarW, 0)
								} else {
									leftPlaceable.placeRelativeWithLayer(0, 0) {
										val p = leftOpenAnim.value.coerceIn(0f, 1f)
										val visW = (expandedSidebarW * p).roundToInt().coerceAtLeast(0)
										translationX = (visW - expandedSidebarW).toFloat()
										alpha = if (p <= 0.001f) 0f else 1f
									}
									if (leftDivPlaceable != null) {
										leftDivPlaceable.placeRelativeWithLayer(0, 0) {
											val p = leftOpenAnim.value.coerceIn(0f, 1f)
											val visW = (expandedSidebarW * p).roundToInt().coerceAtLeast(0)
											translationX = visW.toFloat()
											alpha = if (p <= 0.001f) 0f else 1f
										}
									}
								}
							}
							rightPlaceable?.placeRelativeWithLayer(maxW, 0)
						}
					} else {
					val leftOpenP = leftOpenAnim.value.coerceIn(0f, 1f)
					val openP = openAnim.value.coerceIn(0f, 1f)
					val expP = expandAnim.value.coerceIn(0f, 1f)

					val leftPlaceable = measurables.firstOrNull { it.layoutId == "left" }
						?.measure(Constraints.fixed(expandedSidebarW, maxH))
					val leftDivPlaceable = measurables.firstOrNull { it.layoutId == "leftDiv" }
						?.measure(Constraints.fixed(hairlinePx, maxH))
					val visualLeftW = if (leftPlaceable != null) {
						(expandedSidebarW * leftOpenP).roundToInt().coerceAtLeast(0)
					} else {
						0
					}
					val leftGapPx = when {
						leftPlaceable == null -> 0
						useFrames -> (seamPx * leftOpenP).roundToInt()
						leftOpenP > 0.001f -> hairlinePx
						else -> 0
					}
					val afterLeftX = visualLeftW + leftGapPx

					val fullRightW = (maxW - afterLeftX).coerceAtLeast(0)
					val rightTargetW = when {
						expP <= 0.001f -> dockedRightW
						expP >= 0.999f -> fullRightW
						else -> (dockedRightW + (fullRightW - dockedRightW) * expP).roundToInt().coerceAtLeast(0)
					}
					val rightPlaceable = measurables.firstOrNull { it.layoutId == "right" }
						?.measure(Constraints.fixed(rightTargetW, maxH))
					val rightDivPlaceable = measurables.firstOrNull { it.layoutId == "rightDiv" }
						?.measure(Constraints.fixed(hairlinePx, maxH))

					val visualRightSlotW = if (rightPlaceable != null) {
						val openSlot = dockedRightW * openP
						(openSlot + (fullRightW - openSlot) * expP).roundToInt().coerceAtLeast(0)
					} else {
						0
					}
					val rightGapPx = if (rightPlaceable == null) {
						0
					} else if (useFrames) {
						(seamPx * openP * (1f - expP)).roundToInt()
					} else if (openP > 0.001f && expP < 0.999f) {
						hairlinePx
					} else {
						0
					}
					val centerW = if (expP >= 0.999f) {
						(maxW - afterLeftX - dockedRightW - (if (useFrames) seamPx else hairlinePx)).coerceAtLeast(0)
					} else {
						(maxW - afterLeftX - visualRightSlotW - rightGapPx).coerceAtLeast(0)
					}
					val centerPlaceable = measurables.firstOrNull { it.layoutId == "center" }
						?.measure(Constraints.fixed(centerW, maxH))

					layout(maxW, maxH) {
						if (leftPlaceable != null) {
							if (leftOpenP <= 0.001f) {
								leftPlaceable.placeRelativeWithLayer(-expandedSidebarW, 0)
							} else {
								val leftSlideTx = (visualLeftW - expandedSidebarW).toFloat()
								leftPlaceable.placeRelativeWithLayer(0, 0) { translationX = leftSlideTx }
								if (leftDivPlaceable != null) {
									leftDivPlaceable.placeRelative(visualLeftW, 0)
								}
							}
						}
						if (expP < 0.999f) {
							centerPlaceable?.placeRelative(afterLeftX, 0)
						}
						if (rightPlaceable != null) {
							when {
								expP > 0.001f -> {
									val rightX = maxW - visualRightSlotW
									if (expP < 0.999f && rightDivPlaceable != null) {
										rightDivPlaceable.placeRelative(rightX - rightDivPlaceable.width, 0)
									}
									rightPlaceable.placeRelativeWithLayer(rightX, 0)
								}
								openP <= 0.001f -> {
									rightPlaceable.placeRelativeWithLayer(maxW, 0)
								}
								else -> {
									val fixedRightX = maxW - dockedRightW
									val slideTx = (dockedRightW - visualRightSlotW).toFloat()
									if (rightDivPlaceable != null) {
										rightDivPlaceable.placeRelative(maxW - visualRightSlotW - rightDivPlaceable.width, 0)
									}
									rightPlaceable.placeRelativeWithLayer(fixedRightX, 0) { translationX = slideTx }
								}
							}
						}
					}
					}
				}

				if (hasLeft) {
					val leftHandleWidth = spec.tabletLeftHandleWidth
					val leftDragState = rememberDraggableState { deltaPx ->
						val deltaDp = with(density) { deltaPx.toDp().value }
						preferredLeftDp = (preferredLeftDp + deltaDp).coerceIn(
							DshTabletColumnConstants.SIDEBAR_MIN_DP,
							DshTabletColumnConstants.SIDEBAR_MAX_DP,
						)
					}
					Box(
						modifier = Modifier
							.offset {
								if (!latestLeftReadyForDrag) {
									IntOffset(-10000, 0)
								} else {
									val leftPx = expandedSidebarWidthDp.toPx()
									val seamCenterPx = leftPx + (seamGap.toPx() / 2f)
									IntOffset((seamCenterPx - leftHandleWidth.toPx() / 2f).roundToInt(), 0)
								}
							}
							.width(leftHandleWidth)
							.fillMaxHeight()
							.draggable(
								state = leftDragState,
								enabled = !activeLeftCollapsed && !committedLeftCollapsed,
								orientation = Orientation.Horizontal,
								onDragStarted = { draggingLeft = true },
								onDragStopped = {
									draggingLeft = false
									onPaneWidthsChanged(preferredLeftDp, preferredRightDp)
								},
							)
							.pointerInput(Unit) {
								detectTapGestures(
									onDoubleTap = {
										preferredLeftDp = DshTabletColumnConstants.SIDEBAR_DEFAULT_DP
										onPaneWidthsChanged(null, preferredRightDp)
									},
								)
							}
							.then(
								if (leftFullyHidden) Modifier.clearAndSetSemantics {}
								else Modifier.semantics { this.contentDescription = resizeSidebarDesc },
							),
						contentAlignment = Alignment.Center,
					) {
						Box(
							modifier = Modifier
								.width(dims.tabletDragPillWidth)
								.height(dims.tabletDragPillHeight)
								.graphicsLayer { alpha = leftPillAlpha }
								.clip(shapes.pill)
								.background(colors.stateBusinessPrimary),
						)
					}
				}

				if (effectiveRightOpen && !effectiveRightExpanded) {
					val rightHandleWidth = spec.tabletRightHandleWidth
					val rightDragState = rememberDraggableState { deltaPx ->
						val deltaDp = with(density) { deltaPx.toDp().value }
						val leftGapForDrag = if (latestDragCols.leftDp > 0f) seamGap.value else 0f
						val maxAllowed = (latestInnerWidthDp - latestDragCols.leftDp - leftGapForDrag - seamGap.value - DshTabletColumnConstants.CENTER_MIN_DP)
							.coerceAtMost(latestInnerWidthDp * DshTabletColumnConstants.RIGHTBAR_MAX_RATIO)
							.coerceAtLeast(DshTabletColumnConstants.RIGHTBAR_MIN_DP)
						dragRightDp = (dragRightDp - deltaDp).coerceIn(DshTabletColumnConstants.RIGHTBAR_MIN_DP, maxAllowed)
					}
					Box(
						modifier = Modifier
							.offset {
								val leftOpenP = leftOpenAnim.value.coerceIn(0f, 1f)
								val openP = openAnim.value.coerceIn(0f, 1f)
								val expP = expandAnim.value.coerceIn(0f, 1f)
								val dockedPx = (if (draggingRight) dragRightDp.dp else dockedRightWidthDp).toPx()
								val fullPx = (innerWidthDp.dp.toPx() - expandedSidebarWidthDp.toPx() * leftOpenP - seamGap.toPx() * leftOpenP).coerceAtLeast(0f)
								val openSlot = dockedPx * openP
								val visualRightPx = openSlot + (fullPx - openSlot) * expP
								val seamCenterPx = innerWidthDp.dp.toPx() - visualRightPx - (seamGap.toPx() / 2f)
								IntOffset((seamCenterPx - rightHandleWidth.toPx() / 2f).roundToInt(), 0)
							}
							.width(rightHandleWidth)
							.fillMaxHeight()
							.draggable(
								state = rightDragState,
								orientation = Orientation.Horizontal,
								onDragStarted = {
									dragRightDp = latestDragCols.rightDp
									draggingRight = true
								},
								onDragStopped = {
									preferredRightDp = dragRightDp
									draggingRight = false
									onPaneWidthsChanged(preferredLeftDp, preferredRightDp)
								},
							)
							.pointerInput(Unit) {
								detectTapGestures(
									onDoubleTap = {
										preferredRightDp = null
										onPaneWidthsChanged(preferredLeftDp, null)
									},
								)
							}
							.semantics { this.contentDescription = resizeSidePanelDesc },
						contentAlignment = Alignment.Center,
					) {
						Box(
							modifier = Modifier
								.width(dims.tabletDragPillWidth)
								.height(dims.tabletDragPillHeight)
								.graphicsLayer { alpha = rightPillAlpha }
								.clip(shapes.pill)
								.background(colors.stateBusinessPrimary),
						)
					}
				}
			}
			}
		} else {
			val systemGestureLeftPx = WindowInsets.systemGestures.getLeft(density, LocalLayoutDirection.current)
			val drawerEdgeWidthPx = dshDrawerEdgeWidthPx(density.density, systemGestureLeftPx)
			val drawerEnabled = leftSidebar != null && !(rightPanel != null && rightPanelOpen) &&
				LocalDshPopoverPortal.current?.entries.isNullOrEmpty()
			val openDrawer by rememberUpdatedState(onOpenMobileDrawer)
			val dismissDrawer by rememberUpdatedState(onDismissMobileDrawer)
			val drawerSwipeModifier = if (drawerEnabled) {
				Modifier.pointerInput(mobileDrawerOpen, drawerWidthPx, drawerEdgeWidthPx) {
					detectDshMobileDrawerGestures(drawerDrag, mobileDrawerOpen, drawerWidthPx, drawerEdgeWidthPx) {
						if (it) openDrawer() else dismissDrawer()
					}
				}
			} else Modifier
			LaunchedEffect(mobileDrawerOpen, reducedMotion, drawerDrag.releases) {
				drawerDrag.settle(mobileDrawerOpen, reducedMotion)
			}
			CompositionLocalProvider(
				LocalDshLeftSidebarEffectiveCollapsed provides (if (leftSidebar == null) true else !mobileDrawerOpen),
				LocalDshShellStableMaxCenterWidthPx provides 0,
				LocalDshCenterLiveEdgeInsetPx provides { 0f },
			) {
			Box(
				modifier = Modifier
					.fillMaxSize()
					.background(colors.bgBase)
					.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
					.imePadding()
					.then(drawerSwipeModifier),
			) {
				mainContent()
				if (leftSidebar != null) {
					// Closed-state exclusion: only a vertically centered 200dp x 32dp segment
					// at the physical left edge, never the full height or other back gestures.
					if (drawerEnabled && !mobileDrawerOpen) {
						Box(
							modifier = Modifier
								.align(AbsoluteAlignment.CenterLeft)
								.width(DshMobileDrawerMotion.EXCLUSION_WIDTH_DP.dp)
								.height(DshMobileDrawerMotion.EXCLUSION_HEIGHT_DP.dp)
								.systemGestureExclusion(),
						)
					}
					if (mobileDrawerOpen || drawerDrag.visible) {
						Box(
							modifier = Modifier
								.fillMaxSize()
								.graphicsLayer { alpha = drawerDrag.progress }
								.background(colors.bgMask1)
								.then(
									if (mobileDrawerOpen) {
										Modifier
											.clickable(onClick = onDismissMobileDrawer)
											.semantics { this.contentDescription = closeSidebarDesc }
									} else Modifier,
								),
						)
						Box(
							modifier = Modifier
								.align(AbsoluteAlignment.TopLeft)
								.width(drawerMaxWidthDp)
								.fillMaxHeight()
								.graphicsLayer {
									val p = drawerDrag.progress
									translationX = -drawerWidthPx * (1f - p)
									alpha = if (p <= 0.001f) 0f else 1f
								}
								.then(if (!mobileDrawerOpen) Modifier.clearAndSetSemantics {} else Modifier)
								.background(colors.sidebarFill)
								.drawBehind {
									val stroke = hairline.toPx()
									val edge = size.width - stroke / 2f
									drawLine(colors.borderL3, Offset(edge, 0f), Offset(edge, size.height), stroke)
								},
							content = { leftSidebar(false) },
						)
					}
				}
				if (rightPanel != null && rightPanelOpen) {
					Box(modifier = Modifier.fillMaxSize().background(colors.bgBase), content = rightPanel)
				}
			}
			}
		}
		}
		}
		if (!shellPolicy.isTablet && leftSidebar != null && topInsetPx > 0) {
			// The portal keeps its original safe top coordinate space. This non-interactive strip
			// paints only the status-bar region, reading progress in draw scope (no recomposition
			// per frame), so drawer and scrim continue seamlessly above the content inset.
			Box(
				modifier = Modifier
					.windowInsetsPadding(horizontalInsets)
					.fillMaxWidth()
					.height(with(density) { topInsetPx.toDp() })
					.drawBehind {
						val strip = dshDrawerStatusStrip(drawerDrag.progress, drawerWidthPx)
						if (strip.maskAlpha > 0f) {
							drawRect(color = colors.bgMask1, alpha = strip.maskAlpha)
							val sidebarWidth = strip.sidebarWidthPx.coerceAtMost(size.width)
							if (sidebarWidth > 0f) {
								drawRect(color = colors.sidebarFill, size = Size(sidebarWidth, size.height))
							}
						}
					},
			)
		}
	}
}

internal fun effortFraction(x: Float, width: Float, height: Float): Float =
	((x - height / 2f) / (width - height).coerceAtLeast(1f)).coerceIn(0f, 1f)

internal fun effortStop(fraction: Float, stopCount: Int): Int =
	(fraction.coerceIn(0f, 1f) * (stopCount - 1)).roundToInt()

// One shared period; the wrap happens outside the capsule, including on narrow screens.
internal fun effortFlowX(phase: Float, offset: Float, width: Float, height: Float): Float =
	((phase + offset) % 1f) * (width + 2f * height) - height

internal fun effortBubbleY(phase: Float, offset: Float, baseline: Float): Float =
	0.5f + (baseline - 0.5f) * 0.72f + 0.16f * sin(phase * 6.0 * PI + offset).toFloat()

internal data class EffortStar(
	val xFrac: Float,
	val yFrac: Float,
	val radiusDp: Float,
	val phase: Float,
)

internal val ultraEffortStars: List<EffortStar> = listOf(
	EffortStar(0.025f, 0.66f, 1.1f, 2.2f),
	EffortStar(0.06f, 0.28f, 1.3f, 0.1f),
	EffortStar(0.11f, 0.68f, 1.8f, 1.4f),
	EffortStar(0.16f, 0.38f, 1.0f, 2.7f),
	EffortStar(0.22f, 0.72f, 1.4f, 0.6f),
	EffortStar(0.28f, 0.26f, 1.2f, 3.8f),
	EffortStar(0.34f, 0.60f, 1.6f, 1.9f),
	EffortStar(0.40f, 0.34f, 1.1f, 4.5f),
	EffortStar(0.47f, 0.78f, 1.7f, 0.9f),
	EffortStar(0.52f, 0.42f, 1.3f, 2.3f),
	EffortStar(0.58f, 0.24f, 1.5f, 5.1f),
	EffortStar(0.64f, 0.64f, 1.1f, 3.1f),
	EffortStar(0.70f, 0.38f, 1.8f, 1.2f),
	EffortStar(0.76f, 0.70f, 1.2f, 4.0f),
	EffortStar(0.81f, 0.30f, 1.4f, 2.8f),
	EffortStar(0.87f, 0.56f, 1.0f, 0.4f),
	EffortStar(0.91f, 0.26f, 1.5f, 3.6f),
	EffortStar(0.95f, 0.72f, 1.2f, 1.7f),
	EffortStar(0.99f, 0.44f, 1.7f, 4.9f),
	EffortStar(0.14f, 0.80f, 1.1f, 5.5f),
	EffortStar(0.44f, 0.52f, 0.9f, 3.4f),
	EffortStar(0.67f, 0.20f, 1.2f, 4.8f),
)

/**
 * Adaptive GPT-style reasoning effort slider:
 * - Normal stops: capsule track with crisp blue active fill + evenly spaced tick dots + white circular thumb.
 * - Highest stop: a moving highlight and bubbles that travel with it.
 */
@Composable
fun DshReasoningEffortSlider(
	stopCount: Int,
	selectedIndex: Int,
	onSelectIndex: (Int) -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	isUltraMax: Boolean = false,
	onPreviewIndexChange: ((Int?) -> Unit)? = null,
) {
	if (stopCount < 2) return
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val reducedMotion = DshTheme.reducedMotion
	val density = LocalDensity.current
	val safeSelected = selectedIndex.coerceIn(0, stopCount - 1)
	val targetFraction = safeSelected.toFloat() / (stopCount - 1).toFloat()

	val select by rememberUpdatedState(onSelectIndex)
	val preview by rememberUpdatedState(onPreviewIndexChange)
	var position by remember(stopCount) { mutableFloatStateOf(targetFraction) }
	var dragging by remember(stopCount) { mutableStateOf(false) }
	var releases by remember { mutableIntStateOf(0) }
	// Pointer movement writes directly to the drawing layer. Animate only a tap,
	// a release between stops, or a selection change from the session.
	LaunchedEffect(stopCount, releases, targetFraction, reducedMotion) {
		if (dragging || position == targetFraction) return@LaunchedEffect
		if (reducedMotion) position = targetFraction
		else animate(position, targetFraction, animationSpec = tween(140)) { value, _ ->
			if (!dragging) position = value
		}
	}

	// Start the clock before reaching the last stop. The ordinary track never reads
	// its value, so crossing into Max only changes drawing, not composition.
	val shimmerPhase = if ((isUltraMax || dragging) && !reducedMotion) {
		val inf = rememberInfiniteTransition(label = "effort_ultra_flow")
		inf.animateFloat(
			initialValue = 0f,
			targetValue = 1f,
			animationSpec = infiniteRepeatable(tween(durationMillis = 3200, easing = LinearEasing), RepeatMode.Restart),
			label = "effort_ultra_phase",
		)
	} else {
		null
	}

	val trackHeight = dims.effortSliderHeight
	val thumbDiameter = dims.effortSliderThumbSize
	val trackInsetPx = with(density) { ((trackHeight - thumbDiameter) / 2f).toPx() }
	val thumbRadiusPx = with(density) { (thumbDiameter / 2f).toPx() }
	val dotRadiusPx = with(density) { (dims.effortSliderDotSize / 2f).toPx() }

	val aurora = remember(colors) {
		Brush.horizontalGradient(
			listOf(
				colors.effortUltraGradientStart,
				colors.effortUltraGradientMid,
				colors.effortUltraGradientEnd,
				colors.effortUltraGradientMid,
				colors.effortUltraGradientStart,
			),
			tileMode = TileMode.Repeated,
		)
	}
	val shimmer = remember(trackInsetPx, thumbRadiusPx) {
		val h = (trackInsetPx + thumbRadiusPx) * 2f
		Brush.linearGradient(
			listOf(Color.Transparent, Color.White.copy(alpha = 0.28f), Color.Transparent),
			start = Offset(-h, 0f),
			end = Offset(h, h),
		)
	}
	Canvas(
		modifier = modifier
			.fillMaxWidth()
			.height(trackHeight)
			.alpha(if (enabled) 1f else 0.55f)
			.pointerInput(enabled, stopCount) {
				if (!enabled) return@pointerInput
				detectTapGestures { offset ->
					select(effortStop(effortFraction(offset.x, size.width.toFloat(), size.height.toFloat()), stopCount))
				}
			}
			.pointerInput(enabled, stopCount) {
				if (!enabled) return@pointerInput
				var lastStop = -1
				fun move(x: Float) {
					position = effortFraction(x, size.width.toFloat(), size.height.toFloat())
					val stop = effortStop(position, stopCount)
					if (lastStop != stop) {
						lastStop = stop
						preview?.invoke(stop)
					}
				}
				fun finish(commit: Boolean) {
					if (lastStop < 0) return
					val stop = lastStop
					lastStop = -1
					dragging = false
					releases++
					preview?.invoke(null)
					if (commit) select(stop)
				}
				try {
					detectHorizontalDragGestures(
						onDragStart = {
							dragging = true
							move(it.x)
						},
						onHorizontalDrag = { change, _ ->
							change.consume()
							move(change.position.x)
						},
						onDragEnd = { finish(true) },
						onDragCancel = { finish(false) },
					)
				} finally {
					finish(false)
				}
			}
			.clip(CircleShape),
	) {
		val h = size.height
		val w = size.width
		val cr = CornerRadius(h / 2f, h / 2f)
		val span = (w - h).coerceAtLeast(0f)
		val thumbCx = h / 2f + span * position
		val active = Size((thumbCx + h / 2f).coerceAtMost(w), h)
		drawRoundRect(color = colors.selectorBg, size = size, cornerRadius = cr)

		val showUltra = if (dragging) effortStop(position, stopCount) == stopCount - 1 else isUltraMax
		if (showUltra) {
			val phase = shimmerPhase?.value ?: 0.35f
			val flowShift = phase * w
			val waveCenter = effortFlowX(phase, 0f, w, h)
			translate(left = flowShift) {
				drawRoundRect(aurora, Offset(-flowShift, 0f), active, cr)
			}
			translate(left = waveCenter) {
				drawRoundRect(shimmer, Offset(-waveCenter, 0f), active, cr)
			}
			ultraEffortStars.forEach { star ->
				val sx = effortFlowX(phase, star.xFrac, w, h)
				val fade = (minOf(sx, thumbCx - thumbRadiusPx - sx) / (h * 0.35f)).coerceIn(0f, 1f)
				if (fade > 0f) {
					drawCircle(
						color = Color.White.copy(alpha = fade * 0.87f),
						radius = star.radiusDp.dp.toPx(),
						center = Offset(sx, effortBubbleY(phase, star.phase, star.yFrac) * h),
					)
				}
			}
		} else {
			drawRoundRect(color = colors.effortTrackFill, size = active, cornerRadius = cr)
			for (i in 0 until stopCount) {
				val cx = h / 2f + span * i / (stopCount - 1)
				if (kotlin.math.abs(cx - thumbCx) > thumbRadiusPx * 0.9f) {
					drawCircle(
						color = if (cx < thumbCx) Color.White.copy(alpha = 0.65f) else colors.labelTertiary.copy(alpha = 0.42f),
						radius = dotRadiusPx,
						center = Offset(cx, h / 2f),
					)
				}
			}
		}

		val center = Offset(thumbCx, h / 2f)
		drawCircle(Color.Black.copy(alpha = 0.14f), thumbRadiusPx + 1f, center + Offset(0f, 1.5f))
		drawCircle(Color.White, thumbRadiusPx, center)
		drawCircle(colors.borderL2, thumbRadiusPx, center, style = Stroke(width = 1f))
	}
}

/** Immutable column-indexed cell emitted by the pure-Kotlin VT100/xterm emulator. */
data class DshTerminalCell(
	val col: Int,
	val text: String,
	val width: Int,
	val fgCode: Int,
	val bgCode: Int,
	val bold: Boolean,
	val italic: Boolean,
	val underline: Boolean,
	val inverse: Boolean,
)

data class DshTerminalLine(val cells: List<DshTerminalCell>)

data class DshTerminalSnapshot(
	val cols: Int,
	val rows: Int,
	val lines: List<DshTerminalLine>,
	val cursorRow: Int,
	val cursorCol: Int,
	val cursorVisible: Boolean,
	val scrollbackSize: Int,
	val scrollOffset: Int,
	val bracketedPaste: Boolean,
)

private const val DSH_IME_SENTINEL = "                "
private class DshImeBridgeBuffer(var committed: String = DSH_IME_SENTINEL)

/**
 * Pure Kotlin Plan-B interactive terminal canvas (`terminal.module.css` parity):
 * - Matches `bgBase` / `labelPrimary` across Light & Dark themes
 * - Strict monospace column grid so CJK double-width glyphs align with Windows ConPTY cursor positioning
 * - Blinking cursor, vertical scrollback drag, hardware keyboard forwarding, and tap-to-focus invisible IME bridge
 */
@Composable
fun DshInteractiveTerminalViewport(
	snapshot: DshTerminalSnapshot,
	fontSizeSp: Int,
	enabled: Boolean,
	focusSignal: Int,
	ctrlArmed: Boolean,
	altArmed: Boolean,
	onConsumeModifiers: () -> Unit,
	onSendData: (String) -> Unit,
	onResize: (cols: Int, rows: Int) -> Unit,
	onScrollDeltaRows: (Int) -> Unit,
	onScrollToBottom: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val spacing = DshTheme.spacing
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val density = LocalDensity.current
	val view = LocalView.current
	val context = LocalContext.current
	val textMeasurer = rememberTextMeasurer()
	val focusRequester = remember { FocusRequester() }
	var hasFocus by remember { mutableStateOf(false) }
	val reducedMotion = DshTheme.reducedMotion

	val baseStyle = remember(fontSizeSp, colors.labelPrimary) {
		TextStyle(
			fontFamily = FontFamily.Monospace,
			fontSize = fontSizeSp.sp,
			lineHeight = (fontSizeSp + 4).sp,
			color = colors.labelPrimary,
		)
	}
	val cellMetrics = remember(baseStyle, textMeasurer) {
		val measured = textMeasurer.measure("M", style = baseStyle)
		val w = measured.size.width.toFloat().coerceAtLeast(6f)
		val h = measured.size.height.toFloat().coerceAtLeast(12f)
		w to h
	}
	val cellWidthPx = cellMetrics.first
	val cellHeightPx = cellMetrics.second
	val padPx = with(density) { dims.terminalPad.toPx() }
	var scrollRemainderPx by remember { mutableFloatStateOf(0f) }

	// Blinking cursor phase (1Hz step toggle matching official `terminal.module.css`)
	val cursorPhase = if (snapshot.cursorVisible && hasFocus && !reducedMotion) {
		val inf = rememberInfiniteTransition(label = "term_cursor_blink")
		val value by inf.animateFloat(
			initialValue = 0f,
			targetValue = 1f,
			animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart),
			label = "term_cursor_phase",
		)
		value
	} else {
		0f
	}
	val showCursorFill = cursorPhase < 0.55f

	// 16-space sentinel + committed-prefix diff prevents mid-burst duplication
	// and preserves active Sogou/CJK IME composing spans.
	val bridge = remember { DshImeBridgeBuffer() }
	var imeField by remember {
		mutableStateOf(TextFieldValue(text = DSH_IME_SENTINEL, selection = TextRange(DSH_IME_SENTINEL.length)))
	}
	androidx.compose.runtime.LaunchedEffect(imeField) {
		if (imeField.composition == null && imeField.text != DSH_IME_SENTINEL &&
			(imeField.text.length < 4 || imeField.text.length > 96)
		) {
			kotlinx.coroutines.delay(180L)
			bridge.committed = DSH_IME_SENTINEL
			imeField = TextFieldValue(DSH_IME_SENTINEL, TextRange(DSH_IME_SENTINEL.length))
		}
	}

	fun openKeyboard() {
		runCatching { focusRequester.requestFocus() }
		view.post {
			val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
			imm?.showSoftInput(view.findFocus() ?: view, InputMethodManager.SHOW_IMPLICIT)
		}
	}

	androidx.compose.runtime.LaunchedEffect(focusSignal) {
		if (focusSignal > 0 && enabled) openKeyboard()
	}

	Box(
		modifier = modifier
			.fillMaxSize()
			.background(colors.bgBase)
			.onSizeChanged { size ->
				val availW = (size.width - padPx * 2f).coerceAtLeast(cellWidthPx * 20f)
				val availH = (size.height - padPx * 2f).coerceAtLeast(cellHeightPx * 6f)
				val newCols = (availW / cellWidthPx).toInt().coerceIn(20, 300)
				val newRows = (availH / cellHeightPx).toInt().coerceIn(6, 150)
				onResize(newCols, newRows)
			}
			.pointerInput(enabled) {
				detectTapGestures {
					if (enabled) openKeyboard()
				}
			}
			.pointerInput(Unit) {
				detectVerticalDragGestures(
					onDragEnd = { scrollRemainderPx = 0f },
					onDragCancel = { scrollRemainderPx = 0f },
				) { change, dragAmount ->
					change.consume()
					scrollRemainderPx += dragAmount
					val lines = (scrollRemainderPx / cellHeightPx).toInt()
					if (lines != 0) {
						scrollRemainderPx -= lines * cellHeightPx
						onScrollDeltaRows(lines)
					}
				}
			},
	) {
		// Hidden IME text bridge (1dp, zero visual chrome — typing lands directly on terminal canvas!)
		BasicTextField(
			value = imeField,
			onValueChange = { next ->
				if (!enabled) {
					bridge.committed = DSH_IME_SENTINEL
					imeField = TextFieldValue(DSH_IME_SENTINEL, TextRange(DSH_IME_SENTINEL.length))
					return@BasicTextField
				}
				val comp = next.composition
				val stable = if (comp != null) {
					val s = comp.min.coerceIn(0, next.text.length)
					val e = comp.max.coerceIn(s, next.text.length)
					next.text.removeRange(s, e)
				} else {
					next.text
				}
				val prev = bridge.committed
				var prefix = 0
				val maxPrefix = minOf(prev.length, stable.length)
				while (prefix < maxPrefix && prev[prefix] == stable[prefix]) {
					prefix += 1
				}
				val deletedCount = prev.length - prefix
				val inserted = stable.substring(prefix)
				if (deletedCount > 0) {
					repeat(deletedCount) { onSendData("\u007f") }
				}
				if (inserted.isNotEmpty()) {
					val mapped = buildString {
						for (ch in inserted) {
							when {
								ch == '\n' || ch == '\r' -> append('\r')
								ctrlArmed && ch.code in 0x40..0x7A -> {
									append((ch.uppercaseChar().code and 0x1F).toChar())
								}
								else -> {
									if (altArmed) append('\u001b')
									append(ch)
								}
							}
						}
					}
					if (ctrlArmed || altArmed) onConsumeModifiers()
					onSendData(mapped)
				}
				if (comp == null && stable.isEmpty()) {
					bridge.committed = DSH_IME_SENTINEL
					imeField = TextFieldValue(DSH_IME_SENTINEL, TextRange(DSH_IME_SENTINEL.length))
				} else {
					bridge.committed = stable
					imeField = next
				}
			},
			keyboardOptions = KeyboardOptions(
				imeAction = ImeAction.Default,
				autoCorrectEnabled = false,
			),
			modifier = Modifier
				.size(1.dp)
				.alpha(0f)
				.focusRequester(focusRequester)
				.onFocusChanged { hasFocus = it.isFocused }
				.onPreviewKeyEvent { ev ->
					if (!enabled || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
					val seq = when (ev.key) {
						Key.Enter, Key.NumPadEnter -> "\r"
						Key.Backspace -> "\u007f"
						Key.Tab -> "\t"
						Key.Escape -> "\u001b"
						Key.DirectionUp -> "\u001b[A"
						Key.DirectionDown -> "\u001b[B"
						Key.DirectionRight -> "\u001b[C"
						Key.DirectionLeft -> "\u001b[D"
						Key.MoveHome -> "\u001b[H"
						Key.MoveEnd -> "\u001b[F"
						Key.Delete -> "\u001b[3~"
						else -> null
					}
					if (seq != null) {
						onSendData(seq)
						true
					} else {
						false
					}
				},
		)

		Canvas(
			modifier = Modifier
				.fillMaxSize()
				.padding(dims.terminalPad),
		) {
			val defaultBg = colors.bgBase
			val defaultFg = colors.labelPrimary
			val isDark = colors.isDark

			snapshot.lines.forEachIndexed { rowIdx, line ->
				val y = rowIdx * cellHeightPx
				if (y > size.height) return@forEachIndexed
				line.cells.forEach { cell ->
					val x = cell.col * cellWidthPx
					if (x > size.width) return@forEach
					val cellW = cell.width.coerceAtLeast(1) * cellWidthPx
					var fg = dshAnsiArgbToColor(cell.fgCode, defaultFg, isDark)
					var bg = dshAnsiArgbToColor(cell.bgCode, defaultBg, isDark)
					if (cell.inverse) {
						val tmp = fg
						fg = bg
						bg = tmp
					}
					if (bg != defaultBg) {
						drawRect(color = bg, topLeft = Offset(x, y), size = Size(cellW, cellHeightPx))
					}
					if (cell.text.isNotEmpty() && cell.text != " ") {
						val style = baseStyle.copy(
							color = fg,
							fontWeight = if (cell.bold) FontWeight.SemiBold else FontWeight.Normal,
							fontStyle = if (cell.italic) FontStyle.Italic else FontStyle.Normal,
							textDecoration = if (cell.underline) TextDecoration.Underline else TextDecoration.None,
						)
						drawText(
							textMeasurer = textMeasurer,
							text = cell.text,
							topLeft = Offset(x, y),
							style = style,
							softWrap = false,
							maxLines = 1,
						)
					} else if (cell.underline) {
						drawLine(
							color = fg,
							start = Offset(x, y + cellHeightPx - 1.5f),
							end = Offset(x + cellW, y + cellHeightPx - 1.5f),
							strokeWidth = 1.5f,
						)
					}
				}
			}

			// Cursor block / outline
			if (snapshot.cursorVisible && snapshot.cursorRow in 0 until snapshot.rows && snapshot.cursorCol in 0 until snapshot.cols) {
				val cx = snapshot.cursorCol * cellWidthPx
				val cy = snapshot.cursorRow * cellHeightPx
				if (hasFocus && showCursorFill) {
					drawRect(
						color = defaultFg.copy(alpha = 0.78f),
						topLeft = Offset(cx, cy),
						size = Size(cellWidthPx, cellHeightPx),
					)
				} else {
					drawRect(
						color = defaultFg.copy(alpha = if (hasFocus) 0.55f else 0.35f),
						topLeft = Offset(cx, cy),
						size = Size(cellWidthPx, cellHeightPx),
						style = Stroke(width = 1.5f),
					)
				}
			}
		}

		// Floating return-to-bottom pill when user scrolled into history
		if (snapshot.scrollOffset > 0) {
			Box(
				modifier = Modifier
					.align(Alignment.BottomEnd)
					.padding(spacing.md)
					.clip(shapes.pill)
					.background(colors.buttonFloatingFill)
					.border(dshHairlineWidth(), colors.borderL2, shapes.pill)
					.clickable(onClick = onScrollToBottom)
					.padding(horizontal = spacing.md, vertical = spacing.xs),
			) {
				BasicText("回到底部", style = typography.microStrong11(colors.labelPrimary))
			}
		}
	}
}

/**
 * Pure Kotlin remote browser viewport rendering real server-side Chromium screencast JPEGs
 * and forwarding tap / scroll wheel / soft-keyboard IME input back to CDP.
 */
@Composable
fun DshRemoteBrowserViewport(
	frameBitmap: ImageBitmap?,
	remoteWidth: Int,
	remoteHeight: Int,
	keyboardFocusSignal: Int,
	onViewportSize: (widthDp: Int, heightDp: Int, dpr: Float) -> Unit,
	onClickAt: (x: Float, y: Float) -> Unit,
	onScrollWheel: (x: Float, y: Float, deltaX: Float, deltaY: Float) -> Unit,
	onSendText: (String) -> Unit,
	onSendKey: (key: String, code: String, keyCode: Int) -> Unit,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val density = LocalDensity.current
	val view = LocalView.current
	val context = LocalContext.current
	val focusRequester = remember { FocusRequester() }
	var boxWidthPx by remember { mutableFloatStateOf(1f) }
	var boxHeightPx by remember { mutableFloatStateOf(1f) }

	val bridge = remember { DshImeBridgeBuffer() }
	var imeField by remember {
		mutableStateOf(TextFieldValue(text = DSH_IME_SENTINEL, selection = TextRange(DSH_IME_SENTINEL.length)))
	}
	androidx.compose.runtime.LaunchedEffect(imeField) {
		if (imeField.composition == null && imeField.text != DSH_IME_SENTINEL &&
			(imeField.text.length < 4 || imeField.text.length > 96)
		) {
			kotlinx.coroutines.delay(180L)
			bridge.committed = DSH_IME_SENTINEL
			imeField = TextFieldValue(DSH_IME_SENTINEL, TextRange(DSH_IME_SENTINEL.length))
		}
	}

	fun openKeyboard() {
		runCatching { focusRequester.requestFocus() }
		view.post {
			val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
			imm?.showSoftInput(view.findFocus() ?: view, InputMethodManager.SHOW_IMPLICIT)
		}
	}

	androidx.compose.runtime.LaunchedEffect(keyboardFocusSignal) {
		if (keyboardFocusSignal > 0) openKeyboard()
	}

	Box(
		modifier = modifier
			.fillMaxSize()
			.background(colors.bgBase)
			.onSizeChanged { size ->
				boxWidthPx = size.width.toFloat().coerceAtLeast(1f)
				boxHeightPx = size.height.toFloat().coerceAtLeast(1f)
				val widthDp = (size.width / density.density).toInt().coerceIn(320, 2560)
				val heightDp = (size.height / density.density).toInt().coerceIn(240, 2560)
				onViewportSize(widthDp, heightDp, density.density.coerceIn(1f, 2f))
			}
			.pointerInput(remoteWidth, remoteHeight) {
				detectTapGestures { offset ->
					val rx = offset.x * remoteWidth.toFloat() / boxWidthPx
					val ry = offset.y * remoteHeight.toFloat() / boxHeightPx
					onClickAt(rx, ry)
					runCatching { focusRequester.requestFocus() }
				}
			}
			.pointerInput(remoteWidth, remoteHeight) {
				detectDragGestures { change, dragAmount ->
					change.consume()
					val rx = change.position.x * remoteWidth.toFloat() / boxWidthPx
					val ry = change.position.y * remoteHeight.toFloat() / boxHeightPx
					val scaleX = remoteWidth.toFloat() / boxWidthPx
					val scaleY = remoteHeight.toFloat() / boxHeightPx
					onScrollWheel(rx, ry, -dragAmount.x * scaleX, -dragAmount.y * scaleY)
				}
			},
	) {
		BasicTextField(
			value = imeField,
			onValueChange = { next ->
				val comp = next.composition
				val stable = if (comp != null) {
					val s = comp.min.coerceIn(0, next.text.length)
					val e = comp.max.coerceIn(s, next.text.length)
					next.text.removeRange(s, e)
				} else {
					next.text
				}
				val prev = bridge.committed
				var prefix = 0
				val maxPrefix = minOf(prev.length, stable.length)
				while (prefix < maxPrefix && prev[prefix] == stable[prefix]) {
					prefix += 1
				}
				val deletedCount = prev.length - prefix
				val inserted = stable.substring(prefix)
				if (deletedCount > 0) {
					repeat(deletedCount) { onSendKey("Backspace", "Backspace", 8) }
				}
				if (inserted.isNotEmpty()) {
					val parts = inserted.split('\n')
					parts.forEachIndexed { idx, part ->
						if (part.isNotEmpty()) onSendText(part)
						if (idx < parts.lastIndex) {
							onSendKey("Enter", "Enter", 13)
						}
					}
				}
				if (comp == null && stable.isEmpty()) {
					bridge.committed = DSH_IME_SENTINEL
					imeField = TextFieldValue(DSH_IME_SENTINEL, TextRange(DSH_IME_SENTINEL.length))
				} else {
					bridge.committed = stable
					imeField = next
				}
			},
			keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
			modifier = Modifier
				.size(1.dp)
				.alpha(0f)
				.focusRequester(focusRequester)
				.onPreviewKeyEvent { ev ->
					if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
					when (ev.key) {
						Key.Enter, Key.NumPadEnter -> { onSendKey("Enter", "Enter", 13); true }
						Key.Backspace -> { onSendKey("Backspace", "Backspace", 8); true }
						Key.Tab -> { onSendKey("Tab", "Tab", 9); true }
						Key.Escape -> { onSendKey("Escape", "Escape", 27); true }
						Key.DirectionUp -> { onSendKey("ArrowUp", "ArrowUp", 38); true }
						Key.DirectionDown -> { onSendKey("ArrowDown", "ArrowDown", 40); true }
						Key.DirectionLeft -> { onSendKey("ArrowLeft", "ArrowLeft", 37); true }
						Key.DirectionRight -> { onSendKey("ArrowRight", "ArrowRight", 39); true }
						else -> false
					}
				},
		)

		if (frameBitmap != null) {
			Image(
				bitmap = frameBitmap,
				contentDescription = "远程浏览器画面",
				contentScale = ContentScale.FillBounds,
				modifier = Modifier.fillMaxSize(),
			)
		}
	}
}

/** Smooth horizontal shimmer sweep matching official `TextShimmer` for live running indicators. */
@Composable
fun DshTextShimmer(
	text: String,
	style: TextStyle,
	active: Boolean = true,
	shimmerColor: Color = DshTheme.colors.deepDivingShimmer,
	modifier: Modifier = Modifier,
	maxLines: Int = 1,
	overflow: TextOverflow = TextOverflow.Ellipsis,
) {
	val reducedMotion = DshTheme.reducedMotion
	if (!active || reducedMotion) {
		BasicText(
			text = text,
			style = style,
			maxLines = maxLines,
			overflow = overflow,
			modifier = modifier,
		)
		return
	}
	val transition = rememberInfiniteTransition(label = "dsh_text_shimmer")
	val phase by transition.animateFloat(
		initialValue = -0.6f,
		targetValue = 1.6f,
		animationSpec = infiniteRepeatable(
			animation = tween(durationMillis = 1_650, easing = LinearEasing),
			repeatMode = RepeatMode.Restart,
		),
		label = "shimmer_phase",
	)
	val base = if (style.color == Color.Unspecified) DshTheme.colors.labelTertiary else style.color
	val brush = Brush.linearGradient(
		colors = listOf(base, base, shimmerColor, base, base),
		start = Offset((phase - 0.35f) * 320f, 0f),
		end = Offset((phase + 0.35f) * 320f, 0f),
	)
	BasicText(
		text = text,
		style = style.copy(brush = brush),
		maxLines = maxLines,
		overflow = overflow,
		modifier = modifier,
	)
}

/**
 * Official `timeline` segmented task progress bar (`TaskDock`):
 * green done segment, shimmering business-blue active segment, and `135deg` diagonal
 * hatched stripes over pending/blocked remainder.
 */
@Composable
fun DshSegmentedTaskProgressBar(
	doneFraction: Float,
	activeFraction: Float = 0f,
	blockedFraction: Float = 0f,
	modifier: Modifier = Modifier,
) {
	val colors = DshTheme.colors
	val dims = DshTheme.dimensions
	val reducedMotion = DshTheme.reducedMotion
	val pulseOffset = if (reducedMotion || activeFraction <= 0f) {
		0f
	} else {
		val transition = rememberInfiniteTransition(label = "task_progress")
		val p by transition.animateFloat(
			initialValue = 0f,
			targetValue = 1f,
			animationSpec = infiniteRepeatable(
				animation = tween(durationMillis = 1_400, easing = LinearEasing),
				repeatMode = RepeatMode.Restart,
			),
			label = "task_pulse",
		)
		p
	}
	Canvas(
		modifier = modifier
			.height(dims.taskProgressTrackHeight)
			.clip(CircleShape),
	) {
		val w = size.width
		val h = size.height
		drawRect(color = colors.selectorBg, size = size)
		// Subtle 135-deg hatched stripes on remaining track
		val stripeSpacing = h * 1.45f
		var sx = -h
		while (sx < w + h) {
			drawLine(
				color = colors.borderL3.copy(alpha = 0.6f),
				start = Offset(sx, h),
				end = Offset(sx + h, 0f),
				strokeWidth = (h * 0.24f).coerceAtLeast(1.2f),
			)
			sx += stripeSpacing
		}
		val dFrac = doneFraction.coerceIn(0f, 1f)
		val aFrac = activeFraction.coerceIn(0f, 1f - dFrac)
		val bFrac = blockedFraction.coerceIn(0f, 1f - dFrac - aFrac)
		var cursor = 0f
		if (dFrac > 0f) {
			val segW = w * dFrac
			drawRect(
				color = colors.stateSuccessPrimary,
				topLeft = Offset(cursor, 0f),
				size = Size(segW, h),
			)
			cursor += segW
		}
		if (aFrac > 0f) {
			val segW = w * aFrac
			val startX = cursor + (pulseOffset - 0.5f) * segW
			drawRect(
				brush = Brush.horizontalGradient(
					colors = listOf(colors.stateBusinessPrimary, colors.effortNormalAccent, colors.stateBusinessPrimary),
					startX = startX,
					endX = startX + segW.coerceAtLeast(24f),
				),
				topLeft = Offset(cursor, 0f),
				size = Size(segW, h),
			)
			cursor += segW
		}
		if (bFrac > 0f) {
			val segW = w * bFrac
			drawRect(
				color = colors.stateWarningPrimary.copy(alpha = 0.55f),
				topLeft = Offset(cursor, 0f),
				size = Size(segW, h),
			)
		}
	}
}
