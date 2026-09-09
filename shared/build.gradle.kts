plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
    // The local vault (TECH.md §4). Without this the .sq files under
    // src/commonMain/sqldelight are inert text: Gradle never parses them, so a typo, a column
    // named in a query but absent from its CREATE TABLE, or drift between the schema and the
    // model types all pass `:shared:build` in silence.
    alias(libs.plugins.sqldelight)
    // Contributed by the build-logic included build. Registers generateTokens and checkTokens,
    // makes every Kotlin compilation here depend on generateTokens, and hangs checkTokens off
    // `check` so DESIGN.md §12's three gates fail the build instead of warning.
    id("com.example.vault.design-tokens")
}

kotlin {
    jvmToolchain(21)

    // AGP 9 rejects `com.android.library` alongside the multiplatform plugin, so the
    // Android target is configured here rather than in a top-level `android {}` block.
    androidLibrary {
        namespace = "com.example.vault.shared"
        compileSdk = 36
        minSdk = 26

        withHostTest {}
    }

    // Stage 2 — additive; no source set moves:
    // listOf(iosArm64(), iosSimulatorArm64()).forEach {
    //     it.binaries.framework { baseName = "Shared"; isStatic = true }
    // }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.datetime)
            implementation(libs.sqldelight.runtime)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        androidMain.dependencies {
            implementation(libs.sqldelight.android.driver)
        }
        // The host test source set created by `withHostTest {}` above. Plain JVM, no emulator:
        // `make test` has to stay runnable on a laptop with no Android device attached.
        getByName("androidHostTest").dependencies {
            implementation(libs.sqldelight.sqlite.driver)
        }
    }
}

sqldelight {
    databases {
        create("VaultDatabase") {
            packageName.set("com.example.vault.shared.db")

            // The upserts in Item.sq, Party.sq, Vault.sq, Media.sq, Outbox.sq, Collection.sq,
            // Surfacing.sq and Tombstone.sq are all `INSERT ... ON CONFLICT(...) DO UPDATE SET`
            // over a named column list, which SQLite only understands from 3.24. SQLDelight's
            // default dialect is 3.18 and rejects them outright, so the dialect is stated here
            // rather than left implicit. Version comes from the catalog: one pin, not two.
            dialect("app.cash.sqldelight:sqlite-3-24-dialect:${libs.versions.sqldelight.get()}")

            // WHY 3.24 IS SAFE HERE DESPITE minSdk 26 — read before changing the driver.
            //
            // Android's PLATFORM SQLite is 3.18 at API 26, 3.19 at 27, 3.22 at 28, and only
            // reaches 3.28 at API 29. UPSERT landed in 3.24. So on the platform driver these
            // 14 upserts would throw a syntax error at runtime on Android 8.0, 8.1 and 9 —
            // across the entire sync apply path, and no build or test on this machine would
            // ever catch it. It is a device-only failure.
            //
            // It is safe only because the app does NOT use the platform SQLite. TECH.md §6.3
            // requires SQLCipher (the on-device vault is the copy that actually gets stolen),
            // and SQLCipher compiles its own SQLite into the APK. The platform version stops
            // mattering, and the same bundled build fixes the mirror-image trap on iOS, whose
            // OS SQLite also lags.
            //
            // THEREFORE: the Android driver MUST be backed by SQLCipher, not by a bare
            // AndroidSqliteDriver. That is an M3 gate. If SQLCipher is ever dropped, either
            // minSdk rises to 29 or all 14 upserts have to be rewritten.
        }
    }
}
