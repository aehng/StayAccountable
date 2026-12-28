package com.stayaccountable.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureReadTest {
    private val samsung = "com.sec.android.app.sbrowser"

    @Test
    fun onlyABrowserThatHidesItsPageIsReadFromAPicture() {
        assertTrue(PictureRead.wanted(samsung, sharesPage = false))
        assertFalse(PictureRead.wanted(samsung, sharesPage = true))
        assertFalse(PictureRead.wanted("com.android.chrome", sharesPage = false))
        assertFalse(PictureRead.wanted("com.example.bank", sharesPage = false))
    }

    @Test
    fun anUnchangedScreenIsNotReadAgain() {
        val page = IntArray(100) { it }
        assertTrue(PictureRead.changed(null, page))
        assertFalse(PictureRead.changed(page, page.copyOf()))
        // A blinking cursor or the clock moves a dot or two.
        assertFalse(PictureRead.changed(page, page.copyOf().also { it[3] += 40 }))
        assertTrue(PictureRead.changed(page, IntArray(100) { 99 - it }))
    }
}
