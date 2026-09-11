package com.example.vault.android.auth

import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.VaultId
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.TimeZone

/**
 * Supabase Auth (GoTrue) and the two PostgREST reads that resolve which vault an account owns.
 *
 * ### Why this is `HttpURLConnection` and not Ktor
 *
 * Ktor is in the version catalog and the sync layer uses it, so this looks like the wrong call
 * until you notice what auth has to be able to do: it runs **before** anything else is
 * constructed, it is the thing that produces the bearer token every other client needs, and it
 * has to keep working while the rest of the app is being rewritten around it. Five requests, no
 * streaming, no connection pooling worth the name, and a dependency-free implementation that
 * cannot be broken by somebody else's client configuration. The engine choice is not
 * interesting here and pinning it to nothing is the cheapest way to keep it that way.
 *
 * ### What never crosses this boundary
 *
 * No response body is ever carried out of this file as text. GoTrue error bodies quote the email
 * address that was submitted, and `TECH.md` §6 is unconditional about what may be logged. Errors
 * leave here as an HTTP status and nothing else — see [AuthFailure.Rejected].
 *
 * Every method blocks. Call them from a background dispatcher; [AuthController] does.
 */
class SupabaseAuthApi(private val config: AuthConfig) {

    // -----------------------------------------------------------------------------------------
    // Sign-in
    // -----------------------------------------------------------------------------------------

    /**
     * Exchange a Google ID token for a Supabase session.
     *
     * `grant_type=id_token` is the endpoint that takes a token minted by another issuer,
     * re-verifies it against Google's keys server-side, and issues its own. The client never
     * sees Google's OAuth flow and there is no browser redirect anywhere in it.
     *
     * [rawNonce] is the *unhashed* nonce. Credential Manager was given its SHA-256; Supabase is
     * given the original and re-hashes it to compare against the `nonce` claim inside the token.
     * Sending the hash here — the easy mistake — fails with a nonce mismatch that reads like a
     * configuration problem.
     */
    fun signInWithGoogleIdToken(idToken: String, rawNonce: String): ApiResult<AuthSession> {
        val body = JSONObject()
            .put("provider", "google")
            .put("id_token", idToken)
            .put("nonce", rawNonce)
        return postJson("/auth/v1/token?grant_type=id_token", body, bearer = null)
            .mapCatchingJson(::parseSession)
    }

    /**
     * Ask for an email with a sign-in link and a six-digit code in it.
     *
     * `create_user = true` because there is no separate sign-up: the first time an address is
     * seen, it becomes an account. `STRATEGY.md`'s growth loop turns contributors into owners,
     * and a contributor who has just written for a friend will not tolerate a registration form.
     */
    fun sendEmailCode(email: String): ApiResult<Unit> {
        val body = JSONObject()
            .put("email", email)
            .put("create_user", true)
        return postJson("/auth/v1/otp", body, bearer = null).map { }
    }

    /**
     * Redeem the six-digit code.
     *
     * The code, not the link, is the primary email path on this platform. A link has to survive
     * being opened by whichever browser the mail client feels like using, and it has to match an
     * allowlisted redirect URL — `supabase/config.toml` currently allows only the two web
     * origins. A code survives being read on a laptop and typed on a phone, which is exactly the
     * account-recovery shape `TECH.md` §7 asks for: the person may not have the old device at
     * all.
     */
    fun verifyEmailCode(email: String, code: String): ApiResult<AuthSession> {
        val body = JSONObject()
            .put("type", "email")
            .put("email", email)
            .put("token", code.filter(Char::isDigit))
        return postJson("/auth/v1/verify", body, bearer = null).mapCatchingJson(::parseSession)
    }

    /**
     * Redeem a magic-link token that arrived as a deep link rather than as a typed code.
     *
     * Kept because a link that *does* reach the app should work, but it is the secondary path.
     */
    fun verifyMagicLinkToken(email: String, token: String): ApiResult<AuthSession> {
        val body = JSONObject()
            .put("type", "magiclink")
            .put("email", email)
            .put("token", token)
        return postJson("/auth/v1/verify", body, bearer = null).mapCatchingJson(::parseSession)
    }

    /**
     * Trade a refresh token for a new access token.
     *
     * Rotation is on and the reuse interval is ten seconds (`supabase/config.toml`), so a token
     * replayed after a long offline stretch is rejected. That rejection means "sign in again",
     * not "the vault is gone" — [AuthController] is careful about the difference because the
     * owner will not be.
     */
    fun refresh(refreshToken: String): ApiResult<AuthSession> {
        val body = JSONObject().put("refresh_token", refreshToken)
        return postJson("/auth/v1/token?grant_type=refresh_token", body, bearer = null)
            .mapCatchingJson(::parseSession)
    }

    /**
     * Revoke the session server-side.
     *
     * Best-effort by design: the local state is cleared whether or not this succeeds, because an
     * owner who taps sign out on a train with no signal has still signed out.
     */
    fun signOut(accessToken: String): ApiResult<Unit> =
        postJson("/auth/v1/logout", JSONObject(), bearer = accessToken).map { }

    // -----------------------------------------------------------------------------------------
    // Identity — which vault does this account own?
    // -----------------------------------------------------------------------------------------

    /**
     * Resolve `(person_id, vault_id)` for the signed-in account, or null when there is no vault
     * yet.
     *
     * This reads `public.vault` rather than `public.person` for a specific reason: `0002_rls.sql`
     * grants `select` on `person` **without** the `auth_user_id` column, so a client cannot ask
     * "which person am I?" directly. It can ask "which vault can I see?", and `vault_select_owner`
     * answers with exactly one row — the caller's — or none.
     */
    fun fetchIdentity(accessToken: String): ApiResult<VaultIdentity?> =
        get("/rest/v1/vault?select=id,owner_person_id&limit=1", accessToken)
            .mapCatchingJson { body ->
                val rows = JSONArray(body)
                if (rows.length() == 0) return@mapCatchingJson null
                val row = rows.getJSONObject(0)
                VaultIdentity(
                    personId = PersonId(row.getString("owner_person_id")),
                    vaultId = VaultId(row.getString("id")),
                    serverIssued = true,
                )
            }

    /**
     * Create the `person` and `vault` rows for a brand-new account.
     *
     * Two inserts rather than an RPC, because both are already covered by column grants and
     * insert policies in `0002_rls.sql` and inventing an endpoint is not this milestone's to do.
     * They are ordered and the second depends on the first, so **the half-provisioned account is
     * the case this method has to survive**: a dropped connection or a killed process between the
     * two inserts leaves a person with no vault, and that person cannot be inserted a second time
     * — `person.auth_user_id` is `unique` (`0001_schema.sql`). Retrying the pair naively fails
     * forever on the first half and never reaches the second, and the owner is left signed in
     * with no vault: no id to read the local database with, no sync, no server-side export, and
     * no route out of it inside the app.
     *
     * So a 4xx on the person insert is read as *this person already exists*, not as a failure.
     * The row is re-read through [visiblePersonIds] and the vault insert carries on. Idempotency
     * of the second half comes from `vault_owner_person_id_key`, the unique index that makes a
     * second vault for the same person impossible.
     *
     * [timezone] is not optional anywhere in this product: `Person.timezone` is `NOT NULL` and
     * every reveal fires in it (`FEATURES.md` §3.1). The device zone is the best guess available
     * at sign-in and the owner can correct it later.
     */
    fun provisionVault(
        accessToken: String,
        authUserId: String,
        displayName: String,
        timezone: String = TimeZone.getDefault().id,
        locale: String,
    ): ApiResult<VaultIdentity> {
        val personBody = JSONObject()
            .put("auth_user_id", authUserId)
            .put("display_name", displayName.ifBlank { "You" }.take(120))
            .put("timezone", timezone)
            .put("locale", locale)

        val person = postJson(
            path = "/rest/v1/person?select=id",
            body = personBody,
            bearer = accessToken,
            extraHeaders = mapOf("Prefer" to "return=representation"),
        ).mapCatchingJson { PersonId(JSONArray(it).getJSONObject(0).getString("id")) }

        val candidates: List<PersonId> = when (person) {
            is ApiResult.Ok -> listOf(person.value)

            is ApiResult.Err -> {
                // Only a rejection means "already there". Offline, malformed and not-configured
                // are all "we do not know", and re-reading would only make a second bad call.
                if (person.cause != ApiCause.REJECTED || person.status !in 400..499) {
                    return ApiResult.Err(person.status, person.cause)
                }
                when (val visible = visiblePersonIds(accessToken)) {
                    is ApiResult.Ok -> visible.value.ifEmpty {
                        return ApiResult.Err(person.status, person.cause)
                    }

                    is ApiResult.Err -> return ApiResult.Err(visible.status, visible.cause)
                }
            }
        }

        var lastFailure: ApiResult.Err? = null
        for (personId in candidates) {
            val vault = postJson(
                path = "/rest/v1/vault?select=id",
                body = JSONObject().put("owner_person_id", personId.value),
                bearer = accessToken,
                extraHeaders = mapOf("Prefer" to "return=representation"),
            ).mapCatchingJson { VaultId(JSONArray(it).getJSONObject(0).getString("id")) }

            when (vault) {
                is ApiResult.Ok -> return ApiResult.Ok(VaultIdentity(personId, vault.value, serverIssued = true))
                is ApiResult.Err -> {
                    lastFailure = vault
                    // A network that is gone will still be gone for the next candidate, and the
                    // list is at most a handful long; a rejection is the server saying "not this
                    // one", which is the only case worth trying again with.
                    if (vault.cause != ApiCause.REJECTED) return vault
                }
            }
        }
        return lastFailure ?: ApiResult.Err(status = 0, cause = ApiCause.MALFORMED)
    }

    // -----------------------------------------------------------------------------------------
    // Claim — the recipient of a collection takes the vault made for them
    // -----------------------------------------------------------------------------------------

    /**
     * Present the reveal link as proof of being the recipient, and bind this account to the
     * person row `create_collection` made with no account behind it.
     *
     * `public.claim_vault(p_reveal_token text)` — `supabase/migrations/0010_vault_claim.sql` §6,
     * whose header is where the trust model is written down. The parts that matter here:
     *
     * - **Once.** A person row binds to exactly one account. A second claim, with the same link
     *   or another, is refused with SQLSTATE `AV003`. That is what stops a leaked link from taking
     *   a vault after the real recipient has it.
     * - **Nothing merges.** If this account already holds content, the claim is refused with
     *   `AV004` rather than silently combining two histories. The web claim page says the same.
     * - **One answer for every other failure.** No such link, revoked, expired, not signed in —
     *   all `42501`, a 403, indistinguishable on purpose (`TECH.md` §6): this call is not an
     *   oracle for guessing links.
     *
     * The secret goes to the server exactly once, in the request body, and is never logged or
     * carried in a result. What comes back on success is `{ok, reason, person_id, vault_id}`,
     * from which only the two ids are kept — the same [VaultIdentity] [fetchIdentity] would now
     * resolve. `reason = already_yours` is a replayed claim by the account that already owns the
     * row and is success too.
     *
     * A 404 is PostgREST's `PGRST202`: the function is not on this deployment. The claim is
     * refused as unavailable and the link still works in a browser.
     */
    fun claimVault(accessToken: String, claim: RevealClaim): ApiResult<VaultIdentity> =
        postJson(
            path = "/rest/v1/rpc/claim_vault",
            body = JSONObject().put("p_reveal_token", claim.token),
            bearer = accessToken,
        ).mapCatchingJson { body ->
            val json = JSONObject(body)
            if (!json.optBoolean("ok", false)) throw JSONException("claim not ok")
            VaultIdentity(
                personId = PersonId(json.getString("person_id")),
                vaultId = VaultId(json.getString("vault_id")),
                serverIssued = true,
            )
        }

    /**
     * The `person` rows this caller can see, theirs first in all but one shape.
     *
     * `person_select` in `0002_rls.sql` resolves through `app.person_visible`, and the client
     * cannot narrow it to *itself*: `auth_user_id` carries no `select` grant, so it cannot even
     * appear in a filter. In the case this exists for — provisioning that half-finished — the
     * caller owns no vault and organises no collection, so exactly one row comes back and it is
     * theirs.
     *
     * Where more than one does come back, the *server* settles it rather than a guess here:
     * `vault_insert_owner`'s `with check (owner_person_id = app.current_person_id())` rejects
     * every id but the caller's own, so [provisionVault] offers them in turn and at most one can
     * succeed. No vault can be created for anybody else by trying.
     */
    private fun visiblePersonIds(accessToken: String): ApiResult<List<PersonId>> =
        get("/rest/v1/person?select=id", accessToken).mapCatchingJson { body ->
            val rows = JSONArray(body)
            (0 until rows.length()).map { index ->
                PersonId(rows.getJSONObject(index).getString("id"))
            }
        }

    // -----------------------------------------------------------------------------------------
    // Transport
    // -----------------------------------------------------------------------------------------

    private fun postJson(
        path: String,
        body: JSONObject,
        bearer: String?,
        extraHeaders: Map<String, String> = emptyMap(),
    ): ApiResult<String> = request("POST", path, bearer, body.toString(), extraHeaders)

    private fun get(path: String, bearer: String?): ApiResult<String> =
        request("GET", path, bearer, null, emptyMap())

    private fun request(
        method: String,
        path: String,
        bearer: String?,
        body: String?,
        extraHeaders: Map<String, String>,
    ): ApiResult<String> {
        if (config.anonKey.isBlank()) {
            return ApiResult.Err(status = 0, cause = ApiCause.NOT_CONFIGURED)
        }

        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(config.url(path)).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doInput = true
                setRequestProperty("apikey", config.anonKey)
                // The anon key stands in as the bearer for the unauthenticated endpoints, which
                // is what GoTrue expects; a real token replaces it once there is one.
                setRequestProperty("Authorization", "Bearer " + (bearer ?: config.anonKey))
                setRequestProperty("Accept", "application/json")
                extraHeaders.forEach(::setRequestProperty)
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
            }

            if (body != null) {
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }

            val status = connection.responseCode
            if (status in 200..299) {
                ApiResult.Ok(connection.inputStream.readAllText())
            } else {
                // The error stream is read for exactly one thing — a five-character SQLSTATE in
                // its `code` field, validated to that shape — and then discarded. Nothing else in
                // it, and never the message, is read into a value that could reach a log or a
                // screen. Reading to the end still matters: an undrained stream leaks the pooled
                // connection.
                val code = connection.errorStream?.let(::sqlStateOf)
                ApiResult.Err(status, ApiCause.REJECTED, code)
            }
        } catch (_: IOException) {
            ApiResult.Err(status = 0, cause = ApiCause.OFFLINE)
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * The `code` field of a PostgREST error body, if it is a SQLSTATE, else null.
     *
     * Bounded read, closed shape. A SQLSTATE is five characters from `[A-Z0-9]` — `42501`,
     * `AV003` — and cannot carry an address, a name or a word of a message, which is why it is
     * the one thing this file lets out of an error body. `claim_vault` distinguishes its refusals
     * by it (`0010_vault_claim.sql` §6); nothing else here reads it.
     */
    private fun sqlStateOf(stream: InputStream): String? {
        val text = stream.use { source ->
            val head = ByteArray(ERROR_BODY_READ_LIMIT)
            var filled = 0
            while (filled < head.size) {
                val read = source.read(head, filled, head.size - filled)
                if (read < 0) break
                filled += read
            }
            // Past the limit is drained, not kept.
            val scratch = ByteArray(4096)
            @Suppress("ControlFlowWithEmptyBody")
            while (source.read(scratch) >= 0) {
            }
            String(head, 0, filled, Charsets.UTF_8)
        }
        val code = runCatching { JSONObject(text).optString("code") }.getOrNull() ?: return null
        return code.takeIf { SQLSTATE.matches(it) }
    }

    private fun parseSession(payload: String): AuthSession {
        val json = JSONObject(payload)
        val expiresInSeconds = json.optLong("expires_in", DEFAULT_EXPIRY_SECONDS)
        val user = json.optJSONObject("user")
        return AuthSession(
            accessToken = json.getString("access_token"),
            refreshToken = json.getString("refresh_token"),
            // Derived from the local clock rather than trusting `expires_at`, because the two
            // disagree whenever the device clock is wrong — and it is the *local* comparison in
            // AuthSession.isFresh that decides whether to refresh.
            expiresAt = Timestamp(System.currentTimeMillis() + expiresInSeconds * 1_000L),
            authUserId = user?.optString("id").orEmpty()
                .ifBlank { throw JSONException("no user id in session") },
            email = user?.optString("email")?.takeIf { it.isNotBlank() },
        )
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 20_000

        /** Matches `jwt_expiry` in `supabase/config.toml`; only used if the server omits it. */
        const val DEFAULT_EXPIRY_SECONDS = 3_600L

        /** A PostgREST error body is a few hundred bytes; this is room for it and no more. */
        const val ERROR_BODY_READ_LIMIT = 8 * 1024

        private val SQLSTATE = Regex("[A-Z0-9]{5}")
    }
}

/** Why a call did not return a value. Never carries a server message. */
enum class ApiCause {
    /** The network was unreachable, or the request timed out. */
    OFFLINE,

    /** The server answered with a non-2xx status. */
    REJECTED,

    /** The response was 2xx but not the shape expected. A server-version mismatch. */
    MALFORMED,

    /** No anon key in this build. */
    NOT_CONFIGURED,
}

/** A result with no message in it, by construction. */
sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>

    /**
     * [status] is 0 when the failure happened before a response existed. [sqlState] is the
     * five-character SQLSTATE PostgREST put in the error body's `code`, when there was one —
     * a closed vocabulary, never a message.
     */
    data class Err(
        val status: Int,
        val cause: ApiCause,
        val sqlState: String? = null,
    ) : ApiResult<Nothing>
}

private inline fun <T, R> ApiResult<T>.map(transform: (T) -> R): ApiResult<R> = when (this) {
    is ApiResult.Ok -> ApiResult.Ok(transform(value))
    is ApiResult.Err -> this
}

/** Parses a 2xx body, turning any malformed response into [ApiCause.MALFORMED] rather than a crash. */
private inline fun <R> ApiResult<String>.mapCatchingJson(transform: (String) -> R): ApiResult<R> =
    when (this) {
        is ApiResult.Err -> this
        is ApiResult.Ok -> try {
            ApiResult.Ok(transform(value))
        } catch (_: JSONException) {
            ApiResult.Err(status = 0, cause = ApiCause.MALFORMED)
        } catch (_: IllegalArgumentException) {
            // The typed id constructors reject a blank uuid.
            ApiResult.Err(status = 0, cause = ApiCause.MALFORMED)
        }
    }

private fun InputStream.readAllText(): String = use { it.readBytes().toString(Charsets.UTF_8) }
