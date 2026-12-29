package com.stayaccountable.engine

import kotlin.math.roundToInt

/** A rectangle: screen pixels going in, grid cells coming out. [kind] says what sat there. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int, val kind: Int = 0)

/**
 * A drawing of where things sat on a screen and what sort of thing each was, with none of what they
 * held. It starts with `~` and the screen's height over its width in sixteenths. Each block is then
 * five characters, 30 bits: left (64 across), top (128 down), width, height and kind.
 *
 * Kinds 0 to 11 are text: (lines - 1) * 3 + how full the last line is (a third, two thirds, all),
 * four lines standing for four or more.
 */
object Sketch {
    const val MAX = 100
    const val PICTURE = 12
    const val BUTTON = 13
    const val FIELD = 14
    const val CARD = 15
    /** A block from a sketch saved before blocks had kinds. */
    const val PLAIN = -1
    private const val ACROSS = 64
    private const val DOWN = 128
    private const val CODE = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    /** The kind of a run of [chars] characters in a box, where a line of ordinary text is [line] pixels high. */
    fun text(chars: Int, width: Int, height: Int, line: Int): Int {
        val rows = height.toDouble() / line.coerceAtLeast(1)
        // Ordinary letters are a little under half as wide as the line is high.
        val needed = chars * line * 0.42 / width.coerceAtLeast(1)
        // Short words in a tall box are one line of big letters.
        val lines = if (needed * rows <= 1.2) 1 else rows.roundToInt().coerceIn(1, 4)
        val last = if (lines == 1) needed * rows.coerceAtLeast(1.0) else needed % 1
        val full = if (last <= 0 || last > 0.75) 2 else if (last > 0.4) 1 else 0
        return (lines - 1) * 3 + if (needed >= lines) 2 else full
    }

    /** What to draw for one thing on screen, or null for a holder with nothing of its own to show. */
    fun what(
        className: String, editable: Boolean, clickable: Boolean, leaf: Boolean, chars: Int, described: Boolean,
        box: Box, width: Int, height: Int, line: Int,
    ): Int? {
        val area = (box.right - box.left).toLong() * (box.bottom - box.top)
        val screen = width.toLong() * height
        val name = className.substringAfterLast('.')
        return when {
            editable -> FIELD
            "Button" in name || "Switch" in name || "CheckBox" in name -> BUTTON
            "Image" in name -> PICTURE
            // A holder with text of its own is drawn only when small: a page's title would cover the page.
            chars > 0 && (leaf || area < screen / 4) -> text(chars, box.right - box.left, box.bottom - box.top, line)
            // Nothing to read but something to see: a map, a video, a drawing.
            leaf && described && area >= screen / 50 -> PICTURE
            leaf && clickable -> BUTTON
            leaf && described -> PICTURE
            // Rows, tiles and cards that can be tapped give a screen its shape.
            !leaf && clickable && area >= screen / 100 && area < screen / 2 -> CARD
            else -> null
        }
    }

    fun encode(boxes: List<Box>, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0) return null
        var cells = boxes.mapNotNull { cell(it, width, height, DOWN) }.distinctBy { it.copy(kind = 0) }
            // A background the size of the screen says nothing and would cover the rest.
            .filterNot { area(it) > ACROSS * DOWN * 9 / 10 }
        var gap = 0
        while (cells.size > MAX && gap <= 4) cells = merge(cells, gap++)
        if (cells.size > MAX) cells = cells.sortedByDescending(::area).take(MAX)
        if (cells.isEmpty()) return null
        val tall = CODE[(height * 16 / width).coerceIn(1, 63)]
        // Holders first, so that what they hold is drawn over them.
        val ordered = cells.sortedWith(compareBy({ it.kind != CARD }, { it.top }, { it.left }))
        return "~$tall" + ordered.joinToString("", transform = ::code)
    }

    /** Where one word sat, to draw over the sketch: four characters on a grid of 64 by 64. */
    fun spot(box: Box, width: Int, height: Int): String? = if (width <= 0 || height <= 0) null else
        cell(box, width, height, ACROSS)?.let {
            charArrayOf(CODE[it.left], CODE[it.top], CODE[it.right - it.left - 1], CODE[it.bottom - it.top - 1]).concatToString()
        }

    /** The screen's height over its width, and the blocks on the grid of 64 by 128. */
    fun decode(sketch: String): Pair<Double, List<Box>> = if (sketch.startsWith("~")) {
        CODE.indexOf(sketch[1]) / 16.0 to sketch.drop(2).chunked(5).mapNotNull(::block)
    } else {
        CODE.indexOf(sketch[0]) / 16.0 to sketch.drop(1).chunked(4).mapNotNull { four -> box(four)?.copy(kind = PLAIN) }
    }

    /** A spot, on the same grid as the blocks. */
    fun box(four: String): Box? {
        if (four.length != 4) return null
        val (x, y, w, h) = four.map(CODE::indexOf)
        return if (minOf(x, y, w, h) < 0) null else Box(x, y * 2, x + w + 1, (y + h + 1) * 2)
    }

    private fun block(five: String): Box? {
        if (five.length != 5) return null
        var value = 0
        for (c in five) value = value * 64 + CODE.indexOf(c).also { if (it < 0) return null }
        val kind = value % 16
        val h = value / 16 % DOWN
        val w = value / 16 / DOWN % ACROSS
        val top = value / 16 / DOWN / ACROSS % DOWN
        val left = value / 16 / DOWN / ACROSS / DOWN
        return Box(left, top, left + w + 1, top + h + 1, kind)
    }

    private fun code(box: Box): String {
        var value = box.left
        value = value * DOWN + box.top
        value = value * ACROSS + (box.right - box.left - 1)
        value = value * DOWN + (box.bottom - box.top - 1)
        value = value * 16 + box.kind
        return CharArray(5) { CODE[value shr (24 - it * 6) and 63] }.concatToString()
    }

    private fun cell(box: Box, width: Int, height: Int, down: Int): Box? {
        val left = box.left.coerceIn(0, width)
        val top = box.top.coerceIn(0, height)
        val right = box.right.coerceIn(0, width)
        val bottom = box.bottom.coerceIn(0, height)
        if (right <= left || bottom <= top) return null
        // To the nearest line of the grid, and never nothing: rounding outwards makes neighbours touch.
        val x = (left.toDouble() * ACROSS / width).roundToInt().coerceAtMost(ACROSS - 1)
        val y = (top.toDouble() * down / height).roundToInt().coerceAtMost(down - 1)
        return Box(
            x, y,
            (right.toDouble() * ACROSS / width).roundToInt().coerceIn(x + 1, ACROSS),
            (bottom.toDouble() * down / height).roundToInt().coerceIn(y + 1, down),
            box.kind,
        )
    }

    private fun area(box: Box) = (box.right - box.left) * (box.bottom - box.top)

    /** Joins text that sits in one column or one row and is no more than [gap] cells apart. */
    private fun merge(cells: List<Box>, gap: Int): List<Box> {
        val out = ArrayList<Box>()
        for (next in cells.sortedWith(compareBy({ it.top }, { it.left }))) {
            var joined = next
            while (joined.kind < PICTURE) {
                val other = out.indexOfFirst { it.kind < PICTURE && near(it, joined, gap) }
                if (other < 0) break
                val o = out.removeAt(other)
                // Text put together is several full lines.
                joined = Box(minOf(o.left, joined.left), minOf(o.top, joined.top), maxOf(o.right, joined.right), maxOf(o.bottom, joined.bottom), 11)
            }
            out.add(joined)
        }
        return out
    }

    private fun near(a: Box, b: Box, gap: Int): Boolean {
        val across = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val down = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        // Most of the narrower one's width or height is shared, and the space between is small.
        val stacked = across * 2 >= minOf(a.right - a.left, b.right - b.left) && -down <= gap
        val beside = down * 2 >= minOf(a.bottom - a.top, b.bottom - b.top) && -across <= gap
        return stacked || beside
    }
}
