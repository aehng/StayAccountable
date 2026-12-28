package com.example.stayaccountable.monitor

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder
import com.stayaccountable.engine.ContextJudge
import com.stayaccountable.engine.Judgment

/** Google's text embedder, run on the phone. Loaded at the first match, not before. */
class Judge(private val context: Context) {
    private var embedder: TextEmbedder? = null
    private val judge = ContextJudge(::embed, EXPLICIT, INNOCENT)

    /** Null when the model cannot run; the match is recorded either way. */
    fun judge(text: String): Judgment? = try {
        judge.judge(text)
    } catch (e: Exception) {
        Log.w("Judge", "Could not judge the context", e)
        null
    } catch (e: UnsatisfiedLinkError) {
        Log.w("Judge", "The model library is not available on this device", e)
        null
    }

    fun close() {
        embedder?.close()
        embedder = null
    }

    private fun embed(text: String): FloatArray {
        val model = embedder ?: TextEmbedder.createFromOptions(
            context,
            TextEmbedder.TextEmbedderOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("universal_sentence_encoder.tflite").build())
                .build(),
        ).also { embedder = it }
        return model.embed(text).embeddingResult().embeddings().first().floatEmbedding()
    }

    private companion object {
        val EXPLICIT = listOf(
            "Watch free porn videos",
            "Hot naked girls having sex",
            "Send me nudes tonight",
            "I want to have sex with you",
            "Explicit adult content, 18 and over only",
            "Sexy lingerie photos and private videos",
            "Live cam show, chat with horny models",
            "He fantasized about her naked body",
        )
        val INNOCENT = listOf(
            "Patient intake form: sex, male or female, date of birth",
            "Medical history questions from your doctor",
            "Your test results are ready: breast imaging was normal",
            "Gynecologist appointment for a routine pelvic exam",
            "Nurse notes describing a patient's symptoms",
            "Please select your gender on this application",
            "Breast cancer screening appointment reminder",
            "The doctor discussed sexual health and symptoms",
            "News report about a new law on sex education in schools",
            "Recipe for roasted chicken breast with vegetables",
            "Shop swimwear and underwear for the whole family",
            "Policy against sexual harassment in the workplace",
            "Biology lesson on how plants and animals reproduce",
        )
    }
}
