package com.example.imageprocessor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Small, dependency-free bitmap pipeline.
 *
 * Decodes with inSampleSize first to limit memory, then applies an optional crop,
 * aspect-preserving resize and output compression. Coordinates for Crop refer to
 * the decoded image after sampling; for predictable pixel-perfect crops use
 * images small enough to decode at full size.
 */
object ImageUtils {
    data class Crop(val x: Int, val y: Int, val width: Int, val height: Int)

    fun process(
        input: InputStream,
        crop: Crop?,
        maxWidth: Int,
        maxHeight: Int,
        maxPixels: Long = 24_000_000L
    ): Bitmap {
        require(maxWidth > 0 && maxHeight > 0)
        val bytes = input.readBytes()
        require(bytes.isNotEmpty()) { "Empty image." }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported or invalid image." }

        val targetW = crop?.width?.takeIf { it > 0 } ?: maxWidth
        val targetH = crop?.height?.takeIf { it > 0 } ?: maxHeight
        val sample = calculateSample(bounds.outWidth, bounds.outHeight, targetW, targetH, maxPixels)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        var bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw IllegalArgumentException("Could not decode image.")

        try {
            if (crop != null) {
                require(crop.x >= 0 && crop.y >= 0 && crop.width > 0 && crop.height > 0) {
                    "Crop values must be positive."
                }
                val scale = sample
                val left = crop.x / scale
                val top = crop.y / scale
                val right = min(bitmap.width, (crop.x + crop.width + scale - 1) / scale)
                val bottom = min(bitmap.height, (crop.y + crop.height + scale - 1) / scale)
                require(left < right && top < bottom && right <= bitmap.width && bottom <= bitmap.height) {
                    "Crop rectangle is outside the decoded image."
                }
                val cropped = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
                if (cropped !== bitmap) bitmap.recycle()
                bitmap = cropped
            }

            val ratio = min(1f, min(maxWidth.toFloat() / bitmap.width, maxHeight.toFloat() / bitmap.height))
            val outW = max(1, (bitmap.width * ratio).toInt())
            val outH = max(1, (bitmap.height * ratio).toInt())
            if (outW != bitmap.width || outH != bitmap.height) {
                val scaled = Bitmap.createScaledBitmap(bitmap, outW, outH, true)
                if (scaled !== bitmap) bitmap.recycle()
                bitmap = scaled
            }
            return bitmap
        } catch (e: Exception) {
            bitmap.recycle()
            throw e
        }
    }

    private fun calculateSample(
        sourceW: Int, sourceH: Int, targetW: Int, targetH: Int, maxPixels: Long
    ): Int {
        var sample = 1
        while (sourceW / (sample * 2) >= targetW &&
            sourceH / (sample * 2) >= targetH) sample *= 2
        while ((sourceW.toLong() / sample) * (sourceH.toLong() / sample) > maxPixels) {
            sample *= 2
        }
        return sample
    }

    fun write(
        bitmap: Bitmap,
        output: OutputStream,
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG,
        quality: Int = 78
    ): Boolean {
        val safeQuality = quality.coerceIn(1, 100)
        return bitmap.compress(format, safeQuality, output).also { output.flush() }
    }

    fun cropImage(bitmap: Bitmap, x: Int, y: Int, width: Int, height: Int): Bitmap {
        require(x >= 0 && y >= 0 && width > 0 && height > 0)
        require(x + width <= bitmap.width && y + height <= bitmap.height)
        return Bitmap.createBitmap(bitmap, x, y, width, height)
    }

    fun resizeImage(bitmap: Bitmap, maxWidth: Int, maxHeight: Int): Bitmap {
        require(maxWidth > 0 && maxHeight > 0)
        val scale = min(1f, min(maxWidth.toFloat() / bitmap.width, maxHeight.toFloat() / bitmap.height))
        return Bitmap.createScaledBitmap(
            bitmap,
            max(1, (bitmap.width * scale).toInt()),
            max(1, (bitmap.height * scale).toInt()),
            true
        )
    }
}
