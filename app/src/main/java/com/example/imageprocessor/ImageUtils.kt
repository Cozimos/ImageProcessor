
package com.example.imageprocessor

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.io.OutputStream
import kotlin.math.max

class MainActivity : Activity() {

    private var inputUri: Uri? = null
    private var previewBitmap: Bitmap? = null

    private lateinit var cropView: CropView
    private lateinit var status: TextView
    private lateinit var maxWidth: EditText
    private lateinit var maxHeight: EditText
    private lateinit var quality: EditText
    private lateinit var format: EditText

    companion object {
        private const val PICK_IMAGE = 10
        private const val SAVE_IMAGE = 11
        private const val PREVIEW_LIMIT = 1400
        private const val MAX_PIXELS = 12_000_000L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 20)
        }

        val scroll = ScrollView(this)
        scroll.addView(page)
        setContentView(scroll)

        page.addView(TextView(this).apply {
            text = "Image Processor"
            textSize = 24f
        })

        page.addView(TextView(this).apply {
            text = "Select an image and adjust the crop directly."
            textSize = 14f
        })

        addButton(page, "Choose image") {
            chooseImage()
        }

        cropView = CropView(this).apply {
            setBackgroundColor(0xFF202020.toInt())
        }

        page.addView(
            cropView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(380)
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(12)
            }
        )

        page.addView(TextView(this).apply {
            text = "Crop aspect ratio"
            textSize = 16f
        })

        val ratios = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val ratioOptions = listOf(
            "Free" to 0f,
            "1:1" to 1f,
            "4:3" to 4f / 3f,
            "16:9" to 16f / 9f,
            "3:2" to 3f / 2f
        )

        ratioOptions.forEach { (label, ratio) ->
            ratios.addView(Button(this).apply {
                text = label
                textSize = 11f
                setPadding(2, 2, 2, 2)
                setOnClickListener {
                    cropView.setAspectRatio(ratio)
                }
            }, LinearLayout.LayoutParams(
                0,
                dp(48),
                1f
            ))
        }

        page.addView(ratios)

        addButton(page, "Reset crop") {
            cropView.resetCrop()
        }

        maxWidth = field(page, "Maximum width (px)", "1600")
        maxHeight = field(page, "Maximum height (px)", "1600")

        quality = field(page, "JPEG / WebP quality (1-100)", "88")
        format = field(page, "Output format: JPEG, WEBP or PNG", "JPEG")

        status = TextView(this).apply {
            text = "No image selected."
            textSize = 14f
            setPadding(0, dp(12), 0, dp(12))
        }

        page.addView(status)

        addButton(page, "Process and save image") {
            createOutput()
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun field(
        parent: LinearLayout,
        hintText: String,
        initial: String
    ): EditText {
        val edit = EditText(this).apply {
            hint = hintText
            setSingleLine(true)
            setText(initial)
            textSize = 15f
        }

        parent.addView(
            edit,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        return edit
    }

    private fun addButton(
        parent: LinearLayout,
        label: String,
        action: () -> Unit
    ) {
        parent.addView(Button(this).apply {
            text = label
            setOnClickListener { action() }
        }, ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun chooseImage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        startActivityForResult(intent, PICK_IMAGE)
    }

    private fun loadPreview(uri: Uri) {
        status.text = "Loading image..."

        Thread {
            try {
                val bounds = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }

                contentResolver.openInputStream(uri).use {
                    requireNotNull(it)
                    BitmapFactory.decodeStream(it, null, bounds)
                }

                require(bounds.outWidth > 0 && bounds.outHeight > 0) {
                    "Invalid image."
                }

                var sample = 1

                while (
                    bounds.outWidth / (sample * 2) >= PREVIEW_LIMIT &&
                    bounds.outHeight / (sample * 2) >= PREVIEW_LIMIT
                ) {
                    sample *= 2
                }

                val options = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }

                val bitmap = contentResolver.openInputStream(uri).use {
                    requireNotNull(it)
                    BitmapFactory.decodeStream(it, null, options)
                } ?: throw IllegalArgumentException("Cannot decode image.")

                runOnUiThread {
                    previewBitmap?.recycle()
                    previewBitmap = bitmap

                    cropView.setImage(
                        bitmap,
                        bounds.outWidth,
                        bounds.outHeight
                    )

                    cropView.resetCrop()

                    status.text =
                        "Image: ${bounds.outWidth} × ${bounds.outHeight}"
                }

            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Preview error: ${e.message}"
                    toast("Could not load image.")
                }
            }
        }.start()
    }

    private fun createOutput() {
        if (inputUri == null || previewBitmap == null) {
            toast("Choose an image first.")
            return
        }

        val ext = when (format.text.toString().trim().uppercase()) {
            "PNG" -> "png"
            "WEBP" -> "webp"
            else -> "jpg"
        }

        val mime = when (ext) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }

        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
            putExtra(
                Intent.EXTRA_TITLE,
                "processed_image.$ext"
            )
        }

        startActivityForResult(intent, SAVE_IMAGE)
    }

    @Deprecated("Uses platform activity result API for Android 8 compatibility")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (resultCode != RESULT_OK || data?.data == null) return

        when (requestCode) {
            PICK_IMAGE -> {
                val uri = data.data!!
                inputUri = uri

                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }

                loadPreview(uri)
            }

            SAVE_IMAGE -> {
                processTo(data.data!!)
            }
        }
    }

    private fun processTo(destination: Uri) {
        val source = inputUri ?: return

        val crop = cropView.getCrop()

        val w = maxWidth.text.toString()
            .toIntOrNull()?.coerceIn(1, 12000) ?: 1600

        val h = maxHeight.text.toString()
            .toIntOrNull()?.coerceIn(1, 12000) ?: 1600

        val q = quality.text.toString()
            .toIntOrNull()?.coerceIn(1, 100) ?: 88

        val outputFormat = when (
            format.text.toString().trim().uppercase()
        ) {
            "PNG" -> Bitmap.CompressFormat.PNG
            "WEBP" -> Bitmap.CompressFormat.WEBP
            else -> Bitmap.CompressFormat.JPEG
        }

        status.text = "Processing..."

        Thread {
            try {
                contentResolver.openInputStream(source).use { input ->
                    requireNotNull(input) {
                        "Cannot open source image."
                    }

                    val result = ImageUtils.process(
                        input,
                        crop,
                        w,
                        h,
                        MAX_PIXELS
                    )

                    try {
                        contentResolver.openOutputStream(
                            destination,
                            "w"
                        ).use { output ->
                            requireNotNull(output) {
                                "Cannot create output."
                            }

                            check(
                                ImageUtils.write(
                                    result,
                                    output,
                                    outputFormat,
                                    q
                                )
                            ) {
                                "Image encoding failed."
                            }
                        }
                    } finally {
                        result.recycle()
                    }
                }

                runOnUiThread {
                    status.text = "Saved successfully."
                    toast("Image saved.")
                }

            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Error: ${e.message}"
                    toast("Processing failed.")
                }
            }
        }.start()
    }

    private fun toast(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onDestroy() {
        previewBitmap?.let {
            if (!it.isRecycled) it.recycle()
        }
        super.onDestroy()
    }
}
