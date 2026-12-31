package top.d1studio.dshremote.nativeui

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

private val nativeJsonNumberPattern = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")

/** Stable identity for a schema path; unlike dot-joining, keys containing dots stay unambiguous. */
fun nativeHostSettingsPathKey(path: List<String>): String = JSONArray(path).toString()

fun nativeHostSettingDisplayValue(field: NativeHostSettingField): String = when (field.kind) {
	"secret" -> when (field.secretSet) {
		true -> "Configured · value never downloaded"
		false -> "Not configured"
		null -> "Secret protected by Host"
	}
	"unsupported" -> "Complex value · use WebView"
	else -> {
		val raw = field.valueJson ?: return "Unavailable"
		val value = decodeNativeHostSettingJson(raw, allowNull = true)
		when (value) {
			JSONObject.NULL -> "Not set"
			is String -> value.ifEmpty { "(empty string)" }
			else -> value.toString()
		}
	}
}

fun nativeHostSettingDisplayValueZh(field: NativeHostSettingField): String = when (field.kind) {
	"secret" -> when (field.secretSet) {
		true -> "已配置 · 密钥不回传客户端"
		false -> "未配置"
		null -> "由主机加密保护"
	}
	"unsupported" -> "复杂结构项 · 请在网页视图中编辑"
	"boolean" -> when (field.valueJson) {
		"true" -> "已开启"
		"false" -> "已关闭"
		else -> "未设置"
	}
	else -> {
		val raw = field.valueJson ?: return "暂不可用"
		val value = decodeNativeHostSettingJson(raw, allowNull = true)
		when (value) {
			JSONObject.NULL -> "未设置"
			is String -> value.ifEmpty { "（空字符串）" }
			else -> value.toString()
		}
	}
}

fun nativeHostSettingEditorValue(field: NativeHostSettingField): String {
	val raw = field.valueJson ?: return ""
	val value = decodeNativeHostSettingJson(raw, allowNull = true)
	return when (value) {
		JSONObject.NULL -> ""
		is String -> value
		else -> value.toString()
	}
}

/** Validate one edit against the already parsed DTO before any request reaches the Gateway. */
fun encodeNativeHostSettingValue(field: NativeHostSettingField, input: String): String = when (field.kind) {
	"boolean" -> when (input) {
		"true" -> "true"
		"false" -> "false"
		else -> throw NativeContractException("Choose ON or OFF")
	}
	"number" -> {
		if (!nativeJsonNumberPattern.matches(input)) {
			throw NativeContractException("Enter a valid JSON number")
		}
		val number = input.toDoubleOrNull()
		if (number == null || !number.isFinite()) throw NativeContractException("Number must be finite")
		JSONObject.numberToString(number)
	}
	"string" -> {
		if (input.length > 16 * 1024) throw NativeContractException("String value is too long")
		JSONObject.quote(input)
	}
	"enum" -> {
		if (field.options.none { it.value == input }) throw NativeContractException("Choose a listed option")
		JSONObject.quote(input)
	}
	else -> throw NativeContractException("This field requires the plugin Web UI")
}

/** Decode a client-produced scalar for OkHttp JSON encoding without accepting objects, arrays or trailing data. */
internal fun decodeNativeHostSettingJson(valueJson: String, allowNull: Boolean = false): Any {
	val trimmed = valueJson.trim()
	val tokener = JSONTokener(trimmed)
	val value = try {
		val parsed = tokener.nextValue()
		if (tokener.nextClean() != '\u0000') throw NativeContractException("Host setting contains trailing data")
		parsed
	} catch (error: NativeContractException) {
		throw error
	} catch (error: Exception) {
		throw NativeContractException("Invalid Host setting scalar")
	}
	val validLexeme = when (value) {
		JSONObject.NULL -> trimmed == "null"
		is Boolean -> trimmed == "true" || trimmed == "false"
		is String -> trimmed.startsWith("\"")
		is Number -> nativeJsonNumberPattern.matches(trimmed) && value.toDouble().isFinite()
		else -> false
	}
	if (!validLexeme) throw NativeContractException("Invalid Host setting scalar")
	if (value === JSONObject.NULL) {
		if (allowNull) return value
		throw NativeContractException("Host setting must be a non-null scalar")
	}
	if (value !is String && value !is Boolean && value !is Number) {
		throw NativeContractException("Host setting must be a non-null scalar")
	}
	return value
}
