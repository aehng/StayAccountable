package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SketchTest {
    // A screen of 640 by 1280 makes each cell 10 wide and 20 tall.
    private fun encode(vararg boxes: Box) = Sketch.encode(boxes.toList(), 640, 1280)

    @Test fun `a block is four characters and comes back on the grid`() {
        val sketch = encode(Box(100, 200, 300, 260))!!
        assertEquals(5, sketch.length)
        val (tall, blocks) = Sketch.decode(sketch)
        assertEquals(2.0, tall, 0.1)
        assertEquals(listOf(Box(10, 10, 30, 13)), blocks)
    }

    @Test fun `off screen, empty and whole screen blocks are left out`() {
        assertNull(encode(Box(700, 0, 800, 100), Box(10, 10, 10, 90), Box(0, 0, 640, 1280)))
        assertNull(Sketch.encode(listOf(Box(0, 0, 10, 10)), 0, 0))
    }

    @Test fun `past sixty blocks neighbours are merged before any are dropped`() {
        // 100 stacked lines in two columns, each touching the next.
        val lines = (0 until 50).flatMap { row -> listOf(Box(0, row * 20, 300, row * 20 + 20), Box(340, row * 20, 640, row * 20 + 20)) }
        val blocks = Sketch.decode(Sketch.encode(lines, 640, 1280)!!).second
        assertEquals(listOf(Box(0, 0, 30, 50), Box(34, 0, 64, 50)), blocks)
    }

    @Test fun `never more than sixty, keeping the largest`() {
        val small = (0 until 100).map { Box(it % 10 * 60, it / 10 * 100, it % 10 * 60 + 10, it / 10 * 100 + 20) }
        val big = Box(0, 1100, 600, 1280)
        val sketch = Sketch.encode(small + big, 640, 1280)!!
        assertTrue(sketch.length <= 1 + 4 * Sketch.MAX)
        assertTrue(Box(0, 55, 60, 64) in Sketch.decode(sketch).second)
    }

    @Test fun `a spot is the four characters of where a word sat`() {
        val spot = Sketch.spot(Box(100, 200, 300, 260), 640, 1280)
        assertNotNull(spot)
        assertEquals(encode(Box(100, 200, 300, 260))!!.drop(1), spot)
        assertNull(Sketch.spot(Box(0, -50, 640, 0), 640, 1280))
    }

    @Test fun `an entry carries its sketch`() {
        val entry = ScreenEntry()
        entry.sketch = "Kabcd"
        entry.add("lingerie", 5, 5, 1, mapOf("spot" to "abcd"))
        assertEquals("Kabcd", entry.fields()["sketch"])
        assertEquals("abcd", entry.fields()["spot"])
    }
}
