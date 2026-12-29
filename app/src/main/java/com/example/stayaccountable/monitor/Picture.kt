package com.example.stayaccountable.monitor

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.util.Log
import android.view.Display
import androidx.annotation.RequiresApi
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.stayaccountable.engine.PictureRead
import java.util.concurrent.Executor

/**
 * Reads the text in a picture of the screen with Google's on-phone recogniser. The picture is held in
 * memory only, never written or sent, and dropped as soon as the text is out of it.
 */
@RequiresApi(Build.VERSION_CODES.R)
class Picture(private val service: AccessibilityService, private val executor: Executor) {
    private val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private var last: IntArray? = null
    private var busy = false

    /** Takes one picture of the screen for [use], which must not keep it: it is dropped on return. */
    fun look(use: (Bitmap) -> Unit) {
        if (busy) return
        busy = true
        take { bitmap ->
            try {
                use(bitmap)
            } finally {
                bitmap.recycle()
                busy = false
            }
        }
    }

    /** Calls [onText] with each block of text and where it sat, only when the screen has changed. */
    fun read(onText: (List<Pair<String, Rect?>>) -> Unit) {
        if (busy) return
        busy = true
        take { bitmap ->
            val small = thumbnail(bitmap)
            if (!PictureRead.changed(last, small)) {
                bitmap.recycle()
                busy = false
                return@take
            }
            last = small
            reader.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener(executor) { found ->
                    onText(found.textBlocks.map { block -> block.lines.joinToString(" ") { it.text } to block.boundingBox })
                }
                .addOnFailureListener(executor) { Log.w(TAG, "Could not read the picture", it) }
                .addOnCompleteListener(executor) {
                    bitmap.recycle()
                    busy = false
                }
        }
    }

    private fun take(use: (Bitmap) -> Unit) {
        service.takeScreenshot(
            Display.DEFAULT_DISPLAY,
            executor,
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                    val bitmap = screenshot.hardwareBuffer.use { buffer ->
                        Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    }
                    if (bitmap == null) busy = false else use(bitmap)
                }

                // Protected windows, such as a browser's secret mode, refuse. There is nothing to read then.
                override fun onFailure(errorCode: Int) {
                    Log.i(TAG, "No picture: $errorCode")
                    busy = false
                }
            },
        )
    }

    fun close() = reader.close()

    // The top strip holds the clock and battery, so it is left out of the comparison.
    private fun thumbnail(bitmap: Bitmap): IntArray {
        val small = Bitmap.createScaledBitmap(bitmap, 36, 76, true)
        val grey = IntArray(36 * 72) { i ->
            val pixel = small.getPixel(i % 36, 4 + i / 36)
            ((pixel shr 16 and 255) + (pixel shr 8 and 255) + (pixel and 255)) / 3
        }
        if (small !== bitmap) small.recycle()
        return grey
    }

    private companion object {
        const val TAG = "Picture"
    }
}
