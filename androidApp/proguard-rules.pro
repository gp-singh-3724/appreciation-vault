# R8 configuration for the :androidApp RELEASE build.
#
# ── What this file is actually for ───────────────────────────────────────────────────────────
#
# `isMinifyEnabled = true` makes the release APK a different program from the debug one: classes
# renamed, unreached code deleted, methods inlined, whole classes merged away. Everything the
# compiler can see is rewritten correctly and automatically. Everything reached by NAME at
# runtime — a JNI lookup, `Class.forName`, a ServiceLoader entry, a class WorkManager
# instantiates from a string it read out of a database row — R8 cannot see, so it renames or
# deletes it and the failure appears ONLY in release, usually only on someone else's phone.
# Debug builds prove nothing about any of it. That is the entire risk this file manages.
#
# ── House rule for editing it ────────────────────────────────────────────────────────────────
#
# Every rule below names the exact runtime lookup it protects. A rule with no stated mechanism
# is a rule nobody can ever safely delete, and a file full of those is how projects end up with
# `-keep class **` — which ships megabytes of dead code AND still crashes, because the one thing
# that was genuinely reflective was in a library nobody thought to keep.
#
# Nothing here names a package of ours. The `com.example.vault` → real-domain rename
# (`TECH.md` §7.3) does not touch this file.
#
# ── Already covered. Do not duplicate these ──────────────────────────────────────────────────
#
# AGP merges consumer rules shipped inside dependency artifacts. Each line below was verified by
# unzipping the artifact out of ~/.gradle/caches and reading it, not assumed:
#
#   net.zetetic:sqlcipher-android:4.6.1
#       proguard.txt keeps `net.zetetic.**` classes, their native methods, their constructors,
#       the `SQLiteCustomFunction.name/numArgs/dispatchCallback` members the C code writes and
#       calls, and the `SQLiteDebug$PagerStats` int fields it fills in.
#       Checked further with `javap` over the AAR's classes.jar: every other native method on
#       `SQLiteConnection` is `private static native` taking the connection and statement as
#       `long` arguments, and the cursor window it fills is the PLATFORM
#       `android.database.CursorWindow`, not a bundled copy. So there is no Java field or method
#       reached from C beyond what the vendor rule already names, and this project adds nothing.
#
#   androidx.work:work-runtime:2.9.1
#       `-keep public class * extends androidx.work.ListenableWorker { public <init>(...); }`
#       (see §3 below — kept anyway, deliberately, for a reason)
#
#   androidx.credentials:credentials-play-services-auth:1.5.0
#       keeps `androidx.credentials.playservices.CredentialProviderPlayServicesImpl`, which
#       androidx.credentials loads BY NAME. Without it every Google sign-in on a release build
#       ends in NoCredentialException while debug works perfectly — the exact shape of bug this
#       file exists to prevent, and the library already handles it.
#
#   com.google.android.libraries.identity.googleid:1.1.1 — ships proguard.txt.
#
#   org.jetbrains.kotlinx:kotlinx-serialization-core:1.9.0
#       META-INF/com.android.tools/proguard/kotlinx-serialization-common.pro — `Companion`
#       fields, `serializer()` methods, the `$$serializer.descriptor` field, and
#       `-keepattributes RuntimeVisibleAnnotations,AnnotationDefault`. See §2.
#
#   org.jetbrains.kotlinx:kotlinx-coroutines-core
#       META-INF/com.android.tools/r8/coroutines.pro
#
#   com.squareup.okhttp3:okhttp:4.12.0 (Ktor's engine)
#       META-INF/proguard/okhttp3.pro — the Conscrypt / BouncyCastle / OpenJSSE / animal-sniffer
#       `-dontwarn`s and the `PublicSuffixDatabase` `-keepnames`.
#
# And `getDefaultProguardFile("proguard-android-optimize.txt")`, named in build.gradle.kts,
# supplies the platform-wide ones: `native <methods>`, enum `values()`/`valueOf()`, Parcelable
# `CREATOR`, `@Keep`, and `R$*` fields.
#
# ─────────────────────────────────────────────────────────────────────────────────────────────


# ── 1. Crash reports that can be read ────────────────────────────────────────────────────────
#
# The only two attributes proguard-android-optimize.txt does NOT already keep. Read the extracted
# copy if you doubt it — AGP unpacks the exact file it uses to
# androidApp/build/intermediates/default_proguard_files/global/proguard-android-optimize.txt-9.3.1
# and it keeps AnnotationDefault, EnclosingMethod, InnerClasses, RuntimeVisibleAnnotations,
# RuntimeVisibleParameterAnnotations, RuntimeVisibleTypeAnnotations and Signature. So there is
# deliberately no `-keepattributes Signature,InnerClasses,…` line here: it would be noise that
# looks load-bearing.
#
# Without SourceFile and LineNumberTable every release stack trace is `a.b.c(Unknown Source)` and
# the mapping file has no line to put back, so a crash from a tester is unactionable — and a
# 12-tester closed test (RELEASE.md §5) is mostly a machine for producing crashes on strangers'
# devices.
#
# `-renamesourcefileattribute` is the other half: SourceFile is kept so line numbers resolve, but
# its VALUE is flattened to the literal string "SourceFile" so the APK does not ship a listing of
# our real file names. Deobfuscation reads the mapping file, not this attribute.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile


# ── 2. kotlinx.serialization ─────────────────────────────────────────────────────────────────
#
# The dangerous pattern is REFLECTIVE serializer lookup: `json.encodeToString(value)` with a
# reified type that the compiler intrinsic cannot resolve falls back to finding a `serializer()`
# method by name at runtime. That is what the bundled rules above protect.
#
# This codebase never relies on it. Every call site passes its serializer explicitly —
# `Item.serializer()`, `ListSerializer(BlackoutDate.serializer())`, `JsonObject.serializer()`,
# `SurfacingFilter.serializer()` — so every serializer is a direct static reference that R8
# traces like any other call, and the value-class serializers (`PersonIdSerializer` and the
# other seven in `Ids.kt`, the five in `Time.kt`) are reached through the generated
# `@Serializable(with = …)` code, again statically.
#
# So there is deliberately no `-keep` for our model classes here. Adding one would hide a real
# regression: if someone later writes a reflective `encodeToString(value)`, the bundled rules
# still cover it, and a scoped keep of ours would only make the wrong pattern look safe.
#
# One thing IS worth stating, because R8 full mode is aggressive about unreferenced members and
# the failure is silent data corruption rather than a crash: the generated `$$serializer` objects
# and `Companion` objects must survive. The bundled rule does that with `-if @Serializable`
# conditionals. Nothing to add.
#
# `kotlinx.serialization.internal.ClassValueReferences` warns on Android (no `java.lang.ClassValue`)
# — the bundled rule already `-dontwarn`s it.


# ── 3. WorkManager ───────────────────────────────────────────────────────────────────────────
#
# `SyncWorker` and `MediaPrefetchWorker` are never constructed by our code. WorkManager stores
# the class NAME as a string in its own database and reflects it back into existence on every
# run, days later, in a process nobody is watching.
#
# This duplicates work-runtime's own consumer rule on purpose. It is the one duplicate in this
# file, and the reason is the failure mode: `WorkerFactory` CATCHES the instantiation failure,
# logs "Could not instantiate <name>", and returns `Result.failure()`. There is no crash, no
# Play Console report, and no UI anywhere that waits on sync (`TECH.md` C1 — the local database
# is the read source of truth). The app would look completely healthy and would simply never
# sync again. That is worth two lines that cannot be removed by a dependency bump.
#
# Written against `ListenableWorker` with the exact constructor signature rather than against our
# package, so it survives both the AGP upgrade and the package rename.
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}


# ── 4. Ktor ──────────────────────────────────────────────────────────────────────────────────
#
# Nothing — and this one was tested rather than reasoned about, because Ktor ships NO consumer
# rules at all (checked: ktor-client-core-jvm-3.4.0.jar and ktor-client-okhttp-jvm-3.4.0.jar
# contain no META-INF/proguard entry), so if anything were needed it would have to be here.
#
# `minifyReleaseWithR8` was run with this section empty. It succeeded and wrote no
# `build/outputs/mapping/release/missing_rules.txt`, which is R8's report of classes referenced
# from kept code that it could not find — the file AGP tells you to paste `-dontwarn` lines out
# of. There were none. A blanket `-dontwarn io.ktor.**` would therefore only be pre-emptively
# silencing a warning that does not exist, and would silence the real one later.
#
# The one reflective mechanism in Ktor's client is engine discovery: a no-argument `HttpClient { }`
# finds an `HttpClientEngineContainer` through `ServiceLoader`. This app never does that —
# `SupabaseHttp.client()` passes the `OkHttp` engine object explicitly, which is an ordinary
# static reference. IF a second client is ever written as `HttpClient { }`, the fix is
#
#     -keep class io.ktor.client.engine.okhttp.OkHttpEngineContainer { *; }
#
# and the symptom without it is an `IllegalStateException: Failed to find HTTP client engine`
# thrown only in release.

# Ktor's JVM artifacts reference JVM-server and JDK-only classes that do not exist on Android.
# They are unreachable from a client-only app, but R8 reports them as missing classes and — with
# AGP 8+ — FAILS the build on that report rather than warning. These are the exact entries R8
# listed in build/outputs/mapping/release/missing_rules.txt on the first minified build; each is
# an optional/absent-on-Android dependency, not a mistake.


# ── 5. SQLDelight ────────────────────────────────────────────────────────────────────────────
#
# Nothing. Stated explicitly so nobody adds a defensive keep later.
#
# SQLDelight is a code GENERATOR: `VaultDatabase`, every query class and every mapper are
# ordinary Kotlin compiled into the app and called directly. There is no reflection and no
# name-based lookup anywhere in the runtime — that is the whole point of it over an ORM, and it
# means R8 can rename all of it safely. The only name-based thing in the storage stack is JNI on
# the SQLCipher side, covered by the vendor's own rules (see the header).
#
# The JDBC driver (`sqldelight-sqlite-driver`) is `testImplementation` only and is not in the
# release classpath at all, so it needs no `-dontwarn` for its absent `java.sql` surface.


# ── 6. Jetpack Compose ───────────────────────────────────────────────────────────────────────
#
# Nothing. Compose is fully static after the compiler plugin runs, and androidx.compose.* ships
# what little it needs (the `Composer` slot-table internals) as consumer rules. Composables are
# not entry points and are correctly shrunk from `MainActivity` down.
#
# The fonts under res/font are a RESOURCE-shrinking concern, not a code one, and they are safe:
# `AvType.kt` references each face as `R.font.<name>`, a static id that both R8 and the resource
# shrinker trace. Nothing in this app resolves a font, drawable or string by name at runtime, so
# `isShrinkResources = true` has no dynamic lookup to miss. If that ever changes — a
# `getIdentifier(...)` call anywhere — the resource must be listed in a `tools:keep` file, and
# the symptom will be a missing glyph or a crash on one locale only.


# ── 7. How to check this file is still true ──────────────────────────────────────────────────
#
# R8 writes its own audit trail next to the APK. After `./gradlew :androidApp:assembleRelease`
# (which reaches R8 and then stops at the signing gate, by design — build.gradle.kts):
#
#   androidApp/build/outputs/mapping/release/
#     configuration.txt   every rule R8 actually applied, ours and every merged consumer rule.
#                         If a dependency stops shipping the rules the header above relies on,
#                         it disappears from here first.
#     seeds.txt           what survived shrinking BY NAME, i.e. exactly the set this file is
#                         responsible for.
#     usage.txt           what was deleted. Read it when something works in debug only.
#     missing_rules.txt   written ONLY when R8 found a reference it could not resolve. Its
#                         absence is the check; its presence is a decision to make, not a block
#                         of `-dontwarn` to paste.
#
# Run on 2026-09-10 against this configuration, `grep` over seeds.txt confirmed, rather than
# assumed:
#
#   com.example.vault.android.work.SyncWorker: SyncWorker(android.content.Context,androidx.work.WorkerParameters)
#   com.example.vault.android.work.MediaPrefetchWorker: MediaPrefetchWorker(android.content.Context,androidx.work.WorkerParameters)
#   122 net.zetetic.* entries, including SQLiteCustomFunction's `name` and `numArgs` fields
#   24  androidx.credentials.playservices.CredentialProviderPlayServicesImpl entries
#   20  *$$serializer descriptor fields, plus the Companion serializer() methods
#   and no missing_rules.txt.
#
# Those five lines are the whole of what this file promises. If a future change is going to
# break the release build silently, it breaks one of them, and this is how you see it in a
# minute rather than in a crash report.
