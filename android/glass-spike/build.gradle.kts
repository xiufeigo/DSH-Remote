import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
	id("com.android.application")
	id("org.jetbrains.kotlin.android")
	id("org.jetbrains.kotlin.plugin.compose")
}

// Isolated glass PoC: independent APK/module, never depended on by :app.
layout.buildDirectory.set(rootProject.layout.projectDirectory.dir("build/gradle-spike/glass-spike"))

android {
	namespace = "com.xiufeigo.dshremote.glassspike"
	compileSdk = 36

	defaultConfig {
		applicationId = "com.xiufeigo.dshremote.glassspike"
		// Android 17-focused PoC: no API 24 glass simulation. AGSL needs API 33.
		minSdk = 33
		targetSdk = 36
		versionCode = 1
		versionName = "glass-spike-1"
	}

	buildTypes {
		getByName("debug") {
			// Isolated spike: never read or create the user's default ~/.android/debug.keystore.
			// Device installation packages must be signed separately with an explicit test key.
			signingConfig = null
		}
	}

	buildFeatures {
		compose = true
	}

	compileOptions {
		sourceCompatibility = JavaVersion.VERSION_17
		targetCompatibility = JavaVersion.VERSION_17
	}
}

kotlin {
	compilerOptions {
		jvmTarget.set(JvmTarget.JVM_17)
	}
}

dependencies {
	implementation(project(":glass-core"))

	// Verified against Google Maven metadata/AAR metadata on 2026-12-27:
	// - compose ui/foundation/runtime 1.11.4: minCompileSdk=35, minAGP=8.6.0, kotlin-stdlib 2.1.20
	//   (compatible with AGP 8.10.1 / compileSdk 36 / Kotlin 2.1.21).
	// - Compose 1.12+ (incl. 1.14.0-alpha03 backdrop API) requires compileSdk 37+ and AGP 9.1+/9.4+.
	val composeVersion = "1.11.4"
	implementation("androidx.compose.ui:ui:$composeVersion")
	implementation("androidx.compose.foundation:foundation:$composeVersion")
	implementation("androidx.compose.runtime:runtime:$composeVersion")
	// activity-compose 1.11.0: minCompileSdk=36, minAGP=8.9.1, kotlin-stdlib 2.0.21.
	implementation("androidx.activity:activity-compose:1.11.0")
	// Haze 1.6.10: last 1.x line built with Kotlin 2.1.0 / Compose 1.8.0 (real backdrop capture).
	// Newer Haze (1.7.x/2.x) moves to Compose 1.12/1.13 and Kotlin 2.3/2.4, blocked by SDK/AGP.
	implementation("dev.chrisbanes.haze:haze-android:1.6.10")

	testImplementation("junit:junit:4.13.2")
}
