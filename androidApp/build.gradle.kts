// The Android vault app (TECH.md §10, step 4).
//
// PLUGIN RESOLUTION — read before touching the `plugins` block.
//
// `com.android.application` is requested WITHOUT a version. AGP is already on this build's
// plugin classpath because the root build declares `com.android.kotlin.multiplatform.library`
// with `apply false`, and Gradle rejects a version on a plugin it can already resolve from the
// classpath. One AGP, one version, declared once in gradle/libs.versions.toml.
//
// `org.jetbrains.kotlin.android` is deliberately ABSENT. AGP 9 supplies Kotlin to Android
// modules itself; applying the Kotlin Android plugin alongside it is a hard error, not a
// warning. The Compose compiler plugin still has to be applied explicitly — it attaches to the
// Kotlin compilation AGP created.
// `import java.io.File` is required, not stylistic: inside a Gradle Kotlin DSL script the bare
// name `java` resolves to the project's JavaPluginExtension, so the fully-qualified
// `java.io.File` does not even parse. The same trap applies to `java.util.Properties`.
import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    // Versioned here rather than in the catalog because the catalog is not this module's to
    // edit. It is pinned to the exact Kotlin version in gradle/libs.versions.toml; the Compose
    // compiler plugin ships in lockstep with Kotlin and a mismatch fails at configuration time.
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10"
}

// ── The release keystore, which is NOT in this repository ────────────────────────────────────
//
// `keystore.properties` and `*.jks` are both gitignored. The owner drops a keystore in and
// fills this file in; nobody else ever has it, and nothing about a release build reads a secret
// from anywhere else.
//
//     androidApp/keystore.properties        (or the repo root — both are checked)
//     ────────────────────────────────────
//     storeFile=../release.jks              # relative to the repo root, or absolute
//     storePassword=…
//     keyAlias=upload
//     keyPassword=…
//
// The one behaviour this MUST NOT have is falling back to `signingConfigs.getByName("debug")`
// when the file is absent. That is the common shape, and it silently produces a release APK
// signed with the universally-known debug key: it installs, it runs, it looks finished, and it
// can never be uploaded to Play or updated on any device that has it. So when the properties
// are missing no signing config is attached at all, and `packageRelease` fails with the message
// below — see the `tasks` block at the bottom of this file.
//
// Configuration-cache safe: this reads a file at configuration time, which Gradle tracks as an
// input, so dropping the keystore in invalidates the cache and the next build picks it up.
val keystorePropertiesFile: File = listOf(
    project.file("keystore.properties"),
    rootProject.file("keystore.properties"),
).firstOrNull { it.isFile } ?: project.file("keystore.properties")

val keystoreProperties: Properties = Properties().apply {
    if (keystorePropertiesFile.isFile) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

fun keystoreProperty(name: String): String? =
    keystoreProperties.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }

val releaseKeystoreFile: File? = keystoreProperty("storeFile")?.let { path ->
    File(path).let { if (it.isAbsolute) it else rootProject.file(path) }
}

// Deliberately strict: a keystore.properties that exists but is half-filled is a worse failure
// than one that is absent, because the build gets further before it breaks.
val releaseSigningReady: Boolean = releaseKeystoreFile?.isFile == true &&
    listOf("storePassword", "keyAlias", "keyPassword").all { keystoreProperty(it) != null }

val releaseSigningFailure: String = buildString {
    appendLine("Cannot package a release build: no release signing key.")
    appendLine()
    appendLine("This is intentional. A release APK/AAB is NEVER signed with the debug key here,")
    appendLine("because a debug-signed release installs and runs and then can never be uploaded")
    appendLine("to Play or updated on any device that already has it.")
    appendLine()
    appendLine("Looked for: ${keystorePropertiesFile.absolutePath}")
    appendLine(
        when {
            !keystorePropertiesFile.isFile -> "  → the file does not exist."
            releaseKeystoreFile == null -> "  → it exists but has no `storeFile=` entry."
            !releaseKeystoreFile.isFile ->
                "  → `storeFile` points at ${releaseKeystoreFile.absolutePath}, which is not a file."
            else -> "  → it is missing one of storePassword, keyAlias, keyPassword."
        },
    )
    appendLine()
    appendLine("Fix: docs/RELEASE.md §3. Both keystore.properties and *.jks are gitignored;")
    appendLine("neither must ever be committed.")
    appendLine()
    appendLine("R8 and resource shrinking already ran and succeeded — only the signing step is")
    appendLine("blocked, so `assembleRelease` is still the way to prove the ProGuard rules build.")
}

android {
    // TECH.md §7.3 — `com.example` is a DELIBERATE fail-loud placeholder. Play rejects the
    // prefix outright, so this build cannot ship by accident before the neutral domain in
    // §7.2 is bought. `applicationId` is irreversible after the first upload. Do not "fix" it
    // to something plausible; that is precisely the failure mode this choice prevents.
    namespace = "com.example.vault"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.vault"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        // Every string in this app is translated (TECH.md §3.1 — i18n from day one, not a
        // Stage 2 retrofit). `resourceConfigurations` is deliberately NOT restricted: the
        // moment it is, a Hindi device silently falls back to English.
        vectorDrawables.useSupportLibrary = false

        // src/androidTest — the suite that runs on a real device. See `testOptions` below.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    testOptions {
        // ONE PROCESS PER TEST METHOD, and it is load-bearing.
        //
        // The bug this whole suite exists for was a note that could be written, "kept", and
        // silently lost. Proving it is not lost means reading it back after the process that
        // wrote it is gone — and instrumentation runs *inside* the app process, so a test cannot
        // restart the app it lives in. The Orchestrator can: it drives each `@Test` from a
        // separate Instrumentation instance in a fresh process.
        //
        // `clearPackageData` is deliberately NOT set. The default (false) keeps
        // `/data/data/com.example.vault` across methods, which is exactly the point: the vault
        // written by one method is the vault the next method opens from cold.
        //
        // It also gives every method a fresh `VaultDataGraph` — that object is a
        // first-caller-wins process singleton, so without this, one test opening the database
        // would decide which file every later test in the run reads.
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
    }

    buildFeatures {
        compose = true
        // Carries API_BASE_URL below. Off by default in AGP 8+.
        buildConfig = true
    }

    signingConfigs {
        // Created ONLY when there is a real key to put in it. An empty `create("release")` that
        // is then attached to the release build type fails deep inside AGP's signing task with
        // "storeFile is null", which is a worse message than the one this build produces.
        if (releaseSigningReady) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = keystoreProperty("storePassword")
                keyAlias = keystoreProperty("keyAlias")
                keyPassword = keystoreProperty("keyPassword")
                // v1 (JAR) signing is not needed at minSdk 26 — v2 has been mandatory-capable
                // since API 24 — and leaving it on only slows the build and bloats the APK.
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            // The emulator's "localhost" is the emulator. 10.0.2.2 is the host loopback, which
            // is where `supabase start` is listening (127.0.0.1:54321). Cleartext, therefore
            // reachable only because src/debug/ carries a networkSecurityConfig that permits
            // exactly this host — see src/debug/res/xml/network_security_config.xml.
            buildConfigField("String", "API_BASE_URL", "\"http://10.0.2.2:54321\"")
        }
        release {
            // Fail-loud, same reasoning as the package name. `.invalid` is reserved by
            // RFC 2606 and can never resolve, so a release build wired to the wrong host dies
            // at the first request instead of quietly talking to a placeholder that happens to
            // exist. The real value comes from the neutral domain in TECH.md §7.2, which is a
            // gate before the first upload.
            buildConfigField("String", "API_BASE_URL", "\"https://api.invalid\"")

            // R8. See androidApp/proguard-rules.pro, which is mostly an argument about which
            // rules are NOT needed and why.
            //
            // Shrinking is on this early on purpose. A release build that is only ever assembled
            // for the first time on upload day is a release build that fails on upload day, and
            // the failures it produces — a serializer that resolves to nothing, a WorkManager
            // job that silently never runs — are invisible in debug by construction. Turning it
            // on now means every future change is checked against it by `assembleRelease`.
            isMinifyEnabled = true

            // Safe to enable only because nothing in this app resolves a resource by name:
            // fonts, strings and drawables are all reached through generated `R` ids that both
            // R8 and the shrinker trace. `shrinkResources` requires `minifyEnabled`; AGP fails
            // the build if it is set without it, which is the correct coupling.
            isShrinkResources = true

            proguardFiles(
                // Ships the platform-wide keeps: native methods, enum values()/valueOf(),
                // Parcelable CREATOR, @Keep, R$* fields. The `-optimize` variant differs from
                // plain proguard-android.txt only in flags that R8 ignores, but it is the one
                // AGP's own templates use and the one every library's rules are written against.
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )

            // Attached only when a real keystore was found. NOT falling back to
            // `signingConfigs.getByName("debug")` is the entire point — see the block above the
            // `android { }` block and the `tasks` block at the end of this file.
            if (releaseSigningReady) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "/META-INF/versions/9/previous-compilation-data.bin",
        )
    }

    // The four faces in src/main/res/font are FULL variable faces, not subsets
    // (DESIGN.md §4.1 — naive subsetting strips GSUB/GPOS and Devanagari then renders as the
    // WRONG glyphs rather than as missing ones). They must survive the build untouched.
    androidResources {
        noCompress += "ttf"
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // The KMP module: model, SQLDelight vault, delta sync, and the pure surfacing engine.
    implementation(project(":shared"))

    // ── Every version below is pinned exactly, and the SET is the point, not the numbers ──
    //
    // compileSdk is 36 (matching :shared, and the constraint this project builds under). AAR
    // metadata carries a `minCompileSdk` and AGP FAILS the build — it does not warn — when a
    // dependency demands more than the consumer compiles against. The newest androidx train
    // (compose 1.12.0, core 1.19.0, lifecycle 2.11.0, activity 1.13.0) requires compileSdk 37.
    //
    // So this is the newest coherent set that still builds against 36:
    //
    //     androidx.compose  1.11.4   minCompileSdk 35
    //     material3         1.4.0    minCompileSdk 35
    //     core-ktx          1.18.0   minCompileSdk 36
    //     activity-compose  1.12.4   minCompileSdk 36   (1.13.0 drags in core 1.19.0 → 37)
    //     lifecycle         2.10.0   minCompileSdk 35   (2.11.0 is 37)
    //
    // Raising any one of these means raising compileSdk to 37 for the whole project. Do that
    // deliberately and all at once, or not at all — a piecemeal bump reintroduces exactly the
    // failure above.
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")

    implementation("androidx.compose.runtime:runtime:1.11.4")
    implementation("androidx.compose.ui:ui:1.11.4")
    implementation("androidx.compose.ui:ui-graphics:1.11.4")
    implementation("androidx.compose.ui:ui-text:1.11.4")
    implementation("androidx.compose.ui:ui-tooling-preview:1.11.4")
    implementation("androidx.compose.foundation:foundation:1.11.4")
    implementation("androidx.compose.animation:animation:1.11.4")
    // Present so a screen can reach for a Material component (text fields, sheets) without a
    // build change. AvTheme overwrites the ENTIRE M3 colour scheme with this product's own
    // palette (design/AvTheme.kt) — the default scheme never renders. DESIGN.md §5.
    implementation("androidx.compose.material3:material3:1.4.0")

    debugImplementation("androidx.compose.ui:ui-tooling:1.11.4")

    // ── data layer: SQLCipher, repository, sync driver ────────────────────────────────────
    //
    // :shared declares these as `implementation`, so they are deliberately NOT on this module's
    // compile classpath transitively. Restating them here is what lets this module name
    // VaultDatabase, open a driver and run a WorkManager job. Versions come from the catalog.
    //
    // SQLCIPHER IS LOAD-BEARING TWICE OVER (TECH.md §6.3, and the long comment in
    // shared/build.gradle.kts). It is the encryption for the on-device copy — the one an
    // attacker actually reaches — AND the only reason the fourteen `ON CONFLICT ... DO UPDATE`
    // upserts in the sync apply path are legal on minSdk 26: Android's PLATFORM SQLite is 3.18
    // at API 26 and UPSERT needs 3.24, so a bare AndroidSqliteDriver would throw a syntax error
    // at runtime across the whole sync write path on Android 8.0-9. Device-only; nothing here
    // catches it. Dropping SQLCipher forces minSdk 29 or a rewrite of all fourteen statements.
    implementation(libs.sqldelight.runtime)
    implementation(libs.sqldelight.coroutines)
    implementation(libs.sqldelight.android.driver)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.sqlite)

    implementation(libs.androidx.work.runtime)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.bundles.ktor.client)
    implementation(libs.ktor.client.okhttp)

    // ── auth: Google Sign-In through Credential Manager (TECH.md §8) ──────────────────────
    //
    // Added by the auth/export/safety area, which owns src/main/kotlin/**/auth/** but not this
    // file. Three lines, additive, and nothing else in the module references them — if they
    // ever need to move into the catalog alongside everything else, moving them is the whole
    // change.
    //
    // The legacy com.google.android.gms.auth.api.signin API is deprecated and is deliberately
    // NOT here. Credential Manager is its replacement and a different shape: the system draws
    // the account sheet, so there is no result contract to plumb through an Activity.
    //
    // Pinned at 1.5.0 rather than newer for the reason the androidx block above gives at
    // length: 1.5.0 declares minCompileSdk 35 and so builds against compileSdk 36, while the
    // 1.6.x line requires 37 and would drag the whole project's compileSdk with it.
    //
    //   credentials                     the API surface
    //   credentials-play-services-auth  the provider that actually answers a Google request;
    //                                   without it getCredential() finds no provider and every
    //                                   sign-in ends in NoCredentialException on a real device
    //   googleid                        GetGoogleIdOption / GoogleIdTokenCredential
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")

    // Unit tests for the data layer run on the JVM: the store, the outbox codec, the prefetch
    // ordering and the sync driver over an in-memory SQLite file and a Ktor MockEngine. No
    // Robolectric, no emulator, no new toolchain.
    testImplementation(libs.kotlin.test)
    // `kotlin.test.Test` is a typealias that only the framework variant defines, so the JUnit 4
    // variant and JUnit itself are both named. `kotlin-test` on its own compiles nothing.
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.junit)
    testImplementation(libs.sqldelight.sqlite.driver)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.kotlinx.coroutines.test)

    // ── the suite that runs on a device (src/androidTest) ─────────────────────────────────
    //
    // Everything the JVM suite above cannot see. It is not a duplicate layer: a unit test
    // cannot observe a CompositionLocal wired to a no-op action, SQLCipher actually opening an
    // encrypted file, or a value surviving a process restart — and all three of those shipped
    // broken while 135 JVM tests were green.
    //
    // Versions come from the catalog and the compose ones are pinned to 1.11.4, the same train
    // the block above is held at. A newer ui-test artifact pulls newer compose transitively and
    // the build then fails on `minCompileSdk 37`, which is the same trap documented at length up
    // there.
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.kotlinx.coroutines.test)

    // The empty host Activity `createComposeRule()` needs. It contributes a manifest entry, so
    // it has to be on the app under test rather than on the test APK.
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // The per-method process isolation `testOptions.execution` above asks for. `androidTestUtil`
    // is an APK Gradle installs beside the two others; it is not on any compile classpath.
    androidTestUtil(libs.androidx.test.orchestrator)
}

// ── The release build fails loudly, not silently ─────────────────────────────────────────────
//
// With no signing config attached, AGP happily produces `app-release-unsigned.apk` and prints a
// note nobody reads. That artifact cannot be installed and cannot be uploaded, but it LOOKS like
// a successful release build — which is how a keystore problem gets discovered on the day of the
// upload rather than today.
//
// So the packaging tasks are made to fail with the message assembled at the top of this file.
// The failure is hung off packaging and not off configuration on purpose: `assembleRelease` then
// still runs the whole compile → R8 → resource-shrink pipeline first, so it remains the way to
// prove the ProGuard rules are correct without owning a keystore. That is exactly what CI and
// every agent working on this repo needs it to do.
//
// `tasks.matching { }.configureEach { }` never realises a task that is not in the graph, so this
// costs nothing on a debug build, and the `doFirst` closes over one String — configuration-cache
// clean.
if (!releaseSigningReady) {
    val failureMessage = releaseSigningFailure
    val packagingTasks = setOf(
        "packageRelease",        // the APK
        "packageReleaseBundle",  // the AAB — what Play actually takes
        "signReleaseBundle",
    )
    tasks.matching { it.name in packagingTasks }.configureEach {
        doFirst {
            throw GradleException(failureMessage)
        }
    }
}
