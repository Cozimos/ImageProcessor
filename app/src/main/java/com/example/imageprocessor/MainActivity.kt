package com.example.imageprocessor

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.OutputStream

class MainActivity : Activity() {
    private var inputUri: Uri? = null
    private lateinit var status: TextView
    private lateinit var maxWidth: EditText
    private lateinit var maxHeight: EditText
    private lateinit var cropX: EditText
    private lateinit var cropY: EditText
    private lateinit var cropW: EditText
    private lateinit var cropH: EditText
    private lateinit var quality: EditText
    private lateinit var format: EditText

    companion object {
        private const val PICK_IMAGE = 10
        private const val SAVE_IMAGE = 11
        private const val DEFAULT_MAX_PIXELS = 24_000_000L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 18, 20, 20)
        }
        val scroll = ScrollView(this)
        scroll.addView(page)
        setContentView(scroll)

        page.addView(TextView(this).apply {
            text = "Image Processor"
            textSize = 24f
        })
        page.addView(TextView(this).apply {
            text = "Crop, resize and reduce image file size. Choose an image, set optional values, then save."
            textSize = 14f
        })
        addButton(page, "Choose image") { chooseImage() }
        maxWidth = field(page, "Maximum width (px)", "1600")
        maxHeight = field(page, "Maximum height (px)", "1600")
        page.addView(TextView(this).apply {
            text = "Optional crop rectangle (leave all blank to skip)"
            textSize = 16f
        })
        cropX = field(page, "Crop X", "")
        cropY = field(page, "Crop Y", "")
        cropW = field(page, "Crop width", "")
        cropH = field(page, "Crop height", "")
        quality = field(page, "Quality 1-100 (JPEG/WEBP)", "78")
        format = field(page, "Output format: JPEG, WEBP or PNG", "JPEG")
        addButton(page, "Process and choose save location") { createOutput() }
        status = TextView(this).apply {
            text = "No image selected."
            textSize = 14f
            setPadding(0, 16, 0, 0)
        }
        page.addView(status)
    }

    private fun field(parent: LinearLayout, hintText: String, initial: String): EditText {
        val edit = EditText(this).apply {
            hint = hintText
            setSingleLine(true)
            setText(initial)
            textSize = 15f
        }
        parent.addView(edit, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        return edit
    }

    private fun addButton(parent: LinearLayout, label: String, action: () -> Unit) {
        parent.addView(Button(this).apply {
            text = label
            setOnClickListener { action() }
        }, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun chooseImage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(intent, PICK_IMAGE)
    }

    private fun createOutput() {
        if (inputUri == null) {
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
            putExtra(Intent.EXTRA_TITLE, "processed_image.$ext")
        }
        startActivityForResult(intent, SAVE_IMAGE)
    }

    @Deprecated("Uses platform activity result API for compatibility with a minimal dependency set")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        when (requestCode) {
            PICK_IMAGE -> {
                inputUri = data.data
                try {
                    contentResolver.takePersistableUriPermission(
                        data.data!!, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) { }
                status.text = "Image selected: ${data.data}"
            }
            SAVE_IMAGE -> {
                val destination = data.data ?: return
                processTo(destination)
            }
        }
    }

    private fun processTo(destination: Uri) {
        val source = inputUri ?: return
        val crop: ImageUtils.Crop?
        val w: Int
        val h: Int
        val q: Int
        val outputFormat: Bitmap.CompressFormat
        try {
            crop = readCrop()
            w = maxWidth.text.toString().toIntOrNull()?.coerceIn(1, 12000) ?: 1600
            h = maxHeight.text.toString().toIntOrNull()?.coerceIn(1, 12000) ?: 1600
            q = quality.text.toString().toIntOrNull()?.coerceIn(1, 100) ?: 78
            outputFormat = when (format.text.toString().trim().uppercase()) {
                "PNG" -> Bitmap.CompressFormat.PNG
                "WEBP" -> Bitmap.CompressFormat.WEBP
                else -> Bitmap.CompressFormat.JPEG
            }
        } catch (e: Exception) {
            toast(e.message ?: "Invalid settings.")
            return
        }
        status.text = "Processing..."
        Thread {
            try {
                contentResolver.openInputStream(source).use { input ->
                    requireNotNull(input) { "Cannot open selected image." }
                    val result = ImageUtils.process(
                        input, crop, w, h, DEFAULT_MAX_PIXELS
                    )
                    try {
                        contentResolver.openOutputStream(destination, "w").use { out ->
                            requireNotNull(out) { "Cannot create output file." }
                            val ok = ImageUtils.write(result, out, outputFormat, q)
                            check(ok) { "Image encoding failed." }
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
                    status.text = "Error: ${e.message ?: "Processing failed"}"
                    toast("Processing failed.")
                }
            }
        }.start()
    }

    private fun readCrop(): ImageUtils.Crop? {
        val values = listOf(cropX, cropY, cropW, cropH).map {
            it.text.toString().trim().takeIf(String::isNotEmpty)?.toIntOrNull()
        }
        if (values.all { it == null }) return null
        require(values.all { it != null }) { "Fill all four crop fields, or leave all blank." }
        val v = values.map { it!! }
        return ImageUtils.Crop(v[0], v[1], v[2], v[3])
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
