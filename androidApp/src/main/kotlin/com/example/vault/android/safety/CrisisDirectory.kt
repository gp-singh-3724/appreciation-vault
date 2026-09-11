package com.example.vault.android.safety

/*
 * =============================================================================================
 *  THE NUMBERS HAVE MOVED. THEY ARE NOT HERE ANY MORE.
 *
 *      shared/src/commonMain/kotlin/com/example/vault/shared/safety/CrisisDirectory.kt
 *
 *  That file is the only hand-edited copy, and it carries the verification rules, the dates, the
 *  pages each claim was read off, and the record of which rows are still withheld. The web vault
 *  reads the same list through `web/src/lib/safety/crisis-directory.generated.ts`, which is
 *  emitted from it and checked against it by `CrisisDirectoryEmitTest` on every `check` — so
 *  there is one list, one verification pass and one quarterly diff rather than two that drift.
 *
 *  `docs/RELEASE.md` §1 is the release gate. `docs/review/STUDY-IMPROVEMENTS.md` items 1 and 2
 *  are why.
 *
 *  ── WHAT THIS FILE IS NOW ──
 *
 *  The Android-side names for the shared types, so that every existing
 *  `com.example.vault.android.safety.Crisis…` import keeps resolving and the move is not a
 *  rewrite of the UI layer. Nothing is declared here: these are aliases, and adding a resource
 *  or a field to them is impossible by construction, which is the point.
 *
 *  Kotlin will not let a type alias qualify a nested classifier (`CrisisContact.Phone`), so the
 *  files in this package that build intents import the shared types directly. New Android code
 *  should do the same and let this file wither.
 * =============================================================================================
 */

typealias CrisisContact = com.example.vault.shared.safety.CrisisContact

typealias CrisisResource = com.example.vault.shared.safety.CrisisResource

typealias CrisisVerification = com.example.vault.shared.safety.CrisisVerification

typealias CrisisRegionListing = com.example.vault.shared.safety.CrisisRegionListing

typealias CrisisRegion = com.example.vault.shared.safety.CrisisRegion

typealias CrisisDirectory = com.example.vault.shared.safety.CrisisDirectory
