package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeTest {
    @Test fun `an age notice needs an age, adult words and a choice`() {
        assertTrue(AdultSites.notice(listOf("This website contains adult content.", "You must be 18 or older.", "Enter")))
        assertFalse(AdultSites.notice(listOf("New law: sites with pornography must check that visitors are over 18, ministers said on Tuesday.")))
        assertFalse(AdultSites.notice(listOf("You must be 18 or older to open an account.", "Enter your name")))
    }

    @Test fun `encyclopedia words stop at medium`() {
        assertEquals(7, Severity.onSite(10, "en.wikipedia.org"))
        assertEquals(10, Severity.onSite(10, "notwikipedia.org"))
        assertEquals(10, Severity.onSite(10, "en.wikipedia.org", chosen = true))
    }
}
