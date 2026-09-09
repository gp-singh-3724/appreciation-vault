package com.example.vault.android.export

import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.VaultId
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Where the contents of an archive come from.
 *
 * There are two sources and the local one is the default. That ordering is the whole point of the
 * feature: `STRATEGY.md` §4 promises *"export everything, any time, **no account needed** to keep
 * it"*, and C1 says the vault works offline. An export that needs a session and a network is an
 * export that is unavailable exactly when somebody most needs it — locked out, on a bad
 * connection, or holding a phone whose account they cannot get back into.
 *
 * The server source exists because the local database only holds what this device has synced.
 * When a session is available it is the more complete copy, and the archive says which one it is.
 */
interface ExportSource {
    /** Blocking. Called from a background dispatcher by [ExportController]. */
    fun snapshot(vaultId: VaultId): ExportSnapshot?
}

/**
 * The on-device vault.
 *
 * Reads through `selectForExport` in `Item.sq`, which is the query written for exactly this:
 * approved, revealed, **and deliberately not filtered on `visibility`**. Archived and hidden
 * items are exported. `TECH.md` §5.2 is explicit that archive and hide are state changes on a
 * live row — *"an archived item still exists, is still readable, still exportable"* — and an
 * export that quietly dropped them would destroy the thing the product promises to keep.
 *
 * Blocked contributors are a different matter and are already gone: the server tombstones their
 * items, so they are not rows here to export.
 */
class LocalVaultExportSource(
    private val database: VaultDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) : ExportSource {

    override fun snapshot(vaultId: VaultId): ExportSnapshot? {
        val vault = database.vaultQueries.selectVault(vaultId.value).executeAsOneOrNull()
            ?: return null

        val ownerName = database.partyQueries
            .selectPerson(vault.owner_person_id)
            .executeAsOneOrNull()
            ?.display_name

        val people = database.partyQueries.selectContributors(vaultId.value).executeAsList()
            .map { ExportPerson(id = it.id, displayName = it.display_name) }

        val rows = database.itemQueries.selectForExport(vaultId.value, now()).executeAsList()

        val items = rows.map { row ->
            val media = database.mediaQueries.selectMediaForItem(row.id).executeAsList()
                .map { blob ->
                    ExportMedia(
                        id = blob.id,
                        mime = blob.mime,
                        byteSize = blob.byte_size,
                        localPath = blob.local_path,
                    )
                }
            ExportItem(
                id = row.id,
                type = row.type,
                author = row.author_display_name,
                authoredByOwner = row.authored_by_owner,
                whatHappened = row.body_what_happened,
                whyItMattered = row.body_why_it_mattered,
                bodyLang = row.body_lang,
                createdOn = isoDate(row.created_at),
                eventDate = row.event_date,
                visibility = row.visibility,
                media = media,
            )
        }

        return ExportSnapshot(
            vaultId = vaultId,
            exportedAt = isoInstant(now()),
            ownerName = ownerName,
            items = items,
            people = people,
            machineReadable = composeMachineReadable(vaultId, items, people, isoInstant(now())),
            origin = ExportOrigin.LOCAL,
        )
    }

    /**
     * A `vault.json` with the same top-level shape as the server's `export_vault` output, so a
     * tool that can read one can read the other.
     *
     * Composed rather than dumped: the local `item` table carries denormalised columns
     * (`author_display_name`, `media_count`, `cover_media_id`, `last_surfaced_at`) that are
     * device-local caches and mean nothing outside this phone. Writing them into an archive that
     * claims to be the vault would be misleading.
     */
    private fun composeMachineReadable(
        vaultId: VaultId,
        items: List<ExportItem>,
        people: List<ExportPerson>,
        exportedAt: String,
    ): String = JSONObject()
        .put("exported_at", exportedAt)
        .put("origin", ExportOrigin.LOCAL.name.lowercase())
        .put("vault", JSONObject().put("id", vaultId.value))
        .put(
            "people",
            JSONArray().apply {
                people.forEach { put(JSONObject().put("id", it.id).put("display_name", it.displayName)) }
            },
        )
        .put(
            "items",
            JSONArray().apply {
                items.forEach { item ->
                    put(
                        JSONObject()
                            .put("id", item.id)
                            .put("type", item.type)
                            .put("authored_by_owner", item.authoredByOwner)
                            .put("author_display_name", item.author ?: JSONObject.NULL)
                            .put(
                                "body",
                                JSONObject()
                                    .put("what_happened", item.whatHappened ?: JSONObject.NULL)
                                    .put("why_it_mattered", item.whyItMattered ?: JSONObject.NULL),
                            )
                            .put("body_lang", item.bodyLang)
                            .put("created_at", item.createdOn)
                            .put("event_date", item.eventDate ?: JSONObject.NULL)
                            .put("visibility", item.visibility)
                            .put(
                                "media",
                                JSONArray().apply {
                                    item.media.forEach { blob ->
                                        put(
                                            JSONObject()
                                                .put("id", blob.id)
                                                .put("mime", blob.mime)
                                                .put("byte_size", blob.byteSize)
                                                .put("included", blob.localPath != null),
                                        )
                                    }
                                },
                            ),
                    )
                }
            },
        )
        .toString(2)

    private companion object {
        fun isoDate(epochMillis: Long): String = format("yyyy-MM-dd", epochMillis)

        fun isoInstant(epochMillis: Long): String = format("yyyy-MM-dd'T'HH:mm:ss'Z'", epochMillis)

        fun format(pattern: String, epochMillis: Long): String =
            SimpleDateFormat(pattern, Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(Date(epochMillis))
    }
}

/**
 * The `export_vault` RPC.
 *
 * `0003_functions.sql` defines it as `SECURITY INVOKER`, so it returns exactly what the caller is
 * allowed to read and nothing more — the authorisation is RLS's, not this client's. It is granted
 * to `authenticated` only, which is why this source needs a token and the local one does not.
 *
 * The endpoint and its shape are read straight off that migration. Nothing is invented here: the
 * returned object has `exported_at`, `vault`, `people`, `items`, `media`, `item_media` and
 * `relationships`, and `items` carries the same explicit column projection `sync_pull` uses.
 */
class RemoteExportSource(
    private val baseUrl: String,
    private val anonKey: String,
    private val accessToken: String,
    /** Fills in `local_path` for blobs this device has already prefetched. */
    private val localMediaPaths: Map<String, String> = emptyMap(),
) : ExportSource {

    override fun snapshot(vaultId: VaultId): ExportSnapshot? {
        val payload = post(
            path = "/rest/v1/rpc/export_vault",
            body = JSONObject().put("p_vault_id", vaultId.value).toString(),
        ) ?: return null

        val root = runCatching { JSONObject(payload) }.getOrNull() ?: return null

        val people = root.optJSONArray("people").orEmptyArray().mapObjects { person ->
            ExportPerson(
                id = person.optString("id"),
                displayName = person.optString("display_name"),
            )
        }
        val nameById = people.associate { it.id to it.displayName }

        // media_object rows, and the ordered join, both arrive as their own arrays.
        val mediaById = root.optJSONArray("media").orEmptyArray().mapObjects { blob ->
            val id = blob.optString("id")
            id to ExportMedia(
                id = id,
                mime = blob.optString("mime"),
                byteSize = blob.optLong("byte_size"),
                localPath = localMediaPaths[id],
            )
        }.toMap()

        val mediaByItem = mutableMapOf<String, MutableList<Pair<Int, ExportMedia>>>()
        root.optJSONArray("item_media").orEmptyArray().forEachObject { join ->
            val blob = mediaById[join.optString("media_id")] ?: return@forEachObject
            mediaByItem
                .getOrPut(join.optString("item_id")) { mutableListOf() }
                .add(join.optInt("ordinal") to blob)
        }

        val items = root.optJSONArray("items").orEmptyArray().mapObjects { row ->
            val id = row.optString("id")
            val body = row.optJSONObject("body")
            ExportItem(
                id = id,
                type = row.optString("type"),
                author = row.optStringOrNull("author_person_id")?.let(nameById::get),
                authoredByOwner = row.optBoolean("authored_by_owner"),
                whatHappened = body?.optStringOrNull("what_happened"),
                whyItMattered = body?.optStringOrNull("why_it_mattered"),
                bodyLang = row.optString("body_lang", "en"),
                createdOn = row.optString("created_at").take(10),
                eventDate = row.optStringOrNull("event_date"),
                visibility = row.optString("visibility", "normal"),
                media = mediaByItem[id].orEmpty().sortedBy { it.first }.map { it.second },
            )
        }

        return ExportSnapshot(
            vaultId = vaultId,
            exportedAt = root.optString("exported_at"),
            ownerName = null,
            items = items,
            people = people,
            machineReadable = root.toString(2),
            origin = ExportOrigin.SERVER,
        )
    }

    private fun post(path: String, body: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection)
                .apply {
                    requestMethod = "POST"
                    connectTimeout = 15_000
                    // A whole vault, over a bad connection, is the case this exists for.
                    readTimeout = 60_000
                    doInput = true
                    doOutput = true
                    setRequestProperty("apikey", anonKey)
                    setRequestProperty("Authorization", "Bearer $accessToken")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "application/json")
                }
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode !in 200..299) {
                connection.errorStream?.close()
                null
            } else {
                connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            }
        } catch (_: IOException) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}

// -------------------------------------------------------------------------------------------
// Small JSON helpers. `org.json` returns the string "null" for a JSON null, which is a trap
// worth neutralising once rather than at twenty call sites.
// -------------------------------------------------------------------------------------------

private fun JSONArray?.orEmptyArray(): JSONArray = this ?: JSONArray()

private inline fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> =
    (0 until length()).mapNotNull { index -> optJSONObject(index) }.map(transform)

private inline fun JSONArray.forEachObject(action: (JSONObject) -> Unit) {
    for (index in 0 until length()) optJSONObject(index)?.let(action)
}

private fun JSONObject.optStringOrNull(key: String): String? {
    if (isNull(key)) return null
    return optString(key).takeIf { it.isNotBlank() }
}
