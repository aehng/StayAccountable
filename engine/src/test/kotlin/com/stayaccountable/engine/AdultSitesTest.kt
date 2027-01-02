package com.stayaccountable.engine

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdultSitesTest {
    private val sites = AdultSites(File("../spec/wordlists/adult-sites.bin").readBytes())

    @Test fun `a listed site and its subdomains are known`() {
        for (host in listOf("pornhub.com", "www.pornhub.com", "de.pornhub.com", "PornHub.com")) assertTrue(host, sites.contains(host))
    }

    @Test fun `an ending kept for such sites is enough`() = assertTrue(sites.contains("anything.xxx"))

    @Test fun `sex toy shops are listed`() {
        for (host in listOf("www.womanizer.com", "tenga.co", "lovehoney.com")) assertTrue(host, sites.contains(host))
    }

    @Test fun `ordinary sites are not`() {
        for (host in listOf("google.com", "en.wikipedia.org", "reddit.com", "bbc.co.uk", "plannedparenthood.org", "notpornhub.com.example", "com", "")) {
            assertFalse(host, sites.contains(host))
        }
    }
}
