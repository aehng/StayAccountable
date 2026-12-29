package com.stayaccountable.engine

/** A web app the browser has put on the home screen. */
data class WebApp(val name: String, val startUrl: String)

/** Websites whose pages are not read, and how to tell which site a browser is showing. */
object Sites {
    private val ADDRESS_BARS = mapOf(
        "com.android.chrome" to "com.android.chrome:id/url_bar",
        "com.sec.android.app.sbrowser" to "com.sec.android.app.sbrowser:id/location_bar_edit_text",
        "org.mozilla.firefox" to "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
        "com.microsoft.emmx" to "com.microsoft.emmx:id/url_bar",
        "com.brave.browser" to "com.brave.browser:id/url_bar",
    )

    private val BANKS = setOf(
        "chase.com", "bankofamerica.com", "wellsfargo.com", "citi.com", "usbank.com", "pnc.com", "capitalone.com",
        "usaa.com", "ally.com", "navyfederal.org", "td.com", "truist.com", "macu.com", "americafirst.com",
        "americanexpress.com", "citibank.com", "discover.com", "schwab.com", "fidelity.com", "vanguard.com", "chime.com", "sofi.com",
        "robinhood.com", "coinbase.com", "paypal.com", "venmo.com", "bitwarden.com", "lastpass.com", "1password.com",
    )

    // Our own website shows a partner's flagged words, which must not be logged against whoever is reading them.
    private val OWN = setOf("stayaccountable-4830c.web.app", "stayaccountable-4830c.firebaseapp.com")

    private val HOST = Regex("(?:[a-z0-9-]+\\.)+[a-z]{2,}")

    fun addressBar(packageName: String): String? = ADDRESS_BARS[packageName]

    /** The site in an address bar, or null when it holds a search, a hint or nothing. */
    fun host(text: String): String? {
        val address = text.trim().lowercase()
        if (address.any(Char::isWhitespace)) return null
        val host = address.substringAfter("://").takeWhile { it !in "/?#:" }.removePrefix("www.")
        return host.takeIf(HOST::matches)
    }

    /**
     * The site of a web app run from the home screen, which shows no address bar. Its window is titled with
     * its name, and the browser records the address each one was installed from.
     */
    fun webApp(windowTitle: String?, addressShown: Boolean, installed: List<WebApp>): String? {
        if (addressShown || windowTitle == null) return null
        return installed.filter { it.name == windowTitle }.mapNotNull { host(it.startUrl) }.distinct().singleOrNull()
    }

    fun skip(host: String, approved: Set<String> = emptySet()): Boolean =
        (BANKS + OWN + approved).any { host == it || host.endsWith(".$it") }
}

/** The site each browser was last seen on. Browsers hide the address bar while a page is scrolled. */
class BrowserPages {
    private val sites = mutableMapOf<String, String?>()

    /** [bar] is the address bar's text, or null when it is not on screen. */
    fun see(browser: String, bar: String?, typing: Boolean) {
        if (typing) sites[browser] = null
        else if (bar != null) sites[browser] = Sites.host(bar)
    }

    fun site(browser: String): String? = sites[browser]
}
