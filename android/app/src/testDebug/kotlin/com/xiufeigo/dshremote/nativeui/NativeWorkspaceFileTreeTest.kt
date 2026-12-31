package com.xiufeigo.dshremote.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeWorkspaceFileTreeTest {
	private fun entry(name: String, path: String, type: String = "file") = NativeWorkspaceFileEntry(
		name = name,
		path = path,
		type = type,
		size = if (type == "file") 128L else null,
	)

	@Test
	fun `sorts directories before files with natural case-insensitive ordering and hides dotfiles`() {
		val root = "C:\\work\\proj"
		val tree = mapOf(
			root to listOf(
				entry("crack10.py", "$root\\crack10.py"),
				entry("crack2.py", "$root\\crack2.py"),
				entry(".env", "$root\\.env"),
				entry("zeta-dir", "$root\\zeta-dir", "directory"),
				entry("alpha-dir", "$root\\alpha-dir", "directory"),
				entry(".git", "$root\\.git", "directory"),
				entry("Answer.md", "$root\\Answer.md"),
			),
			"$root\\alpha-dir" to listOf(
				entry("child.ts", "$root\\alpha-dir\\child.ts"),
				entry("sub", "$root\\alpha-dir\\sub", "directory"),
			),
		)

		val collapsed = flattenWorkspaceFileTree(
			rootPath = root,
			treeByDir = tree,
			expandedDirs = emptySet(),
			loadingDirs = emptySet(),
			failedDirs = emptyMap(),
			showHidden = false,
		)
		assertEquals(
			listOf("alpha-dir", "zeta-dir", "Answer.md", "crack2.py", "crack10.py"),
			collapsed.map { it.entry.name },
		)
		assertEquals(listOf(0, 0, 0, 0, 0), collapsed.map { it.depth })

		val expanded = flattenWorkspaceFileTree(
			rootPath = root,
			treeByDir = tree,
			expandedDirs = setOf("$root\\alpha-dir"),
			loadingDirs = emptySet(),
			failedDirs = emptyMap(),
			showHidden = true,
		)
		assertEquals(
			listOf(".git", "alpha-dir", "sub", "child.ts", "zeta-dir", ".env", "Answer.md", "crack2.py", "crack10.py"),
			expanded.map { it.entry.name },
		)
		assertEquals(listOf(0, 0, 1, 1, 0, 0, 0, 0, 0), expanded.map { it.depth })
	}

	@Test
	fun `natural comparator places stem before numbered siblings matching Intl Collator`() {
		val sorted = listOf("crack-cm-hash2.py", "crack-cm-hash10.py", "crack-cm-hash.py", "crack-cm-hash3.py")
			.sortedWith(::compareNaturalFileNames)
		assertEquals(
			listOf("crack-cm-hash.py", "crack-cm-hash2.py", "crack-cm-hash3.py", "crack-cm-hash10.py"),
			sorted,
		)
	}

	@Test
	fun `natural comparator collates CJK names before ASCII latin names under zh-CN collator`() {
		val sorted = listOf("answer-card.html", "三年级上第一单元.pdf", "子SOP 模板.md", "智能联网闹钟.shortcut", "_plugin-audit.json")
			.sortedWith(::compareNaturalFileNames)
		assertEquals(
			listOf("_plugin-audit.json", "三年级上第一单元.pdf", "智能联网闹钟.shortcut", "子SOP 模板.md", "answer-card.html"),
			sorted,
		)
	}
}
