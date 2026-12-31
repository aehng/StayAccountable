package com.example.stayaccountable.monitor

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.stayaccountable.engine.ImageCheck
import java.nio.FloatBuffer
import java.nio.channels.FileChannel

/**
 * Two picture classifiers, run on the phone: a small one (SwiftFormer-XS, 3.4 MB) on every picture, and a more
 * careful one (ViT-tiny, 6.8 MB) asked only when the first is suspicious. They only read the pixels they are
 * given: nothing is written or sent.
 */
class ImageJudge(private val context: Context) {
    private val environment by lazy { OrtEnvironment.getEnvironment() }
    // Gore, explicit, neither.
    private val first = Model("image.onnx", 224, 1)
    // Explicit, safe.
    private val second = Model("image-second.onnx", 384, 0)

    /** How explicit the screen is, as [ImageCheck.agreed] puts the two answers together, or null when the models cannot run. */
    fun score(screen: Bitmap): Float? = try {
        val found = first.highest(screen)
        ImageCheck.agreed(found, if (ImageCheck.suspicious(found)) second.highest(screen) else null)
    } catch (e: Exception) {
        Log.w(TAG, "Could not check the picture", e)
        null
    } catch (e: UnsatisfiedLinkError) {
        Log.w(TAG, "The model library is not available on this device", e)
        null
    } catch (e: OutOfMemoryError) {
        Log.w(TAG, "Not enough memory to check the picture", e)
        null
    }

    fun close() {
        first.close()
        second.close()
    }

    /** One model, taking pictures [size] pixels square, whose answer at [explicit] is how explicit they are. */
    private inner class Model(private val file: String, private val size: Int, private val explicit: Int) {
        private var session: OrtSession? = null

        /** The highest explicit score over the screen's squares. */
        fun highest(screen: Bitmap): Float = ImageCheck.squares(screen.width, screen.height).maxOf { square ->
            var part = Bitmap.createBitmap(screen, square.x, square.y, square.side, square.side)
            // Halved in steps: one large shrink would skip most of the pixels.
            while (part.width >= size * 2) part = Bitmap.createScaledBitmap(part, part.width / 2, part.height / 2, true)
            ask(Bitmap.createScaledBitmap(part, size, size, true))
        }

        fun close() {
            session?.close()
            session = null
        }

        private fun load(): OrtSession {
            val model = context.assets.openFd(file).use { asset ->
                asset.createInputStream().channel.use { it.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length) }
            }
            return OrtSession.SessionOptions().use { options ->
                options.setIntraOpNumThreads(2)
                environment.createSession(model, options)
            }.also { session = it }
        }

        private fun ask(square: Bitmap): Float {
            val model = session ?: load()
            val pixels = IntArray(size * size)
            val values = FloatArray(3 * size * size)
            square.getPixels(pixels, 0, size, 0, 0, size, size)
            for (i in pixels.indices) {
                values[i] = (pixels[i] shr 16 and 255).toFloat()
                values[size * size + i] = (pixels[i] shr 8 and 255).toFloat()
                values[2 * size * size + i] = (pixels[i] and 255).toFloat()
            }
            OnnxTensor.createTensor(environment, FloatBuffer.wrap(values), longArrayOf(1, 3, size.toLong(), size.toLong())).use { input ->
                model.run(mapOf("image" to input)).use { result ->
                    @Suppress("UNCHECKED_CAST")
                    return (result[0].value as Array<FloatArray>)[0][explicit]
                }
            }
        }
    }

    private companion object {
        const val TAG = "ImageJudge"
    }
}
