// GENERATED FILE — DO NOT EDIT MANUALLY.
// Source: design/tokens.official-dsh-0.4.0-rc.1.snapshot.json
// Official target: https://github.com/deepseek-ai/deepseek-harness @ dsh-v0.4.0-rc.1 (a27af8b2726eccfcbdbffc1c79b5100248bb81bc)
// Regenerate: node scripts/extract-official-04-tokens.mjs --source scratch/official-dsh-0.4.0-rc.1 --write-kotlin
package top.d1studio.dshremote.designsystem

object DshOfficial04Tokens {
	const val SNAPSHOT_TAG: String = "dsh-v0.4.0-rc.1"
	const val SNAPSHOT_VERSION: String = "0.4.0-rc.1"
	const val SNAPSHOT_COMMIT: String = "a27af8b2726eccfcbdbffc1c79b5100248bb81bc"
	const val SNAPSHOT_SHA256: String = "8569f2baefd4d704e6496c8b2cdd9b5a76279698639b49238ea431e980bce06b"
	const val FOCUS_RING_WIDTH_DP: Int = 2
	const val MENU_STROKE_LIGHT_TOKEN: String = "--dsw-alias-border-l1"
	const val MENU_STROKE_DARK_TOKEN: String = "--dsw-alias-border-l3"

	object Light {
		const val bgBase: Long = 0xFFFFFFFFL // --dsw-alias-bg-base (#ffffff)
		const val bgLayer1: Long = 0xFFFFFFFFL // --dsw-alias-bg-layer-1 (#ffffff)
		const val bgLayer2: Long = 0xFFFFFFFFL // --dsw-alias-bg-layer-2 (#ffffff)
		const val bgLayer3: Long = 0xFFFFFFFFL // --dsw-alias-bg-layer-3 (#ffffff)
		const val borderL1: Long = 0x0A000000L // --dsw-alias-border-l1 (rgba(0, 0, 0, 0.04))
		const val borderL2: Long = 0x1A000000L // --dsw-alias-border-l2 (rgba(0, 0, 0, 0.1))
		const val borderL3: Long = 0x1F000000L // --dsw-alias-border-l3 (rgba(0, 0, 0, 0.12))
		const val borderL4: Long = 0x29000000L // --dsw-alias-border-l4 (rgba(0, 0, 0, 0.16))
		const val borderSelected: Long = 0xFFADB2B8L // --dsw-alias-border-selected (#adb2b8)
		const val buttonElevatedFill: Long = 0xFFFFFFFFL // --dsw-alias-button-elevated-fill (#ffffff)
		const val buttonFloatingHover: Long = 0xFFF1F3F5L // --dsw-alias-button-floating-hover (#f1f3f5)
		const val buttonPrimaryFill: Long = 0xFF0F1115L // --dsw-alias-button-primary-fill (#0f1115)
		const val buttonPrimaryHover: Long = 0xFF43454AL // --dsw-alias-button-primary-hover (#43454a)
		const val cardFill: Long = 0xFFFAFAFAL // --dsw-alias-card-fill (#fafafa)
		const val codeBlockBg: Long = 0xFFF9FAFBL // --dsw-alias-markdown-code-block (#f9fafb)
		const val focusRing: Long = 0xFF4176E6L // --dsw-alias-state-business-primary (#4176e6)
		const val inlineCodeBg: Long = 0xFFFAFAFAL // --dsw-alias-markdown-inline-code (#fafafa)
		const val interactiveBgActive: Long = 0x1A263148L // --dsw-alias-interactive-bg-active (rgba(38, 49, 72, 0.1))
		const val interactiveBgHover: Long = 0x0F263148L // --dsw-alias-interactive-bg-hover (rgba(38, 49, 72, 0.06))
		const val labelLink: Long = 0xFF4176E6L // --dsw-alias-link (#4176e6)
		const val labelOnColor: Long = 0xFFFFFFFFL // --dsw-alias-label-on-color (#ffffff)
		const val labelPrimary: Long = 0xFF0F1115L // --dsw-alias-label-primary (#0f1115)
		const val labelPrimaryForeground: Long = 0xFFFFFFFFL // --dsw-alias-label-primary-foreground (#ffffff)
		const val labelSecondary: Long = 0xFF61666BL // --dsw-alias-label-secondary (#61666b)
		const val labelTertiary: Long = 0xFF81858CL // --dsw-alias-label-tertiary (#81858c)
		const val menuGroupHeaderFill: Long = 0xF0F8F9FAL // --dsw-alias-menu-group-header-fill (rgba(248, 249, 250, 0.94))
		const val menuSurfaceFill: Long = 0xB3FCFDFEL // --dsw-menu-surface-fill (rgba(252, 253, 254, 0.7))
		const val settingsCardFill: Long = 0xFFFFFFFFL // --dsw-alias-settings-card-fill (#ffffff)
		const val settingsCardStroke: Long = 0x29000000L // --dsw-alias-settings-card-stroke (rgba(0, 0, 0, 0.16))
		const val sidebarFill: Long = 0xFFF9FAFBL // --dsw-specific-sidebar-fill (#f9fafb)
		const val stateBusinessPrimary: Long = 0xFF4176E6L // --dsw-alias-state-business-primary (#4176e6)
		const val stateDonePrimary: Long = 0xFF7C3AEDL // --dsw-alias-state-done-primary (#7c3aed)
		const val stateErrorPrimary: Long = 0xFFEC1313L // --dsw-alias-state-error-primary (#ec1313)
		const val stateErrorSurface: Long = 0xFFFCE6E2L // --dsw-alias-file-diff-deleted-bg (#fce6e2)
		const val stateSuccessPrimary: Long = 0xFF22C55EL // --dsw-alias-state-success-primary (#22c55e)
		const val stateWarningPrimary: Long = 0xFFF59E0BL // --dsw-alias-state-warn-primary (#f59e0b)
		const val toastBg: Long = 0xFF353638L // --dsw-alias-toast-bg (#353638)
		const val toastLabel: Long = 0xFFFFFFFFL // --dsw-alias-toast-label (#ffffff)
	}

	object Dark {
		const val bgBase: Long = 0xFF151517L // --dsw-alias-bg-base (#151517)
		const val bgLayer1: Long = 0xFF232324L // --dsw-alias-bg-layer-1 (#232324)
		const val bgLayer2: Long = 0xFF2C2C2EL // --dsw-alias-bg-layer-2 (#2c2c2e)
		const val bgLayer3: Long = 0xFF353638L // --dsw-alias-bg-layer-3 (#353638)
		const val borderL1: Long = 0x0FFFFFFFL // --dsw-alias-border-l1 (rgba(255, 255, 255, 0.06))
		const val borderL2: Long = 0x1FFFFFFFL // --dsw-alias-border-l2 (rgba(255, 255, 255, 0.12))
		const val borderL3: Long = 0x29FFFFFFL // --dsw-alias-border-l3 (rgba(255, 255, 255, 0.16))
		const val borderL4: Long = 0x33FFFFFFL // --dsw-alias-border-l4 (rgba(255, 255, 255, 0.2))
		const val borderSelected: Long = 0xFFADB2B8L // --dsw-alias-border-selected (#adb2b8)
		const val buttonElevatedFill: Long = 0xFF43454AL // --dsw-alias-button-elevated-fill (#43454a)
		const val buttonFloatingHover: Long = 0xFF353638L // --dsw-alias-button-floating-hover (#353638)
		const val buttonPrimaryFill: Long = 0xFFF9FAFBL // --dsw-alias-button-primary-fill (#f9fafb)
		const val buttonPrimaryHover: Long = 0xFFEBEEF2L // --dsw-alias-button-primary-hover (#ebeef2)
		const val cardFill: Long = 0xFF212123L // --dsw-alias-card-fill (#212123)
		const val codeBlockBg: Long = 0xFF1B1B1CL // --dsw-alias-markdown-code-block (#1b1b1c)
		const val focusRing: Long = 0xFF7AAAFFL // --dsw-alias-state-business-primary (#7aaaff)
		const val inlineCodeBg: Long = 0xFF292929L // --dsw-alias-markdown-inline-code (#292929)
		const val interactiveBgActive: Long = 0x24FFFFFFL // --dsw-alias-interactive-bg-active (rgba(255, 255, 255, 0.14))
		const val interactiveBgHover: Long = 0x14FFFFFFL // --dsw-alias-interactive-bg-hover (rgba(255, 255, 255, 0.08))
		const val labelLink: Long = 0xFF7AAAFFL // --dsw-alias-link (#7aaaff)
		const val labelOnColor: Long = 0xFFFFFFFFL // --dsw-alias-label-on-color (#ffffff)
		const val labelPrimary: Long = 0xFFF9FAFBL // --dsw-alias-label-primary (#f9fafb)
		const val labelPrimaryForeground: Long = 0xFF0F1115L // --dsw-alias-label-primary-foreground (#0f1115)
		const val labelSecondary: Long = 0xFFCFD3D6L // --dsw-alias-label-secondary (#cfd3d6)
		const val labelTertiary: Long = 0xFFADB2B8L // --dsw-alias-label-tertiary (#adb2b8)
		const val menuGroupHeaderFill: Long = 0xF0303136L // --dsw-alias-menu-group-header-fill (rgba(48, 49, 54, 0.94))
		const val menuSurfaceFill: Long = 0xA3303136L // --dsw-menu-surface-fill (rgba(48, 49, 54, 0.64))
		const val settingsCardFill: Long = 0xFF2C2C2EL // --dsw-alias-settings-card-fill (#2c2c2e)
		const val settingsCardStroke: Long = 0x33FFFFFFL // --dsw-alias-settings-card-stroke (rgba(255, 255, 255, 0.2))
		const val sidebarFill: Long = 0xFF1B1B1CL // --dsw-specific-sidebar-fill (#1b1b1c)
		const val stateBusinessPrimary: Long = 0xFF7AAAFFL // --dsw-alias-state-business-primary (#7aaaff)
		const val stateDonePrimary: Long = 0xFFA78BFAL // --dsw-alias-state-done-primary (#a78bfa)
		const val stateErrorPrimary: Long = 0xFFF25A5AL // --dsw-alias-state-error-primary (#f25a5a)
		const val stateErrorSurface: Long = 0xFF3C1F1BL // --dsw-alias-file-diff-deleted-bg (#3c1f1b)
		const val stateSuccessPrimary: Long = 0xFF22C55EL // --dsw-alias-state-success-primary (#22c55e)
		const val stateWarningPrimary: Long = 0xFFF59E0BL // --dsw-alias-state-warn-primary (#f59e0b)
		const val toastBg: Long = 0xFF43454AL // --dsw-alias-toast-bg (#43454a)
		const val toastLabel: Long = 0xFFFFFFFFL // --dsw-alias-toast-label (#ffffff)
	}

	object Radii {
		const val lgDp: Int = 16 // --dsw-radius-lg
		const val mdDp: Int = 12 // --dsw-radius-md
		const val panelDp: Int = 28 // --dsw-radius-panel
		const val smDp: Int = 8 // --dsw-radius-sm
		const val xlDp: Int = 20 // --dsw-radius-xl
		const val xsDp: Int = 4 // --dsw-radius-xs
	}

	object Typography {
		const val contentDefaultSp: Int = 14
		const val secondaryDefaultSp: Int = 13
		const val codeDefaultSp: Int = 11
		const val terminalDefaultSp: Int = 13
		const val base16SizeSp: Int = 16 // --dsw-font-base-16
		const val base16LineHeightSp: Int = 24
		const val base16Weight: Int = 400
		const val baseStrong16SizeSp: Int = 16 // --dsw-font-base-strong-16
		const val baseStrong16LineHeightSp: Int = 24
		const val baseStrong16Weight: Int = 500
		const val l20SizeSp: Int = 20 // --dsw-font-l-20
		const val l20LineHeightSp: Int = 28
		const val l20Weight: Int = 500
		const val s14SizeSp: Int = 14 // --dsw-font-s-14
		const val s14LineHeightSp: Int = 22
		const val s14Weight: Int = 400
		const val sStrong14SizeSp: Int = 14 // --dsw-font-s-strong-14
		const val sStrong14LineHeightSp: Int = 22
		const val sStrong14Weight: Int = 500
		const val xl24SizeSp: Int = 24 // --dsw-font-xl-24
		const val xl24LineHeightSp: Int = 32
		const val xl24Weight: Int = 600
		const val xs13SizeSp: Int = 13 // --dsw-font-xs-13
		const val xs13LineHeightSp: Int = 20
		const val xs13Weight: Int = 400
		const val xsStrong13SizeSp: Int = 13 // --dsw-font-xs-strong-13
		const val xsStrong13LineHeightSp: Int = 20
		const val xsStrong13Weight: Int = 500
		const val xxs12SizeSp: Int = 12 // --dsw-font-xxs-12
		const val xxs12LineHeightSp: Int = 18
		const val xxs12Weight: Int = 400
		const val xxsStrong12SizeSp: Int = 12 // --dsw-font-xxs-strong-12
		const val xxsStrong12LineHeightSp: Int = 18
		const val xxsStrong12Weight: Int = 500
		const val xxxs11SizeSp: Int = 11 // --dsw-font-xxxs-11
		const val xxxs11LineHeightSp: Int = 14
		const val xxxs11Weight: Int = 400
		const val xxxsStrong11SizeSp: Int = 11 // --dsw-font-xxxs-strong-11
		const val xxxsStrong11LineHeightSp: Int = 14
		const val xxxsStrong11Weight: Int = 500
	}
}
