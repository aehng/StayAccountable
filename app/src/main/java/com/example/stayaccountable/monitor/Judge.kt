package com.example.stayaccountable.monitor

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import com.stayaccountable.engine.ContextJudge
import com.stayaccountable.engine.Judgment
import com.stayaccountable.engine.WordPiece
import java.nio.channels.FileChannel

/** The context classifier (DistilBERT), run on the phone. Loaded at the first match, not before. */
class Judge(private val context: Context) {
    private val environment by lazy { OrtEnvironment.getEnvironment() }
    private val tokens by lazy { WordPiece(context.assets.open("context-vocab.txt").bufferedReader().use { it.readLines() }) }
    private var session: OrtSession? = null
    private val judge = ContextJudge(::answer)

    /** Null when the model cannot run; the match is recorded either way. */
    fun judge(text: String): Judgment? = try {
        judge.judge(text)
    } catch (e: Exception) {
        Log.w("Judge", "Could not judge the context", e)
        null
    } catch (e: UnsatisfiedLinkError) {
        Log.w("Judge", "The model library is not available on this device", e)
        null
    } catch (e: OutOfMemoryError) {
        Log.w("Judge", "Not enough memory for the model", e)
        null
    }

    /** Frees the model's memory. The next match loads it again. */
    fun close() {
        session?.close()
        session = null
    }

    private fun load(): OrtSession {
        // Mapped from the installed app, so it is neither copied nor held on the heap.
        val model = context.assets.openFd("context.onnx").use { asset ->
            asset.createInputStream().channel.use { it.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length) }
        }
        return OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            environment.createSession(model, options)
        }.also { session = it }
    }

    /** How ordinary, how suggestive and how explicit the text is. */
    private fun answer(text: String): FloatArray {
        val model = session ?: load()
        val ids = tokens.encode(text)
        OnnxTensor.createTensor(environment, arrayOf(ids)).use { input ->
            OnnxTensor.createTensor(environment, arrayOf(LongArray(ids.size) { 1L })).use { mask ->
                model.run(mapOf("input_ids" to input, "attention_mask" to mask)).use { result ->
                    @Suppress("UNCHECKED_CAST")
                    return (result[0].value as Array<FloatArray>)[0]
                }
            }
        }
    }
}
