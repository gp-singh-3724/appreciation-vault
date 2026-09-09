package com.example.vault.android.ui.support

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.vault.android.ui.model.PhotoRef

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
    val loaded = photo.bitmap != null
    val fade by animateFloatAsState(
        targetValue = if (loaded) 1f else 0f,
        animationSpec = settleSpring.composeRespecting(reducedMotion),
        label = "photo",
    )

    Box(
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
        val bitmap = photo.bitmap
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

/** 16:9. Nothing gets wider than this; a panorama is letterboxed, not cropped. */
const val WIDEST = 16f / 9f

/** 3:4 as a width/height ratio, i.e. taller than it is wide. A chat screenshot lives here. */
const val TALLEST = 3f / 4f
