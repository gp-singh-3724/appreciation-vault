package com.example.vault.shared.sync

import com.example.vault.shared.model.Timestamp
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The pull cursor: `{epoch, updated_at, id}`, exchanged as an opaque base64 string.
 *
 * **Opaque on purpose.** The client stores it and hands it back; it must never build one by
 * guessing, because the exact tuple is the only thing standing between a resumed pull and a
 * silently skipped row.
 *
 * **`updated_at` is commit-ordered, not `now()`.** `TECH.md` §5.1: `now()` is transaction-*start*
 * time and transactions commit out of order, so a client can advance past a row that had not
 * committed when it pulled and never see it again. The server allocates the stamp under the
 * vault row lock (`change_clock`), which makes it both a real timestamp and strictly ordered per
 * vault. Everything in this file assumes that and is wrong without it.
 *
 * **`epoch` rides along** so a stale cursor from before a `sync_epoch` bump is recognised as
 * stale rather than resumed.
 *
 * The server-side predicate this pairs with is a row constructor, which is what [isAfter]
 * mirrors:
 *
 * ```sql
 * where vault_id = $1
 *   and (updated_at, id) > ($2, $3)   -- row constructor, not two ANDed comparisons
 * order by updated_at, id
 * limit $4
 * ```
 *
 * Written as `updated_at > $2 and id > $3` instead, the query drops every row that shares the
 * cursor's timestamp but sorts before its id.
 */
data class SyncCursor(
    val epoch: Long,
    val updatedAt: Timestamp,
    val id: String,
) : Comparable<SyncCursor> {

    /**
     * The row-constructor comparison, client-side. True when `(updatedAt, id)` sorts strictly
     * after this cursor — which is exactly the set of rows a resumed pull should return.
     */
    fun isAfter(updatedAt: Timestamp, id: String): Boolean = when {
        updatedAt > this.updatedAt -> true
        updatedAt < this.updatedAt -> false
        else -> id > this.id
    }

    override fun compareTo(other: SyncCursor): Int {
        val byEpoch = epoch.compareTo(other.epoch)
        if (byEpoch != 0) return byEpoch
        val byTime = updatedAt.compareTo(other.updatedAt)
        if (byTime != 0) return byTime
        return id.compareTo(other.id)
    }

    fun encode(): String = SyncCursorCodec.encode(this)
}

/**
 * Base64url of a compact JSON body. Hand-rolled base64 rather than
 * `kotlin.io.encoding.Base64` so the encoding cannot shift under an opt-in API change — a cursor
 * that stops decoding is a full resync for every device in the field.
 */
object SyncCursorCodec {

    @Serializable
    private data class Wire(
        @SerialName("e") val epoch: Long,
        @SerialName("u") val updatedAt: String,
        @SerialName("i") val id: String,
    )

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun encode(cursor: SyncCursor): String {
        val body = json.encodeToString(
            Wire.serializer(),
            Wire(cursor.epoch, cursor.updatedAt.toIso8601(), cursor.id),
        )
        return base64UrlEncode(body.encodeToByteArray())
    }

    /**
     * Returns null for anything that is not a cursor this build wrote. A null here means
     * "resync from the beginning", which is safe; throwing would strand the device.
     */
    fun decode(encoded: String?): SyncCursor? {
        if (encoded.isNullOrEmpty()) return null
        return try {
            val bytes = base64UrlDecode(encoded) ?: return null
            val wire = json.decodeFromString(Wire.serializer(), bytes.decodeToString())
            SyncCursor(wire.epoch, Timestamp.parse(wire.updatedAt), wire.id)
        } catch (_: Exception) {
            null
        }
    }

    internal fun base64UrlEncode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val out = StringBuilder((bytes.size + 2) / 3 * 4)
        var i = 0
        while (i + 2 < bytes.size) {
            val n = (bytes[i].toInt() and 0xFF shl 16) or
                (bytes[i + 1].toInt() and 0xFF shl 8) or
                (bytes[i + 2].toInt() and 0xFF)
            out.append(ALPHABET[n ushr 18 and 0x3F])
            out.append(ALPHABET[n ushr 12 and 0x3F])
            out.append(ALPHABET[n ushr 6 and 0x3F])
            out.append(ALPHABET[n and 0x3F])
            i += 3
        }
        when (bytes.size - i) {
            1 -> {
                val n = bytes[i].toInt() and 0xFF shl 16
                out.append(ALPHABET[n ushr 18 and 0x3F])
                out.append(ALPHABET[n ushr 12 and 0x3F])
            }
            2 -> {
                val n = (bytes[i].toInt() and 0xFF shl 16) or (bytes[i + 1].toInt() and 0xFF shl 8)
                out.append(ALPHABET[n ushr 18 and 0x3F])
                out.append(ALPHABET[n ushr 12 and 0x3F])
                out.append(ALPHABET[n ushr 6 and 0x3F])
            }
        }
        return out.toString()
    }

    internal fun base64UrlDecode(text: String): ByteArray? {
        val trimmed = text.trimEnd('=')
        if (trimmed.isEmpty()) return ByteArray(0)
        var accumulator = 0
        var bits = 0
        val out = ArrayList<Byte>(trimmed.length * 3 / 4 + 1)
        for (c in trimmed) {
            val v = ALPHABET.indexOf(c)
            if (v < 0) return null
            accumulator = accumulator shl 6 or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.add(((accumulator ushr bits) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }
}
