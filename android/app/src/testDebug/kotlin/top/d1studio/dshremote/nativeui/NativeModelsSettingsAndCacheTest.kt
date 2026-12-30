package top.d1studio.dshremote.nativeui

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class NativeModelsSettingsAndCacheTest {

	@Test
	fun parseModelsSettingsSnapshotMatchesOfficialConfiguredAndOrderRules() {
		val registered = JSONArray()
			.put(JSONObject().put("id", "openai").put("name", "OpenAI"))
			.put(JSONObject().put("id", "deepseek-official").put("name", "DeepSeek"))
			.put(JSONObject().put("id", "deepseek-account").put("name", "DeepSeek Account"))

		val configurable = JSONArray()
			.put(
				JSONObject()
					.put("provider", "amazon-bedrock")
					.put("displayName", "Amazon Bedrock")
					.put("settingsNs", "llm-pi-ai")
					.put("settingsPath", JSONArray().put("providers").put("amazon-bedrock")),
			)
			.put(
				JSONObject()
					.put("provider", "xiaomi-token-plan-cn")
					.put("displayName", "xiaomi-token-plan-cn")
					.put("declared", true)
					.put("settingsNs", "llm-pi-ai")
					.put("settingsPath", JSONArray().put("providers").put("xiaomi-token-plan-cn"))
					.put("defaultBaseURL", "https://token-plan-cn.xiaomimimo.com/v1"),
			)
			.put(
				JSONObject()
					.put("provider", "deepseek-official")
					.put("displayName", "DeepSeek")
					.put("settingsNs", "llm-deepseek")
					.put("settingsPath", JSONArray()),
			)
			.put(
				JSONObject()
					.put("provider", "deepseek-account")
					.put("displayName", "DeepSeek Account")
					.put("settingsNs", "llm-deepseek-account")
					.put("settingsPath", JSONArray()),
			)
			.put(
				JSONObject()
					.put("provider", "anthropic")
					.put("displayName", "Anthropic")
					.put("settingsNs", "llm-pi-ai")
					.put("settingsPath", JSONArray().put("providers").put("anthropic")),
			)

		val settings = JSONObject()
			.put("writable", true)
			.put(
				"namespaces",
				JSONArray()
					.put(
						JSONObject()
							.put("ns", "llm-deepseek")
							.put("revision", 3)
							.put("value", JSONObject().put("apiKeyEnv", "DEEPSEEK_API_KEY"))
							.put("user", JSONObject())
							.put("base", JSONObject()),
					)
					.put(
						JSONObject()
							.put("ns", "llm-deepseek-account")
							.put("revision", 1)
							.put("value", JSONObject())
							.put("user", JSONObject())
							.put("base", JSONObject()),
					)
					.put(
						JSONObject()
							.put("ns", "llm-pi-ai")
							.put("revision", 7)
							.put(
								"value",
								JSONObject().put(
									"providers",
									JSONObject().put(
										"xiaomi-token-plan-cn",
										JSONObject()
											.put("apiKeyEnv", "XIAOMI_TOKEN_PLAN_CN_API_KEY")
											.put("baseURL", "https://token-plan-cn.xiaomimimo.com/v1")
											.put("api", "openai-completions")
											.put("models", JSONArray().put(JSONObject().put("id", "mimo-v2"))),
									),
								),
							)
							.put(
								"user",
								JSONObject().put(
									"providers",
									JSONObject().put(
										"xiaomi-token-plan-cn",
										JSONObject()
											.put("apiKeyEnv", "XIAOMI_TOKEN_PLAN_CN_API_KEY")
											.put("baseURL", "https://token-plan-cn.xiaomimimo.com/v1"),
									),
								),
							)
							.put("base", JSONObject().put("providers", JSONObject())),
					)
					.put(
						JSONObject()
							.put("ns", "auxiliary-model")
							.put("revision", 2)
							.put("value", JSONObject().put("model", "automatic")),
					),
			)

		val credentials = JSONObject()
			.put("DEEPSEEK_API_KEY", JSONObject().put("configured", false).put("source", "missing"))
			.put("XIAOMI_TOKEN_PLAN_CN_API_KEY", JSONObject().put("configured", true).put("source", "file"))

		val catalog = JSONObject()
			.put("default", JSONObject().put("provider", "deepseek-account").put("model", "deepseek-chat"))
			.put(
				"groups",
				JSONArray()
					.put(
						JSONObject()
							.put("id", "deepseek-account")
							.put("name", "DeepSeek Account")
							.put("models", JSONArray().put(JSONObject().put("id", "deepseek-chat").put("name", "DeepSeek Chat"))),
					),
			)

		val snap = DshDirectWireParser.parseModelsSettingsSnapshot(
			registeredArr = registered,
			configurableArr = configurable,
			credentialsRaw = credentials,
			settingsValue = settings,
			catalogValue = catalog,
		)

		val configured = snap.providers.filter { it.configured }
		val addable = snap.providers.filter { !it.configured }

		// Official ordering: deepseek-account -> deepseek-official -> remaining in declaration/registration order.
		assertEquals(
			listOf("deepseek-account", "deepseek-official", "xiaomi-token-plan-cn", "openai"),
			configured.map { it.provider },
		)
		assertEquals(listOf("amazon-bedrock", "anthropic"), addable.map { it.provider })

		val dsOfficial = configured.first { it.provider == "deepseek-official" }
		assertTrue(dsOfficial.credentialMissing)
		assertFalse(dsOfficial.keyConfigured)
		assertFalse(dsOfficial.removable)

		val xiaomi = configured.first { it.provider == "xiaomi-token-plan-cn" }
		assertTrue(xiaomi.keyConfigured)
		assertFalse(xiaomi.credentialMissing)
		assertTrue(xiaomi.removable)
		assertTrue(xiaomi.declared)

		assertNotNull(snap.auxiliary)
		assertEquals("automatic", snap.auxiliary?.selectionKind)
		assertEquals(2L, snap.auxiliary?.namespaceRevision)
	}

	@Test
	fun accountSnapshotCacheRoundTripsAndClearsWithoutSecrets() {
		val dir = createTempDirectory("dsh-acc-cache-test").toFile()
		try {
			val cache = NativeAccountSnapshotCache(dir)
			val ns = "server-ns-01"
			assertNull(cache.load(ns))

			val state = NativeAccountState(
				status = "credential-stored",
				usageUrl = "https://platform.deepseek.com/usage",
				topUpUrl = "https://platform.deepseek.com/top_up",
			)
			val profile = NativeAccountProfile(id = "u1", name = "测试用户", contact = "138****0000")
			val balance = NativeAccountBalance(
				wallets = listOf(
					NativeAccountWallet(currency = "CNY", balance = "12.34", bonus = false),
					NativeAccountWallet(currency = "CNY", balance = "0.00", bonus = true),
				),
			)
			cache.save(ns, state, profile, balance, savedAt = 12345L)

			val raw = File(dir, "$ns.json").readText(Charsets.UTF_8)
			assertFalse(raw.contains("dr_device"))
			assertFalse(raw.contains("token"))

			val loaded = cache.load(ns)
			assertNotNull(loaded)
			assertEquals("credential-stored", loaded?.state?.status)
			assertEquals("测试用户", loaded?.profile?.name)
			assertEquals("138****0000", loaded?.profile?.contact)
			assertEquals(2, loaded?.balance?.wallets?.size)
			assertEquals("12.34", loaded?.balance?.wallets?.first()?.balance)

			cache.clear(ns)
			assertNull(cache.load(ns))
		} finally {
			dir.deleteRecursively()
		}
	}
}
