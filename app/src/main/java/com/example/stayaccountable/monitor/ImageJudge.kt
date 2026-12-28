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
 * A small picture classifier (SwiftFormer-XS, 3.4 MB), run on the phone. It only reads the pixels it is
 * given: nothing is written or sent.
 */
class ImageJudge(private val context: Context) {
    private val environment by lazy { OrtEnvironment.getEnvironment() }
    private var session: OrtSession? = null
    private val pixels = IntArray(SIZE * SIZE)
    private val values = FloatArray(3 * SIZE * SIZE)

    /** The highest explicit score over the screen's squares, or null when the model cannot run. */
    fun score(screen: Bitmap): Float? = try {
        ImageCheck.squares(screen.width, screen.height).maxOf { square ->
            var part = Bitmap.createBitmap(screen, square.x, square.y, square.side, square.side)
            // Halved in steps: one large shrink would skip most of the pixels.
            while (part.width >= SIZE * 2) part = Bitmap.createScaledBitmap(part, part.width / 2, part.height / 2, true)
            explicit(Bitmap.createScaledBitmap(part, SIZE, SIZE, true))
        }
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
        session?.close()
        session = null
    }

    private fun load(): OrtSession {
        val model = context.assets.openFd("image.onnx").use { asset ->
            asset.createInputStream().channel.use { it.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length) }
        }
        return OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            environment.createSession(model, options)
        }.also { session = it }
    }

    private fun explicit(square: Bitmap): Float {
        val model = session ?: load()
        square.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        for (i in pixels.indices) {
            values[i] = (pixels[i] shr 16 and 255).toFloat()
            values[SIZE * SIZE + i] = (pixels[i] shr 8 and 255).toFloat()
            values[2 * SIZE * SIZE + i] = (pixels[i] and 255).toFloat()
        }
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(values), longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())).use { input ->
            model.run(mapOf("image" to input)).use { result ->
                // Gore, explicit, neither.
                @Suppress("UNCHECKED_CAST")
                return (result[0].value as Array<FloatArray>)[0][1]
            }
        }
    }

    private companion object {
        const val SIZE = 224
        const val TAG = "ImageJudge"
    }
}
