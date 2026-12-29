package com.stayaccountable.engine

/** A rectangle: screen pixels going in, grid cells coming out. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * A rough drawing of where things sat on a screen, with nothing of what they were. The screen is a
 * grid of 64 by 64 and each block four characters: left, top, width and height. The first character
 * is the screen's height over its width, in sixteenths.
 */
object Sketch {
    const val MAX = 60
    private const val GRID = 64
    private const val CODE = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun encode(boxes: List<Box>, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0) return null
        var cells = boxes.mapNotNull { cell(it, width, height) }.distinct()
            // A background the size of the screen says nothing and would cover the rest.
            .filterNot { area(it) > GRID * GRID * 9 / 10 }
        var gap = 0
        while (cells.size > MAX && gap <= 2) cells = merge(cells, gap++)
        if (cells.size > MAX) cells = cells.sortedByDescending(::area).take(MAX)
        if (cells.isEmpty()) return null
        val tall = CODE[(height * 16 / width).coerceIn(1, GRID - 1)]
        return tall + cells.sortedWith(compareBy({ it.top }, { it.left })).joinToString("", transform = ::code)
    }

    /** Where one thing sat, to draw over the sketch. */
    fun spot(box: Box, width: Int, height: Int): String? =
        if (width <= 0 || height <= 0) null else cell(box, width, height)?.let(::code)

    /** The screen's height over its width, and the blocks in grid cells. */
    fun decode(sketch: String): Pair<Double, List<Box>> =
        CODE.indexOf(sketch[0]) / 16.0 to sketch.drop(1).chunked(4).mapNotNull(::box)

    fun box(four: String): Box? {
        if (four.length != 4) return null
        val (x, y, w, h) = four.map(CODE::indexOf)
        return if (minOf(x, y, w, h) < 0) null else Box(x, y, x + w + 1, y + h + 1)
    }

    private fun cell(box: Box, width: Int, height: Int): Box? {
        val left = box.left.coerceIn(0, width)
        val top = box.top.coerceIn(0, height)
        val right = box.right.coerceIn(0, width)
        val bottom = box.bottom.coerceIn(0, height)
        if (right <= left || bottom <= top) return null
        return Box(left * GRID / width, top * GRID / height, (right * GRID + width - 1) / width, (bottom * GRID + height - 1) / height)
    }

    private fun code(box: Box) =
        charArrayOf(CODE[box.left], CODE[box.top], CODE[box.right - box.left - 1], CODE[box.bottom - box.top - 1]).concatToString()

    private fun area(box: Box) = (box.right - box.left) * (box.bottom - box.top)

    /** Joins blocks that sit in one column or one row and are no more than [gap] cells apart. */
    private fun merge(cells: List<Box>, gap: Int): List<Box> {
        val out = ArrayList<Box>()
        for (next in cells.sortedWith(compareBy({ it.top }, { it.left }))) {
            var joined = next
            while (true) {
                val other = out.indexOfFirst { near(it, joined, gap) }
                if (other < 0) break
                val o = out.removeAt(other)
                joined = Box(minOf(o.left, joined.left), minOf(o.top, joined.top), maxOf(o.right, joined.right), maxOf(o.bottom, joined.bottom))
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
