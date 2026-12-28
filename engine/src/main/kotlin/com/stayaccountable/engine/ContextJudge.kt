package com.stayaccountable.engine

import kotlin.math.sqrt

/** `label` is "likely", "harmless" or "unclear"; `score` is above zero when the text leans explicit. */
data class Judgment(val label: String, val score: Float)

/**
 * Second opinion on a match: is the text nearer to example sentences that are explicit or to innocent
 * ones? It only labels. [Severity] may lower a harmless match, but nothing is hidden.
 */
class ContextJudge(
    private val embed: (String) -> FloatArray,
    explicit: List<String>,
    innocent: List<String>,
    private val margin: Float = 0.05f,
) {
    private val explicit by lazy { explicit.map(embed) }
    private val innocent by lazy { innocent.map(embed) }

    fun judge(text: String): Judgment {
        val vector = embed(text)
        val score = explicit.maxOf { similarity(vector, it) } - innocent.maxOf { similarity(vector, it) }
        val label = when {
            score > margin -> "likely"
            score < -margin -> "harmless"
            else -> "unclear"
        }
        return Judgment(label, score)
    }

    private fun similarity(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        var first = 0f
        var second = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            first += a[i] * a[i]
            second += b[i] * b[i]
        }
        return if (first == 0f || second == 0f) 0f else dot / sqrt(first * second)
    }
}
