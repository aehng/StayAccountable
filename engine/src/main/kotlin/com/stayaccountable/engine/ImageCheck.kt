package com.stayaccountable.engine

import kotlin.math.ceil

/** A square part of a picture, in pixels. */
data class Square(val x: Int, val y: Int, val side: Int)

/** The rules for checking pictures of the screen. The model itself runs in the app. */
object ImageCheck {
    /** Strict on purpose: on 500 everyday photos the model never scored this high. */
    private const val THRESHOLD = 0.8f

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

    fun explicit(score: Float) = score >= THRESHOLD
}
