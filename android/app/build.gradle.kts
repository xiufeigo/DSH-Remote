import groovy.json.JsonSlurper
import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.Exec
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.io.File
import java.util.UUID

plugins {
	id("com.android.application")
	id("org.jetbrains.kotlin.android")
	id("org.jetbrains.kotlin.plugin.compose")
	id("com.google.devtools.ksp")
}

val androidRoot: File = rootProject.layout.projectDirectory.asFile
val repoRoot: File = androidRoot.parentFile

// Version source of truth: root package.json validated by scripts/version.mjs check.
val versionJson = providers.exec {
	commandLine("node", repoRoot.resolve("scripts/version.mjs").absolutePath, "check")
	workingDir(repoRoot)
}.standardOutput.asText.get()
val versionInfo = JsonSlurper().parseText(versionJson) as Map<*, *>
val appVersion = versionInfo["version"] as String
val appVersionCode = (versionInfo["versionCode"] as Number).toInt()

/*
 * Signing continuity:
 *   - The spike defaults to -PdshSigningMode=unsigned: no keystore is read or written,
 *     and debug variants never fall back to ~/.android/debug.keystore.
 *   - -PdshSigningMode=legacy mirrors android/build.ps1: dev defaults to
 *     ~/.android/dsh-remote.jks + dsh-remote.pass (auto-create / recover), release
 *     (DSH_RELEASE=1) requires the existing keystore and DSH_KEYSTORE_PASS /
 *     DSH_KEY_PASS / DSH_KEY_ALIAS from the environment.
 */
val signingMode = providers.gradleProperty("dshSigningMode").orElse("unsigned").get()
check(signingMode == "unsigned" || signingMode == "legacy") {
	"Unsupported dshSigningMode='$signingMode' (expected unsigned or legacy)"
}

data class LegacySigning(
	val keystore: File,
	val storePass: String,
	val keyPass: String,
	val keyAlias: String,
)

fun runProcess(command: List<String>, workDir: File = repoRoot): Pair<Int, String> {
	val process = ProcessBuilder(command)
		.directory(workDir)
		.redirectErrorStream(true)
		.start()
	val output = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
	val exitCode = process.waitFor()
	return exitCode to output
}

fun discoverAlias(keystore: File, storePass: String): String {
	val javaHome = File(System.getProperty("java.home"))
	val keytool = javaHome.resolve(if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) "bin/keytool.exe" else "bin/keytool")
	val (code, output) = runProcess(listOf(keytool.absolutePath, "-list", "-keystore", keystore.absolutePath, "-storepass", storePass))
	check(code == 0) { "keytool -list failed for ${keystore.absolutePath}: $output" }
	val named = Regex("""Alias name:\s*(\S+)""", RegexOption.IGNORE_CASE).find(output)?.groupValues?.get(1)
	if (!named.isNullOrBlank()) return named
	val firstEntry = output.lineSequence()
		.map { it.trim() }
		.firstOrNull { it.contains(",") && !it.startsWith("Keystore") && !it.startsWith("Your keystore") }
		?.substringBefore(",")
		?.trim()
	check(!firstEntry.isNullOrBlank()) { "Could not discover key alias in ${keystore.absolutePath}" }
	return firstEntry
}

fun resolveLegacySigning(): LegacySigning {
	val isWindows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
	val userHome = File(System.getProperty("user.home"))
	val defaultKeystore = File(userHome, ".android/dsh-remote.jks")
	val keystore = File(providers.gradleProperty("dshKeystorePath").orElse(defaultKeystore.absolutePath).get())
	val passFile = File(keystore.parentFile, "dsh-remote.pass")
	val javaHome = File(System.getProperty("java.home"))
	val keytool = javaHome.resolve(if (isWindows) "bin/keytool.exe" else "bin/keytool")
	val releaseMode = System.getenv("DSH_RELEASE") == "1"

	if (releaseMode) {
		check(keystore.isFile) { "Release signing requires existing keystore: ${keystore.absolutePath}" }
		val storePass = System.getenv("DSH_KEYSTORE_PASS")
		check(!storePass.isNullOrBlank()) { "Release signing requires DSH_KEYSTORE_PASS" }
		val keyPass = System.getenv("DSH_KEY_PASS")?.takeIf { it.isNotBlank() } ?: storePass
		val envAlias = System.getenv("DSH_KEY_ALIAS")?.takeIf { it.isNotBlank() }
		val alias = envAlias ?: discoverAlias(keystore, storePass)
		return LegacySigning(keystore, storePass, keyPass, alias)
	}

	if (!keystore.isFile) {
		keystore.parentFile.mkdirs()
		val storePass = UUID.randomUUID().toString().replace("-", "") +
			UUID.randomUUID().toString().replace("-", "")
		val (code, output) = runProcess(
			listOf(
				keytool.absolutePath, "-genkeypair",
				"-keystore", keystore.absolutePath,
				"-storetype", "PKCS12",
				"-alias", "dshremote",
				"-keyalg", "RSA",
				"-keysize", "2048",
				"-validity", "10950",
				"-storepass", storePass,
				"-keypass", storePass,
				"-dname", "CN=DSH Remote Dev",
			),
		)
		check(code == 0) { "Failed to generate dev keystore: $output" }
		passFile.writeText(storePass, Charsets.US_ASCII)
		return LegacySigning(keystore, storePass, storePass, "dshremote")
	}

	val storePass: String
	if (!passFile.isFile) {
		val candidates = listOfNotNull(System.getenv("DSH_KEYSTORE_PASS")?.takeIf { it.isNotBlank() }, "dsh-remote-2026")
		val recovered = candidates.firstOrNull { candidate ->
			val (code, _) = runProcess(
				listOf(keytool.absolutePath, "-list", "-keystore", keystore.absolutePath, "-storepass", candidate),
			)
			code == 0
		}
		check(recovered != null) {
			"Dev keystore exists but ${passFile.absolutePath} is missing and password recovery failed; " +
				"set DSH_KEYSTORE_PASS or restore dsh-remote.pass"
		}
		passFile.writeText(recovered, Charsets.US_ASCII)
		storePass = recovered
	} else {
		storePass = passFile.readText(Charsets.US_ASCII).trim()
		check(storePass.isNotEmpty()) { "Dev signing password file is empty: ${passFile.absolutePath}" }
	}
	val explicitAlias = providers.gradleProperty("dshKeyAlias").orElse("").get().takeIf { it.isNotBlank() }
	val alias = explicitAlias ?: discoverAlias(keystore, storePass)
	return LegacySigning(keystore, storePass, storePass, alias)
}

val legacySigning: LegacySigning? = if (signingMode == "legacy") resolveLegacySigning() else null

// Keep the same generated-source boundary as build.ps1: mobile-web.js is byte-copied
// to res/raw/mobile.js and sync-sw-asset.mjs renders res/raw/dsh_sw.js before resources merge.
val rawDir = layout.projectDirectory.dir("src/main/res/raw")
val syncMobileJs by tasks.registering(Copy::class) {
	from(repoRoot.resolve("packages/gateway/assets/mobile-web.js"))
	into(rawDir)
	rename { "mobile.js" }
}
val syncDshSw by tasks.registering(Exec::class) {
	val script = androidRoot.resolve("sync-sw-asset.mjs")
	val pwa = repoRoot.resolve("packages/gateway/src/pwa.ts")
	val target = rawDir.file("dsh_sw.js").asFile
	commandLine("node", script.absolutePath, target.absolutePath)
	inputs.file(script)
	inputs.file(pwa)
	outputs.file(target)
}

// All Gradle outputs stay under android/build/gradle-spike/ (never android/dist).
layout.buildDirectory.set(rootProject.layout.projectDirectory.dir("build/gradle-spike/app"))

android {
	namespace = "top.d1studio.dshremote"
	compileSdk = 36

	defaultConfig {
		applicationId = "top.d1studio.dshremote"
		minSdk = 24
		targetSdk = 35
		versionCode = appVersionCode
		versionName = appVersion
		buildConfigField("boolean", "NATIVE_UI_ENABLED", "true")
	}

	buildFeatures {
		buildConfig = true
		compose = true
	}

	if (legacySigning != null) {
		signingConfigs.create("legacy") {
			storeFile = legacySigning.keystore
			storePassword = legacySigning.storePass
			keyPassword = legacySigning.keyPass
			keyAlias = legacySigning.keyAlias
		}
	}

	buildTypes {
		getByName("release") {
			isMinifyEnabled = false
			isShrinkResources = false
			signingConfig = legacySigning?.let { signingConfigs.getByName("legacy") }
		}
		getByName("debug") {
			isDebuggable = true
			applicationIdSuffix = ".debug"
			versionNameSuffix = "+debug"
			buildConfigField("boolean", "NATIVE_UI_ENABLED", "true")
			// Never fall back to the Android default debug.keystore.
			signingConfig = legacySigning?.let { signingConfigs.getByName("legacy") }
		}
		create("debugSamePackage") {
			isDebuggable = true
			versionNameSuffix = "+debug"
			buildConfigField("boolean", "NATIVE_UI_ENABLED", "false")
			signingConfig = legacySigning?.let { signingConfigs.getByName("legacy") }
			matchingFallbacks += listOf("debug", "release")
		}
	}

	compileOptions {
		sourceCompatibility = JavaVersion.VERSION_1_8
		targetCompatibility = JavaVersion.VERSION_1_8
	}

	sourceSets {
		getByName("main") {
			jniLibs.srcDir(rootProject.layout.projectDirectory.dir("jniLibs"))
		}
		getByName("debug") {
			// GlassDemoActivity is debug/spike-only; keep it out of :glass-core so release DEX has zero demo symbols.
			kotlin.srcDir(rootProject.layout.projectDirectory.dir("glass-spike/src/main/kotlin"))
		}
	}

	packaging {
		jniLibs {
			// frpc is executed from nativeLibraryDir, so the APK must extract libfrpc.so.
			useLegacyPackaging = true
		}
	}
}

kotlin {
	compilerOptions {
		jvmTarget.set(JvmTarget.JVM_1_8)
	}
}

dependencies {
	// Native UI ships in debug and release. debugSamePackage is the WebView-only
	// compatibility control and intentionally has no Compose/OkHttp runtime dependencies.
	val composeVersion = "1.11.4"
	// The Kotlin Compose compiler is project-wide and checks every variant's compile
	// classpath. compileOnly satisfies that check without packaging Compose into the
	// same-package control variant.
	compileOnly("androidx.compose.runtime:runtime:$composeVersion")
	val nativeConfigurations = listOf("debugImplementation", "releaseImplementation")
	nativeConfigurations.forEach { configuration ->
		add(configuration, "androidx.compose.ui:ui:$composeVersion")
		add(configuration, "androidx.compose.foundation:foundation:$composeVersion")
		add(configuration, "androidx.activity:activity-compose:1.11.0")
		add(configuration, "androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
		add(configuration, "com.squareup.okhttp3:okhttp:4.12.0")
		add(configuration, "androidx.room:room-runtime:2.7.2")
		add(configuration, project(":glass-core"))
	}
	// KSP is deliberately absent from debugSamePackage: its WebView-only DEX must
	// not gain Room entities or generated Native database implementations.
	add("kspDebug", "androidx.room:room-compiler:2.7.2")
	add("kspRelease", "androidx.room:room-compiler:2.7.2")

	testImplementation("junit:junit:4.13.2")
	// Android supplies org.json at runtime; this provides the same API to local JVM tests.
	testImplementation("org.json:json:20240303")
}

tasks.named("preBuild") {
	dependsOn(syncMobileJs, syncDshSw)
}

// Native production sources live in main, but the WebView-only compatibility control
// deliberately excludes them. MainActivity reaches Native through the variant-safe bridge.
tasks.withType<KotlinCompile>().configureEach {
	if (name == "compileDebugSamePackageKotlin") {
		exclude("**/nativeui/**")
		exclude("**/designsystem/**")
	}
}
