package com.example.vault.android.data

import com.example.vault.shared.model.PersonId

/**
 * Rows this device made up, and the one rule that keeps them off the wire.
 *
 * ## Why a device ever mints a row the server has not heard of
 *
 * The owner types a name into "Who wrote it" when they keep somebody else's message. `FEATURES.md`
 * §3 is explicit that such a person is a real object — *"may exist with no account — a contributor
 * who never signed up is still a Person"* — and the local schema agrees: `person` has no
 * `auth_user_id` at all, and `denormaliseAuthors` resolves `item.author_display_name` from it.
 * Without a `person` row the typed name has nowhere to live, and the reader renders somebody
 * else's words with no attribution at all.
 *
 * The **server** cannot hold that row today. `0002_rls.sql`'s `person_insert_self` policy is
 * `with check (auth_user_id = auth.uid())`, so the only person an owner may insert is themself; an
 * accountless contributor reaches `public.person` exclusively through `submit_contribution`, which
 * is the web contributor path and takes a link secret the owner has no business holding. There is
 * no owner-facing endpoint that creates one, so there is no id to ask the server for.
 *
 * ## The rule
 *
 * A locally minted person id carries [PREFIX]. `public.item.author_person_id` is
 * `references public.person (id) on delete restrict`, so sending one would be a foreign-key
 * violation — a `400`, which `SupabasePush.classify` reads as `INVALID`, which **drops the create
 * op entirely**. The owner's item would then exist on this phone and nowhere else, silently, which
 * is the exact failure this whole pass is about. So [isLocal] is checked at the one place a person
 * id leaves the device (`SupabasePush.createItem`) and the field is omitted there:
 * `author_person_id` is nullable server-side and no constraint ties it to `authored_by_owner`, so
 * the item lands with the same shape it had before local contributors existed.
 *
 * The prefix — rather than a side table of "ids that are ours" — is the same choice
 * [com.example.vault.android.data.media.MediaIngest] made for `r2_key`: a value that cannot be
 * mistaken for a server id in a database dump, and a rule a reader can check by looking at the
 * value instead of by joining somewhere else. A `PersonId` is a plain non-blank string
 * (`shared/model/Ids.kt`), so nothing rejects it locally.
 *
 * ## What is knowingly given up until an endpoint exists
 *
 * - The name is **on this device only**. A second device signed into the same vault pulls the item
 *   and shows it unattributed, which is what it shows today for every such item.
 * - A **full resync** (`SqlDelightLocalStore.clearVault`, on a `sync_epoch` bump or a purge
 *   horizon) drops the row, because a resync rebuilds the cache from a server that has never heard
 *   of her. The item survives; the name does not.
 *
 * Both are strictly better than discarding the name at the moment it is typed, and neither invents
 * an endpoint or forges an id to pretend otherwise.
 */
object LocalOnly {

    /** Not a UUID, on purpose. Nothing that reaches the server may start with this. */
    const val PREFIX: String = "local:"

    /** A person this device minted for a name the owner typed. Never known to the server. */
    fun isLocal(id: PersonId): Boolean = id.value.startsWith(PREFIX)

    /** A person this device minted for a name the owner typed. Never known to the server. */
    fun isLocalPersonId(id: String): Boolean = id.startsWith(PREFIX)

    /** Mints one. [uuid] is the ordinary generator; the prefix is what makes it recognisable. */
    fun personId(uuid: String): PersonId = PersonId(PREFIX + uuid)
}
