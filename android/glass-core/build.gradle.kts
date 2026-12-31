import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
	id("com.android.library")
	id("org.jetbrains.kotlin.android")
	id("org.jetbrains.kotlin.plugin.compose")
}

// Shared GlassSurface + demo/benchmark implementation. Only debug app variants consume it.
layout.buildDirectory.set(rootProject.layout.projectDirectory.dir("build/gradle-spike/glass-core"))

android {
	namespace = "com.xiufeigo.dshremote.glasscore"
	compileSdk = 36

	defaultConfig {
		minSdk = 24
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
	val composeVersion = "1.11.4"
	implementation("androidx.compose.ui:ui:$composeVersion")
	implementation("androidx.compose.foundation:foundation:$composeVersion")
	implementation("androidx.compose.runtime:runtime:$composeVersion")
	implementation("androidx.activity:activity-compose:1.11.0")
	implementation("dev.chrisbanes.haze:haze-android:1.6.10")
}
