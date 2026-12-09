plugins {
    id("kotlin")
    alias(libs.plugins.compose.compiler)
    id("org.jetbrains.compose") version "1.10.0"
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":modules:api"))
    implementation(project(":modules:jiosaavn"))
    implementation(project(":modules:monochrome"))
    implementation(project(":modules:spotify"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    testImplementation(libs.junit)
}

compose.desktop {
    application {
        mainClass = "com.softify.desktop.SoftifyDesktopKt"
        nativeDistributions {
            modules("java.net.http", "jdk.crypto.ec")
        }
    }
}
