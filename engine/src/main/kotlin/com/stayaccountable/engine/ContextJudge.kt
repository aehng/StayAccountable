package com.stayaccountable.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** `label` is "likely", "harmless" or "unclear"; `score` is above zero when the model leans explicit. */
data class Judgment(val label: String, val score: Float)

/**
 * Second opinion on a match. [model] is the on-phone classifier's answer for the words around it: three
 * numbers, one each for ordinary, about sex or the body without being pornographic, and explicit.
 * "Likely" is explicit, "harmless" is ordinary, and what lies between is "unclear".
 */
class ContextJudge(private val model: (String) -> FloatArray) {
    fun judge(text: String): Judgment {
        val (ordinary, between, explicit) = model(text)
        // The log-odds that it is explicit.
        val most = max(ordinary, between)
        val score = explicit - (most + ln(1 + exp(min(ordinary, between) - most)))
        val label = when {
            score >= LIKELY -> "likely"
            ordinary > between && score < LEANING -> "harmless"
            else -> "unclear"
        }
        return Judgment(label, score)
    }

    private companion object {
        const val LIKELY = 0f
        const val LEANING = -1f
    }
}
