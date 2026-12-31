import org.gradle.api.initialization.resolve.RepositoriesMode

pluginManagement {
	repositories {
		google()
		mavenCentral()
		gradlePluginPortal()
	}
}

dependencyResolutionManagement {
	repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
	repositories {
		google()
		mavenCentral()
	}
}

rootProject.name = "dsh-remote-android"
include(":app")
include(":glass-core")
include(":glass-spike")
