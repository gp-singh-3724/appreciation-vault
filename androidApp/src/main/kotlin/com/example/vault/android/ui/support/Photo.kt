package com.example.vault.android.ui.support

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.vault.android.ui.model.PhotoRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A real photograph from a real phone (`DESIGN.md` §10).
 *
 * Three rules, all of them load-bearing:
 *
 * - **Never crop faces.** The frame is clamped to a range of ratios and the bitmap is fitted
 *   inside it, so a photo is letterboxed against the warm placeholder rather than centre-cropped
 *   through somebody's head.
 * - **Tall thin images are a supported shape.** A saved chat screenshot is roughly 1:2 and it is
 *   a first-class item type, so the frame is allowed to go tall — to [TALLEST] — and the
 *   screenshot is then legible rather than reduced to a strip.
 * - **Warm placeholder, never a grey box and never a spinner.** The frame paints
 *   `photoPlaceholder` immediately, at the right shape, and the bitmap fades in over it.
 *
 * ### The bytes are decoded here, at this width, and nowhere earlier
 *
 * A [PhotoRef] carries a path, not pixels. The host used to decode every photograph of a thread
 * into a full-resolution ARGB bitmap up front — twenty items at 2048px is 150–250MB, which is
 * what `lmkd` kills the foreground app for on a budget phone, at exactly the 3am read. So the
 * decode happens when the frame is measured, sampled down to the frame's own width, through a
 * cache sized for the card on screen and its neighbours. See [PhotoDecoder].
 */
@Composable
fun VaultPhoto(
    photo: PhotoRef,
    modifier: Modifier = Modifier,
) {
    val colours = palette()
    val ratio = photo.aspectRatio.takeIf { it.isFinite() && it > 0f } ?: WIDEST
    val framed = ratio.coerceIn(TALLEST, WIDEST)
    val reducedMotion = rememberReducedMotion()

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .aspectRatio(framed)
            .background(
                Brush.linearGradient(
                    listOf(colours.photoPlaceholder.c(), colours.surfaceSunken.c()),
                ),
            )
            .semantics { contentDescription = photo.description },
        contentAlignment = Alignment.Center,
    ) {
        val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
        val bitmap = photo.bitmap ?: rememberDecoded(photo.localPath, widthPx)
        val fade by animateFloatAsState(
            targetValue = if (bitmap != null) 1f else 0f,
            animationSpec = settleSpring.composeRespecting(reducedMotion),
            label = "photo",
        )
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                // The frame already carries the description; the Image must not repeat it.
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(fade),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

/** The bitmap for [path] at [widthPx], decoded off the main thread; null until it lands. */
@Composable
private fun rememberDecoded(path: String?, widthPx: Int): ImageBitmap? {
    val ready by produceState<ImageBitmap?>(initialValue = PhotoDecoder.cached(path, widthPx), path, widthPx) {
        if (path == null || widthPx <= 0) {
            value = null
            return@produceState
        }
        value = PhotoDecoder.decode(path, widthPx)
    }
    return ready
}

/**
 * One decoder, one small cache, for every photo the reader and the reveal draw.
 *
 * The cache holds the card on screen and its two neighbours at card width — three entries — so
 * moving between cards does not re-read the disk and moving *back* is instant, while the
 * working set stays at a few megabytes rather than the whole thread. [warm] is how a screen
 * asks for a neighbour before it is on screen.
 *
 * Wholly inside `runCatching`: a decode failure is a photo drawn as the warm placeholder
 * (`DESIGN.md` §10), never a crash.
 */
object PhotoDecoder {

    private class Key(val path: String, val widthPx: Int) {
        override fun equals(other: Any?): Boolean = other is Key && other.path == path && other.widthPx == widthPx
        override fun hashCode(): Int = path.hashCode() * 31 + widthPx
    }

    /** Current card plus a neighbour either side. */
    private const val ENTRIES = 3

    /** Nothing is decoded wider than this whatever the frame asks; the frame is a phone. */
    private const val MAX_EDGE_PX = 1600

    private val cache = object : LruCache<Key, ImageBitmap>(ENTRIES) {}

    fun cached(path: String?, widthPx: Int): ImageBitmap? {
        if (path == null) return null
        return synchronized(cache) { cache.get(Key(path, bucket(widthPx))) }
    }

    /** Decode [path] to roughly [widthPx] across, on [Dispatchers.IO], through the cache. */
    suspend fun decode(path: String, widthPx: Int): ImageBitmap? {
        cached(path, widthPx)?.let { return it }
        val target = bucket(widthPx)
        val decoded = withContext(Dispatchers.IO) { runCatching { decodeAt(path, target) }.getOrNull() }
            ?: return null
        synchronized(cache) { cache.put(Key(path, target), decoded) }
        return decoded
    }

    /** Have [path] ready before its card arrives. Never throws, never blocks the caller. */
    suspend fun warm(path: String, widthPx: Int) {
        decode(path, widthPx)
    }

    /** Widths are bucketed so a one-pixel relayout does not miss the cache. */
    private fun bucket(widthPx: Int): Int = ((widthPx.coerceAtLeast(1) + BUCKET_PX - 1) / BUCKET_PX * BUCKET_PX)
        .coerceAtMost(MAX_EDGE_PX)

    private const val BUCKET_PX = 64

    private fun decodeAt(path: String, targetPx: Int): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = photoSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
        }
        return BitmapFactory.decodeFile(path, options)?.asImageBitmap()
    }

}

/**
 * The largest power-of-two sample that still leaves the longer edge at or above [targetPx], so
 * the frame is never handed fewer pixels than it draws. Top-level rather than on [PhotoDecoder]
 * so it can be held to on the JVM, where the decoder's cache cannot be constructed.
 */
internal fun photoSampleSize(width: Int, height: Int, targetPx: Int): Int {
    val longest = maxOf(width, height)
    val target = targetPx.coerceAtLeast(1)
    var sample = 1
    while (longest / (sample * 2) >= target) sample *= 2
    return sample
}

/** 16:9. Nothing gets wider than this; a panorama is letterboxed, not cropped. */
const val WIDEST = 16f / 9f

/** 3:4 as a width/height ratio, i.e. taller than it is wide. A chat screenshot lives here. */
const val TALLEST = 3f / 4f
