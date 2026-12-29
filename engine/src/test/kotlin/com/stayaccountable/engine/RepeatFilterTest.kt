package com.stayaccountable.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatFilterTest {
    private var now = 1_000_000L
    private val filter = RepeatFilter(windowMs = 60_000) { now }

    @Test
    fun `another website in the same app is counted apart`() {
        assertTrue(filter.allow("cat", "chrome", "a.com"))
        assertTrue(filter.allow("cat", "chrome", "b.com"))
        assertFalse(filter.allow("cat", "chrome", "a.com"))
    }

    @Test
    fun `same word in same app is reported once per window`() {
        assertTrue(filter.allow("cat", "chrome"))
        now += 59_999
        assertFalse(filter.allow("cat", "chrome"))
        now += 1
        assertTrue(filter.allow("cat", "chrome"))
    }

    @Test
    fun `another app or word is reported separately`() {
        assertTrue(filter.allow("cat", "chrome"))
        assertTrue(filter.allow("cat", "messages"))
        assertTrue(filter.allow("dog", "chrome"))
    }

    @Test
    fun `clock moving backwards does not silence a word`() {
        assertTrue(filter.allow("cat", "chrome"))
        now -= 3_600_000
        assertTrue(filter.allow("cat", "chrome"))
    }
}
