package com.example.vault.android.media

/**
 * How hard a picked photo is squeezed, as arithmetic with no `Bitmap` in it.
 *
 * Separated from [PhotoEncoder] so the decisions that actually matter — how far a 12-megapixel
 * phone photo is downsampled, when the quality ladder gives up, what is refused outright — are
 * testable on a plain JVM. The Android half below it does nothing but obey these numbers.
 *
 * ## Why compress at all
 *
 * `TECH.md` §5: blobs move on someone else's data plan, and the same bytes are what an eventual
 * upload will carry. Compressing at pick time rather than at upload time also means the hash and
 * the byte size recorded on the `media_object` row are the hash and size of the *object*, not of
 * something that will be re-encoded later behind the row's back.
 */
internal object CompressionPlan {

    /**
     * The longest edge kept, in pixels.
     *
     * A card is 308dp wide (`AvSpacing.Component.cardWidth`); 2048px is still four times that on
     * a 3x screen, which leaves room for the reader to be looking at it on a tablet and for a
     * printed book later (`FEATURES.md` §4.3). Going further buys nothing anyone can see and
     * costs bytes on a bad connection.
     */
    const val MAX_EDGE_PX: Int = 2048

    /**
     * What a stored photo should come in under. Not a limit — a target the ladder aims for.
     *
     * Roughly the size of a good 2048px WebP. A vault of a hundred photos is then well under
     * 150MB on a phone, which matters because these blobs live in `noBackupFilesDir` and nothing
     * evicts them.
     */
    const val TARGET_BYTES: Long = 1_400_000L

    /**
     * The hard ceiling, welded to the server's.
     *
     * `web/src/lib/server/schemas.ts` → `MAX_MEDIA_BYTES = 12 * 1024 * 1024`, which is what R2
     * will accept a PUT for. Storing something above it locally would guarantee an upload that
     * can never succeed, so it is refused here instead — at the one moment the owner is present
     * and can pick a different photo.
     */
    const val CEILING_BYTES: Long = 12L * 1024 * 1024

    /**
     * Quality steps, tried in order.
     *
     * 82 is where WebP stops being distinguishable from the original on a phone screen for
     * photographs; the lower rungs exist for the pathological case (a poster-sized scan) and are
     * still well above the point where a face goes blocky. `DESIGN.md` §10 — these are real
     * photographs off real phones, and the compression must not become art direction.
     */
    val QUALITY_LADDER: List<Int> = listOf(82, 70, 58)

    /**
     * `BitmapFactory.Options.inSampleSize` / `ImageDecoder.setTargetSampleSize`: a power of two,
     * the smallest one that brings the longest edge to at most [maxEdge].
     *
     * Powers of two only, because both decoders round anything else up to one anyway — asking for
     * 3 and getting 2 would silently double the memory the decode takes.
     */
    fun sampleSize(widthPx: Int, heightPx: Int, maxEdge: Int = MAX_EDGE_PX): Int {
        val longest = maxOf(widthPx, heightPx)
        if (longest <= 0 || maxEdge <= 0) return 1
        var sample = 1
        while (longest / sample > maxEdge) sample *= 2
        return sample
    }

    /** What [sampleSize] will leave, so the caller can size a frame before decoding. */
    fun sampledEdge(edgePx: Int, sample: Int): Int = if (sample <= 1) edgePx else edgePx / sample

    /** Good enough to stop the ladder. */
    fun withinTarget(byteCount: Int): Boolean = byteCount <= TARGET_BYTES

    /** Storable at all. Above this an upload could never succeed, so neither can this. */
    fun storable(byteCount: Int): Boolean = byteCount in 1..CEILING_BYTES.toInt()
}
