import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import org.gradle.api.plugins.ExtensionAware
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

val hasAndroidSdk: Boolean = System.getenv("ANDROID_HOME") != null ||
    System.getenv("ANDROID_SDK_ROOT") != null ||
    rootProject.file("local.properties").let { f ->
        f.exists() && f.readText().contains("sdk.dir=")
    }

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.sqldelight)
}

if (hasAndroidSdk) {
    apply(plugin = libs.plugins.androidKotlinMultiplatformLibrary.get().pluginId)
}

kotlin {
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }

    if (hasAndroidSdk) {
        (this as ExtensionAware).extensions.configure<KotlinMultiplatformAndroidLibraryTarget>("androidLibrary") {
            namespace = "com.softify.shared"
            compileSdk = 37
            minSdk = 26
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
            implementation(libs.sqldelight.coroutines)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        val desktopMain by getting {
            dependencies {
                implementation(libs.ktor.client.cio)
                implementation(libs.sqldelight.sqlite.driver)
            }
        }
        val desktopTest by getting
        if (hasAndroidSdk) {
            val androidMain by getting {
                dependencies {
                    implementation(libs.ktor.client.okhttp)
                    implementation(libs.sqldelight.android.driver)
                    implementation(libs.androidx.media3.exoplayer)
                }
            }
        }
    }
}

sqldelight {
    databases {
        create("SoftifyDatabase") {
            packageName.set("com.softify.shared.db")
        }
    }
}

tasks.withType<Test> {
    val rustReleaseDir = rootProject.file("rust/target/release").absolutePath
    systemProperty("java.library.path", rustReleaseDir)
    systemProperty("softify.native.dir", rustReleaseDir)
}
