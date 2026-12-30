package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PictureContextTest {
    private val scores = mapOf("our summer range is here" to -3f, "tap to see the private photos" to 1f)

    @Test fun `keeps the line the model ranks highest, however low`() = assertEquals(
        "our summer range is here",
        PictureContext.line(listOf("Home", "our summer range is here", "your basket is empty now")) { scores[it] ?: -9f },
    )

    @Test fun `without the model the longest line stands`() = assertEquals(
        "this line has the most words of all",
        PictureContext.line(listOf("a short line here", "this line has the most words of all")) { null },
    )

    @Test fun `one and two word labels say nothing`() = assertNull(PictureContext.line(listOf("Home", "My cart", " ")) { 0f })

    @Test fun `is cut short and cleaned`() {
        val long = (1..30).joinToString(" ") { "w$it" }
        assertEquals((1..16).joinToString(" ") { "w$it" } + " …", PictureContext.line(listOf(long)) { 0f })
        assertEquals("write to [email] today", PictureContext.line(listOf("write to jo@mail.com today")) { 0f })
    }

    @Test fun `asks the model about only a few lines`() {
        var asked = 0
        PictureContext.line((1..50).map { "line number $it here" }) { asked++; 0f }
        assertEquals(8, asked)
    }
}
