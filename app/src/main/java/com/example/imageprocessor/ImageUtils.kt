
package com.example.imageprocessor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight Android image-processing pipeline.
 *
 * - No external image libraries.
 * - Decodes with ARGB_8888.
 * - Crops before resizing.
 * - Uses filtered bitmap scaling.
 * - Optional row-based sharpening.
 * - Limits decoded pixel count.
 *
 * Intended for Android 8+ and low-memory devices.
 */
object ImageUtils {

    data class Crop(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int
    )

    /**
     * Processes an image.
     *
     * Crop coordinates refer to the original decoded bitmap,
     * before resizing.
     *
     * The returned bitmap belongs to the caller.
     * The caller must recycle it when finished.
     */
    fun process(
        input: InputStream,
        crop: Crop?,
        maxWidth: Int,
        maxHeight: Int,
        maxPixels: Long = 12_000_000L,
        sharpen: Float = 0.0f
    ): Bitmap {

        require(maxWidth > 0 && maxHeight > 0) {
            "Invalid output dimensions."
        }

        require(maxPixels > 0L) {
            "Invalid pixel limit."
        }

        // Keep the compressed bytes for bounds decoding and final decoding.
        // This avoids relying on InputStream.reset(), which many streams
        // do not support.
        val bytes = input.readBytes()

        require(bytes.isNotEmpty()) {
            "Empty image."
        }

        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }

        BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            bounds
        )

        val sourceW = bounds.outWidth
        val sourceH = bounds.outHeight

        require(sourceW > 0 && sourceH > 0) {
            "Unsupported or invalid image."
        }

        if (crop != null) {
            validateCrop(crop, sourceW, sourceH)
        }

        val regionW = crop?.width ?: sourceW
        val regionH = crop?.height ?: sourceH

        val sample = calculateSample(
            sourceW = sourceW,
            sourceH = sourceH,
            regionW = regionW,
            regionH = regionH,
            targetW = maxWidth,
            targetH = maxHeight,
            maxPixels = maxPixels
        )

        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
            inMutable = true
        }

        var bitmap = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            options
        ) ?: throw IllegalArgumentException(
            "Could not decode image."
        )

        try {
            // Crop coordinates are converted from original image
            // coordinates into the sampled bitmap's coordinates.
            if (crop != null) {

                val left = crop.x / sample
                val top = crop.y / sample

                val right = ceil(
                    (crop.x.toDouble() + crop.width) / sample
                ).toInt().coerceAtMost(bitmap.width)

                val bottom = ceil(
                    (crop.y.toDouble() + crop.height) / sample
                ).toInt().coerceAtMost(bitmap.height)

                require(
                    left >= 0 &&
                    top >= 0 &&
                    right > left &&
                    bottom > top
                ) {
                    "Crop outside decoded image."
                }

                val cropped = Bitmap.createBitmap(
                    bitmap,
                    left,
                    top,
                    right - left,
                    bottom - top
                )

                if (cropped !== bitmap) {
                    bitmap.recycle()
                    bitmap = cropped
                }
            }

            // Fit inside the requested dimensions without distortion.
            // Images are never enlarged.
            val scale = min(
                1.0,
                min(
                    maxWidth.toDouble() / bitmap.width,
                    maxHeight.toDouble() / bitmap.height
                )
            )

            val outputW = max(
                1,
                (bitmap.width * scale).toInt()
            )

            val outputH = max(
                1,
                (bitmap.height * scale).toInt()
            )

            val resized =
                if (
                    outputW != bitmap.width ||
                    outputH != bitmap.height
                ) {
                    Bitmap.createScaledBitmap(
                        bitmap,
                        outputW,
                        outputH,
                        true
                    )
                } else {
                    bitmap
                }

            if (resized !== bitmap) {
                bitmap.recycle()
                bitmap = resized
            }

            // Sharpening is optional. It is disabled by default
            // to reduce processing time and memory pressure.
            if (sharpen > 0f) {
                if (!bitmap.isMutable) {
                    val mutable = bitmap.copy(
                        Bitmap.Config.ARGB_8888,
                        true
                    ) ?: throw IllegalStateException(
                        "Could not create mutable bitmap."
                    )

                    bitmap.recycle()
                    bitmap = mutable
                }

                unsharpMask(
                    bitmap,
                    sharpen.coerceIn(0f, 1f)
                )
            }

            return bitmap

        } catch (e: Exception) {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
            throw e
        }
    }

    private fun validateCrop(
        crop: Crop,
        sourceW: Int,
        sourceH: Int
    ) {
        require(
            crop.x >= 0 &&
            crop.y >= 0 &&
            crop.width > 0 &&
            crop.height > 0 &&
            crop.x.toLong() + crop.width <= sourceW.toLong() &&
            crop.y.toLong() + crop.height <= sourceH.toLong()
        ) {
            "Invalid crop rectangle."
        }
    }

    /**
     * Chooses a power-of-two decode sample.
     *
     * Sampling is limited by the output resolution so that
     * unnecessary source pixels are not decoded.
     *
     * maxPixels can force additional sampling when the source
     * image is exceptionally large.
     */
    private fun calculateSample(
        sourceW: Int,
        sourceH: Int,
        regionW: Int,
        regionH: Int,
        targetW: Int,
        targetH: Int,
        maxPixels: Long
    ): Int {

        val outputScale = min(
            1.0,
            min(
                targetW.toDouble() / regionW,
                targetH.toDouble() / regionH
            )
        )

        val maximumUsefulSample = max(
            1,
            (1.0 / outputScale).toInt()
        )

        var sample = 1

        // Do not decode much more detail than the output needs.
        while (
            sample <= Int.MAX_VALUE / 2 &&
            sample * 2 <= maximumUsefulSample
        ) {
            sample *= 2
        }

        // Enforce the decoded pixel budget.
        while (sample <= Int.MAX_VALUE / 2) {

            val decodedW = max(
                1L,
                sourceW.toLong() / sample
            )

            val decodedH = max(
                1L,
                sourceH.toLong() / sample
            )

            val decodedPixels = decodedW * decodedH

            if (decodedPixels <= maxPixels) {
                break
            }

            sample *= 2
        }

        return sample
    }

    /**
     * In-place 3x3 Gaussian unsharp mask.
     *
     * Uses scanlines instead of allocating two full-image
     * IntArrays. This greatly reduces temporary memory usage.
     *
     * The original image is modified.
     */
    private fun unsharpMask(
        bitmap: Bitmap,
        strength: Float,
        threshold: Int = 4
    ) {
        val width = bitmap.width
        val height = bitmap.height

        if (width <= 0 || height <= 0) return

        val top = IntArray(width)
        val middle = IntArray(width)
        val bottom = IntArray(width)

        val pendingOutput = IntArray(width)
        val currentOutput = IntArray(width)

        for (y in 0 until height) {

            val topY = max(0, y - 1)
            val bottomY = min(height - 1, y + 1)

            // Read all original rows before overwriting any row.
            bitmap.getPixels(
                top, 0, width,
                0, topY, width, 1
            )

            bitmap.getPixels(
                middle, 0, width,
                0, y, width, 1
            )

            bitmap.getPixels(
                bottom, 0, width,
                0, bottomY, width, 1
            )

            for (x in 0 until width) {

                val xm = max(0, x - 1)
                val xp = min(width - 1, x + 1)

                val c = middle[x]

                val r = (c shr 16) and 255
                val g = (c shr 8) and 255
                val b = c and 255

                val blurR = (
                    ((top[xm] shr 16) and 255) +
                    2 * ((top[x] shr 16) and 255) +
                    ((top[xp] shr 16) and 255) +
                    2 * ((middle[xm] shr 16) and 255) +
                    4 * r +
                    2 * ((middle[xp] shr 16) and 255) +
                    ((bottom[xm] shr 16) and 255) +
                    2 * ((bottom[x] shr 16) and 255) +
                    ((bottom[xp] shr 16) and 255)
                ) / 16

                val blurG = (
                    ((top[xm] shr 8) and 255) +
                    2 * ((top[x] shr 8) and 255) +
                    ((top[xp] shr 8) and 255) +
                    2 * ((middle[xm] shr 8) and 255) +
                    4 * g +
                    2 * ((middle[xp] shr 8) and 255) +
                    ((bottom[xm] shr 8) and 255) +
                    2 * ((bottom[x] shr 8) and 255) +
                    ((bottom[xp] shr 8) and 255)
                ) / 16

                val blurB = (
                    (top[xm] and 255) +
                    2 * (top[x] and 255) +
                    (top[xp] and 255) +
                    2 * (middle[xm] and 255) +
                    4 * b +
                    2 * (middle[xp] and 255) +
                    (bottom[xm] and 255) +
                    2 * (bottom[x] and 255) +
                    (bottom[xp] and 255)
                ) / 16

                val difference = max(
                    abs(r - blurR),
                    max(
                        abs(g - blurG),
                        abs(b - blurB)
                    )
                )

                if (difference < threshold) {
                    currentOutput[x] = c
                    continue
                }

                val nr = (
                    r + strength * (r - blurR)
                ).toInt().coerceIn(0, 255)

                val ng = (
                    g + strength * (g - blurG)
                ).toInt().coerceIn(0, 255)

                val nb = (
                    b + strength * (b - blurB)
                ).toInt().coerceIn(0, 255)

                currentOutput[x] =
                    (c and -0x1000000) or
                    (nr shl 16) or
                    (ng shl 8) or nb
            }

            // Delay writing by one row. The next iteration still
            // needs the original previous row for its blur.
            if (y > 0) {
                bitmap.setPixels(
                    pendingOutput,
                    0,
                    width,
                    0,
                    y - 1,
                    width,
                    1
                )
            }

            // Swap row buffers.
            for (x in 0 until width) {
                pendingOutput[x] = currentOutput[x]
            }
        }

        // Write the final row.
        bitmap.setPixels(
            pendingOutput,
            0,
            width,
            0,
            height - 1,
            width,
            1
        )
    }

    /**
     * Writes the processed bitmap.
     *
     * JPEG does not preserve transparency.
     * Use PNG or WEBP when transparency matters.
     */
    fun write(
        bitmap: Bitmap,
        output: OutputStream,
        format: Bitmap.CompressFormat =
            Bitmap.CompressFormat.JPEG,
        quality: Int = 88
    ): Boolean {

        return bitmap.compress(
            format,
            quality.coerceIn(1, 100),
            output
        ).also {
            output.flush()
        }
    }

    fun cropImage(
        bitmap: Bitmap,
        x: Int,
        y: Int,
        width: Int,
        height: Int
    ): Bitmap {

        require(
            x >= 0 &&
            y >= 0 &&
            width > 0 &&
            height > 0 &&
            x.toLong() + width <= bitmap.width.toLong() &&
            y.toLong() + height <= bitmap.height.toLong()
        ) {
            "Invalid crop rectangle."
        }

        return Bitmap.createBitmap(
            bitmap,
            x,
            y,
            width,
            height
        )
    }

    /**
     * Resizes an existing bitmap without enlarging it.
     *
     * If no resize is needed, the original bitmap is returned.
     * The caller must not assume the returned bitmap is a copy.
     */
    fun resizeImage(
        bitmap: Bitmap,
        maxWidth: Int,
        maxHeight: Int,
        sharpen: Float = 0.0f
    ): Bitmap {

        require(maxWidth > 0 && maxHeight > 0) {
            "Invalid output dimensions."
        }

        val scale = min(
            1.0,
            min(
                maxWidth.toDouble() / bitmap.width,
                maxHeight.toDouble() / bitmap.height
            )
        )

        val width = max(
            1,
            (bitmap.width * scale).toInt()
        )

        val height = max(
            1,
            (bitmap.height * scale).toInt()
        )

        if (
            width == bitmap.width &&
            height == bitmap.height
        ) {
            if (sharpen > 0f) {
                if (!bitmap.isMutable) {
                    val mutable = bitmap.copy(
                        Bitmap.Config.ARGB_8888,
                        true
                    ) ?: throw IllegalStateException(
                        "Could not create mutable bitmap."
                    )

                    unsharpMask(
                        mutable,
                        sharpen.coerceIn(0f, 1f)
                    )

                    return mutable
                }

                unsharpMask(
                    bitmap,
                    sharpen.coerceIn(0f, 1f)
                )
            }

            return bitmap
        }

        val resized = Bitmap.createScaledBitmap(
            bitmap,
            width,
            height,
            true
        )

        if (sharpen <= 0f) {
            return resized
        }

        val mutable = if (resized.isMutable) {
            resized
        } else {
            resized.copy(
                Bitmap.Config.ARGB_8888,
                true
            ) ?: throw IllegalStateException(
                "Could not create mutable bitmap."
            ).also {
                if (resized !== bitmap) resized.recycle()
            }
        }

        if (mutable !== resized && resized !== bitmap) {
            resized.recycle()
        }

        unsharpMask(
            mutable,
            sharpen.coerceIn(0f, 1f)
        )

        return mutable
    }
}
