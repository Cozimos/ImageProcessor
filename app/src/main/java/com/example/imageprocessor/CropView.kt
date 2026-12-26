
package com.example.imageprocessor

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

class CropView(context: Context) : View(context) {

    private var preview: Bitmap? = null
    private var sourceWidth = 1
    private var sourceHeight = 1

    private val imageRect = RectF()
    private val cropRect = RectF()

    private val imagePaint = Paint(
        Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
    )

    private val overlayPaint = Paint().apply {
        color = Color.argb(155, 0, 0, 0)
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }

    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val handleRadius = 13f
    private val touchRadius = 48f

    private var aspectRatio = 0f
    private var activeHandle = -1
    private var lastX = 0f
    private var lastY = 0f

    companion object {
        private const val NONE = -1
        private const val MOVE = 0
        private const val TOP_LEFT = 1
        private const val TOP_RIGHT = 2
        private const val BOTTOM_LEFT = 3
        private const val BOTTOM_RIGHT = 4
    }

    fun setImage(
        bitmap: Bitmap,
        originalWidth: Int,
        originalHeight: Int
    ) {
        preview = bitmap
        sourceWidth = originalWidth
        sourceHeight = originalHeight

        cropRect.setEmpty()
        requestLayout()
        invalidate()
    }

    fun setAspectRatio(ratio: Float) {
        aspectRatio = ratio.coerceAtLeast(0f)

        if (!cropRect.isEmpty) {
            val cx = cropRect.centerX()
            val cy = cropRect.centerY()

            var w = cropRect.width()
            var h = cropRect.height()

            if (aspectRatio > 0f) {
                if (w / h > aspectRatio) {
                    w = h * aspectRatio
                } else {
                    h = w / aspectRatio
                }
            }

            val scale = min(
                1f,
                min(
                    imageRect.width() / w,
                    imageRect.height() / h
                )
            )

            w *= scale
            h *= scale

            cropRect.set(
                cx - w / 2f,
                cy - h / 2f,
                cx + w / 2f,
                cy + h / 2f
            )

            constrainCrop()
        }

        invalidate()
    }

    fun resetCrop() {
        if (imageRect.isEmpty) return

        val margin = min(
            imageRect.width(),
            imageRect.height()
        ) * 0.06f

        cropRect.set(
            imageRect.left + margin,
            imageRect.top + margin,
            imageRect.right - margin,
            imageRect.bottom - margin
        )

        applyAspectRatio()
        invalidate()
    }

    fun getCrop(): ImageUtils.Crop? {
        if (cropRect.isEmpty || imageRect.isEmpty) return null

        val scaleX = sourceWidth.toFloat() / imageRect.width()
        val scaleY = sourceHeight.toFloat() / imageRect.height()

        val left = ((cropRect.left - imageRect.left) * scaleX)
            .roundToInt().coerceIn(0, sourceWidth - 1)

        val top = ((cropRect.top - imageRect.top) * scaleY)
            .roundToInt().coerceIn(0, sourceHeight - 1)

        val right = ((cropRect.right - imageRect.left) * scaleX)
            .roundToInt().coerceIn(left + 1, sourceWidth)

        val bottom = ((cropRect.bottom - imageRect.top) * scaleY)
            .roundToInt().coerceIn(top + 1, sourceHeight)

        return ImageUtils.Crop(
            left,
            top,
            right - left,
            bottom - top
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val bitmap = preview ?: return

        val scale = min(
            width.toFloat() / bitmap.width,
            height.toFloat() / bitmap.height
        )

        val drawW = bitmap.width * scale
        val drawH = bitmap.height * scale

        val left = (width - drawW) / 2f
        val top = (height - drawH) / 2f

        imageRect.set(
            left,
            top,
            left + drawW,
            top + drawH
        )

        canvas.drawBitmap(bitmap, null, imageRect, imagePaint)

        if (cropRect.isEmpty) {
            resetCrop()
            return
        }

        // Darken the area outside the crop.
        canvas.save()
        canvas.clipRect(imageRect)

        canvas.drawRect(
            imageRect.left,
            imageRect.top,
            imageRect.right,
            cropRect.top,
            overlayPaint
        )

        canvas.drawRect(
            imageRect.left,
            cropRect.bottom,
            imageRect.right,
            imageRect.bottom,
            overlayPaint
        )

        canvas.drawRect(
            imageRect.left,
            cropRect.top,
            cropRect.left,
            cropRect.bottom,
            overlayPaint
        )

        canvas.drawRect(
            cropRect.right,
            cropRect.top,
            imageRect.right,
            cropRect.bottom,
            overlayPaint
        )

        canvas.restore()

        // Rule-of-thirds grid.
        val thirdW = cropRect.width() / 3f
        val thirdH = cropRect.height() / 3f

        for (i in 1..2) {
            val x = cropRect.left + thirdW * i
            val y = cropRect.top + thirdH * i

            canvas.drawLine(
                x, cropRect.top,
                x, cropRect.bottom,
                gridPaint
            )

            canvas.drawLine(
                cropRect.left, y,
                cropRect.right, y,
                gridPaint
            )
        }

        canvas.drawRect(cropRect, borderPaint)

        // Four draggable corner handles.
        drawHandle(canvas, cropRect.left, cropRect.top)
        drawHandle(canvas, cropRect.right, cropRect.top)
        drawHandle(canvas, cropRect.left, cropRect.bottom)
        drawHandle(canvas, cropRect.right, cropRect.bottom)
    }

    private fun drawHandle(
        canvas: Canvas,
        x: Float,
        y: Float
    ) {
        canvas.drawCircle(x, y, handleRadius, handlePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (preview == null || imageRect.isEmpty) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y

                activeHandle = findHandle(event.x, event.y)

                if (activeHandle == NONE &&
                    cropRect.contains(event.x, event.y)
                ) {
                    activeHandle = MOVE
                }

                if (activeHandle == NONE) return false

                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastX
                val dy = event.y - lastY

                when (activeHandle) {
                    MOVE -> moveCrop(dx, dy)
                    TOP_LEFT -> resizeCorner(1, dx, dy)
                    TOP_RIGHT -> resizeCorner(2, dx, dy)
                    BOTTOM_LEFT -> resizeCorner(3, dx, dy)
                    BOTTOM_RIGHT -> resizeCorner(4, dx, dy)
                }

                lastX = event.x
                lastY = event.y

                invalidate()
                return true
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                activeHandle = NONE
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }

        return true
    }

    private fun findHandle(x: Float, y: Float): Int {
        val points = arrayOf(
            floatArrayOf(cropRect.left, cropRect.top),
            floatArrayOf(cropRect.right, cropRect.top),
            floatArrayOf(cropRect.left, cropRect.bottom),
            floatArrayOf(cropRect.right, cropRect.bottom)
        )

        for (i in points.indices) {
            val dx = x - points[i][0]
            val dy = y - points[i][1]

            if (hypot(dx, dy) <= touchRadius) {
                return i + 1
            }
        }

        return NONE
    }

    private fun moveCrop(dx: Float, dy: Float) {
        cropRect.offset(dx, dy)
        constrainCrop()
    }

    private fun resizeCorner(
        corner: Int,
        dx: Float,
        dy: Float
    ) {
        val old = RectF(cropRect)

        when (corner) {
            1 -> {
                cropRect.left += dx
                cropRect.top += dy
            }
            2 -> {
                cropRect.right += dx
                cropRect.top += dy
            }
            3 -> {
                cropRect.left += dx
                cropRect.bottom += dy
            }
            4 -> {
                cropRect.right += dx
                cropRect.bottom += dy
            }
        }

        val minSize = 50f

        if (aspectRatio > 0f) {
            val anchorX = when (corner) {
                1, 3 -> old.right
                else -> old.left
            }

            val anchorY = when (corner) {
                1, 2 -> old.bottom
                else -> old.top
            }

            val movingX = if (corner == 1 || corner == 3) {
                cropRect.left
            } else {
                cropRect.right
            }

            val movingY = if (corner == 1 || corner == 2) {
                cropRect.top
            } else {
                cropRect.bottom
            }

            val signX = if (corner == 1 || corner == 3) -1f else 1f
            val signY = if (corner == 1 || corner == 2) -1f else 1f

            val w = abs(movingX - anchorX)
            val h = abs(movingY - anchorY)

            var newW = max(minSize, max(w, h * aspectRatio))
            var newH = newW / aspectRatio

            val maxW = if (signX < 0) {
                anchorX - imageRect.left
            } else {
                imageRect.right - anchorX
            }

            val maxH = if (signY < 0) {
                anchorY - imageRect.top
            } else {
                imageRect.bottom - anchorY
            }

            val factor = min(
                1f,
                min(maxW / newW, maxH / newH)
            )

            newW *= factor
            newH *= factor

            val x = anchorX + signX * newW
            val y = anchorY + signY * newH

            when (corner) {
                1 -> cropRect.set(x, y, anchorX, anchorY)
                2 -> cropRect.set(anchorX, y, x, anchorY)
                3 -> cropRect.set(x, anchorY, anchorX, y)
                4 -> cropRect.set(anchorX, anchorY, x, y)
            }
        } else {
            if (cropRect.width() < minSize ||
                cropRect.height() < minSize
            ) {
                cropRect.set(old)
            }

            constrainCrop()
        }
    }

    private fun constrainCrop() {
        if (cropRect.width() > imageRect.width()) {
            cropRect.set(
                imageRect.left,
                cropRect.top,
                imageRect.right,
                cropRect.bottom
            )
        }

        if (cropRect.height() > imageRect.height()) {
            cropRect.set(
                cropRect.left,
                imageRect.top,
                cropRect.right,
                imageRect.bottom
            )
        }

        if (cropRect.left < imageRect.left) {
            cropRect.offset(imageRect.left - cropRect.left, 0f)
        }

        if (cropRect.top < imageRect.top) {
            cropRect.offset(0f, imageRect.top - cropRect.top)
        }

        if (cropRect.right > imageRect.right) {
            cropRect.offset(imageRect.right - cropRect.right, 0f)
        }

        if (cropRect.bottom > imageRect.bottom) {
            cropRect.offset(0f, imageRect.bottom - cropRect.bottom)
        }
    }

    private fun applyAspectRatio() {
        if (aspectRatio <= 0f) return

        var w = cropRect.width()
        var h = cropRect.height()

        if (w / h > aspectRatio) {
            w = h * aspectRatio
        } else {
            h = w / aspectRatio
        }

        val cx = cropRect.centerX()
        val cy = cropRect.centerY()

        cropRect.set(
            cx - w / 2f,
            cy - h / 2f,
            cx + w / 2f,
            cy + h / 2f
        )

        constrainCrop()
    }
}
