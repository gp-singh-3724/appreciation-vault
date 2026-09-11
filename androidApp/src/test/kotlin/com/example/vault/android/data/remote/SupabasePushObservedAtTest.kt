package com.example.vault.android.data.remote

import com.example.vault.android.data.db.TestVault
import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.ClientEventId
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.sync.DeltaTarget
import com.example.vault.shared.sync.DeltaValue
import com.example.vault.shared.sync.FieldDelta
import com.example.vault.shared.sync.MutableField
import com.example.vault.shared.sync.PushBatch
import com.example.vault.shared.sync.PushOp
import com.example.vault.shared.sync.PushRejection
import com.example.vault.shared.sync.ServerStamp
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

/**
 * A field delta is still a write, and two devices can write the same field.
 *
 * Without a clock the server keeps whichever arrives last: a phone that hid an item on Monday
 * and reconnects on Friday reverts the un-hide made on Tuesday from another device — the exact
 * "hidden item comes back" failure of `TECH.md` §5.2, arriving through the push path that was
 * built to prevent it. So every item-field delta says what it was made against, and a delta the
 * server judges older than what it holds comes back as [PushRejection.STALE]: settled, not
 * retried, and the next pull delivers the value that won.
 *
 * The server side is `push_item_fields(p_item_id, p_fields, p_observed_at)` in
 * `0008_release_review_fixes.sql`: `AV001` when the row's `updated_at` is newer than
 * `p_observed_at`, `P0002` when the row is not visible, and on success the new `updated_at`,
 * which the client must carry verbatim into its next push on the same item.
 */
class SupabasePushObservedAtTest {

    private val config = SupabaseConfig("http://10.0.2.2:54321", "anon-key")
    private val bodies = mutableListOf<Pair<String, JsonObject?>>()

    private fun push(respondWith: (path: String, body: JsonObject?) -> Pair<HttpStatusCode, String>): SupabasePush {
        val engine = MockEngine { request ->
            val raw = runCatching { String(request.body.toByteArray()) }.getOrDefault("")
            val body = raw.takeIf { it.isNotBlank() }?.let { Json.parseToJsonElement(it) as? JsonObject }
            bodies += request.url.encodedPath to body
            val (status, content) = respondWith(request.url.encodedPath, body)
            respond(
                content = content,
                status = status,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        return SupabasePush(HttpClient(engine), config, { "token" })
    }

    private fun hide(
        observedAt: Timestamp,
        eventId: String = EVENT_1,
        observedStamp: String? = null,
    ) = PushOp.Change(
        ClientEventId(eventId),
        FieldDelta(
            clientEventId = ClientEventId(eventId),
            vaultId = TestVault.VAULT,
            target = DeltaTarget.OfItem(ItemId(ITEM)),
            field = MutableField.ITEM_VISIBILITY,
            value = DeltaValue.OfVisibility(Visibility.HIDDEN),
            observedAt = observedAt,
            observedStamp = observedStamp?.let(ServerStamp::parse),
        ),
    )

    private fun redate(
        observedAt: Timestamp,
        eventId: String = EVENT_2,
        observedStamp: String? = null,
    ) = PushOp.Change(
        ClientEventId(eventId),
        FieldDelta(
            clientEventId = ClientEventId(eventId),
            vaultId = TestVault.VAULT,
            target = DeltaTarget.OfItem(ItemId(ITEM)),
            field = MutableField.ITEM_EVENT_DATE,
            value = DeltaValue.OfDate(CalendarDate(2026, 3, 1)),
            observedAt = observedAt,
            observedStamp = observedStamp?.let(ServerStamp::parse),
        ),
    )

    private fun observedAtSent(body: JsonObject): String =
        assertNotNull(body[SupabasePush.P_OBSERVED_AT]?.jsonPrimitive?.content, "p_observed_at missing")

    private fun sentToPush(): List<JsonObject> =
        bodies.filter { it.first.endsWith("/rpc/push_item_fields") }.map { it.second ?: error("no body") }

    private fun ok(updatedAt: String) =
        HttpStatusCode.OK to """{"item_id":"$ITEM","updated_at":"$updatedAt"}"""

    // ---------------------------------------------------------------------------------------

    /** A row the server has never stamped: the device clock is all there is, and it is sent. */
    @Test
    fun `an item field delta says what it was made against`() = runTest {
        val observed = Timestamp(1_700_000_000_123L)

        val result = push { _, _ -> ok(SERVER_STAMP) }
            .push(PushBatch(TestVault.VAULT, listOf(hide(observed))))

        assertEquals(emptyList(), result.rejected)
        val body = sentToPush().single()
        assertEquals(
            observed.toIso8601(),
            body[SupabasePush.P_OBSERVED_AT]?.jsonPrimitive?.content,
            "the server cannot refuse an older write it was never told the age of",
        )
        assertEquals("2023-11-14T22:13:20.123Z", body[SupabasePush.P_OBSERVED_AT]?.jsonPrimitive?.content)
        assertEquals(ITEM, body["p_item_id"]?.jsonPrimitive?.content)
        // Still a field delta: one key, the one the owner changed.
        assertEquals(setOf("visibility"), body["p_fields"]?.jsonObject?.keys)
    }

    /**
     * The `§5.2` failure the observed-at path was built to prevent, arriving through it.
     *
     * A reveal restamps every item at `R`. The owner opens the notification and hides one thirty
     * seconds later, on a phone whose clock runs a minute slow. Measured by that clock the hide
     * is thirty seconds *before* `R`, the server refuses it as stale, the outbox drops it, and the
     * next pull un-hides the item again — with no signal to the owner. `0008` defines
     * `p_observed_at` as *the row's `updated_at` as the client last pulled it*, and the delta
     * carries exactly that: the string the pull delivered, character for character, whatever the
     * device clock says.
     */
    @Test
    fun `a delta made against a pulled row sends that row's stamp and never the device clock`() = runTest {
        val revealStamp = "2026-02-01T10:00:00.123456+00:00" // R
        val slowClock = Timestamp(1_769_940_000_123L - 30_000L) // R minus thirty seconds

        val push = push { _, _ -> ok("2026-02-01T10:01:00.000001+00:00") }
        push.push(PushBatch(TestVault.VAULT, listOf(hide(slowClock, observedStamp = revealStamp))))

        val sent = observedAtSent(sentToPush().single())
        assertEquals(revealStamp, sent, "the pulled stamp, verbatim — the server compares it against itself")
        assertNotEquals(slowClock.toIso8601(), sent, "a device clock is not a version of the row")

        // And a clock that runs AHEAD of the stamp is not sent either. A fast clock would let a
        // delta override a decision another device made after the owner's, which is the mirror
        // image of the same silent revert.
        bodies.clear()
        val fastClock = Timestamp(1_769_940_000_123L + 3_600_000L)
        push { _, _ -> ok("2026-02-01T11:00:00.000001+00:00") }
            .push(PushBatch(TestVault.VAULT, listOf(hide(fastClock, EVENT_3, observedStamp = revealStamp))))
        assertEquals(revealStamp, observedAtSent(sentToPush().single()))
    }

    /**
     * The version sent is the later of the pulled stamp and this device's own last accepted
     * write. Two deltas queued offline both carry the stamp of the row as pulled (`S0`); the first
     * push moves the server to `S1`, and the second — still carrying `S0`, no pull has run — must
     * be measured against `S1` or it is stale against this device's own write. Once a pull has
     * delivered a later stamp (`S2`), that is what the next delta carries and what is sent.
     */
    @Test
    fun `the later of the pulled stamp and this device's last write is sent`() = runTest {
        val s0 = "2026-02-01T10:00:00.123456+00:00"
        val s1 = "2026-02-01T10:00:05.000001+00:00"
        val s2 = "2026-02-01T10:00:09.999999+00:00"
        val clock = Timestamp(1_000L) // absurdly early, and it must not matter

        val push = push { _, body ->
            when (body?.get("p_fields")?.jsonObject?.keys) {
                setOf("visibility") -> ok(s1)
                else -> ok("2026-02-01T10:00:07.000001+00:00")
            }
        }
        val result = push.push(
            PushBatch(
                TestVault.VAULT,
                listOf(hide(clock, observedStamp = s0), redate(clock, observedStamp = s0)),
            ),
        )
        assertEquals(emptyList(), result.rejected)

        val (first, second) = sentToPush()
        assertEquals(s0, observedAtSent(first))
        assertEquals(s1, observedAtSent(second), "the stamp this device's own first push produced")

        // A pull has since delivered S2, later than anything this device wrote.
        bodies.clear()
        push.push(PushBatch(TestVault.VAULT, listOf(hide(clock, EVENT_3, observedStamp = s2))))
        assertEquals(s2, observedAtSent(sentToPush().single()))
    }

    /**
     * Two changes queued offline drain in one run. The second was made *before* the first was
     * pushed, so by its own clock it is older than the stamp the first push produced — sent as
     * is, the server would refuse it as stale against this device's own write. The stamp the
     * server returned is what the second push is measured against, character for character.
     */
    @Test
    fun `a later push on the same item carries the stamp the server returned, verbatim`() = runTest {
        val hiddenAt = Timestamp(1_700_000_000_000L)
        val redatedAt = Timestamp(1_700_000_005_000L) // five seconds later, still before the drain
        val push = push { _, body ->
            when (body?.get("p_fields")?.jsonObject?.keys) {
                setOf("visibility") -> ok(SERVER_STAMP)
                else -> ok("2026-02-01T10:00:00.223457+00:00")
            }
        }

        val result = push.push(PushBatch(TestVault.VAULT, listOf(hide(hiddenAt), redate(redatedAt))))

        assertEquals(emptyList(), result.rejected)
        val (first, second) = sentToPush()
        assertEquals(hiddenAt.toIso8601(), first[SupabasePush.P_OBSERVED_AT]?.jsonPrimitive?.content)
        assertEquals(
            SERVER_STAMP,
            second[SupabasePush.P_OBSERVED_AT]?.jsonPrimitive?.content,
            "the microsecond stamp the server issued, not the owner's earlier millisecond clock",
        )

        // A change the owner makes AFTER that write, before any pull, is still measured against
        // the version this device knows — the stamp its own last write produced — and not by the
        // owner's clock, however much later that reads. A version is a fact about the row; a
        // clock is not, and a fast one would override a decision made elsewhere in between.
        bodies.clear()
        val later = Timestamp(1_800_000_000_000L)
        push.push(PushBatch(TestVault.VAULT, listOf(hide(later, EVENT_3))))
        val sent = observedAtSent(sentToPush().single())
        assertEquals("2026-02-01T10:00:00.223457+00:00", sent)
        assertNotEquals(later.toIso8601(), sent)
    }

    @Test
    fun `a write the server judged stale is settled as STALE and not retried`() = runTest {
        // AV001 is what push_item_fields raises; PostgREST renders it as a 400.
        val result = push { _, _ ->
            HttpStatusCode.BadRequest to
                """{"code":"AV001","message":"stale push: item $ITEM is at 2026-02-01 10:00:00.123457+00, client observed 2026-02-01 10:00:00.1+00","details":null,"hint":null}"""
        }.push(PushBatch(TestVault.VAULT, listOf(hide(Timestamp(1_000L)))))

        val rejection = assertNotNull(result.rejected.singleOrNull())
        assertEquals(PushRejection.STALE, rejection.reason)
        assertFalse(rejection.reason.isRetryable, "retrying an older write can only ever lose again")
        assertEquals(emptyList(), result.accepted)
    }

    @Test
    fun `a conflict status is STALE too`() = runTest {
        val result = push { _, _ ->
            HttpStatusCode.Conflict to """{"code":"PT409","message":"stale","details":null,"hint":null}"""
        }.push(PushBatch(TestVault.VAULT, listOf(hide(Timestamp(1_000L)))))

        assertEquals(PushRejection.STALE, result.rejected.single().reason)
    }

    /**
     * `P0002` is raised for a row the caller cannot see, and PostgREST renders a `P0…` SQLSTATE
     * as a **500**. Read by status alone that is "transient", and a not-found retried forever
     * wedges every later op in the ordered drain behind it.
     */
    @Test
    fun `a row the caller cannot see is NOT_FOUND even though it arrives as a 500`() = runTest {
        val result = push { _, _ ->
            HttpStatusCode.InternalServerError to
                """{"code":"P0002","message":"item $ITEM is not visible to the caller","details":null,"hint":null}"""
        }.push(PushBatch(TestVault.VAULT, listOf(hide(Timestamp(1_000L)))))

        val rejection = result.rejected.single()
        assertEquals(PushRejection.NOT_FOUND, rejection.reason)
        assertFalse(rejection.reason.isRetryable)
    }

    @Test
    fun `a malformed delta is still INVALID and a forbidden one still FORBIDDEN`() = runTest {
        val invalid = push { _, _ ->
            HttpStatusCode.BadRequest to """{"code":"22023","message":"invalid input value","details":null,"hint":null}"""
        }.push(PushBatch(TestVault.VAULT, listOf(hide(Timestamp(1_000L)))))
        assertEquals(PushRejection.INVALID, invalid.rejected.single().reason)

        val forbidden = push { _, _ ->
            HttpStatusCode.Forbidden to """{"code":"42501","message":"not your item","details":null,"hint":null}"""
        }.push(PushBatch(TestVault.VAULT, listOf(hide(Timestamp(1_000L)))))
        assertEquals(PushRejection.FORBIDDEN, forbidden.rejected.single().reason)

        val serverDown = push { _, _ -> HttpStatusCode.BadGateway to "" }
            .push(PushBatch(TestVault.VAULT, listOf(hide(Timestamp(1_000L)))))
        assertEquals(PushRejection.RETRY_LATER, serverDown.rejected.single().reason)
    }

    private companion object {
        const val ITEM = "aaaaaaaa-0000-0000-0000-000000000001"
        const val EVENT_1 = "11111111-0000-0000-0000-000000000001"
        const val EVENT_2 = "11111111-0000-0000-0000-000000000002"
        const val EVENT_3 = "11111111-0000-0000-0000-000000000003"

        /** A microsecond stamp, as `push_item_fields` returns it. */
        const val SERVER_STAMP = "2026-02-01T10:00:00.123456+00:00"
    }
}
