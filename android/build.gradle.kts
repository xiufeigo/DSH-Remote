plugins {
	id("com.android.application") version "8.10.1" apply false
	id("com.android.library") version "8.10.1" apply false
	id("org.jetbrains.kotlin.android") version "2.1.21" apply false
	// Compose compiler ships with Kotlin 2.x; must match the Kotlin version above.
	id("org.jetbrains.kotlin.plugin.compose") version "2.1.21" apply false
	id("com.google.devtools.ksp") version "2.1.21-2.0.2" apply false
}

// Phase 0 spike: keep every Gradle artifact under android/build/gradle-spike/.
layout.buildDirectory.set(layout.projectDirectory.dir("build/gradle-spike"))
