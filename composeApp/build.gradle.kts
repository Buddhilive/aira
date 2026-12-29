import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    jvmToolchain(25)
    jvm("desktop")

    sourceSets {
        val desktopMain by getting

        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(compose.components.uiToolingPreview)
            implementation(libs.material.icons.extended)
            implementation(libs.kotlinx.serialization.json)
        }

        desktopMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
            implementation(libs.litertlm.jvm)
            implementation(libs.sqlite.jdbc)
            implementation(libs.pdfbox)
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

val jdk25Launcher = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(25))
}

compose.desktop {
    application {
        javaHome = jdk25Launcher.get().metadata.installationPath.asFile.absolutePath
        mainClass = "com.buddhilive.aira.MainKt"
        jvmArgs("--enable-native-access=ALL-UNNAMED")

        nativeDistributions {
            modules("java.net.http", "java.sql", "jdk.management")
            targetFormats(
                TargetFormat.Dmg,
                TargetFormat.Msi,
                TargetFormat.Deb,
            )
            packageName = "AIRA"
            packageVersion = "1.0.0"

            macOS {
                iconFile.set(project.file("../assets/icons/icon.icns"))
            }
            windows {
                iconFile.set(project.file("../assets/icons/icon.ico"))
            }
            linux {
                iconFile.set(project.file("../assets/icons/icon.png"))
            }
        }
    }
}
