import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin {
    jvmToolchain(17)
}

// Shares the pure-Kotlin domain and Compose UI with the Android app.
// Only the storage implementation and window entry point are desktop-specific.
sourceSets {
    main {
        kotlin.srcDirs(
            "../app/src/main/java/online/playtogether/diary/domain",
            "../app/src/main/java/online/playtogether/diary/ui",
        )
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
}

compose.desktop {
    application {
        mainClass = "online.playtogether.diary.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "OneDay"
            packageVersion = "0.1.0"
        }
    }
}
