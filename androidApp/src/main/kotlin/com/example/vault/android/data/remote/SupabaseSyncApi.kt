package com.example.vault.android.data.remote

import com.example.vault.android.data.remote.Wire.long
import com.example.vault.android.data.remote.Wire.requireStamp
import com.example.vault.android.data.remote.Wire.requireStr
import com.example.vault.android.data.remote.Wire.stamp
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.MediaRef
import com.example.vault.shared.model.SurfacingRuleId
import com.example.vault.shared.model.SurfacingWeight
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.sync.PullPage
import com.example.vault.shared.sync.PullRequest
import com.example.vault.shared.sync.PushBatch
import com.example.vault.shared.sync.PushResult
import com.example.vault.shared.sync.SyncApi
import com.example.vault.shared.sync.SyncCursor
import com.example.vault.shared.sync.SyncCursorCodec
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The shared [SyncApi], over the real Postgres RPCs.
 *
 * ### The pull stream is never filtered on a mutable predicate
 *
 * `TECH.md` §5.2 cause 1, and the reason a hidden item comes back on another device if you get it
 * wrong: if the server pulled `WHERE visibility = 'normal'`, hiding an item would make it drop
 * *out* of the delta, and a device that never saw the change would never learn.
 *
 * So look at what [pull] sends: a vault id, an entity name, a cursor tuple and a limit. There is no
 * state parameter, no visibility parameter, no moderation parameter, and `public.sync_pull` has no
 * argument that could take one. Archived, hidden and rejected rows all flow. Filtering happens in
 * `Item.sq`'s read queries and nowhere else.
 *
 * ### Why one opaque cursor covers many entity streams
 *
 * `sync_pull` is per-entity, but every `updated_at` in a vault — across every table — is allocated
 * from that vault's `change_clock` under its row lock, so the stamps are **strictly ordered across
 * the whole vault**, not merely within a table (`TECH.md` §5.1). One `(updated_at, id)` watermark
 * is therefore a correct global position. Each entity is asked for its next `limit` rows after that
 * watermark, the results are merged in stamp order, the first `limit` are taken, and the cursor
 * advances to the last row actually taken. Every row below that point was returned by its own
 * stream, so the merge cannot open a gap.
 */
class SupabaseSyncApi(
    private val http: HttpClient,
    private val config: SupabaseConfig,
    private val tokens: AccessTokenProvider,
) : SyncApi {

    /**
     * True until the first [pull] of the current run has been served.
     *
     * "First page of this run" is a property of the RUN, not of the cursor: after the first
     * successful page the persisted cursor is non-null forever, so deriving it from `request.cursor
     * == null` would mean "first page ever installed" and the once-per-run fetches below would
     * happen exactly once in the device's lifetime. [beginRun] is what re-arms it, and it starts
     * armed so a freshly built api serves its first page as a run start.
     */
    private val firstPagePending = AtomicBoolean(true)

    /**
     * Marks the start of a sync run. Called by the driver before the pull loop.
     *
     * Cheap and idempotent: the only thing it costs is one `vault` row and one `sync_people` call
     * per run, which is what buys the owner's master switch, `include_own_material` and the
     * timezone every quiet-hours and blackout decision is evaluated in.
     */
    fun beginRun() {
        firstPagePending.set(true)
    }

    override suspend fun pull(request: PullRequest): PullPage {
        val vaultId = request.vaultId
        val firstPageOfRun = firstPagePending.getAndSet(false)

        val state = rpcObject("sync_state", buildJsonObject { put("p_vault_id", vaultId.value) })
        val epoch = state?.long("sync_epoch") ?: 1L
        val purgedBefore = state?.stamp("purged_before")

        val after = SyncCursorCodec.decode(request.cursor)

        // Every entity, unfiltered.
        val staged = ArrayList<StagedRow>()
        var anyStreamFull = false
        for (entity in ENTITIES) {
            val rows = pullEntity(vaultId, entity, after, request.limit)
            if (rows.size >= request.limit) anyStreamFull = true
            rows.forEach { row ->
                staged += StagedRow(
                    entity = entity,
                    updatedAt = row.requireStamp("updated_at"),
                    id = row.requireStr("id"),
                    row = row,
                )
            }
        }

        staged.sortWith(compareBy({ it.updatedAt.epochMillis }, { it.id }))
        val taken = staged.take(request.limit)
        val hasMore = anyStreamFull || staged.size > taken.size

        val nextCursor = taken.lastOrNull()
            ?.let { SyncCursor(epoch, it.updatedAt, it.id).encode() }
            ?: request.cursor

        return assemble(
            vaultId = vaultId,
            epoch = epoch,
            purgedBefore = purgedBefore,
            taken = taken,
            nextCursor = nextCursor,
            hasMore = hasMore,
            firstPageOfRun = firstPageOfRun,
        )
    }

    // -----------------------------------------------------------------------------------------
    // Pull internals
    // -----------------------------------------------------------------------------------------

    private data class StagedRow(
        val entity: String,
        val updatedAt: Timestamp,
        val id: String,
        val row: JsonObject,
    )

    private suspend fun pullEntity(
        vaultId: VaultId,
        entity: String,
        after: SyncCursor?,
        limit: Int,
    ): List<JsonObject> {
        val body = buildJsonObject {
            put("p_vault_id", vaultId.value)
            put("p_entity", entity)
            // Omitted on a first pull so the function's own '-infinity' / zero-uuid defaults apply.
            // Sending a sentinel we invented instead would be a second definition of "the
            // beginning", and the two would eventually disagree.
            if (after != null) {
                // PRECISION, and which way it is allowed to be wrong.
                //
                // Postgres `change_clock` is microsecond-precision; `Timestamp` is milliseconds,
                // so the stamp sent back is the true stamp TRUNCATED DOWN. That is the safe
                // direction and the only safe direction: the server predicate is
                // `(updated_at, id) > ($2, $3)`, so a cursor that is slightly EARLY re-delivers a
                // few rows this device already has — which the upserts absorb for free — while a
                // cursor that were rounded UP would step over rows in the truncated microsecond and
                // lose them permanently, which is the failure in TECH.md §5.1.
                //
                // The visible cost is at most one repeated page per run, and `SyncSession` already
                // recognises a cursor that fails to advance and stops rather than looping.
                put("p_after_updated_at", after.updatedAt.toIso8601())
                put("p_after_id", after.id)
            }
            put("p_limit", limit)
        }
        return rpcArray(entity = "sync_pull", body = body)
    }

    private suspend fun assemble(
        vaultId: VaultId,
        epoch: Long,
        purgedBefore: Timestamp?,
        taken: List<StagedRow>,
        nextCursor: String?,
        hasMore: Boolean,
        firstPageOfRun: Boolean,
    ): PullPage {
        val items = taken.filter { it.entity == ENTITY_ITEM }.map { Wire.item(it.row) }
        val tombstones = taken.filter { it.entity == ENTITY_TOMBSTONE }
            .mapNotNull { Wire.tombstone(it.row) }
        val media = taken.filter { it.entity == ENTITY_MEDIA }.map { Wire.media(it.row) }
        val relationships = taken.filter { it.entity == ENTITY_RELATIONSHIP }
            .map { Wire.relationship(it.row) }
        val collections = taken.filter { it.entity == ENTITY_COLLECTION }
            .map { Wire.collection(it.row) }

        // Weights are their own table, their own stream and their own stamps: editing a rule
        // re-stamps only the rule row, editing a weight re-stamps only the weight rows, and neither
        // page is guaranteed to carry the other. That matters more here than anywhere else, because
        // `Wire.rule` substitutes `SurfacingRule.DEFAULT_WEIGHTS` when it is handed an empty set and
        // `upsertSurfacingRule` writes whatever it is given straight into `weights_json`. A rule row
        // arriving alone — which is exactly what `SupabasePush.pushRuleField` causes on the very next
        // pull after the owner toggles a rule — would therefore silently reset that vault's
        // configured weighting to the defaults, and the owner's ranking would be unsyncable.
        //
        // So the COMPLETE weight set is re-fetched by rule id, the same way `mediaRefsFor` re-fetches
        // the complete media ref set, and a page carrying weight rows for a rule it did not carry
        // re-fetches that rule too, so a weight-only edit still lands. Both are key lookups on an
        // immutable column — rule 1 is about mutable predicates, and `rule_id` is not one.
        val ruleRowsInPage = taken.filter { it.entity == ENTITY_RULE }.map { it.row }
        val ruleIdsInPage = ruleRowsInPage.map { SurfacingRuleId(it.requireStr("id")) }.toSet()
        val ruleIdsFromWeights = taken.filter { it.entity == ENTITY_WEIGHT }
            .mapNotNull { Wire.weight(it.row)?.first }
            .toSet()
        val weightOnlyRuleIds = ruleIdsFromWeights - ruleIdsInPage
        val ruleIds = ruleIdsInPage + weightOnlyRuleIds

        val weights = if (ruleIds.isEmpty()) emptyMap() else weightsFor(ruleIds)
        val ruleRows = ruleRowsInPage +
            if (weightOnlyRuleIds.isEmpty()) emptyList() else fetchRules(weightOnlyRuleIds)
        val rules = ruleRows.map { row ->
            Wire.rule(row, weights[SurfacingRuleId(row.requireStr("id"))].orEmpty())
        }

        // The join rows are their own stream and carry their own stamp: adding a photo to an
        // existing item touches `item_media`, not `item`, so the item would not otherwise be in
        // this page. The union of "items in this page" and "items named by item_media rows in this
        // page" is what actually changed, and each of those gets its COMPLETE ordered ref set — a
        // partial set would make removing one photo look like removing all of them.
        val touchedByJoin = taken.filter { it.entity == ENTITY_ITEM_MEDIA }
            .map { Wire.itemMedia(it.row).first }
            .toSet()
        val itemIds = items.map { it.id }.toSet() + touchedByJoin
        val refs = if (itemIds.isEmpty()) emptyMap() else mediaRefsFor(itemIds)

        val itemsWithMedia = items.map { item ->
            refs[item.id]?.let { item.copy(media = it) } ?: item
        }
        // An item touched only by its join rows still has to be re-written locally, because
        // `upsertItem` is the only door `LocalWriter` has to the item_media table.
        val joinOnly = (touchedByJoin - items.map { it.id }.toSet())
        val rehydrated = if (joinOnly.isEmpty()) emptyList() else fetchItems(joinOnly).map { item ->
            refs[item.id]?.let { item.copy(media = it) } ?: item
        }

        // `person` is not vault-scoped and so carries no commit-ordered stamp; it is a small
        // full-refresh set rather than a cursor stream. A person edit re-stamps the relationship
        // rows that reference them, which is the signal to call this.
        val people = if (firstPageOfRun || relationships.isNotEmpty()) {
            rpcArray(
                "sync_people",
                buildJsonObject { put("p_vault_id", vaultId.value) },
            ).map { Wire.person(it) }
        } else {
            emptyList()
        }

        // The vault row has no `sync_pull` entity. It is fetched once per run because it carries
        // the surfacing master switch and the timezone every quiet-hours decision is made in.
        val vault = if (firstPageOfRun) fetchVault(vaultId) else null

        return PullPage(
            vaultId = vaultId,
            epoch = epoch,
            items = itemsWithMedia + rehydrated,
            tombstones = tombstones,
            people = people,
            relationships = relationships,
            collections = collections,
            media = media,
            surfacingRules = rules,
            vault = vault,
            nextCursor = nextCursor,
            hasMore = hasMore,
            purgedBefore = purgedBefore,
        )
    }

    /**
     * The complete ordered ref set for a bounded id list.
     *
     * This is a **key lookup**, not a stream filter: it runs after the unfiltered delta has already
     * decided which items are in the page, and it asks for join rows by item id — a fact that never
     * changes for a given item. Rule 1 is about mutable predicates, and `item_id` is not one.
     */
    private suspend fun mediaRefsFor(ids: Set<ItemId>): Map<ItemId, List<MediaRef>> {
        val rows = restSelect(
            table = "item_media",
            query = "select=item_id,media_id,ordinal&item_id=in.(${ids.joinToString(",") { it.value }})",
        )
        val out = HashMap<ItemId, MutableList<MediaRef>>()
        rows.forEach { row ->
            val (itemId, ref) = Wire.itemMedia(row)
            out.getOrPut(itemId) { mutableListOf() } += ref
        }
        return out.mapValues { (_, refs) -> refs.sortedBy { it.ordinal } }
    }

    /**
     * The complete weight set for a bounded rule-id list.
     *
     * A key lookup, like [mediaRefsFor]: `surfacing_weight.rule_id` is a fact about the row that
     * never changes, so asking for it does not filter the delta stream.
     */
    private suspend fun weightsFor(
        ids: Set<SurfacingRuleId>,
    ): Map<SurfacingRuleId, List<SurfacingWeight>> {
        val rows = restSelect(
            table = "surfacing_weight",
            query = "select=rule_id,authored_by_owner,type,weight" +
                "&rule_id=in.(${ids.joinToString(",") { it.value }})",
        )
        val out = HashMap<SurfacingRuleId, MutableList<SurfacingWeight>>()
        rows.forEach { row ->
            Wire.weight(row)?.let { (ruleId, weight) ->
                out.getOrPut(ruleId) { mutableListOf() } += weight
            }
        }
        return out
    }

    /** The rule rows named by weight rows that arrived without their rule. */
    private suspend fun fetchRules(ids: Set<SurfacingRuleId>): List<JsonObject> =
        restSelect(
            table = "surfacing_rule",
            query = "select=*&id=in.(${ids.joinToString(",") { it.value }})",
        )

    private suspend fun fetchItems(ids: Set<ItemId>): List<com.example.vault.shared.model.Item> =
        restSelect(
            table = "item",
            query = "select=*&id=in.(${ids.joinToString(",") { it.value }})",
        ).map { Wire.item(it) }

    private suspend fun fetchVault(vaultId: VaultId): com.example.vault.shared.model.Vault? =
        restSelect("vault", "select=*&id=eq.${vaultId.value}").firstOrNull()?.let { Wire.vault(it) }

    // -----------------------------------------------------------------------------------------
    // Push
    // -----------------------------------------------------------------------------------------

    private val pusher = SupabasePush(http, config, tokens)

    override suspend fun push(batch: PushBatch): PushResult = pusher.push(batch)

    // -----------------------------------------------------------------------------------------
    // Transport
    // -----------------------------------------------------------------------------------------

    private suspend fun rpcArray(entity: String, body: JsonObject): List<JsonObject> {
        val response = callRpc(entity, body)
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) throw SupabaseException(response.status, text)
        val element = Wire.json.parseToJsonElement(text)
        return (element as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
    }

    private suspend fun rpcObject(entity: String, body: JsonObject): JsonObject? {
        val response = callRpc(entity, body)
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) throw SupabaseException(response.status, text)
        return Wire.json.parseToJsonElement(text) as? JsonObject
    }

    private suspend fun callRpc(name: String, body: JsonObject): HttpResponse =
        http.post("${config.rpcUrl}/$name") {
            authorise(config, tokens.accessToken())
            contentType(ContentType.Application.Json)
            setBody(Wire.json.encodeToString(JsonObject.serializer(), body))
        }

    private suspend fun restSelect(table: String, query: String): List<JsonObject> {
        val response = http.get("${config.restUrl}/$table?$query") {
            authorise(config, tokens.accessToken())
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) throw SupabaseException(response.status, text)
        return (Wire.json.parseToJsonElement(text) as? JsonArray)
            ?.filterIsInstance<JsonObject>()
            .orEmpty()
    }

    companion object {
        const val ENTITY_ITEM = "item"
        const val ENTITY_TOMBSTONE = "tombstone"
        const val ENTITY_MEDIA = "media_object"
        const val ENTITY_ITEM_MEDIA = "item_media"
        const val ENTITY_RELATIONSHIP = "relationship"
        const val ENTITY_RULE = "surfacing_rule"
        const val ENTITY_WEIGHT = "surfacing_weight"
        const val ENTITY_COLLECTION = "collection"

        /**
         * Ordered so referenced rows are staged before the rows that point at them. Order does not
         * affect correctness — the whole page commits in one transaction — but it keeps a reader
         * mid-migration from seeing a dangling media reference.
         *
         * `surfacing_event` is deliberately absent: it is this device's own telemetry and pulling
         * it back would be a round trip for something already known.
         */
        val ENTITIES: List<String> = listOf(
            ENTITY_RELATIONSHIP,
            ENTITY_COLLECTION,
            ENTITY_MEDIA,
            ENTITY_ITEM_MEDIA,
            ENTITY_RULE,
            ENTITY_WEIGHT,
            ENTITY_ITEM,
            ENTITY_TOMBSTONE,
        )
    }
}

/** A non-2xx from PostgREST, with the body kept for classification — never for logging. */
class SupabaseException(
    val status: HttpStatusCode,
    val body: String,
) : RuntimeException("supabase " + status.value)
