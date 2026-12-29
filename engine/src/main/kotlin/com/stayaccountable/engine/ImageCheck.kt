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

    /**
     * The severity to record for [score], or null for no flag. A faint score counts as medium, which by
     * default waits for the daily summary.
     */
    fun severity(score: Float, level: Sensitivity): Int? = when {
        score < level.from -> null
        score >= SURE -> 9
        else -> 5
    }
}
