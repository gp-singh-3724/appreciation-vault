package com.example.vault.android.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.example.vault.android.data.media.EncodedImage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * A `content://` URI from the photo picker, turned into the exact bytes that get stored.
 *
 * The only file in this area that touches `android.graphics`. Everything downstream of it —
 * [com.example.vault.android.data.media.MediaIngest], the blob store, the rows — works on the
 * [EncodedImage] this produces and is testable without a device.
 *
 * ## Three things it will not do
 *
 * - **It will not crop.** `DESIGN.md` §10: never crop faces. The image is downsampled, never
 *   cut; the *frame* letterboxes a tall screenshot, and that is a rendering decision made in
 *   `ui.support.VaultPhoto`, not a destructive one made here.
 * - **It will not read a filename.** The picker hands over a URI and nothing asks it for a
 *   display name. A filename carries names and dates (`TECH.md` §6 — nothing about content in a
 *   path), and the stored blob is named by an opaque media id.
 * - **It will not strip only some metadata.** Re-encoding from a decoded bitmap drops *all* of
 *   it — EXIF, GPS, camera serial, the original timestamp. That is the point: the owner adding a
 *   photo of their mother should not be uploading the house it was taken in.
 *
 * ## WebP, not JPEG
 *
 * A saved chat screenshot is a first-class item type (`FEATURES.md` §5), and JPEG rings badly
 * around small text. WebP handles both a photograph and a screenshot of a message well, and R2
 * accepts it — `web/src/lib/server/schemas.ts` allows `image/jpeg | image/png | image/webp |
 * image/avif`.
 */
class PhotoEncoder(
    context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {

    private val app: Context = context.applicationContext

    /**
     * Returns null when the image cannot be decoded or cannot be brought under
     * [CompressionPlan.CEILING_BYTES] — a corrupt file, a format this device has no decoder for,
     * a URI whose permission grant has already lapsed. Null is a photo that was not added, which
     * the composer can say plainly; it is never a half-written row.
     */
    suspend fun encode(uri: Uri): EncodedImage? = withContext(io) {
        val bitmap = decode(uri) ?: return@withContext null
        try {
            compress(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    // ---------------------------------------------------------------------------------------

    private fun decode(uri: Uri): Bitmap? {
        val bounds = readBounds(uri)
        val sample = CompressionPlan.sampleSize(bounds.first, bounds.second)

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // `ImageDecoder` applies the EXIF orientation itself and reads HEIC, which is what a
            // recent iPhone photo shared into an Android phone actually is.
            runCatching {
                val source = ImageDecoder.createSource(app.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.setTargetSampleSize(sample)
                    // A hardware bitmap cannot be read back by `compress`, and software is what
                    // this decode exists to produce.
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                }
            }.getOrNull()
        } else {
            decodeLegacy(uri, sample)
        }
    }

    /**
     * API 26–27, where `ImageDecoder` does not exist.
     *
     * `BitmapFactory` ignores EXIF orientation, so a portrait photo taken on a phone that records
     * rotation in metadata would arrive on its side. The orientation is recovered from
     * `MediaStore` where the picked URI is a MediaStore one, which covers the gallery case these
     * two API levels actually see. Where it is not — a URI from a document provider — the photo
     * is stored unrotated, which is a real if narrow defect: fixing it properly means an EXIF
     * parser, and `androidx.exifinterface` is a dependency this area cannot add on its own
     * (`androidApp/build.gradle.kts` belongs to the module, not to this package).
     */
    private fun decodeLegacy(uri: Uri, sample: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = runCatching {
            app.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
        }.getOrNull() ?: return null

        val degrees = mediaStoreOrientation(uri)
        if (degrees == 0) return decoded
        return runCatching {
            val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                .also { rotated -> if (rotated !== decoded) decoded.recycle() }
        }.getOrDefault(decoded)
    }

    private fun mediaStoreOrientation(uri: Uri): Int = runCatching {
        app.contentResolver.query(
            uri,
            arrayOf(MediaStore.Images.ImageColumns.ORIENTATION),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getInt(0) else 0
        } ?: 0
    }.getOrDefault(0)

    private fun readBounds(uri: Uri): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            app.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
        }
        return options.outWidth to options.outHeight
    }

    /**
     * Down the quality ladder until the bytes are small enough, then one halving as a last
     * resort. A photo that still will not fit is refused rather than stored at a size no upload
     * could ever carry.
     */
    private fun compress(bitmap: Bitmap): EncodedImage? {
        encodeAt(bitmap, CompressionPlan.QUALITY_LADDER)?.let { return it }

        val halved = runCatching {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width / 2).coerceAtLeast(1),
                (bitmap.height / 2).coerceAtLeast(1),
                true,
            )
        }.getOrNull() ?: return null

        return try {
            encodeAt(halved, CompressionPlan.QUALITY_LADDER)
        } finally {
            if (halved !== bitmap) halved.recycle()
        }
    }

    private fun encodeAt(bitmap: Bitmap, ladder: List<Int>): EncodedImage? {
        var last: ByteArray? = null
        for (quality in ladder) {
            val bytes = writeWebp(bitmap, quality) ?: continue
            last = bytes
            if (CompressionPlan.withinTarget(bytes.size)) {
                return EncodedImage(bytes, MIME, bitmap.width, bitmap.height)
            }
        }
        // The ladder ran out. Anything at or under the server's ceiling is still storable.
        val fallback = last ?: return null
        return if (CompressionPlan.storable(fallback.size)) {
            EncodedImage(fallback, MIME, bitmap.width, bitmap.height)
        } else {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun writeWebp(bitmap: Bitmap, quality: Int): ByteArray? = runCatching {
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            // Deprecated in API 30 in favour of the explicit lossy/lossless pair, and still the
            // only WebP format the two supported API levels below it know. At a quality under 100
            // it is the same lossy encoder.
            Bitmap.CompressFormat.WEBP
        }
        ByteArrayOutputStream().use { out ->
            if (!bitmap.compress(format, quality, out)) return@runCatching null
            out.toByteArray()
        }
    }.getOrNull()

    private companion object {
        const val MIME = "image/webp"
    }
}
