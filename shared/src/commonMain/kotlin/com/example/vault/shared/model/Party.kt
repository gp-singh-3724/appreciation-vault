package com.example.vault.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A person. **May exist with no account** — a contributor who never signed up is still a Person,
 * and the growth loop depends on that being true (`TECH.md` §8).
 */
@Serializable
data class Person(
    @SerialName("id") val id: PersonId,
    @SerialName("display_name") val displayName: String,

    /**
     * Required. The reveal scheduler fires in the recipient's local time, and a birthday reveal
     * that lands on the wrong day is unrecoverable (`TECH.md` §3.1, §7.1).
     */
    @SerialName("timezone") val timezone: TimeZoneId,

    @SerialName("locale") val locale: LanguageTag = LanguageTag.EN,

    /** False for a contributor who wrote and left. Not a state, just a fact about them. */
    @SerialName("has_account") val hasAccount: Boolean = false,
)

/**
 * Vault-level surfacing preferences. Per-channel detail lives on [SurfacingRule]; this is the
 * master switch and the zone every local-time decision is made in.
 */
@Serializable
data class SurfacingPrefs(
    /** Off by default. Nothing is ever surfaced unprompted until the owner asks for it. */
    @SerialName("unprompted_enabled") val unpromptedEnabled: Boolean = false,

    /**
     * Whether the owner's own material may appear unprompted at all. Even when true it is
     * strictly outranked by others' words (`FEATURES.md` §1.1).
     */
    @SerialName("include_own_material") val includeOwnMaterial: Boolean = true,

    /** The zone all quiet-hours and blackout maths is done in. Defaults to the owner's. */
    @SerialName("timezone") val timezone: TimeZoneId = TimeZoneId.UTC,
) {
    companion object {
        val DEFAULT: SurfacingPrefs = SurfacingPrefs()
    }
}

/**
 * The tenant. Also the sync clock: `change_clock` is allocated under this row's lock, which is
 * what makes `updated_at` strictly commit-ordered (`TECH.md` §5.1).
 */
@Serializable
data class Vault(
    @SerialName("id") val id: VaultId,
    @SerialName("owner_person_id") val ownerPersonId: PersonId,
    @SerialName("surfacing_prefs") val surfacingPrefs: SurfacingPrefs = SurfacingPrefs.DEFAULT,

    /** The monotonic stamp source. Every `updated_at` in this vault came from here. */
    @SerialName("change_clock") val changeClock: Timestamp = Timestamp.EPOCH,

    /**
     * Bumping this forces every client to drop its cache and resync from scratch. A client whose
     * stored cursor names an older epoch must not try to continue from it.
     */
    @SerialName("sync_epoch") val syncEpoch: Long = 1L,

    /**
     * Tombstones older than this have been purged server-side. A client that has been offline
     * since before this instant cannot trust an incremental pull and must full-resync.
     */
    @SerialName("purged_before") val purgedBefore: Timestamp? = null,

    /**
     * This row's own stamp, allocated from [changeClock] like every other `updated_at` in the
     * vault. It exists so the vault row travels the delta stream as a row like any other: it is
     * the cursor key for a surfacing-prefs change, and it is the eighth bind of `upsertVault` in
     * `Vault.sq`. Without it, the owner turning unprompted surfacing on — or correcting the
     * timezone every quiet-hours and blackout decision is made in — is a change no second device
     * could ever learn.
     */
    @SerialName("updated_at") val updatedAt: Timestamp = Timestamp.EPOCH,
)

/**
 * A person's standing with a vault.
 *
 * `blocked` lives here and only here. It was in `kind` as well in the first draft — two columns
 * that can disagree about the most safety-critical fact in the model (`FEATURES.md` §3.1).
 */
@Serializable
data class Relationship(
    @SerialName("vault_id") val vaultId: VaultId,
    @SerialName("person_id") val personId: PersonId,
    @SerialName("kind") val kind: RelationshipKind,
    @SerialName("state") val state: RelationshipState = RelationshipState.ACTIVE,

    /** Empty in v1. The trusted circle fills this at Stage 2 (`FEATURES.md` §4.7). */
    @SerialName("permissions") val permissions: Set<RelationshipPermission> = emptySet(),

    /**
     * Per-person override for unprompted surfacing. This is the bereavement and estrangement
     * control: a late parent's words are either the best thing in the app or an ambush on a
     * train, and the difference is entirely whether the owner chose it (`TECH.md` §6).
     */
    @SerialName("surfaceable_unprompted_default") val surfaceableUnpromptedDefault: Boolean = true,

    @SerialName("updated_at") val updatedAt: Timestamp = Timestamp.EPOCH,
) {
    /** Blocked people never surface, are never printed, and are never counted anywhere. */
    val isBlocked: Boolean get() = state == RelationshipState.BLOCKED
}
