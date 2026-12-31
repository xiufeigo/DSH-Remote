package com.xiufeigo.dshremote.nativeui

import org.junit.Assert.assertEquals
import org.junit.Test

class NativeTurnNavigatorTest {
	@Test
	fun `tail spacer and optional history button do not shift selected turn`() {
		val turns = listOf(0, 3, 6)
		assertEquals(2, activeChatTurn(turns, 9, 0))
		assertEquals(2, activeChatTurn(turns, 9, 3))
		assertEquals(1, activeChatTurn(turns, 9, 4))
		assertEquals(1, activeChatTurn(turns, 9, 6))
		assertEquals(0, activeChatTurn(turns, 9, 9))
		assertEquals(0, activeChatTurn(turns, 9, 10))
	}

	@Test
	fun `prepending older turns keeps the same reversed row and advances turn number`() {
		assertEquals(1, activeChatTurn(listOf(0, 3), 6, 3))
		assertEquals(2, activeChatTurn(listOf(0, 4, 7), 10, 3))
	}

	@Test
	fun `centered pointer scale covers all turns including those beyond 24`() {
		for (count in listOf(2, 29, 240)) {
			val scale = TurnScale(count, 420f, 14f)
			assertEquals(420f, scale.y(0) + scale.y(count - 1), 0.001f)
			assertEquals(0, scale.index(-1f))
			assertEquals(count - 1, scale.index(421f))
			repeat(count) { assertEquals(it, scale.index(scale.y(it))) }
		}
	}
}
