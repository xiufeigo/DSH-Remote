package top.d1studio.dshremote.nativeui

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeHostSettingsTest {
	@Test
	fun `directory and detail parse bounded native forms without protected values`() {
		val directory = NativeContractParser.parseHostSettingsDirectory(DIRECTORY)
		assertEquals(2, directory.namespaces.size)
		assertTrue(directory.hostWritable)
		assertFalse(directory.mutationsEnabled)
		assertEquals("native-settings", directory.namespaces[0].ns)
		assertEquals(7L, directory.namespaces[0].revision)
		assertTrue(directory.namespaces[0].userOverride)
		assertEquals(1, directory.namespaces[0].secretCount)
		assertFalse(directory.namespaces[1].autoGenerate)

		val detail = NativeContractParser.parseHostSettingsDetail(DETAIL, "native-settings")
		assertEquals(6, detail.fields.size)
		assertTrue(detail.mutationsEnabled)
		assertEquals("true", detail.fields[0].valueJson)
		assertEquals("safe", nativeHostSettingDisplayValue(detail.fields[1]))
		assertEquals(listOf("safe", "fast"), detail.fields[1].options.map { it.value })
		assertTrue(detail.fields[1].overridden)
		assertEquals("2", detail.fields[2].valueJson)
		assertEquals("fixture", nativeHostSettingEditorValue(detail.fields[3]))
		val secret = detail.fields[4]
		assertEquals(true, secret.secretSet)
		assertNull(secret.valueJson)
		assertEquals("Configured · value never downloaded", nativeHostSettingDisplayValue(secret))
		assertNull(detail.fields[5].valueJson)
		assertEquals("Complex value · use WebView", nativeHostSettingDisplayValue(detail.fields[5]))
	}

	@Test
	fun `protected or malformed values invalidate the entire detail`() {
		val leakedSecret = DETAIL.replace(
			"\"kind\":\"secret\",\"secretSet\":true",
			"\"kind\":\"secret\",\"value\":\"SECRET-VALUE\",\"secretSet\":true",
		)
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseHostSettingsDetail(leakedSecret, "native-settings")
		}
		val leakedComplex = DETAIL.replace(
			"\"kind\":\"unsupported\",\"overridden\":false",
			"\"kind\":\"unsupported\",\"value\":[\"private\"],\"overridden\":false",
		)
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseHostSettingsDetail(leakedComplex, "native-settings")
		}
		val duplicate = DETAIL.replace("{\"path\":[\"nested\",\"retries\"]", "{\"path\":[\"enabled\"]")
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseHostSettingsDetail(duplicate, "native-settings")
		}
		val unknownEnum = DETAIL.replace("\"value\":\"safe\",\"options\"", "\"value\":\"other\",\"options\"")
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseHostSettingsDetail(unknownEnum, "native-settings")
		}
		assertThrows(NativeContractException::class.java) {
			NativeContractParser.parseHostSettingsDetail(DETAIL, "another-namespace")
		}
	}

	@Test
	fun `editor encoding validates scalar kinds and preserves empty strings`() {
		val detail = NativeContractParser.parseHostSettingsDetail(DETAIL, "native-settings")
		val enabled = detail.fields[0]
		assertEquals("false", encodeNativeHostSettingValue(enabled, "false"))
		assertThrows(NativeContractException::class.java) { encodeNativeHostSettingValue(enabled, "off") }
		assertEquals("\"fast\"", encodeNativeHostSettingValue(detail.fields[1], "fast"))
		assertThrows(NativeContractException::class.java) { encodeNativeHostSettingValue(detail.fields[1], "other") }
		assertEquals("2.5", encodeNativeHostSettingValue(detail.fields[2], "2.5"))
		for (invalid in listOf("", "NaN", "Infinity", "1e999", "01", "2.")) {
			assertThrows("Invalid number accepted: $invalid", NativeContractException::class.java) {
				encodeNativeHostSettingValue(detail.fields[2], invalid)
			}
		}
		val text = detail.fields[3]
		assertEquals("\"\"", encodeNativeHostSettingValue(text, ""))
		assertEquals("\"line\\nvalue\"", encodeNativeHostSettingValue(text, "line\nvalue"))
		assertThrows(NativeContractException::class.java) { encodeNativeHostSettingValue(detail.fields[4], "secret") }
		assertThrows(NativeContractException::class.java) { encodeNativeHostSettingValue(detail.fields[5], "[]") }
	}

	@Test
	fun `path identity is structural and mutation scalar decoder rejects containers and trailing data`() {
		assertNotEquals(nativeHostSettingsPathKey(listOf("a.b", "c")), nativeHostSettingsPathKey(listOf("a", "b.c")))
		assertEquals("plain", decodeNativeHostSettingJson("\"plain\""))
		assertEquals(false, decodeNativeHostSettingJson("false"))
		assertEquals(JSONObject.NULL, decodeNativeHostSettingJson("null", allowNull = true))
		for (invalid in listOf("null", "{}", "[]", "true false", "1e999")) {
			assertThrows("Invalid scalar accepted: $invalid", NativeContractException::class.java) { decodeNativeHostSettingJson(invalid) }
		}
	}

	@Test
	fun `null scalar remains distinct from empty string in display and editor`() {
		val nullText = DETAIL.replace("\"kind\":\"string\",\"value\":\"fixture\"", "\"kind\":\"string\",\"value\":null")
		val detail = NativeContractParser.parseHostSettingsDetail(nullText, "native-settings")
		val text = detail.fields[3]
		assertEquals("null", text.valueJson)
		assertEquals("Not set", nativeHostSettingDisplayValue(text))
		assertEquals("", nativeHostSettingEditorValue(text))
		val emptyText = DETAIL.replace("\"kind\":\"string\",\"value\":\"fixture\"", "\"kind\":\"string\",\"value\":\"\"")
		val empty = NativeContractParser.parseHostSettingsDetail(emptyText, "native-settings").fields[3]
		assertEquals("(empty string)", nativeHostSettingDisplayValue(empty))
		assertEquals("", nativeHostSettingEditorValue(empty))
	}

	private companion object {
		val DIRECTORY = """
			{"ok":true,"apiVersion":"v1","hostWritable":true,"mutationsEnabled":false,"count":2,"namespaces":[
				{"ns":"native-settings","autoGenerate":true,"revision":7,"userOverride":true,"secretCount":1},
				{"ns":"custom-settings","autoGenerate":false,"revision":3,"userOverride":false,"secretCount":0}
			]}
		""".trimIndent()
		val DETAIL = """
			{"ok":true,"apiVersion":"v1","ns":"native-settings","revision":7,"hostWritable":true,"mutationsEnabled":true,"truncated":false,"fields":[
				{"path":["enabled"],"label":"Enabled","kind":"boolean","value":true,"overridden":false},
				{"path":["nested","mode"],"label":"Mode","kind":"enum","value":"safe","options":[{"value":"safe","label":"safe"},{"value":"fast","label":"fast"}],"overridden":true},
				{"path":["nested","retries"],"label":"Retries","kind":"number","value":2,"overridden":false},
				{"path":["name"],"label":"Display name","kind":"string","value":"fixture","overridden":false},
				{"path":["nested","token"],"label":"Token","kind":"secret","secretSet":true,"overridden":false},
				{"path":["nested","tags"],"label":"Tags","kind":"unsupported","overridden":false}
			]}
		""".trimIndent()
	}
}
