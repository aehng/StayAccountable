package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SitesTest {
    private val chrome = "com.android.chrome"

    @Test fun `reads the site out of an address bar`() {
        assertEquals("chase.com", Sites.host("chase.com"))
        assertEquals("secure.chase.com", Sites.host("https://secure.chase.com/web/auth?x=1"))
        assertEquals("wellsfargo.com", Sites.host("  www.WellsFargo.com/login "))
        assertNull(Sites.host("is chase.com down"))
        assertNull(Sites.host("Search or type web address"))
        assertNull(Sites.host(""))
    }

    @Test fun `bank sites and their subdomains are skipped, lookalikes are not`() {
        assertTrue(Sites.skip("chase.com"))
        assertTrue(Sites.skip("secure.chase.com"))
        assertFalse(Sites.skip("notchase.com"))
        assertFalse(Sites.skip("chase.com.example.net"))
        assertTrue(Sites.skip("my.creditunion.org", approved = setOf("creditunion.org")))
    }

    @Test fun `our own website is never read, so looking at a partner's words does not log them`() {
        assertTrue(Sites.skip("stayaccountable-4830c.web.app"))
        assertTrue(Sites.skip("stayaccountable-4830c.firebaseapp.com"))
        assertFalse(Sites.skip("other.web.app"))
    }

    @Test fun `remembers the page while the address bar is out of sight`() {
        val pages = BrowserPages()
        pages.see(chrome, "chase.com", typing = false)
        pages.see(chrome, null, typing = false)
        assertEquals("chase.com", pages.site(chrome))
        pages.see(chrome, "example.com/x", typing = false)
        assertEquals("example.com", pages.site(chrome))
    }

    @Test fun `typing an address does not count as being there`() {
        val pages = BrowserPages()
        pages.see(chrome, "chase.com", typing = true)
        assertNull(pages.site(chrome))
    }

    @Test fun `knows which apps are browsers`() {
        assertEquals("com.android.chrome:id/url_bar", Sites.addressBar(chrome))
        assertNull(Sites.addressBar("com.instagram.android"))
    }
}
