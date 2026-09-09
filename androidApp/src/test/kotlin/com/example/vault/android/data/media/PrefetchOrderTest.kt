package com.example.vault.android.data.media

import com.example.vault.shared.db.SelectPrefetchQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PrefetchOrderTest {

    private fun row(id: String) = SelectPrefetchQueue(
        id = id,
        r2_key = "vaults/v/$id",
        byte_size = 1_024L,
        mime = "image/jpeg",
    )

    /**
     * `selectPrefetchQueue` already orders by `i.created_at DESC`. Reordering must not disturb that
     * inside a tier — a photo from last night still beats one from last year.
     */
    @Test
    fun `recency survives the cover-first reordering`() {
        val rows = listOf(row("newest"), row("middle"), row("oldest"))
        val ordered = MediaPrefetcher.order(rows, coverIds = emptySet())
        assertEquals(listOf("newest", "middle", "oldest"), ordered.map { it.id.value })
    }

    /**
     * Covers first. `item.cover_media_id` is the photo the reader actually renders, so fetching it
     * ahead of second and third attachments is what makes the next message the owner opens already
     * have its picture.
     */
    @Test
    fun `cover photos are fetched before secondary attachments`() {
        val rows = listOf(row("second-of-new"), row("cover-of-old"), row("third-of-new"))
        val ordered = MediaPrefetcher.order(rows, coverIds = setOf("cover-of-old"))
        assertEquals(
            listOf("cover-of-old", "second-of-new", "third-of-new"),
            ordered.map { it.id.value },
        )
    }

    @Test
    fun `covers keep their own recency order among themselves`() {
        val rows = listOf(row("cover-new"), row("extra"), row("cover-old"))
        val ordered = MediaPrefetcher.order(rows, coverIds = setOf("cover-new", "cover-old"))
        assertEquals(listOf("cover-new", "cover-old", "extra"), ordered.map { it.id.value })
        assertTrue(ordered.take(2).all { it.isCover })
    }

    @Test
    fun `an empty queue is not an error`() {
        assertEquals(emptyList(), MediaPrefetcher.order(emptyList(), emptySet()))
    }
}
