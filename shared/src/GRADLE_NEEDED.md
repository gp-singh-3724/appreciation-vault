# Gradle changes the shared module needs

Written by the model/schema agent, which does not own `shared/build.gradle.kts` or
`gradle/libs.versions.toml`. Everything below is required to compile the `.sq` files in
`shared/src/commonMain/sqldelight/`; **nothing below is required for the Kotlin sources**, which
already compile and test green against the dependencies now in place.

Current status: `./gradlew :shared:build` is GREEN, 52 tests pass. The `.sq` files are inert
until the plugin is applied — they are validated separately (see the last section).

---

## 1. `gradle/libs.versions.toml` — one addition

The SQLite dialect is not in the catalog yet. It is a separate artifact from the runtime and it
must be pinned to the same `sqldelight` version.

```toml
[libraries]
# … existing entries unchanged …
sqldelight-sqlite-dialect = { module = "app.cash.sqldelight:sqlite-3-38-dialect", version.ref = "sqldelight" }
```

**Why 3.38 and not the default.** SQLDelight's default dialect is SQLite 3.18. The local schema
uses `INSERT … ON CONFLICT … DO UPDATE` (3.24+) throughout, and `enqueueChange` in `Outbox.sq`
uses a `WHERE` on the `DO UPDATE` (also 3.24+). Without the dialect declaration the compiler
rejects those files.

**This is only sound because of `TECH.md` §6.3.** `minSdk = 26` is Android 8.0, which ships
SQLite 3.19 — no upsert. The schema is safe anyway because §6.3 already requires SQLCipher, which
bundles its own SQLite (3.4x) rather than using the platform's. If the SQLCipher decision is ever
revisited, this schema has to be revisited with it: on the platform driver at API 26 these
statements fail at runtime, not at build time.

---

## 2. `shared/build.gradle.kts` — plugin

```kotlin
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.sqldelight)          // ← add
    id("com.example.vault.design-tokens")
}
```

`libs.plugins.sqldelight` is already declared in the catalog and already `apply false` in the
root build, so no root change is needed.

---

## 3. `shared/build.gradle.kts` — the database block

Top level in the module file, a sibling of `kotlin { }`:

```kotlin
sqldelight {
    databases {
        create("VaultDatabase") {
            packageName.set("com.example.vault.shared.db")
            srcDirs.setFrom("src/commonMain/sqldelight")

            // See §1. The schema needs 3.24+; this pins it explicitly rather than inheriting
            // the 3.18 default.
            dialect(libs.sqldelight.sqlite.dialect)

            // Migrations are verified against a committed schema snapshot from the first
            // migration onward. There are none yet — this is the initial schema — so the
            // directory is declared now and `verifyMigrations` goes on with the first .sqm file.
            schemaOutputDirectory.set(file("src/commonMain/sqldelight/databases"))

            generateAsync.set(false)   // the Android driver is synchronous
        }
    }
}
```

---

## 4. `shared/build.gradle.kts` — dependencies

Inside the existing `sourceSets { }` block:

```kotlin
commonMain.dependencies {
    implementation(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)     // ← was `implementation`; see the note below
    implementation(libs.kotlinx.datetime)
    api(libs.sqldelight.runtime)             // ← add
    implementation(libs.sqldelight.coroutines)  // ← add: Flow-returning queries for Compose
}

androidMain.dependencies {
    implementation(libs.sqldelight.android.driver)   // ← add
}
```

**Why `api` for serialization-json.** `androidApp` and the export path both call
`Json.encodeToString(Item.serializer(), item)`, and `Item.serializer()` returns a `KSerializer`.
With `implementation` that type is not on the consumer's compile classpath and the call does not
compile. Same reasoning for `sqldelight.runtime`: the generated `VaultDatabase` type and its
`SqlDriver` parameter are part of the module's public surface.

**Not needed here:** `sqldelight-sqlite-driver` (that is the JVM/desktop driver — the host tests
in this module do not touch the database) and the Ktor bundle (the sync engine talks to a
`SyncApi` interface; the Ktor implementation belongs wherever the endpoints get defined).

---

## 5. Then — the adapter that is deliberately not written yet

`shared/src/commonMain/kotlin/.../sync/LocalStore.kt` declares `LocalStore` / `LocalWriter` as
interfaces. The SQLDelight-backed implementation is a mechanical mapping onto the queries in
`Item.sq`, `Party.sq`, `Media.sq`, `Collection.sq`, `Surfacing.sq`, `Tombstone.sq` and
`Vault.sq`, and it was left out on purpose so that `:shared:build` stays green while the plugin
is not applied. Two things it must honour, both already enforced by the query names:

- `LocalStore.transaction { }` maps to SQLDelight's `transaction { }`. The page rows and
  `writeSyncState` go inside **one** call — that is the whole point of `writeSyncState` living on
  `LocalWriter` rather than on `LocalStore`.
- `applyTombstone` runs `recordTombstone` + `deleteItem` + `discardOutboxFor` together. It is
  never called for archive or hide.

Also call `denormaliseAuthors` and `refreshMediaCounts` once at the end of an applied page, not
per row.

---

## 6. How the `.sq` files were verified without the plugin

The plugin could not be applied here, so the SQL was validated directly against SQLite 3.45.3
(`python3` + `sqlite3`, in-memory database), with `AS Boolean` annotations stripped and
SQLDelight's `IN ?` rewritten to `IN (?)`:

- all **26 DDL statements** create cleanly, in dependency order;
- all **62 queries** prepare and `EXPLAIN` with zero failures — so every column reference, join
  and `ON CONFLICT` target resolves;
- `selectReadable` plans as `SEARCH item USING INDEX item_reader`, i.e. the reader's index is
  actually used rather than merely present;
- behavioural checks passed: `upsertItemFromServer` changes `visibility` while leaving the
  device-local `last_surfaced_at` intact, and `enqueueChange` coalesces three hides on one field
  to a single outbox row while leaving two creates alone and refusing a stale out-of-order delta.

One real bug was found and fixed this way: `outbox_one_per_field` was originally a *partial*
unique index, and SQLite rejects an `ON CONFLICT` target that does not repeat the partial index's
`WHERE`. It is now a plain unique index, which works because SQLite treats NULLs as distinct, so
the NULL-field rows (creates, removals, events) still never collide.

What this does **not** verify: SQLDelight's own type checking and code generation. Run
`./gradlew :shared:generateCommonMainVaultDatabaseInterface` after applying the block above.
