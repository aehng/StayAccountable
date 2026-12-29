package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SketchTest {
    // A screen of 640 by 1280 makes each cell 10 wide and 10 tall.
    private fun encode(vararg boxes: Box) = Sketch.encode(boxes.toList(), 640, 1280)

    @Test fun `a block is five characters and comes back on the grid with what it was`() {
        val sketch = encode(Box(100, 200, 300, 260, Sketch.PICTURE))!!
        assertEquals(7, sketch.length)
        assertEquals('~', sketch[0])
        val (tall, blocks) = Sketch.decode(sketch)
        assertEquals(2.0, tall, 0.1)
        assertEquals(listOf(Box(10, 20, 30, 26, Sketch.PICTURE)), blocks)
    }

    @Test fun `the largest block and kind still fit`() {
        val corner = Box(630, 1270, 640, 1280, Sketch.CARD)
        val wide = Box(0, 0, 640, 1100, Sketch.CARD)
        assertEquals(listOf(Box(0, 0, 64, 110, Sketch.CARD), Box(63, 127, 64, 128, Sketch.CARD)), Sketch.decode(encode(corner, wide)!!).second)
    }

    @Test fun `text says how many lines it was and how full the last one`() {
        // Lines 40 pixels high, so about 24 characters across 400 pixels.
        fun kind(chars: Int, height: Int) = Sketch.text(chars, 400, height, 40)
        assertEquals(0, kind(6, 40))
        assertEquals(1, kind(14, 40))
        assertEquals(2, kind(24, 40))
        assertEquals(3 * 2 + 1, kind(60, 120))
        assertEquals(3 * 3 + 2, kind(500, 800))
        // A heading is one line of big letters, not two of small ones.
        assertEquals(1, kind(7, 80))
    }

    @Test fun `what a thing is decides how it is drawn, and empty holders are not drawn`() {
        fun what(cls: String, editable: Boolean = false, clickable: Boolean = false, leaf: Boolean = true, chars: Int = 0, described: Boolean = false, height: Int = 100) =
            Sketch.what(cls, editable, clickable, leaf, chars, described, Box(0, 0, 400, height), 1000, 2000, 40)
        assertEquals(Sketch.FIELD, what("android.widget.EditText", editable = true, chars = 3))
        assertEquals(Sketch.PICTURE, what("android.widget.Image"))
        assertEquals(Sketch.BUTTON, what("android.widget.ImageButton"))
        assertEquals(Sketch.BUTTON, what("android.view.View", clickable = true))
        assertEquals(Sketch.text(12, 400, 100, 40), what("android.widget.TextView", chars = 12))
        assertEquals(Sketch.PICTURE, what("android.view.View", described = true, height = 600))
        assertEquals(Sketch.CARD, what("android.view.ViewGroup", clickable = true, leaf = false, height = 300))
        assertNull(what("android.view.View"))
        assertNull(what("android.widget.FrameLayout", leaf = false))
        // A page's own title covers the page: not a thing on it.
        assertNull(what("android.webkit.WebView", leaf = false, chars = 20, height = 1900))
    }

    @Test fun `off screen, empty and whole screen blocks are left out`() {
        assertNull(encode(Box(700, 0, 800, 100), Box(10, 10, 10, 90), Box(0, 0, 640, 1280)))
        assertNull(Sketch.encode(listOf(Box(0, 0, 10, 10)), 0, 0))
    }

    @Test fun `past a hundred blocks neighbouring text is merged before any is dropped`() {
        // 160 stacked lines in two columns, each touching the next.
        val lines = (0 until 80).flatMap { row -> listOf(Box(0, row * 10, 300, row * 10 + 10), Box(340, row * 10, 640, row * 10 + 10)) }
        val blocks = Sketch.decode(Sketch.encode(lines, 640, 1280)!!).second
        assertEquals(listOf(Box(0, 0, 30, 80, 11), Box(34, 0, 64, 80, 11)), blocks)
    }

    @Test fun `never more than a hundred, keeping the largest`() {
        val small = (0 until 150).map { Box(it % 10 * 60, it / 10 * 60, it % 10 * 60 + 20, it / 10 * 60 + 20, Sketch.BUTTON) }
        val big = Box(0, 1100, 600, 1280, Sketch.PICTURE)
        val blocks = Sketch.decode(Sketch.encode(small + big, 640, 1280)!!).second
        assertEquals(Sketch.MAX, blocks.size)
        assertTrue(Box(0, 110, 60, 128, Sketch.PICTURE) in blocks)
    }

    @Test fun `sketches saved before kinds still draw`() {
        val (tall, blocks) = Sketch.decode("gKKTC")
        assertEquals(2.0, tall, 0.1)
        assertEquals(listOf(Box(10, 20, 30, 26, Sketch.PLAIN)), blocks)
    }

    @Test fun `a spot is four characters on the coarser grid`() {
        val spot = Sketch.spot(Box(100, 200, 300, 260), 640, 1280)
        assertNotNull(spot)
        assertEquals(Box(10, 20, 30, 26), Sketch.box(spot!!))
        assertNull(Sketch.spot(Box(0, -50, 640, 0), 640, 1280))
    }

    @Test fun `an entry carries its sketch`() {
        val entry = ScreenEntry()
        entry.sketch = "~Kabcde"
        entry.add("lingerie", 5, 5, 1, mapOf("spot" to "abcd"))
        assertEquals("~Kabcde", entry.fields()["sketch"])
        assertEquals("abcd", entry.fields()["spot"])
    }
}
