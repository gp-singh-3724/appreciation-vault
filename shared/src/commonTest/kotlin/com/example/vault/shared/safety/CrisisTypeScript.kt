package com.example.vault.shared.safety

/**
 * Emits `web/src/lib/safety/crisis-directory.generated.ts` from [CrisisDirectory].
 *
 * ── WHY AN EMITTER AND NOT A SECOND LIST ──
 *
 * The web vault is the only vault an iPhone recipient has, so it needs the same numbers. A
 * hand-written TypeScript copy of them would be a fork, and a fork of this list rots in exactly
 * the way the file's own header warns about: one side gets the quarterly re-check and the other
 * keeps dialling a number that was retired two years ago. So the Kotlin is the only hand-edited
 * copy and the TypeScript is generated from it, the way the JSON under `shared/design` is the only
 * hand-edited design artefact and `Tokens.kt` and `tokens.generated.css` are generated from it.
 *
 * ── WHY THIS LIVES IN A TEST SOURCE SET ──
 *
 * The design tokens are emitted by a Gradle task in `build-logic`, and that is where this
 * belongs in the end: one `generateCrisisDirectory`, hung off `check` like `checkTokens`. It is
 * here instead because `build-logic` is outside the write boundary of the change that moved the
 * directory, and the important half is not which process runs the emitter but that **a failing
 * build, not a human's memory, is what notices the two sides disagreeing** — which
 * `CrisisDirectoryEmitTest` provides either way. It also means the emitter cannot end up in the
 * APK.
 *
 * ── WHAT IS EMITTED, AND WHAT IS NOT ──
 *
 * Only rows that may be shown: a withheld row's number never reaches a browser payload, not even
 * unrendered. The withheld **ids** are emitted, because they carry nothing dangerous and a test
 * on the web side uses them to prove the two files are describing the same directory.
 *
 * The verification records are not emitted either. They are a maintainer's evidence, not the
 * recipient's business, and `RELEASE.md` §1 reads them in the Kotlin where they are authored.
 */
internal object CrisisTypeScript {

    const val TARGET: String = "web/src/lib/safety/crisis-directory.generated.ts"

    private const val SOURCE: String =
        "shared/src/commonMain/kotlin/com/example/vault/shared/safety/CrisisDirectory.kt"

    /** The env var that turns [CrisisDirectoryEmitTest] from a check into a write. */
    const val WRITE_ENV: String = "AV_CRISIS_EMIT"

    fun emit(): String = buildString {
        appendLine("/* GENERATED FILE - DO NOT EDIT.")
        appendLine(" *")
        appendLine(" * Source of truth: $SOURCE")
        appendLine(" * Regenerate:      $WRITE_ENV=1 ./gradlew :shared:allTests")
        appendLine(" * Verify:          ./gradlew :shared:allTests   (CrisisDirectoryEmitTest)")
        appendLine(" *")
        appendLine(" * These are crisis helplines. Every claim in here — the number, the hours, the")
        appendLine(" * keyword — was read off the organisation's own page on a recorded date, and the")
        appendLine(" * dates and pages live on the Kotlin rows, with the release gate in")
        appendLine(" * docs/RELEASE.md §1. Rows nobody could verify are withheld at the source and are")
        appendLine(" * not in this file at all; their ids are listed at the bottom so the web tests can")
        appendLine(" * prove the two sides describe the same directory.")
        appendLine(" *")
        appendLine(" * A hand edit here is reverted by the next regeneration and fails the build until")
        appendLine(" * then. Edit the Kotlin.")
        appendLine(" */")
        appendLine()
        appendLine("/** The regions this directory has a list for, in authored order. */")
        append("export type CrisisRegionId =")
        CrisisDirectory.regions().forEach { region ->
            appendLine()
            append("\t| ${quote(region.name)}")
        }
        appendLine(";")
        appendLine()
        appendLine("/** ISO-3166 alpha-2, or null for the worldwide list. */")
        appendLine("export type CrisisRegionCountry = string | null;")
        appendLine()
        appendLine(
            """
            |/**
            | * How to reach a resource. One arm is set, never two.
            | *
            | * `phone` is handed to the dialer by a `tel:` link and the person presses call; `sms`
            | * prefills the keyword and the person presses send; `web` opens in a new tab and never
            | * in an embedded frame. There is deliberately no email arm.
            | */
            """.trimMargin(),
        )
        appendLine("export type CrisisContact =")
        appendLine("\t| { readonly kind: 'phone'; readonly number: string }")
        appendLine("\t| { readonly kind: 'sms'; readonly number: string; readonly keyword: string }")
        appendLine("\t| { readonly kind: 'web'; readonly url: string };")
        appendLine()
        appendLine(
            """
            |/**
            | * One place to reach. No severity, no priority, no icon and no colour: every row renders
            | * identically, in the authored order.
            | */
            """.trimMargin(),
        )
        appendLine("export interface CrisisResource {")
        appendLine("\t/** Stable, for tests and the quarterly re-verification pass. Never shown. */")
        appendLine("\treadonly id: string;")
        appendLine("\treadonly name: string;")
        appendLine("\treadonly description: string;")
        appendLine("\t/** Hours as a caller experiences them, not as a press release states them. */")
        appendLine("\treadonly availability: string;")
        appendLine("\treadonly contact: CrisisContact;")
        appendLine("}")
        appendLine()
        appendLine("export interface CrisisRegionListing {")
        appendLine("\treadonly region: CrisisRegionId;")
        appendLine("\treadonly country: CrisisRegionCountry;")
        appendLine("\t/** The worldwide directories are already appended, to every region. */")
        appendLine("\treadonly resources: readonly CrisisResource[];")
        appendLine("\t/** Rendered as one quiet closing sentence, never as a row and never first. */")
        appendLine("\treadonly emergencyNumber: string;")
        appendLine("}")
        appendLine()
        appendLine("export const CRISIS_REGIONS: readonly CrisisRegionId[] = [")
        CrisisDirectory.regions().forEach { appendLine("\t${quote(it.name)},") }
        appendLine("];")
        appendLine()
        appendLine("export const CRISIS_LISTINGS: Readonly<Record<CrisisRegionId, CrisisRegionListing>> = {")
        CrisisDirectory.regions().forEach { region ->
            val listing = CrisisDirectory.listingFor(region)
            appendLine("\t${region.name}: {")
            appendLine("\t\tregion: ${quote(region.name)},")
            appendLine("\t\tcountry: ${region.isoCountry?.let { quote(it) } ?: "null"},")
            appendLine("\t\temergencyNumber: ${quote(listing.emergencyNumber)},")
            appendLine("\t\tresources: [")
            listing.resources.forEach { resource ->
                appendLine("\t\t\t{")
                appendLine("\t\t\t\tid: ${quote(resource.id)},")
                appendLine("\t\t\t\tname: ${quote(resource.name)},")
                appendLine("\t\t\t\tdescription: ${quote(resource.description)},")
                appendLine("\t\t\t\tavailability: ${quote(resource.availability)},")
                appendLine("\t\t\t\tcontact: ${contact(resource.contact)}")
                appendLine("\t\t\t},")
            }
            appendLine("\t\t]")
            appendLine("\t},")
        }
        appendLine("};")
        appendLine()
        appendLine(
            """
            |/**
            | * IANA time zone to region. The web vault has no SIM to ask and asks for no location
            | * permission, reads no country header and does no IP lookup, so the clock is the signal —
            | * see CrisisRegion.forTimeZone in the Kotlin for the argument. Not exhaustive on purpose:
            | * an unlisted zone falls to INTERNATIONAL, which is a real list of worldwide directories.
            | */
            """.trimMargin(),
        )
        appendLine("export const CRISIS_TIME_ZONES: Readonly<Record<string, CrisisRegionId>> = {")
        CrisisRegion.zones.forEach { (zone, region) ->
            appendLine("\t${quote(zone)}: ${quote(region.name)},")
        }
        appendLine("};")
        appendLine()
        appendLine("/** Tried before the exact map. `Australia/…` is a dozen zones and one country. */")
        appendLine(
            "export const CRISIS_TIME_ZONE_PREFIXES: readonly (readonly [string, CrisisRegionId])[] = [",
        )
        CrisisRegion.zonePrefixes.forEach { (prefix, region) ->
            appendLine("\t[${quote(prefix)}, ${quote(region.name)}],")
        }
        appendLine("];")
        appendLine()
        appendLine(
            """
            |/**
            | * In the Kotlin, on no screen: nobody has been able to read these rows' claims off the
            | * organisation's own page. Ids only — the numbers are not in this file. A web test asserts
            | * this list and the shipped ids together account for every row in the Kotlin.
            | */
            """.trimMargin(),
        )
        appendLine("export const CRISIS_WITHHELD_IDS: readonly string[] = [")
        CrisisDirectory.withheldIds().forEach { appendLine("\t${quote(it)},") }
        appendLine("];")
    }

    private fun contact(contact: CrisisContact): String = when (contact) {
        is CrisisContact.Phone -> "{ kind: 'phone', number: ${quote(contact.number)} }"
        is CrisisContact.Sms ->
            "{ kind: 'sms', number: ${quote(contact.number)}, keyword: ${quote(contact.keyword)} }"
        is CrisisContact.Web -> "{ kind: 'web', url: ${quote(contact.url)} }"
    }

    /** Single-quoted, the way the rest of the web source is written. */
    private fun quote(value: String): String {
        val escaped = value.replace("\\", "\\\\").replace("'", "\\'")
        return "'$escaped'"
    }
}
