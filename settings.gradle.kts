// Three ways to work on this:
//   gradle :core:test  -PcoreOnly   the thinking part: plain Kotlin, no Android needed
//   gradle :here:test  -Phere       the whole app, run and drawn on a computer with Robolectric; also :here:apk
//   gradle :app:assembleRelease     the usual Android build, with the Android SDK
val coreOnly = providers.gradleProperty("coreOnly").isPresent
val here = providers.gradleProperty("here").isPresent

pluginManagement {
    repositories {
        google { content { includeGroupByRegex("com\\.android(\\..*)?|androidx\\..*|com\\.google\\.testing\\.platform") } }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google { content { includeGroupByRegex("com\\.android(\\..*)?|androidx\\..*|com\\.google\\.testing\\.platform") } }
        mavenCentral()
    }
}

rootProject.name = "Baithak"
include(":core")
if (here) include(":here") else if (!coreOnly) include(":app")
