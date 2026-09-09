package com.example.vault.android.data.remote

import com.example.vault.android.data.LocalOnly
import com.example.vault.android.data.db.TestVault
import com.example.vault.shared.model.ClientEventId
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.sync.PushBatch
import com.example.vault.shared.sync.PushOp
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
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The one place a person id leaves the device.
 *
 * `VaultRepository.localContributorNamed` mints a `person` row so a name the owner typed has
 * somewhere to live. That row **cannot** exist server-side: `0002_rls.sql`'s `person_insert_self`
 * policy is `with check (auth_user_id = auth.uid())`, so the only person an owner may insert is
 * themself, and an accountless contributor reaches `public.person` exclusively through
 * `submit_contribution` — the web path, which takes a link secret the owner has no business
 * holding.
 *
 * `public.item.author_person_id` is `references public.person (id) on delete restrict`. Sending a
 * locally minted id is therefore a foreign-key violation: a `400`, which
 * `SupabasePush.classify` reads as `INVALID`, which **drops the op**. The owner's item would then
 * exist on one phone and nowhere else — silently, and permanently, because a dropped op is never
 * retried. That is a worse bug than the one the local person fixes, so this file holds the guard.
 */
class SupabasePushAuthorTest {

    private val config = SupabaseConfig("http://10.0.2.2:54321", "anon-key")
    private val bodies = mutableListOf<Pair<String, JsonObject?>>()

    private fun push(): SupabasePush {
        val engine = MockEngine { request ->
            val raw = runCatching { String(request.body.toByteArray()) }.getOrDefault("")
            bodies += request.url.encodedPath to
                raw.takeIf { it.isNotBlank() }?.let { Json.parseToJsonElement(it) as? JsonObject }
            respond(
                content = "",
                status = HttpStatusCode.Created,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        return SupabasePush(HttpClient(engine), config, { "token" })
    }

    private fun createOf(item: Item) = PushBatch(
        vaultId = TestVault.VAULT,
        ops = listOf(PushOp.Create(ClientEventId("11111111-0000-0000-0000-000000000001"), item)),
    )

    private fun sent(): JsonObject =
        bodies.single { it.first.endsWith("/item") }.second
            ?: error("the create sent no body at all")

    // ---------------------------------------------------------------------------------------

    @Test
    fun `a locally minted author is not sent, and the item still is`() = runTest {
        val local = LocalOnly.personId("22222222-2222-2222-2222-222222222222")
        assertTrue(LocalOnly.isLocal(local))

        val result = push().push(
            createOf(
                TestVault.item("33333333-0000-0000-0000-00000000000a")
                    .copy(authorPersonId = local, authoredByOwner = false),
            ),
        )

        assertEquals(emptyList(), result.rejected, "the create must not be rejected or dropped")
        val body = sent()
        assertFalse(
            "author_person_id" in body,
            "a person id the server has never heard of is a foreign-key violation, " +
                "and a 400 here drops the owner's item forever",
        )
        assertEquals(false, body["authored_by_owner"]?.jsonPrimitive?.content?.toBoolean())
    }

    @Test
    fun `a real author is still sent`() = runTest {
        val real: PersonId = TestVault.ALICE

        push().push(
            createOf(
                TestVault.item("33333333-0000-0000-0000-00000000000b")
                    .copy(authorPersonId = real),
            ),
        )

        assertEquals(real.value, sent()["author_person_id"]?.jsonPrimitive?.content)
    }
}
