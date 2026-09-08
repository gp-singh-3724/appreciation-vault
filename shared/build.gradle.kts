plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

kotlin {
    jvmToolchain(21)

    // AGP 9 rejects `com.android.library` alongside the multiplatform plugin, so the
    // Android target is configured here rather than in a top-level `android {}` block.
    androidLibrary {
        namespace = "com.example.vault.shared"
        compileSdk = 36
        minSdk = 26
    }

    // Stage 2 — additive; no source set moves:
    // listOf(iosArm64(), iosSimulatorArm64()).forEach {
    //     it.binaries.framework { baseName = "Shared"; isStatic = true }
    // }
}
