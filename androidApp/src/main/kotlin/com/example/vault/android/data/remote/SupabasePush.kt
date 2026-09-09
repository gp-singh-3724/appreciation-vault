package com.example.vault.android.data.remote

import com.example.vault.android.data.LocalOnly
import com.example.vault.shared.model.ClientEventId
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.SurfacingEvent
import com.example.vault.shared.sync.DeltaTarget
import com.example.vault.shared.sync.DeltaValue
import com.example.vault.shared.sync.FieldDelta
import com.example.vault.shared.sync.MutableField
import com.example.vault.shared.sync.PushBatch
import com.example.vault.shared.sync.PushOp
import com.example.vault.shared.sync.PushRejection
import com.example.vault.shared.sync.PushResult
import com.example.vault.shared.sync.RejectedOp
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.builtins.ListSerializer
import java.io.IOException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Sending the outbox.
 *
 * ### Field deltas, never whole rows
 *
 * `TECH.md` §5.2 rule 2. `push_item_fields(p_item_id, p_fields)` writes only the keys actually
 * present in `p_fields`, and only five keys exist on it — `moderation_state` and `revealed_at` are
 * not among them and are not in the UPDATE grant either, because the first belongs to the organizer
 * and the second to the clock. So a device that has been offline for a week cannot push
 * `visibility='normal'` as part of a row and revert a hide made elsewhere: the request carries one
 * key, and it is the key the owner actually changed.
 *
 * Each op is sent on its own so a rejection settles exactly one row. Batching them into a single
 * statement would make one `NOT_FOUND` fail the batch, and the outbox would then retry the whole
 * thing forever behind the dead op.
 *
 * ### Nothing here writes to the local cache
 *
 * The local row already carries the owner's intent — it was written in the same transaction as the
 * outbox entry — and the authoritative value comes back on the next pull. That ordering is what
 * keeps a rejected push from leaving a phantom state on the device.
 */
class SupabasePush(
    private val http: HttpClient,
    private val config: SupabaseConfig,
    private val tokens: AccessTokenProvider,
) {

    suspend fun push(batch: PushBatch): PushResult {
        val accepted = ArrayList<ClientEventId>()
        val rejected = ArrayList<RejectedOp>()

        for (op in batch.ops) {
            when (val outcome = send(op)) {
                null -> accepted += op.clientEventId
                else -> rejected += RejectedOp(op.clientEventId, outcome)
            }
        }
        return PushResult(accepted, rejected)
    }

    /** Null means accepted. */
    private suspend fun send(op: PushOp): PushRejection? = try {
        when (op) {
            is PushOp.Create -> classify(createItem(op.item))
            is PushOp.Remove -> classify(
                rpc("delete_own_item", buildJsonObject { put("p_item_id", op.itemId.value) }),
            )
            is PushOp.Event -> classify(recordEvent(op.event))
            is PushOp.Change -> sendChange(op.delta)
        }
    } catch (_: IOException) {
        // No network, a dropped socket, a captive portal. Transient by definition: keep the op.
        PushRejection.RETRY_LATER
    }

    // -----------------------------------------------------------------------------------------

    private suspend fun sendChange(delta: FieldDelta): PushRejection? = when (delta.field) {
        MutableField.ITEM_VISIBILITY,
        MutableField.ITEM_CONSENT_SURFACEABLE_UNPROMPTED,
        MutableField.ITEM_CONSENT_PRINTABLE,
        MutableField.ITEM_EVENT_DATE,
        MutableField.ITEM_EVENT_DATE_PRECISION,
        -> classify(pushItemField(delta))

        MutableField.RELATIONSHIP_STATE -> classify(pushRelationshipState(delta))

        MutableField.RELATIONSHIP_SURFACEABLE_UNPROMPTED_DEFAULT -> {
            val value = (delta.value as? DeltaValue.OfBoolean)?.value
            val personId = (delta.target as? DeltaTarget.OfRelationship)?.id
            if (value == null || personId == null) {
                PushRejection.INVALID
            } else {
                classify(
                    patch(
                        "relationship",
                        "vault_id=eq.${delta.vaultId.value}&person_id=eq.${personId.value}",
                        buildJsonObject { put("surfaceable_unprompted_default", value) },
                    ),
                )
            }
        }

        MutableField.RULE_ENABLED,
        MutableField.RULE_QUIET_HOURS,
        MutableField.RULE_BLACKOUT_DATES,
        MutableField.RULE_FILTER,
        -> classify(pushRuleField(delta))

        MutableField.VAULT_SURFACING_PREFS -> {
            val prefs = (delta.value as? DeltaValue.OfSurfacingPrefs)?.value
            if (prefs == null) {
                PushRejection.INVALID
            } else {
                classify(
                    patch(
                        "vault",
                        "id=eq.${delta.vaultId.value}",
                        buildJsonObject {
                            putJsonObject("surfacing_prefs") {
                                put("unprompted_enabled", prefs.unpromptedEnabled)
                                put("include_own_material", prefs.includeOwnMaterial)
                                put("timezone", prefs.timezone.value)
                            }
                        },
                    ),
                )
            }
        }

        // `min_gap_hours` is DEVICE-LOCAL: "when did *this* phone last show this" is not a fact any
        // other device can answer, so there is no server column and no endpoint. Reaching here is a
        // client bug, and INVALID is the right answer — it drops the op rather than letting it
        // retry forever and wedge every later op behind it in the ordered drain.
        MutableField.RULE_MIN_GAP_HOURS -> PushRejection.INVALID

        // Weights are one row per (rule_id, authored_by_owner, type) server-side and the grant is
        // `update (weight)` per row; a whole-list delta has no single request that expresses it.
        // Dropped rather than retried, for the same wedging reason. The vault app has no screen
        // that writes these; the web settings surface is where they belong.
        MutableField.RULE_WEIGHTS -> PushRejection.INVALID
    }

    private suspend fun pushItemField(delta: FieldDelta): HttpResponse {
        val itemId = (delta.target as DeltaTarget.OfItem).id
        val fields = buildJsonObject {
            when (delta.field) {
                MutableField.ITEM_VISIBILITY ->
                    put("visibility", (delta.value as DeltaValue.OfVisibility).value.wireName)

                MutableField.ITEM_CONSENT_SURFACEABLE_UNPROMPTED -> put(
                    "consent_surfaceable_unprompted",
                    (delta.value as DeltaValue.OfBoolean).value,
                )

                MutableField.ITEM_CONSENT_PRINTABLE ->
                    put("consent_printable", (delta.value as DeltaValue.OfBoolean).value)

                MutableField.ITEM_EVENT_DATE -> {
                    val date = (delta.value as DeltaValue.OfDate).value
                    if (date == null) {
                        put("event_date", JsonNull)
                    } else {
                        put("event_date", date.toIso8601())
                    }
                }

                MutableField.ITEM_EVENT_DATE_PRECISION -> put(
                    "event_date_precision",
                    (delta.value as DeltaValue.OfDatePrecision).value.wireName,
                )

                else -> Unit
            }
        }
        return rpc(
            "push_item_fields",
            buildJsonObject {
                put("p_item_id", itemId.value)
                put("p_fields", fields)
            },
        )
    }

    /**
     * Blocking goes through `block_contributor`, not through a PATCH.
     *
     * The function does three things a column write cannot: it sets `blocked_at` (there is a
     * constraint tying it to the state), it removes the person's items through `app.remove_item`
     * so real tombstones are issued, and it does both under the same vault lock so the tombstones
     * and the state change land in one commit-ordered window. `FEATURES.md` §4.6 is one action, not
     * two, and half of it landing is the failure that matters.
     *
     * Unblocking is a plain state change and has no such machinery, so it is the PATCH.
     */
    private suspend fun pushRelationshipState(delta: FieldDelta): HttpResponse {
        val personId = (delta.target as DeltaTarget.OfRelationship).id
        val state = (delta.value as DeltaValue.OfRelationshipState).value
        return if (state == RelationshipState.BLOCKED) {
            rpc(
                "block_contributor",
                buildJsonObject {
                    put("p_vault_id", delta.vaultId.value)
                    put("p_person_id", personId.value)
                    put("p_remove_items", true)
                },
            )
        } else {
            patch(
                "relationship",
                "vault_id=eq.${delta.vaultId.value}&person_id=eq.${personId.value}",
                buildJsonObject { put("state", state.wireName) },
            )
        }
    }

    private suspend fun pushRuleField(delta: FieldDelta): HttpResponse {
        val ruleId = (delta.target as DeltaTarget.OfRule).id
        val body = buildJsonObject {
            when (val value = delta.value) {
                is DeltaValue.OfBoolean -> put("enabled", value.value)

                is DeltaValue.OfQuietHours -> {
                    val hours = value.value
                    if (hours == null) {
                        put("quiet_hours_start", JsonNull)
                        put("quiet_hours_end", JsonNull)
                    } else {
                        put("quiet_hours_start", hours.start.toIso8601())
                        put("quiet_hours_end", hours.end.toIso8601())
                    }
                }

                is DeltaValue.OfBlackoutDates -> put(
                    "blackout_dates",
                    Wire.json.encodeToJsonElement(
                        ListSerializer(com.example.vault.shared.model.BlackoutDate.serializer()),
                        value.value,
                    ),
                )

                is DeltaValue.OfFilter -> put(
                    "filter",
                    Wire.json.encodeToJsonElement(
                        com.example.vault.shared.model.SurfacingFilter.serializer(),
                        value.value,
                    ),
                )

                else -> Unit
            }
        }
        return patch("surfacing_rule", "id=eq.${ruleId.value}", body)
    }

    /**
     * The owner's own material.
     *
     * A granted `INSERT` on `public.item`, not an RPC: `submit_contribution` is the *contributor*
     * path and takes a link secret, which the owner has no business holding for their own vault.
     * The insert names only columns in the `authenticated` grant — `updated_at` is absent, because
     * only `app.stamp()` may write a cursor stamp and a client that could forge one would strand
     * itself.
     *
     * `Prefer: resolution=ignore-duplicates` makes a replayed create idempotent on `id`, which is
     * what lets a create sit in the outbox across a crash without becoming two items.
     *
     * ### `author_person_id` is dropped when it names a person only this device knows
     *
     * `VaultRepository.localContributorNamed` mints a `person` row for a name the owner typed into
     * "Who wrote it", because `0002_rls.sql`'s `person_insert_self` policy means the owner cannot
     * create that person server-side and there is no owner-facing endpoint that would
     * (see [LocalOnly]). `public.item.author_person_id` is
     * `references public.person (id) on delete restrict`, so sending such an id is a foreign-key
     * violation — a `400`, which [classify] reads as `INVALID`, which **drops the create**. The
     * owner's item would then live on one phone and nowhere else, which is precisely the class of
     * silent loss this path exists to avoid. The column is nullable and no constraint ties it to
     * `authored_by_owner`, so omitting it sends exactly the row this build sent before local
     * contributors existed, and the name stays where it can be read: on this device.
     */
    private suspend fun createItem(item: Item): HttpResponse =
        http.post("${config.restUrl}/item") {
            authorise(config, tokens.accessToken())
            contentType(ContentType.Application.Json)
            header("Prefer", "return=minimal,resolution=ignore-duplicates")
            setBody(
                Wire.json.encodeToString(
                    JsonObject.serializer(),
                    buildJsonObject {
                        put("id", item.id.value)
                        put("vault_id", item.vaultId.value)
                        put("type", item.type.wireName)
                        item.authorPersonId
                            ?.takeUnless { LocalOnly.isLocal(it) }
                            ?.let { put("author_person_id", it.value) }
                        put("authored_by_owner", item.authoredByOwner)
                        put("provenance", item.provenance.wireName)
                        item.body?.let { body ->
                            putJsonObject("body") {
                                put("what_happened", body.whatHappened)
                                put("why_it_mattered", body.whyItMattered)
                            }
                        }
                        put("body_lang", item.bodyLang.value)
                        put("prompt_id", item.promptId.value)
                        put("prompt_version", item.promptVersion)
                        item.eventDate?.let { put("event_date", it.toIso8601()) }
                        put("event_date_precision", item.eventDatePrecision.wireName)
                        put("consent_surfaceable_unprompted", item.consent.surfaceableUnprompted)
                        put("consent_printable", item.consent.printable)
                        put("consent_author_revocable", item.consent.authorRevocable)
                    },
                ),
            )
        }

    /**
     * Telemetry. Item ids and an outcome — there is no column on `surfacing_event` that could hold
     * a body, not even a truncated preview, and there never will be (`FEATURES.md` §3).
     */
    private suspend fun recordEvent(event: SurfacingEvent): HttpResponse =
        http.post("${config.restUrl}/surfacing_event") {
            authorise(config, tokens.accessToken())
            contentType(ContentType.Application.Json)
            header("Prefer", "return=minimal,resolution=ignore-duplicates")
            setBody(
                Wire.json.encodeToString(
                    JsonObject.serializer(),
                    buildJsonObject {
                        put("vault_id", event.vaultId.value)
                        put("item_id", event.itemId.value)
                        put("channel", event.channel.wireName)
                        put("outcome", event.outcome.wireName)
                        put("occurred_at", event.shownAt.toIso8601())
                        put("client_event_id", event.clientEventId.value)
                    },
                ),
            )
        }

    private suspend fun rpc(name: String, body: JsonObject): HttpResponse =
        http.post("${config.rpcUrl}/$name") {
            authorise(config, tokens.accessToken())
            contentType(ContentType.Application.Json)
            setBody(Wire.json.encodeToString(JsonObject.serializer(), body))
        }

    private suspend fun patch(table: String, filter: String, body: JsonObject): HttpResponse =
        http.patch("${config.restUrl}/$table?$filter") {
            authorise(config, tokens.accessToken())
            contentType(ContentType.Application.Json)
            header("Prefer", "return=minimal")
            setBody(Wire.json.encodeToString(JsonObject.serializer(), body))
        }

    /**
     * How a response settles an op.
     *
     * The distinction that matters is retryable versus not. A retryable rejection keeps the row, so
     * getting it wrong in that direction means the outbox wedges and every later intent is stuck
     * behind it; getting it wrong the other way loses one intent. Both are bad, so the only
     * retryable statuses are the ones that genuinely mean "the server could not answer right now".
     */
    private suspend fun classify(response: HttpResponse): PushRejection? {
        if (response.status.isSuccess()) return null
        val body = runCatching { response.bodyAsText() }.getOrDefault("")
        return when {
            response.status == HttpStatusCode.NotFound -> PushRejection.NOT_FOUND
            // PGRST116: the filter matched no rows. The row is gone; the op never will apply.
            body.contains("PGRST116") -> PushRejection.NOT_FOUND
            response.status == HttpStatusCode.Unauthorized -> PushRejection.RETRY_LATER
            response.status == HttpStatusCode.Forbidden -> PushRejection.FORBIDDEN
            // 42501 is Postgres' insufficient_privilege, raised by every ownership check in 0003.
            body.contains("42501") -> PushRejection.FORBIDDEN
            response.status == HttpStatusCode.Conflict -> PushRejection.STALE
            response.status.value in 400..499 -> PushRejection.INVALID
            else -> PushRejection.RETRY_LATER
        }
    }
}
