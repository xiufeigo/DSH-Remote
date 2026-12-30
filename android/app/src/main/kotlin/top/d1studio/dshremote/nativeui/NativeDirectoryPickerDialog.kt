package top.d1studio.dshremote.nativeui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import top.d1studio.dshremote.designsystem.DshButton
import top.d1studio.dshremote.designsystem.DshButtonSize
import top.d1studio.dshremote.designsystem.DshButtonVariant
import top.d1studio.dshremote.designsystem.DshChevronRightIcon
import top.d1studio.dshremote.designsystem.DshCloseIcon
import top.d1studio.dshremote.designsystem.DshFolderIcon
import top.d1studio.dshremote.designsystem.DshFolderUpIcon
import top.d1studio.dshremote.designsystem.DshHairlineDivider
import top.d1studio.dshremote.designsystem.DshIconButton
import top.d1studio.dshremote.designsystem.DshModalDialog
import top.d1studio.dshremote.designsystem.DshPlusIcon
import top.d1studio.dshremote.designsystem.DshSpinningArc
import top.d1studio.dshremote.designsystem.DshSwitch
import top.d1studio.dshremote.designsystem.DshTextField
import top.d1studio.dshremote.designsystem.DshTheme
import top.d1studio.dshremote.designsystem.dshHairlineWidth

/**
 * Official 0.4.0-rc.1 Remote Directory Picker modal with quick-jump chips, path input,
 * clickable breadcrumbs, inline `新建文件夹`, filter search, and hidden-directory toggle.
 */
@Composable
internal fun NativeDirectoryPickerDialog(
	state: NativeSessionsUiState,
	onDismiss: () -> Unit,
	onBrowse: (String?) -> Unit,
	onCreateDirectory: (parentPath: String, name: String) -> Unit,
	onToggleHidden: () -> Unit,
	onSelectDirectory: (String) -> Unit,
) {
	val colors = DshTheme.colors
	val spacing = DshTheme.spacing
	val dims = DshTheme.dimensions
	val shapes = DshTheme.shapes
	val typography = DshTheme.typography
	val listing = state.directoryListing

	var pathInput by remember(listing?.path) { mutableStateOf(listing?.path.orEmpty()) }
	var filterText by remember { mutableStateOf("") }
	var creatingFolder by remember { mutableStateOf(false) }
	var newFolderName by remember { mutableStateOf("") }

	LaunchedEffect(Unit) {
		if (state.directoryListing == null && !state.isBrowsingDirectories) {
			onBrowse(null)
		}
	}

	val visibleEntries = remember(listing?.entries, state.showHiddenDirectories, filterText) {
		val needle = filterText.trim()
		listing?.entries.orEmpty().filter { entry ->
			(state.showHiddenDirectories || !entry.hidden) &&
				(needle.isEmpty() || entry.name.contains(needle, ignoreCase = true))
		}
	}

	DshModalDialog(
		onDismissRequest = onDismiss,
		maxWidth = dims.modalWideWidth,
	) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.sm),
		) {
			BasicText("选择文件夹", style = typography.heading16(colors.labelPrimary), modifier = Modifier.weight(1f))
			DshIconButton(
				contentDesc = NativeStrings.close,
				onClick = onDismiss,
				tint = colors.labelTertiary,
				iconSize = dims.iconSm,
				containerSize = dims.sidebarActionButtonSize,
			) { tint, size -> DshCloseIcon(tint, size) }
		}

		Spacer(Modifier.height(spacing.md))

		// Quick jump chips + path input
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.sm),
		) {
			DshButton(
				label = "主目录",
				variant = DshButtonVariant.Outline,
				size = DshButtonSize.Sm,
				enabled = !state.isBrowsingDirectories,
				onClick = { onBrowse(listing?.home) },
			)
			val parentPath = listing?.crumbs?.dropLast(1)?.lastOrNull()?.path
			DshButton(
				label = "上级",
				variant = DshButtonVariant.Outline,
				size = DshButtonSize.Sm,
				leadingIcon = { DshFolderUpIcon(it, dims.iconSm) },
				enabled = !parentPath.isNullOrBlank() && !state.isBrowsingDirectories,
				onClick = { if (parentPath != null) onBrowse(parentPath) },
			)
			Spacer(Modifier.weight(1f))
			DshButton(
				label = "新建文件夹",
				variant = DshButtonVariant.Ghost,
				size = DshButtonSize.Sm,
				leadingIcon = { DshPlusIcon(it, dims.iconSm) },
				enabled = listing != null && !state.isCreatingDirectory,
				onClick = {
					creatingFolder = !creatingFolder
					newFolderName = ""
				},
			)
		}

		Spacer(Modifier.height(spacing.sm))

		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.sm),
		) {
			DshTextField(
				value = pathInput,
				onValueChange = { pathInput = it },
				placeholder = "/workspace/project 或 C:\\code\\project",
				imeAction = ImeAction.Go,
				modifier = Modifier.weight(1f),
			)
			DshButton(
				label = "前往",
				variant = DshButtonVariant.Elevated,
				size = DshButtonSize.Sm,
				enabled = pathInput.isNotBlank() && !state.isBrowsingDirectories,
				onClick = { onBrowse(pathInput.trim()) },
			)
		}

		if (listing != null && listing.crumbs.isNotEmpty()) {
			Spacer(Modifier.height(spacing.sm))
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.horizontalScroll(rememberScrollState()),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.xxs),
			) {
				listing.crumbs.forEachIndexed { idx, crumb ->
					if (idx > 0) {
						DshChevronRightIcon(color = colors.labelCaption, size = dims.iconXs)
					}
					BasicText(
						text = crumb.name.ifBlank { "/" },
						style = typography.captionStrong12(
							if (idx == listing.crumbs.lastIndex) colors.labelPrimary else colors.labelSecondary,
						),
						modifier = Modifier
							.clip(shapes.xs)
							.clickable { onBrowse(crumb.path) }
							.padding(horizontal = spacing.xs, vertical = spacing.xxs),
					)
				}
			}
		}

		if (creatingFolder && listing != null) {
			Spacer(Modifier.height(spacing.sm))
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.clip(shapes.md)
					.background(colors.selectorBg)
					.padding(spacing.sm),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.sm),
			) {
				DshTextField(
					value = newFolderName,
					onValueChange = { newFolderName = it },
					placeholder = "新文件夹名称",
					imeAction = ImeAction.Done,
					modifier = Modifier.weight(1f),
				)
				DshButton(
					label = if (state.isCreatingDirectory) "创建中…" else "创建",
					variant = DshButtonVariant.Primary,
					size = DshButtonSize.Sm,
					enabled = newFolderName.isNotBlank() && !state.isCreatingDirectory,
					onClick = {
						onCreateDirectory(listing.path, newFolderName)
						creatingFolder = false
						newFolderName = ""
					},
				)
			}
		}

		Spacer(Modifier.height(spacing.sm))
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(spacing.md),
		) {
			DshTextField(
				value = filterText,
				onValueChange = { filterText = it },
				placeholder = "筛选当前目录…",
				modifier = Modifier.weight(1f),
			)
			Row(
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(spacing.sm),
			) {
				BasicText("隐藏目录", style = typography.caption12(colors.labelSecondary))
				DshSwitch(
					checked = state.showHiddenDirectories,
					onCheckedChange = { onToggleHidden() },
					contentDesc = "显示隐藏目录",
				)
			}
		}

		state.directoryError?.let { err ->
			Spacer(Modifier.height(spacing.sm))
			Box(
				modifier = Modifier
					.fillMaxWidth()
					.clip(shapes.sm)
					.background(colors.stateErrorSurface)
					.padding(spacing.sm),
			) {
				BasicText(err, style = typography.caption12(colors.stateErrorPrimary))
			}
		}

		Spacer(Modifier.height(spacing.sm))
		Box(
			modifier = Modifier
				.fillMaxWidth()
				.heightIn(min = dims.attachmentsMaxHeight, max = dims.directoryListMaxHeight)
				.clip(shapes.md)
				.border(dshHairlineWidth(), colors.borderL2, shapes.md),
		) {
			when {
				state.isBrowsingDirectories && listing == null -> {
					Box(modifier = Modifier.fillMaxWidth().padding(spacing.xxl), contentAlignment = Alignment.Center) {
						Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
							DshSpinningArc(color = colors.labelTertiary, size = dims.iconMd)
							BasicText("正在读取远程目录…", style = typography.secondary13(colors.labelSecondary))
						}
					}
				}
				visibleEntries.isEmpty() -> {
					Box(modifier = Modifier.fillMaxWidth().padding(spacing.xxl), contentAlignment = Alignment.Center) {
						BasicText("当前目录下没有可显示的子文件夹", style = typography.secondary13(colors.labelTertiary))
					}
				}
				else -> {
					LazyColumn(modifier = Modifier.fillMaxWidth()) {
						items(visibleEntries, key = { it.path }) { entry ->
							Row(
								modifier = Modifier
									.fillMaxWidth()
									.heightIn(min = dims.workspaceRowHeight)
									.clickable { onBrowse(entry.path) }
									.padding(horizontal = spacing.md, vertical = spacing.sm),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(spacing.sm),
							) {
								DshFolderIcon(color = colors.labelSecondary, size = dims.iconMd)
								BasicText(
									text = entry.name,
									style = typography.secondary13(
										if (entry.hidden) colors.labelTertiary else colors.labelPrimary,
									),
									maxLines = 1,
									overflow = TextOverflow.Ellipsis,
									modifier = Modifier.weight(1f),
								)
								DshChevronRightIcon(color = colors.labelCaption, size = dims.iconXs)
							}
							DshHairlineDivider(color = colors.borderL1)
						}
					}
				}
			}
		}

		if (listing?.truncated == true) {
			Spacer(Modifier.height(spacing.xs))
			BasicText("目录条目已达上限，仅显示部分子目录", style = typography.micro11(colors.labelTertiary))
		}

		Spacer(Modifier.height(spacing.lg))
		Row(
			modifier = Modifier.fillMaxWidth(),
			horizontalArrangement = Arrangement.End,
			verticalAlignment = Alignment.CenterVertically,
		) {
			DshButton(label = NativeStrings.cancel, variant = DshButtonVariant.Ghost, size = DshButtonSize.Sm, onClick = onDismiss)
			Spacer(Modifier.width(spacing.sm))
			DshButton(
				label = "打开",
				variant = DshButtonVariant.Primary,
				size = DshButtonSize.Sm,
				enabled = listing != null,
				onClick = {
					listing?.let { onSelectDirectory(it.path) }
				},
			)
		}
	}
}
