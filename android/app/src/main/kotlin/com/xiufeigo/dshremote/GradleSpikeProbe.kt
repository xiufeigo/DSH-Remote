package com.xiufeigo.dshremote

/**
 * Phase 0 Gradle/Kotlin build-chain probe.
 *
 * It intentionally stays tiny: the spike only proves that Kotlin sources compile
 * and are packaged alongside the existing Java sources. Later phases replace
 * this probe with real Kotlin/Compose code.
 */
internal object GradleSpikeProbe {
	const val MARKER: String = "dsh-remote-gradle-spike"

	fun describe(versionName: String): String = "$MARKER:$versionName"
}
