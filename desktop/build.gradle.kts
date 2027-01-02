import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":shared"))

    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.jnativehook)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

compose.desktop {
    application {
        mainClass = "com.screenlens.desktop.MainKt"

        nativeDistributions {
            targetFormats(
                TargetFormat.Dmg,
                TargetFormat.Msi,
                TargetFormat.Exe,
                TargetFormat.Deb,
                TargetFormat.AppImage
            )
            packageName = "ScreenLensAI"
            packageVersion = "1.1.0"
            description = "ScreenLens AI - Tro ly AI noi OCR-First cho PC (Windows/macOS/Linux)"
            vendor = "ScreenLens AI"

            modules("java.desktop", "java.logging", "java.naming", "jdk.crypto.ec")

            windows {
                menuGroup = "ScreenLens AI"
                upgradeUuid = "9a3b6a4f-7c21-4e68-9f51-3b7e0c21a501"
                shortcut = true
                perUserInstall = true
            }
            linux {
                packageName = "screenlens-ai"
                menuGroup = "Utility"
                shortcut = true
            }
            macOS {
                bundleID = "com.screenlens.ai.desktop"
            }
        }
    }
}
