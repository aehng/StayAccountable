package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PartsTest {
    @Test fun `only big pictures on the screen, largest first`() = assertEquals(
        listOf(Box(0, 0, 500, 500), Box(0, 0, 250, 300)),
        ImageCheck.parts(listOf(Box(-50, 0, 250, 300), Box(0, 0, 100, 900), Box(0, 0, 500, 500)), 1000, 800),
    )

    @Test fun `a picture adds only a sure result`() {
        assertEquals(0.9f, ImageCheck.part(0.6f, 0.86f))
        assertNull(ImageCheck.part(0.6f, 0.8f))
        assertNull(ImageCheck.part(0.4f, null))
    }
}
