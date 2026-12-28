package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkipListTest {
    private fun app(approved: Boolean?, ended: Boolean = false) =
        SkipList(listOf(SkipRequest("r1", "com.example.shop", site = false, approved, ended)))

    @Test fun `a waiting request is still read, and its matches are held`() {
        assertFalse(app(null).skipsApp("com.example.shop"))
        assertEquals("r1", app(null).holding("com.example.shop", host = null))
    }

    @Test fun `an approved request is skipped until it is ended`() {
        assertTrue(app(true).skipsApp("com.example.shop"))
        assertFalse(app(true, ended = true).skipsApp("com.example.shop"))
    }

    @Test fun `a declined request is read and shown`() {
        assertFalse(app(false).skipsApp("com.example.shop"))
        assertNull(app(false).holding("com.example.shop", host = null))
    }

    @Test fun `a withdrawn request no longer holds anything`() {
        val list = SkipList(listOf(SkipRequest("r1", "com.example.shop", site = false, approved = null, ended = false, withdrawn = true)))
        assertNull(list.holding("com.example.shop", host = null))
        assertFalse(list.skipsApp("com.example.shop"))
    }

    @Test fun `websites are matched by domain`() {
        val list = SkipList(listOf(SkipRequest("s1", "example.com", site = true, approved = null, ended = false)))
        assertEquals("s1", list.holding("com.android.chrome", "shop.example.com"))
        assertNull(list.holding("com.android.chrome", "other.com"))
        assertNull(list.holding("com.android.chrome", null))
    }

    @Test fun `the built-in list still applies`() {
        val empty = SkipList(emptyList())
        assertTrue(empty.skipsApp("com.afcu.mobilebanking"))
        assertTrue(empty.skipsSite("www2.citibank.com"))
    }
}
