package com.stayaccountable.engine

/** `label` is "likely", "harmless" or "unclear"; `score` is above zero when the model leans explicit. */
data class Judgment(val label: String, val score: Float)

/**
 * Second opinion on a match. [margin] is the on-phone classifier's answer for the words around it: the
 * log-odds that they are explicit. The model is very sure of itself, so "likely" asks for a high margin,
 * which let through about one harmless sentence in twenty when it was chosen.
 */
class ContextJudge(private val margin: (String) -> Float) {
    fun judge(text: String): Judgment {
        val score = margin(text)
        val label = when {
            score >= LIKELY -> "likely"
            score < 0f -> "harmless"
            else -> "unclear"
        }
        return Judgment(label, score)
    }

    private companion object {
        // 0.9996 as a probability.
        const val LIKELY = 7.8f
    }
}
