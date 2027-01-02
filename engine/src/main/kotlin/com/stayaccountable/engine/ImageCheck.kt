package com.stayaccountable.engine

import kotlin.math.ceil

/** A square part of a picture, in pixels. */
data class Square(val x: Int, val y: Int, val side: Int)

/**
 * How faint a score gets flagged. A partner picks one; [key] is how it is stored. [HIGH] catches most
 * worn swimwear, much underwear and about 2 in 100 everyday photos. [LOW] flags only near certainty.
 */
enum class Sensitivity(val key: String, val from: Float) {
    HIGH("high", 0.2f),
    MEDIUM("medium", 0.3f),
    LOW("low", 0.9f);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: HIGH
    }
}

/** The rules for checking pictures of the screen. The model itself runs in the app. */
object ImageCheck {
    private const val SURE = 0.9f
    private const val SUSPICIOUS = 0.5f
    private const val CONFIRMED = 0.7f
    internal val WORN = setOf("swimsuit", "bikini", "beachwear", "lingerie", "underwear", "panties", "bra", "bras")
    private val AFFECTION = setOf("kiss", "flirt", "romance")

    /** Whether the listed words on a screen back up a faint picture. Everyday affection words do not. */
    fun supports(words: Collection<String>): Boolean = words.any { it !in AFFECTION }

    /**
     * Whether the screen's words say the picture is of clothes: a shop's "bra" or "bikini", and no strong word.
     * Both models can take a worn set of underwear for more than it is.
     */
    fun clothes(words: Collection<Word>): Boolean = words.any { it.word in WORN } && words.none { it.severity >= 8 }

    /** The model sees one square at a time, so a tall or wide screen is checked end by end. */
    fun squares(width: Int, height: Int): List<Square> {
        val side = minOf(width, height)
        val long = maxOf(width, height)
        val count = ceil(long.toFloat() / side - 0.15f).toInt().coerceAtLeast(1)
        return (0 until count).map { i ->
            val start = if (count == 1) (long - side) / 2 else (long - side) * i / (count - 1)
            if (height > width) Square(0, start, side) else Square(start, 0, side)
        }
    }

    /** Whether the first model's answer is worth asking the second, slower one about. */
    fun suspicious(first: Float) = first >= SUSPICIOUS

    /**
     * One score from the two models. The first often takes underwear in a shop for more than it is, so only
     * what the second confirms counts as sure, and anything else stays faint. [second] is null when it was not asked.
     */
    fun agreed(first: Float, second: Float?): Float = when {
        second == null -> first
        second >= CONFIRMED -> maxOf(first, SURE)
        else -> faint(first)
    }

    /** [score] kept under what counts as sure. */
    fun faint(score: Float) = minOf(score, SURE - 0.01f)

    /**
     * The severity to record for [score], or null for no flag. A faint score counts as medium, which by
     * default waits for the daily summary. A faint picture counts only when the screen's words support it
     * ([supports]); without them, faint scores were wrong far more often than right.
     */
    fun severity(score: Float, level: Sensitivity, supported: Boolean = true): Int? = when {
        score < level.from || (score < SURE && !supported) -> null
        score >= SURE -> 9
        else -> 5
    }

    private const val SMALLEST_PART = 200
    private const val MOST_PARTS = 6
    private const val PART_CONFIRMED = 0.85f

    /** The pictures on a screen worth a look of their own: clipped to the screen, big enough, the largest first. */
    fun parts(pictures: List<Box>, width: Int, height: Int): List<Box> = pictures
        .map { Box(maxOf(0, it.left), maxOf(0, it.top), minOf(width, it.right), minOf(height, it.bottom)) }
        .filter { it.right - it.left >= SMALLEST_PART && it.bottom - it.top >= SMALLEST_PART }
        .distinct().sortedByDescending { (it.right - it.left).toLong() * (it.bottom - it.top) }.take(MOST_PARTS)

    /** What one picture on a screen adds: only a sure result, and it needs the second model to be surer than for
     * the whole screen. Null adds nothing. */
    fun part(first: Float, second: Float?): Float? =
        if (suspicious(first) && second != null && second >= PART_CONFIRMED) maxOf(first, SURE) else null
}
