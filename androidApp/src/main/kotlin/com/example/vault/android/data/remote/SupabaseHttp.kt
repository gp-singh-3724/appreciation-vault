package com.example.vault.android.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders

/**
 * The one HTTP client, and the headers every call needs.
 *
 * Timeouts are short and deliberate. `TECH.md` C1 says the local database is the read source of
 * truth and the network is an optimisation, so a sync that cannot get an answer quickly should give
 * up and let the next run try — a worker hanging on a dead socket for two minutes is a wakelock
 * spent on nothing while the vault was readable the whole time.
 */
object SupabaseHttp {

    fun client(): HttpClient = HttpClient(OkHttp) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            requestTimeoutMillis = 30_000
            socketTimeoutMillis = 30_000
        }
    }
}

/**
 * `apikey` identifies the project; `Authorization` identifies the *person*, and it is the person
 * that RLS and every `SECURITY INVOKER` function key off.
 *
 * Falling back to the anon key when there is no session is not a way in: anon holds exactly three
 * grants (`collection_preview`, `submit_contribution`, `revoke_by_receipt`) and none of the sync
 * surface. An unauthenticated sync therefore fails closed with a 401 rather than reading somebody
 * else's vault.
 */
internal fun HttpRequestBuilder.authorise(config: SupabaseConfig, token: String?) {
    header("apikey", config.anonKey)
    header(HttpHeaders.Authorization, "Bearer ${token ?: config.anonKey}")
}
