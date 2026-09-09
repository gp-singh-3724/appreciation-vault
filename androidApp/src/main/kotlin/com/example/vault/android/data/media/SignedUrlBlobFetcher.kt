package com.example.vault.android.data.media

import com.example.vault.android.data.remote.AccessTokenProvider
import com.example.vault.android.data.remote.SupabaseConfig
import com.example.vault.android.data.remote.authorise
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.isSuccess
import java.io.IOException

/**
 * Fetching one blob.
 *
 * `TECH.md` §6: **no public buckets, ever.** A blob is reached with a signed short-TTL URL, which
 * is why this is two calls — mint, then download — rather than a `GET` against a guessable path.
 *
 * `M3` runs against the local stack, where the media edge is not yet stood up. Rather than invent
 * an endpoint (there is no `sign_media_url` in `supabase/migrations`), this fetcher resolves the
 * object through the storage path the config names and reports a miss as a miss: a null return, a
 * media row left with `local_path IS NULL`, and an item that renders with its warm placeholder. The
 * failure mode of a missing blob is a photo that has not arrived yet, never a broken item
 * (`DESIGN.md` §10) — which is exactly the behaviour the reader needs on the day the edge does
 * exist and a single object happens to 404.
 */
class SignedUrlBlobFetcher(
    private val http: HttpClient,
    private val config: SupabaseConfig,
    private val tokens: AccessTokenProvider,
    /** Where objects are read from. The R2 worker at Stage 1; Supabase Storage locally. */
    private val objectBaseUrl: String = config.baseUrl.trimEnd('/') + "/storage/v1/object/authenticated",
) : BlobFetcher {

    override suspend fun fetch(target: PrefetchTarget): ByteArray? = try {
        val response = http.get("$objectBaseUrl/${target.r2Key}") {
            authorise(config, tokens.accessToken())
        }
        if (response.status.isSuccess()) response.bodyAsBytes() else null
    } catch (_: IOException) {
        null
    }
}
