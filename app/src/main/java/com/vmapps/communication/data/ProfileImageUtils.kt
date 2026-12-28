package com.vmapps.communication.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import kotlin.math.min

data class CompressedAvatarResult(
    val dataUri: String,
    val sizeBytes: Int
)

object ProfileImageUtils {
    private const val DATA_URI_PREFIX = "data:image/webp;base64,"
    private val bitmapCache = LruCache<Int, ImageBitmap>(64)

    /**
     * Reads [uri], applies EXIF rotation, center-crops to a square, scales to
     * [targetSizePx]x[targetSizePx], and compresses to WebP until <= [maxBytes].
     */
    fun compressToWebpDataUri(
        context: Context,
        uri: Uri,
        targetSizePx: Int = 200,
        maxBytes: Int = 12_000
    ): CompressedAvatarResult? {
        val resolver = context.contentResolver

        // 1. Decode bounds first to prevent OOM on large camera photos.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: return null

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val minDim = min(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (minDim / (sampleSize * 2) >= targetSizePx) {
            sampleSize *= 2
        }

        // 2. Decode downsampled bitmap.
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        // 3. Apply EXIF orientation if present.
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val rotatedBitmap = applyOrientation(rawBitmap, orientation)
        if (rotatedBitmap !== rawBitmap) rawBitmap.recycle()

        // 4. Center-crop to square and scale to targetSizePx.
        val side = min(rotatedBitmap.width, rotatedBitmap.height)
        val x = (rotatedBitmap.width - side) / 2
        val y = (rotatedBitmap.height - side) / 2
        val squareBitmap = Bitmap.createBitmap(rotatedBitmap, x, y, side, side)
        if (squareBitmap !== rotatedBitmap) rotatedBitmap.recycle()

        val scaledBitmap = if (squareBitmap.width != targetSizePx) {
            Bitmap.createScaledBitmap(squareBitmap, targetSizePx, targetSizePx, true).also {
                squareBitmap.recycle()
            }
        } else {
            squareBitmap
        }

        return try {
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }

            val qualities = listOf(72, 60, 48, 36, 26, 18)
            var finalBytes: ByteArray? = null
            for (q in qualities) {
                val out = ByteArrayOutputStream()
                scaledBitmap.compress(format, q, out)
                val bytes = out.toByteArray()
                finalBytes = bytes
                if (bytes.size <= maxBytes) break
            }

            val bytes = finalBytes ?: return null
            val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
            CompressedAvatarResult(
                dataUri = DATA_URI_PREFIX + encoded,
                sizeBytes = bytes.size
            )
        } finally {
            scaledBitmap.recycle()
        }
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    /**
     * Decodes a `data:image/...;base64,...` URI into a cached Compose [ImageBitmap].
     */
    fun decodeDataUriBitmap(photoUrl: String): ImageBitmap? {
        if (photoUrl.isBlank() || !photoUrl.startsWith("data:image/")) return null
        val key = photoUrl.hashCode()
        bitmapCache.get(key)?.let { return it }

        val commaIndex = photoUrl.indexOf(',')
        if (commaIndex < 0 || commaIndex + 1 >= photoUrl.length) return null

        return runCatching {
            val base64 = photoUrl.substring(commaIndex + 1)
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
            bmp.asImageBitmap().also { bitmapCache.put(key, it) }
        }.getOrNull()
    }
}
