@file:Suppress("UnstableApiUsage")

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)

    repositories {
        google()
        mavenCentral()
        maven { setUrl("https://jitpack.io") }
        maven { setUrl("https://maven.aliyun.com/repository/public") }
    }
}

rootProject.name = "softify"

val localPropsFile = file("local.properties")
val hasLocalSdk = localPropsFile.exists() && localPropsFile.readLines().any { line ->
    val trimmed = line.trim()
    trimmed.startsWith("sdk.dir=") && trimmed.removePrefix("sdk.dir=").isNotBlank()
}
val hasAndroidSdk = !providers.gradleProperty("desktopOnly").orNull.equals("true", ignoreCase = true) && (
    !System.getenv("ANDROID_HOME").isNullOrBlank() ||
        !System.getenv("ANDROID_SDK_ROOT").isNullOrBlank() ||
        hasLocalSdk
    )

if (hasAndroidSdk) {
    include(":app")
    include(":providers:lastfm")
    include(":providers:shazamkit")
    include(":modules:applemusic-pack")
    include(":modules:spotify-pack")
    include(":modules:navidrome-pack")
}

// byos module api, compiled .mochypck format, bridge, built-in source modules, and linux desktop runner
include(":modules:api")
include(":modules:pack")
include(":modules:bridge")
include(":modules:applemusic")
include(":modules:spotify")
include(":modules:navidrome")
include(":modules:monochrome")
include(":modules:jiosaavn")
include(":desktop")
